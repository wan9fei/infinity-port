package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.PerformanceLog;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;

/**
 * The server-side escape hatch: if a 20w14 dimension is dragging the tick down, move the player out and
 * remember the dimension as quarantined until it is asked for explicitly.
 *
 * <h2>What it watches</h2>
 *
 * <p>One {@link net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.EndTick} listener measures
 * the wall-clock duration between two consecutive end-of-tick callbacks with {@link System#nanoTime()}
 * (that is the full tick, including {@code tickChildren}) and feeds it into a
 * {@link PerformanceGuardMath.Window} of {@value #WINDOW_TICKS} ticks.
 *
 * <h2>The four gates</h2>
 *
 * <p>A dimension is only acted on when <b>all</b> of these hold:
 *
 * <ol>
 *   <li>the rolling average is above {@code performanceGuardMspt} (default 50 ms, i.e. below 20 TPS),
 *   <li>at least {@code performanceGuardTicks} consecutive ticks (default 100) were above it — a short
 *       GC pause or a world save never fires,</li>
 *   <li>the level is at least {@link PerformanceGuardMath#IGNORE_BUILD_TICKS} ticks old. This is the
 *       "do not count the build spike" rule: building a dimension generates its spawn chunk and can
 *       take seconds, and that one terrible tick would otherwise be blamed on the dimension. 200 ticks
 *       is exactly one rolling window, so by the time a dimension may be judged the spike has aged out
 *       of the average as well,</li>
 *   <li><em>every</em> player in the dimension has been inside it for at least
 *       {@code performanceGuardTicks} ticks. A player who just teleported in never sees the "you were
 *       moved out" message for a build they did not experience.</li>
 * </ol>
 *
 * <p>In addition, the tick in which a level was built is dropped from the rolling window entirely
 * ({@link PerformanceLog#buildCount()}), because a one-off construction cost is not a measurement of
 * how expensive the dimension is to tick.
 *
 * <p>A vanilla overworld that lags for unrelated reasons is therefore never touched: with no player in
 * an infinity dimension the guard does nothing but keep measuring.
 *
 * <h2>What it does when it fires</h2>
 *
 * <ol>
 *   <li>teleports every player of the lagging dimension to the overworld spawn (the spawn chunk is
 *       already loaded by vanilla, so this cannot deadlock on chunk generation),</li>
 *   <li>releases every ticket the port forced on that level
 *       ({@link ServerLevel#setChunkForced(int, int, boolean)} for each entry of
 *       {@link ServerLevel#getForceLoadedChunks()}). This is the part that actually stops the cost:
 *       {@code /infinity goto} and the portal path force the arrival chunk, and a forced chunk is a
 *       permanent ticket, so without this the dimension keeps generating chunks with nobody inside,</li>
 *   <li>marks the dimension id as quarantined ({@link PerformanceGuardMath.QuarantineBook}); the guard
 *       fires at most once per dimension per server session and the quarantine is lifted by the manual
 *       {@code /infinity goto}.</li>
 * </ol>
 *
 * <h2>M37: the entity-aware first response</h2>
 *
 * <p>The failure reports behind this guard were not all about world content. A carpet dimension whose
 * water wash turns thousands of carpets into {@code ItemEntity}s, and a sand dimension that starts tens
 * of thousands of {@code FallingBlockEntity}s (see
 * {@code docs/research/69-gravity-blocks-nc-update.md}), both lag the server because of a <b>bulk
 * entity</b>, not because the dimension itself is expensive to tick. Teleporting the players out of
 * such a dimension fixes nothing (the entities stay loaded until their chunks unload) and it destroys
 * a relay run, because the gameplay module reacts to {@link #quarantined()} by jumping the team to a
 * new dimension.
 *
 * <p>So a lagging dimension is first given an entity-aware chance (with
 * {@code performanceGuardEntityCleanup=true} and a positive {@code performanceGuardEntityThreshold}):
 *
 * <ol>
 *   <li>count {@code ItemEntity} + {@code FallingBlockEntity} in the dimension. This is an O(n) scan
 *       <b>only</b> when the guard is about to act; a healthy tick never pays for it,</li>
 *   <li>if the count reaches the threshold, discard the removable entities in place
 *       ({@link GuardEntityCleanup}) and keep the players where they are — <b>no teleport and no
 *       quarantine</b>. Player-thrown items and items within {@code performanceGuardEntityKeepRadius}
 *       of a player are kept, so player-visible work survives; falling blocks are removed, which is
 *       the accepted trade-off (a falling block that is discarded mid-air loses its block),</li>
 *   <li>reset the rolling window and the consecutive counter (otherwise the very next tick would fire
 *       again),</li>
 *   <li>if the count is below the threshold, or the keep rules preserve everything, or the cleanup
 *       removed nothing, fall through to the pre-M37 migration/quarantine path below in the same tick.
 *       The "below the threshold" case is the intended loop-breaker: once the entities are actually
 *       gone and the lag survives, the next sustained window migrates the players as before. The
 *       "nothing removable" case is the anti-oscillation rule: a dimension that only holds player
 *       items would otherwise be "cleaned" (removing nothing) every window forever.</li>
 * </ol>
 *
 * <p>The pure decision is {@link GuardEntityMath#plan(boolean, int, GuardEntityMath.Counts, int)}; the
 * config semantics are documented in {@code InfinityConfig}. {@link #entityCleanups()} and
 * {@link #lastCleanupSummary()} expose the diagnostics, and every cleanup logs the stable line
 * {@code [perf] guard entity cleanup: dimension ...}.
 *
 * <p><b>The level is deliberately not removed from {@code MinecraftServer.levels}.</b> Earlier versions
 * detached it there to stop it ticking, then had to re-publish it through a deferred
 * {@code END_SERVER_TICK} queue because {@code tickChildren} iterates that map. That cycle was fragile
 * (any code path that looked a level up mid-tick saw a "missing" level, and a fresh level that had not
 * been flushed yet looked detached) and it is not needed: an empty level with no forced chunks costs a
 * few microseconds per tick, and the tick cost the guard exists for comes from chunk generation and
 * block/worldgen content, which stops as soon as the tickets and the players are gone.
 *
 * <h2>M39: per-dimension attribution (the end of "A lags, B is teleported")</h2>
 *
 * <p>The 2026-11-24 second play-test proved the M37/M38 guard still blamed the wrong dimension: at
 * 20:21:41 it quarantined {@code dim_1755380796} (mspt 81.2, no entities, 45 s old) and moved three
 * players out while the real cost was {@code dim_770826703} (2,692 falling entities, mspt 159.9),
 * which was only cleaned sixteen seconds later; between 21:24 and 21:26 the real storm dimension
 * {@code dim_2122953629} was entity-cleaned eight times and never quarantined, while three <b>other</b>
 * dimensions were quarantined inside 83 s. The root cause was structural: the guard measured only the
 * global server tick and then migrated the first dimension whose gates passed.
 *
 * <p>M39 fixes this without changing the M37 gate/teleport code path:
 *
 * <ol>
 *   <li>{@link LevelTickTimer} measures the wall-clock cost of every built infinity dimension
 *       (through {@code ServerLevelTickTimingMixin}), including dimensions without players,</li>
 *   <li>{@link GuardAttributionMath} decides who is guilty: entity pressure first (clean in place,
 *       never migrate), then the top measured cost only if it clears both cost and share gates,
 *       then the suspect's own gates — <b>another dimension is never substituted</b>,</li>
 *   <li>{@link FallBurstTracker} kills a cubic / fast-onset falling-block burst immediately (no MSPT
 *       window, no {@code hasTriggered}/{@code settled} gates) and holds the dimension's gravity
 *       blocks frozen for {@code guard.fallingBurstHoldTicks},</li>
 *   <li>{@link ItemBurstCleanup} cleans a ticking-item flood every second with a stricter keep rule,
 *       before the sustained window can react.</li>
 * </ol>
 *
 * <p>The pre-M39 behaviour is preserved byte for byte behind {@code guard.perDimensionAttribution=false}
 * ({@link #checkLegacy}) as the A/B reference. See
 * {@code docs/research/88-watchdog-cubic-burst-and-attribution.md} for the evidence, the formulas,
 * the log markers and the configuration table.
 *
 * <h2>Manual escape</h2>
 *
 * <p>{@code /x} (and its discoverable alias {@code /infinity escape}) teleports the executing player to
 * the same overworld spawn without waiting for the guard; see {@code InfinityCommands}.
 */
public final class PerformanceGuard {

    /** Rolling window length: 200 ticks = 10 s at 20 TPS. */
    public static final int WINDOW_TICKS = 200;

    /** The M39 attribution only logs a non-action at most once per this many ticks (5 s at 20 TPS). */
    private static final int ATTRIBUTION_NOTICE_INTERVAL_TICKS = 100;

    /** A pressured dimension is re-scanned at most once per this many ticks. */
    private static final int PRESSURE_RETRY_TICKS = 20;

    /** A no-player suspect is entity-cleaned at most once per this many ticks. */
    private static final int NO_PLAYER_CLEAN_INTERVAL_TICKS = 200;

    /** Interned-key id cache, so the attribution loop does not re-parse 120 identifiers per tick. */
    private static final Map<ResourceKey<Level>, Integer> DIMENSION_IDS = new ConcurrentHashMap<>();

    private static MinecraftServer boundServer;
    private static PerformanceGuard active;

    private final boolean enabled;
    private final double thresholdMspt;
    private final int requiredTicks;

    /** M39: whether the per-dimension attribution path is armed (false = the pre-M39 path). */
    private final boolean perDimensionAttribution;

    /** M37: whether the entity-aware branch is configured on (the threshold must also be positive). */
    private final boolean entityCleanup;
    /** M37: the entity count that makes a dimension "entity-lagging" (0 disables the branch). */
    private final int entityThreshold;
    /** M37: dropped items within this many blocks of a player are kept by the cleanup (0 = owner only). */
    private final int entityKeepRadius;

    private final PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(WINDOW_TICKS);
    private final PerformanceGuardMath.QuarantineBook quarantines =
            new PerformanceGuardMath.QuarantineBook();

    /** One player's current dimension and the server tick they entered it. */
    private record Presence(int dimensionId, long enteredTick) {}

    /** Rebuilt every tick from the player list; only the entry tick has to survive. */
    private final Map<UUID, Presence> presence = new LinkedHashMap<>();

    /** {@link PerformanceLog#buildCount()} of the previous tick, to spot a build tick. */
    private int lastBuildCount;

    private long lastTickNanos;
    private int consecutiveOver;

    /** Level builds this session, for the debug line of the quarantine decision. */
    private int ignoredBuildTicks;

    /** Successful M37 entity cleanups this session (diagnostics). */
    private int entityCleanups;
    /** The last successful M37 entity cleanup, for the diagnostic line; {@code null} before the first. */
    private GuardEntityMath.Summary lastEntityCleanup;

    /** M39: per-dimension tick after which the pressured-dimension cleanup may run again. */
    private final Map<Integer, Long> lastPressureAttemptTick = new HashMap<>();
    /** M39: throttles the "not attributable" notices (the window is not reset in that case). */
    private long lastAttributionNoticeTick = Long.MIN_VALUE;
    /** M39: successful attribution cleanups (entity pressure / no-player suspect). */
    private int attributionCleanups;
    /** M39: successful attribution migrations (only ever the measured suspect). */
    private int attributionMigrations;
    /** M39: the last attribution decision, for {@code /infinity perf} (volatile: read by the command). */
    private volatile GuardAttributionMath.Decision lastAttributionDecision;

    private PerformanceGuard() {
        this.enabled = InfinityConfig.performanceGuardEnabled();
        this.thresholdMspt = InfinityConfig.performanceGuardMspt();
        this.requiredTicks = InfinityConfig.performanceGuardTicks();
        this.perDimensionAttribution = GuardTuning.perDimensionAttribution();
        this.entityCleanup = InfinityConfig.performanceGuardEntityCleanup();
        this.entityThreshold = InfinityConfig.performanceGuardEntityThreshold();
        this.entityKeepRadius = InfinityConfig.performanceGuardEntityKeepRadius();
        this.lastBuildCount = PerformanceLog.buildCount();
        boolean entityBranchArmed = GuardEntityMath.armed(this.entityCleanup, this.entityThreshold);
        GuardTuning.materialise();
        if (this.enabled) {
            InfinityMod.LOGGER.info(
                    "[perf] guard armed: rolling {}-tick average above {} ms for {} consecutive tick(s), "
                            + "a level older than {} ticks and players inside for {} tick(s) moves them "
                            + "out and quarantines the dimension (config/infinity.properties / -D{})",
                    WINDOW_TICKS, this.thresholdMspt, this.requiredTicks,
                    PerformanceGuardMath.IGNORE_BUILD_TICKS, this.requiredTicks,
                    InfinityConfig.PERFORMANCE_GUARD_MSPT_PROPERTY);
            if (entityBranchArmed) {
                InfinityMod.LOGGER.info(
                        "[perf] guard entity cleanup armed: a lagging dimension holding >= {} "
                                + "ItemEntity/FallingBlockEntity is cleaned in place instead of being "
                                + "quarantined; player-thrown items and items within {} block(s) of a "
                                + "player are kept, falling blocks are removed, and a lag that survives "
                                + "(or a dimension with nothing removable) falls back to the migration "
                                + "path (config/infinity.properties / -D{} / -D{}; {} <= 0 disables it)",
                        this.entityThreshold, this.entityKeepRadius,
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY,
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_THRESHOLD_PROPERTY,
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY);
            } else if (this.entityCleanup) {
                InfinityMod.LOGGER.info(
                        "[perf] guard entity cleanup is configured on ({}) but {}={} disables it; every "
                                + "lagging dimension takes the migration path",
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY,
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY, this.entityThreshold);
            } else {
                InfinityMod.LOGGER.info(
                        "[perf] guard entity cleanup disabled by {}; every lagging dimension takes the "
                                + "pre-M37 migration path",
                        InfinityConfig.PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY);
            }
        } else {
            InfinityMod.LOGGER.info("[perf] guard disabled by {}; only /x and /infinity escape remain",
                    InfinityConfig.PERFORMANCE_GUARD_PROPERTY);
        }
        if (this.enabled) {
            // M39 startup lines: the attribution policy, the burst detector and the fast item path.
            InfinityMod.LOGGER.info("[perf] guard attribution: {}", GuardTuning.describePolicy());
            if (GuardTuning.fallingBurstArmed()) {
                InfinityMod.LOGGER.info("[perf] falling burst kill armed: a random dimension whose "
                                + "falling-entity tick count reaches {} is killed immediately when "
                                + "(cubic) n >= {}(t-t0)^3 with a strictly convex tail or (fast onset) "
                                + "net growth >= {} over {} tick(s); the dimension's gravity blocks then "
                                + "stay frozen for {} tick(s) (thaw hole radius {})",
                        GuardTuning.fallingBurstMinEntities(),
                        GuardTuning.fallingBurstCubicFactor(),
                        GuardTuning.fallingBurstGrowthPerWindow(),
                        GuardTuning.fallingBurstFastWindowTicks(),
                        GuardTuning.fallingBurstHoldTicks(),
                        GuardTuning.fallingBurstThawRadius());
            } else {
                InfinityMod.LOGGER.info("[perf] falling burst kill disarmed (guard.fallingBurstKill={}, "
                                + "minEntities={}, cubicFactor={}, fastOnset={}, growthPerWindow={})",
                        GuardTuning.fallingBurstKill(), GuardTuning.fallingBurstMinEntities(),
                        GuardTuning.fallingBurstCubicFactor(), GuardTuning.fallingBurstFastOnset(),
                        GuardTuning.fallingBurstGrowthPerWindow());
            }
            if (GuardTuning.itemFastArmed()) {
                InfinityMod.LOGGER.info("[perf] fast item cleanup armed: every {} tick(s) a random "
                                + "dimension with players whose ticking ItemEntity count reaches {} is "
                                + "cleaned in place; only player-thrown items and items within {} "
                                + "block(s) of a player are kept",
                        GuardTuning.itemFastIntervalTicks(), GuardTuning.itemFastThreshold(),
                        GuardTuning.itemFastKeepRadius());
            } else {
                InfinityMod.LOGGER.info("[perf] fast item cleanup disarmed (guard.itemFastCleanup={}, "
                                + "itemFastThreshold={})",
                        GuardTuning.itemFastCleanup(), GuardTuning.itemFastThreshold());
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Registration (called from InfinityMod)
    // ---------------------------------------------------------------------------------------

    /** {@code ServerTickEvents.END_SERVER_TICK}: measures the tick and, when needed, rescues players. */
    public static void onEndServerTick(MinecraftServer server) {
        // M38: release the permanent forced-chunk tickets of idle random dimensions. Kept here rather
        // than on its own END_SERVER_TICK registration because this hook is demonstrably executed
        // (the guard's own rescue/cleanup runs from it), so the release cannot be silently skipped.
        IdleTicketReleaser.onEndServerTick(server);
        // M39: the fast strict item cleanup runs BEFORE the guard's sustained-window check, so a drop
        // flood is removed within one second instead of after the 200-tick MSPT window.
        ItemBurstCleanup.onEndServerTick(server);
        PerformanceGuard guard = guardFor(server);
        if (guard != null) {
            guard.tick(server);
        }
    }

    /** {@code ServerLifecycleEvents.SERVER_STOPPING}: forget the per-session state. */
    public static void onServerStopping(MinecraftServer server) {
        if (PerformanceGuard.boundServer == server) {
            PerformanceGuard.boundServer = null;
            PerformanceGuard.active = null;
        }
        LevelTickTimer.clear();
        FallBurstTracker.clear();
        ItemBurstCleanup.clear();
        GravityFreezeRadius.reset();
        DIMENSION_IDS.clear();
    }

    private static PerformanceGuard guardFor(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        if (PerformanceGuard.boundServer != server) {
            PerformanceGuard.boundServer = server;
            PerformanceGuard.active = new PerformanceGuard();
        }
        return PerformanceGuard.active;
    }

    // ---------------------------------------------------------------------------------------
    // Per-tick
    // ---------------------------------------------------------------------------------------

    private void tick(MinecraftServer server) {
        long now = System.nanoTime();
        if (!this.enabled) {
            // Nothing to measure; keep the reference point fresh so enabling the guard cannot produce
            // one absurd first sample.
            this.lastTickNanos = now;
            return;
        }
        if (this.lastTickNanos == 0L) {
            this.lastTickNanos = now;
            return;
        }
        long duration = now - this.lastTickNanos;
        this.lastTickNanos = now;

        this.trackPresence(server);

        int builds = PerformanceLog.buildCount();
        boolean builtThisTick = builds != this.lastBuildCount;
        this.lastBuildCount = builds;
        if (builtThisTick) {
            // A tick that built a level is a one-off construction cost, not the cost of ticking a
            // dimension. Dropping the sample keeps the guard honest even when the player is standing
            // in an unrelated (healthy) dimension while a command builds another one.
            this.window.clear();
            this.consecutiveOver = 0;
            this.ignoredBuildTicks++;
            if (PerformanceLog.debug()) {
                InfinityMod.LOGGER.info("[perf] tick {} built a level ({} build(s) this session); "
                                + "the sample is not counted towards the guard",
                        server.getTickCount(), builds);
            }
            return;
        }
        this.window.add(duration);
        this.consecutiveOver =
                PerformanceGuardMath.advance(this.consecutiveOver, duration, this.thresholdMspt);
        this.check(server);
    }

    /**
     * Records which dimension every player is in, and the server tick they entered it.
     *
     * <p>The entry tick resets only when the <b>dimension id</b> changes, so a player who walks through
     * a portal inside one dimension keeps their timer (nothing to protect there: the same level is
     * still costing the same).
     */
    private void trackPresence(MinecraftServer server) {
        Map<UUID, Presence> previous = new LinkedHashMap<>(this.presence);
        this.presence.clear();
        long nowTick = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player == null) {
                continue;
            }
            Integer id = DimensionIds.of(player.level().dimension());
            if (id == null) {
                continue;
            }
            UUID uuid = player.getUUID();
            Presence before = previous.get(uuid);
            if (before != null && before.dimensionId() == id) {
                this.presence.put(uuid, before);
            } else {
                this.presence.put(uuid, new Presence(id, nowTick));
            }
        }
    }

    /**
     * The M39 entry point: with {@code guard.perDimensionAttribution=true} it measures every built
     * infinity dimension and only migrates the measured suspect; with {@code false} the pre-M39 path
     * runs unchanged (the A/B reference).
     */
    private void check(MinecraftServer server) {
        if (!this.perDimensionAttribution) {
            checkLegacy(server);
            return;
        }
        checkAttributed(server);
    }

    /**
     * The pre-M39 guard path, kept <b>byte for byte</b> as the A/B reference
     * ({@code guard.perDimensionAttribution=false}): it migrates the first infinity dimension whose
     * gates pass, without measuring any per-dimension cost.
     */
    private void checkLegacy(MinecraftServer server) {
        double averageMillis = this.window.averageMillis();
        if (!PerformanceGuardMath.sustained(this.consecutiveOver, averageMillis, this.thresholdMspt,
                this.requiredTicks)) {
            return;
        }

        Map<Integer, List<ServerPlayer>> byDimension = new LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player == null) {
                continue;
            }
            Integer id = DimensionIds.of(player.level().dimension());
            if (id == null) {
                continue;
            }
            byDimension.computeIfAbsent(id, key -> new ArrayList<>()).add(player);
        }
        if (byDimension.isEmpty()) {
            // Global lag with nobody in an infinity dimension: not ours to fix.
            return;
        }

        long nowTick = server.getTickCount();
        double vanillaMillis = PerformanceGuardMath.nanosToMillis(server.getAverageTickTimeNanos());
        boolean fired = false;
        boolean cleaned = false;
        for (Map.Entry<Integer, List<ServerPlayer>> entry : byDimension.entrySet()) {
            int id = entry.getKey();
            if (!PerformanceGuardMath.shouldTrigger(this.enabled, this.quarantines.hasTriggered(id),
                    true, this.consecutiveOver, averageMillis, this.thresholdMspt,
                    this.requiredTicks)) {
                continue;
            }
            long ageTicks = levelAgeTicks(id, nowTick);
            if (!PerformanceGuardMath.settled(ageTicks, PerformanceGuardMath.IGNORE_BUILD_TICKS)) {
                if (PerformanceLog.debug()) {
                    InfinityMod.LOGGER.info("[perf] {} is only {} tick(s) old; ignoring the build "
                                    + "spike ({} tick(s) of grace)", DimensionManager.dimensionName(id),
                            ageTicks, PerformanceGuardMath.IGNORE_BUILD_TICKS);
                }
                continue;
            }
            long insideTicks = insideTicks(entry.getValue(), id, nowTick);
            if (!PerformanceGuardMath.insideLongEnough(insideTicks, this.requiredTicks)) {
                if (PerformanceLog.debug()) {
                    InfinityMod.LOGGER.info("[perf] {} is lagging but a player has only been inside "
                                    + "for {} of {} tick(s); waiting",
                            DimensionManager.dimensionName(id), insideTicks, this.requiredTicks);
                }
                continue;
            }

            // M37 entity-aware first response. Only reached after every gate above passed, so the
            // O(n) entity scan below costs nothing on healthy ticks. A dimension holding enough
            // ItemEntity/FallingBlockEntity is cleaned in place: the entities are the cost and moving
            // the players out would destroy a relay run without fixing anything (the entities stay
            // loaded until their chunks unload). Only when the cleanup cannot explain or solve the lag
            // does the pre-M37 migration path below run (in this same tick).
            if (GuardEntityMath.armed(this.entityCleanup, this.entityThreshold)) {
                GuardEntityCleanup.Collected collected =
                        collectEntities(server, id, this.entityKeepRadius);
                if (collected != null) {
                    GuardEntityMath.Plan plan = GuardEntityMath.plan(true, this.entityThreshold,
                            collected.counts(), collected.removable());
                    if (plan.clean()) {
                        GuardEntityCleanup.Removed removed = GuardEntityCleanup.discard(collected);
                        if (removed.total() > 0) {
                            this.entityCleanups++;
                            this.lastEntityCleanup = new GuardEntityMath.Summary(id, collected.items(),
                                    collected.falling(), removed.total(), collected.keptItems(),
                                    this.entityThreshold, averageMillis);
                            InfinityMod.LOGGER.warn(
                                    "[perf] guard entity cleanup: dimension {} items={} falling={} "
                                            + "removed={} kept={} threshold={} mspt={} "
                                            + "(removedItems={} removedFalling={} age={} inside={}); "
                                            + "players stay in the dimension",
                                    id, collected.items(), collected.falling(), removed.total(),
                                    collected.keptItems(), this.entityThreshold, format(averageMillis),
                                    removed.items(), removed.falling(), ageTicks, insideTicks);
                            cleaned = true;
                            // One dimension per sustained episode, exactly like the migration path.
                            break;
                        }
                        // A cleanup that removes nothing must not reset the window: it would re-trigger
                        // every window forever without ever fixing the dimension. Fall through to the
                        // migration path in this same tick instead.
                        InfinityMod.LOGGER.warn("[perf] guard entity cleanup: dimension {} counted {} "
                                        + "item/falling-block entities (threshold {}) but discarded none; "
                                        + "the cleanup cannot solve this lag, falling back to the "
                                        + "migration path",
                                id, plan.total(), this.entityThreshold);
                    } else if (plan.reason() == GuardEntityMath.Reason.NOTHING_REMOVABLE) {
                        InfinityMod.LOGGER.warn("[perf] guard entity cleanup: dimension {} holds {} "
                                        + "item/falling-block entities (threshold {}) but every one of "
                                        + "them is kept (player drops); the cleanup cannot solve this "
                                        + "lag, falling back to the migration path",
                                id, plan.total(), this.entityThreshold);
                    } else if (PerformanceLog.debug()) {
                        InfinityMod.LOGGER.info("[perf] guard entity cleanup skipped for dimension {}: "
                                        + "{} entity(ies) below threshold {}",
                                id, plan.total(), this.entityThreshold);
                    }
                }
            }

            List<ServerPlayer> moved = new ArrayList<>();
            for (ServerPlayer player : entry.getValue()) {
                if (teleportToOverworldSpawn(server, player, "performance guard")) {
                    moved.add(player);
                    // Never move somebody silently: say why, and advertise the manual hatch.
                    player.sendSystemMessage(Component.literal(
                                    "[infinity] dimension " + id + " was lagging the server, so you "
                                            + "were moved to the overworld spawn. The dimension stays "
                                            + "registered but idle; /infinity goto " + id
                                            + " lifts the quarantine. Type /x to leave a dimension at "
                                            + "any time.")
                            .withStyle(ChatFormatting.YELLOW));
                }
            }
            if (moved.isEmpty()) {
                // Could not move anybody (the player is being removed): do not quarantine a dimension
                // whose players are still inside. Keep the counter and retry on the next tick.
                InfinityMod.LOGGER.warn("[perf] dimension {} is lagging but no player could be moved; "
                        + "not quarantining it", DimensionManager.dimensionName(id));
                return;
            }
            if (!this.quarantines.quarantine(id)) {
                continue;
            }
            fired = true;
            int released = releaseForcedChunks(server, id);
            int cleanedItems = cleanupQuarantinedItems(server, id);
            InfinityMod.LOGGER.warn(
                    "[perf] quarantined dimension {} (mspt={} threshold={} vanilla={} ticks={} "
                            + "age={} inside={} released={} forcedChunk(s)) and moved player(s) {} out; "
                            + "the level stays in MinecraftServer.levels (no detach) and /infinity goto "
                            + "lifts the quarantine",
                    id, format(averageMillis), format(this.thresholdMspt), format(vanillaMillis),
                    this.consecutiveOver, ageTicks, insideTicks, released, names(moved));
            if (cleanedItems > 0) {
                InfinityMod.LOGGER.info("[perf] removed {} item entities from quarantined dimension {}",
                        cleanedItems, id);
            }
            // One dimension per sustained episode: if the lag survives this rescue, the guard will
            // look at the next dimension after another full window instead of emptying every
            // infinity dimension at once.
            break;
        }
        if (fired || cleaned) {
            // One episode consumed either way: the migration path moved players out, the entity path
            // removed entities; both must reset the measurement or the next tick would fire again.
            this.consecutiveOver = 0;
            this.window.clear();
        }
    }

    // ---------------------------------------------------------------------------------------
    // M39: per-dimension attribution (docs/research/88)
    // ---------------------------------------------------------------------------------------

    /**
     * The M39 guard check: measures every built infinity dimension (including no-player ones), picks
     * the measured suspect, and only ever migrates <b>that dimension</b>.
     *
     * <p>Order of operations (the fix for "A lags, B gets teleported"):
     *
     * <ol>
     *   <li>entity pressure outranks everything: the most expensive dimension that shows a burst hold
     *       / falling tide / item flood is cleaned in place and <b>nobody is migrated</b>,</li>
     *   <li>otherwise the top rolling-cost dimension must clear {@code guard.attributionMinMillis}
     *       and {@code guard.attributionMinShare} of the summed infinity-dimension cost; if not,
     *       the lag is not attributable to one dimension and <b>nobody is migrated</b> (the
     *       window is deliberately <b>not</b> reset: the guard keeps measuring),</li>
     *   <li>a no-player suspect is entity-cleaned only (nobody to move),</li>
     *   <li>a suspect with players whose gates have not passed is waited for; another dimension is
     *       never substituted,</li>
     *   <li>only the suspect itself is migrated + quarantined.</li>
     * </ol>
     */
    private void checkAttributed(MinecraftServer server) {
        double averageMillis = this.window.averageMillis();
        if (!PerformanceGuardMath.sustained(this.consecutiveOver, averageMillis, this.thresholdMspt,
                this.requiredTicks)) {
            return;
        }
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            return;
        }
        long nowTick = server.getTickCount();
        double vanillaMillis = PerformanceGuardMath.nanosToMillis(server.getAverageTickTimeNanos());
        boolean burstArmed = GuardTuning.fallingBurstArmed();
        int fallingMin = GuardTuning.fallingBurstMinEntities();
        boolean itemArmed = GuardTuning.itemFastArmed();
        int itemThreshold = GuardTuning.itemFastThreshold();
        List<GuardAttributionMath.Candidate> candidates = new ArrayList<>();
        for (ServerLevel level : manager.builtLevels()) {
            if (level == null) {
                continue;
            }
            int id = dimensionIdOf(level);
            if (id == DimensionManager.NO_ID) {
                continue;
            }
            double cost = LevelTickTimer.rollingMillis(level);
            List<ServerPlayer> players;
            try {
                players = level.players();
            } catch (Throwable t) {
                players = List.of();
            }
            int playerCount = players.size();
            long ageTicks = levelAgeTicks(id, nowTick);
            boolean settled = PerformanceGuardMath.settled(ageTicks,
                    PerformanceGuardMath.IGNORE_BUILD_TICKS);
            boolean inside = true;
            if (playerCount > 0) {
                inside = PerformanceGuardMath.insideLongEnough(
                        insideTicks(players, id, nowTick), this.requiredTicks);
            }
            boolean pressure = entityPressure(level, burstArmed, fallingMin, itemArmed, itemThreshold);
            candidates.add(new GuardAttributionMath.Candidate(id, cost, playerCount, settled, inside,
                    this.quarantines.hasTriggered(id), pressure));
        }
        GuardAttributionMath.Decision decision = GuardAttributionMath.decide(candidates,
                GuardTuning.attributionMinShare(), GuardTuning.attributionMinMillis());
        this.lastAttributionDecision = decision;
        switch (decision.action()) {
            case MIGRATE -> migrateAttributed(server, nowTick, averageMillis, vanillaMillis, decision);
            case CLEAN -> cleanAttributed(server, nowTick, averageMillis, decision);
            case NONE -> noteNonAction(server, nowTick, averageMillis, decision);
        }
    }

    /**
     * Whether a dimension shows entity pressure right now (all O(1) counters):
     * a post-burst hold, a falling tide over the burst gate, or a ticking-item count over the fast
     * threshold. The config flags are hoisted by the caller so this is only a few field reads.
     */
    private static boolean entityPressure(ServerLevel level, boolean burstArmed, int fallingMin,
                                          boolean itemArmed, int itemThreshold) {
        try {
            if (burstArmed) {
                if (FallBurstTracker.inHold(level)
                        || FallBurstTracker.lastFallingTickCount(level) >= fallingMin) {
                    return true;
                }
            }
            return itemArmed && FallBurstTracker.lastItemTickCount(level) >= itemThreshold;
        } catch (Throwable t) {
            // A broken counter is "no evidence", never a reason to migrate.
            return false;
        }
    }

    /** No action this tick: log the attribution result (throttled) and keep measuring. */
    private void noteNonAction(MinecraftServer server, long nowTick, double averageMillis,
                               GuardAttributionMath.Decision decision) {
        if (PerformanceLog.debug()) {
            InfinityMod.LOGGER.info("[perf] guard attribution: {} mspt={}", decision.describe(),
                    format(averageMillis));
        }
        if (elapsedSince(nowTick, this.lastAttributionNoticeTick) < ATTRIBUTION_NOTICE_INTERVAL_TICKS) {
            return;
        }
        this.lastAttributionNoticeTick = nowTick;
        int topId = decision.topId();
        String top = topId == DimensionManager.NO_ID ? "none" : DimensionManager.dimensionName(topId);
        switch (decision.reason()) {
            case BELOW_MIN_MILLIS, AMBIGUOUS_SHARE -> {
                // The stable, greppable line the task requires.
                InfinityMod.LOGGER.warn("[guard] lag not attributable to one dimension (top={} "
                                + "cost={} ms share={} total={} ms, minShare={} minMillis={}); "
                                + "no player was moved this episode",
                        top, format(decision.topCost()), format(decision.share()),
                        format(decision.sumCost()), format(decision.minShare()),
                        format(decision.minMillis()));
            }
            case WAITING_FOR_SETTLE -> InfinityMod.LOGGER.info("[guard] lag attributed to {} "
                            + "(cost={} ms share={}) but the level is inside its build grace; waiting",
                    top, format(decision.topCost()), format(decision.share()));
            case WAITING_FOR_INSIDE -> InfinityMod.LOGGER.info("[guard] lag attributed to {} "
                            + "(cost={} ms share={}) but its players have not been inside long enough; "
                            + "waiting (no other dimension is considered)",
                    top, format(decision.topCost()), format(decision.share()));
            case ALREADY_TRIGGERED -> InfinityMod.LOGGER.info("[guard] lag attributed to {} "
                            + "(cost={} ms) but the guard already fired for it this session; not acting",
                    top, format(decision.topCost()));
            case NO_DIMENSIONS, NO_MEASUREMENT -> {
                // Only relevant with the debug switch: this is the "nothing to attribute yet" case.
            }
            case ENTITY_PRESSURE, NO_PLAYERS_CLEAN_ONLY, MIGRATE_SUSPECT -> {
                // Not reachable for action NONE; kept for exhaustiveness.
            }
        }
    }

    /**
     * Entity-pressure / no-player-suspect cleanup: clean the target dimension in place and never
     * migrate anybody in the same episode. Only the O(1) counters decide whether an O(n) scan runs.
     */
    private void cleanAttributed(MinecraftServer server, long nowTick, double averageMillis,
                                 GuardAttributionMath.Decision decision) {
        int id = decision.targetId();
        ServerLevel level = levelFor(server, id);
        if (level == null) {
            return;
        }
        boolean noPlayers;
        try {
            noPlayers = level.players().isEmpty();
        } catch (Throwable t) {
            noPlayers = true;
        }
        boolean burstArmed = GuardTuning.fallingBurstArmed();
        int fallingMin = GuardTuning.fallingBurstMinEntities();
        boolean itemArmed = GuardTuning.itemFastArmed();
        int itemThreshold = GuardTuning.itemFastThreshold();
        boolean inHold = burstArmed && FallBurstTracker.inHold(level);
        int fallingCount = FallBurstTracker.lastFallingTickCount(level);
        int itemCount = FallBurstTracker.lastItemTickCount(level);
        boolean fallingEvidence = burstArmed && fallingCount >= fallingMin && !inHold;
        boolean itemEvidence = itemArmed && itemCount >= itemThreshold;
        long retry = noPlayers ? NO_PLAYER_CLEAN_INTERVAL_TICKS : PRESSURE_RETRY_TICKS;
        long lastAttempt = this.lastPressureAttemptTick.getOrDefault(id, Long.MIN_VALUE);
        if (elapsedSince(nowTick, lastAttempt) < retry) {
            return;
        }
        this.lastPressureAttemptTick.put(id, nowTick);
        // A burst hold means the burst was already killed by FallBurstTracker; only a fresh item
        // excess or a new falling tide is worth a scan here.
        if (!noPlayers && !fallingEvidence && !itemEvidence) {
            if (elapsedSince(nowTick, this.lastAttributionNoticeTick)
                    >= ATTRIBUTION_NOTICE_INTERVAL_TICKS) {
                this.lastAttributionNoticeTick = nowTick;
                if (inHold) {
                    InfinityMod.LOGGER.info("[guard] attribution: {} is inside its falling-burst hold "
                                    + "(cost={} ms share={}); the burst was already killed, not "
                                    + "migrating any player",
                            DimensionManager.dimensionName(id), format(decision.topCost()),
                            format(decision.share()));
                }
            }
            return;
        }
        int removedFalling = 0;
        int removedItems = 0;
        int keptItems = 0;
        int scannedItems = 0;
        try {
            if (fallingEvidence || (noPlayers && burstArmed)) {
                GuardEntityCleanup.Removed removed = GuardEntityCleanup.killFallingBlocks(level);
                removedFalling = removed.falling();
            }
            if (itemEvidence || noPlayers) {
                ItemBurstCleanup.Summary summary = ItemBurstCleanup.cleanInPlace(level,
                        GuardTuning.itemFastKeepRadius(), noPlayers ? "no-players" : "pressure");
                removedItems = summary.removed();
                keptItems = summary.kept();
                scannedItems = summary.items();
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[guard] attribution cleanup of {} failed: {}",
                    DimensionManager.dimensionName(id), t.toString());
            return;
        }
        if (removedFalling > 0 || removedItems > 0) {
            this.attributionCleanups++;
            this.consecutiveOver = 0;
            this.window.clear();
            InfinityMod.LOGGER.warn("[guard] attribution cleanup: dim={} {} falling={} items={} "
                            + "removedFalling={} removedItems={} kept={} (cost={} ms share={}); "
                            + "no player was moved",
                    id, noPlayers ? "no players, cleaned only;" : "entity pressure;",
                    fallingCount, scannedItems, removedFalling, removedItems, keptItems,
                    format(decision.topCost()), format(decision.share()));
        } else {
            if (elapsedSince(nowTick, this.lastAttributionNoticeTick)
                    >= ATTRIBUTION_NOTICE_INTERVAL_TICKS) {
                this.lastAttributionNoticeTick = nowTick;
                InfinityMod.LOGGER.info("[guard] attribution: dim={} {} cost={} ms share={}; nothing "
                                + "removable (fallingTicks={} itemTicks={}), no player was moved",
                        id, noPlayers ? "has no players and" : "shows entity pressure and",
                        format(decision.topCost()), format(decision.share()), fallingCount, itemCount);
            }
        }
    }

    /** Migrates the measured suspect (and only it), then quarantines it and consumes the episode. */
    private void migrateAttributed(MinecraftServer server, long nowTick, double averageMillis,
                                   double vanillaMillis, GuardAttributionMath.Decision decision) {
        int id = decision.targetId();
        ServerLevel level = levelFor(server, id);
        if (level == null) {
            return;
        }
        List<ServerPlayer> players;
        try {
            players = new ArrayList<>(level.players());
        } catch (Throwable t) {
            players = new ArrayList<>();
        }
        long ageTicks = levelAgeTicks(id, nowTick);
        long insideTicks = insideTicks(players, id, nowTick);
        List<ServerPlayer> moved = new ArrayList<>();
        for (ServerPlayer player : players) {
            if (teleportToOverworldSpawn(server, player, "performance guard")) {
                moved.add(player);
                player.sendSystemMessage(Component.literal(
                                "[infinity] dimension " + id + " was lagging the server, so you "
                                        + "were moved to the overworld spawn. The dimension stays "
                                        + "registered but idle; /infinity goto " + id
                                        + " lifts the quarantine. Type /x to leave a dimension at "
                                        + "any time.")
                        .withStyle(ChatFormatting.YELLOW));
            }
        }
        if (moved.isEmpty()) {
            InfinityMod.LOGGER.warn("[perf] dimension {} is lagging (attributed cost={} ms) but no "
                    + "player could be moved; not quarantining it",
                    DimensionManager.dimensionName(id), format(decision.topCost()));
            return;
        }
        if (!this.quarantines.quarantine(id)) {
            return;
        }
        this.attributionMigrations++;
        int released = releaseForcedChunks(server, id);
        int cleanedItems = cleanupQuarantinedItems(server, id);
        InfinityMod.LOGGER.warn(
                "[perf] quarantined dimension {} (mspt={} threshold={} vanilla={} ticks={} age={} "
                        + "inside={} released={} forcedChunk(s), attribution: cost={} ms share={} "
                        + "total={} ms) and moved player(s) {} out; the level stays in "
                        + "MinecraftServer.levels (no detach) and /infinity goto lifts the quarantine",
                id, format(averageMillis), format(this.thresholdMspt), format(vanillaMillis),
                this.consecutiveOver, ageTicks, insideTicks, released,
                format(decision.topCost()), format(decision.share()), format(decision.sumCost()),
                names(moved));
        if (cleanedItems > 0) {
            InfinityMod.LOGGER.info("[perf] removed {} item entities from quarantined dimension {}",
                    cleanedItems, id);
        }
        this.consecutiveOver = 0;
        this.window.clear();
    }

    /**
     * The id of a level's dimension, cached per interned {@code ResourceKey} so the attribution loop
     * does not parse a {@code dim_<id>} string for every built dimension on every sustained tick.
     */
    private static int dimensionIdOf(ServerLevel level) {
        try {
            ResourceKey<Level> key = level.dimension();
            Integer cached = DIMENSION_IDS.get(key);
            if (cached != null) {
                return cached;
            }
            Integer id = DimensionIds.of(key);
            int resolved = id == null ? DimensionManager.NO_ID : id;
            DIMENSION_IDS.put(key, resolved);
            return resolved;
        } catch (Throwable t) {
            return DimensionManager.NO_ID;
        }
    }

    /**
     * Ticks since {@code lastTick}, or {@link Long#MAX_VALUE} when nothing was recorded yet.
     *
     * <p>Never subtracts {@link Long#MIN_VALUE} directly: that is the "never" sentinel and
     * {@code nowTick - MIN_VALUE} overflows to a negative number, which would silently disable the
     * first log/retry of every session.
     */
    private static long elapsedSince(long nowTick, long lastTick) {
        if (lastTick == Long.MIN_VALUE) {
            return Long.MAX_VALUE;
        }
        long elapsed = nowTick - lastTick;
        return elapsed < 0L ? Long.MAX_VALUE : elapsed;
    }

    /**
     * How many guard ticks ago the level of {@code id} was built.
     *
     * <p>{@link Long#MAX_VALUE} when this session did not build it: a level with no build record cannot
     * be carrying a build spike, so it is treated as arbitrarily old.
     */
    private static long levelAgeTicks(int id, long nowTick) {
        Long builtAt = PerformanceLog.builtAtTick(id);
        if (builtAt == null) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, nowTick - builtAt);
    }

    /** The <b>shortest</b> time any player of this dimension has been inside it, in server ticks. */
    private long insideTicks(List<ServerPlayer> players, int dimensionId, long nowTick) {
        long shortest = Long.MAX_VALUE;
        for (ServerPlayer player : players) {
            Presence presence = this.presence.get(player.getUUID());
            long ticks = presence == null || presence.dimensionId() != dimensionId
                    ? 0L
                    : Math.max(0L, nowTick - presence.enteredTick());
            shortest = Math.min(shortest, ticks);
        }
        return shortest == Long.MAX_VALUE ? 0L : shortest;
    }

    /**
     * Releases every forced chunk of {@code id}'s level.
     *
     * <p>A forced chunk is a permanent ticket: the chunk (and its neighbours' ticking state) stay
     * loaded forever, which is exactly what made a bailed-out dimension keep costing MSPT. The port
     * forces the arrival chunk in {@code /infinity goto} and in the portal path, so this set is usually
     * non-empty.
     *
     * @return how many tickets were released ({@code 0} when the level is unknown)
     */
    /**
     * Discards the item entities of a dimension the guard just quarantined (M36.10).
     *
     * <p>A cactus-tiling dimension can leave thousands of item entities behind when its shapes pop.
     * The players are moved out by the guard, so those items are invisible and unreachable; they only
     * keep entity sections alive until the chunks unload. Removing them is safe (they were generated
     * by the broken shape, not by a player) and it is logged with the count. Config:
     * {@code cleanupQuarantinedItems} (default true).
     */
    private static int cleanupQuarantinedItems(MinecraftServer server, int id) {
        if (!InfinityConfig.cleanupQuarantinedItems()) {
            return 0;
        }
        ServerLevel level = levelFor(server, id);
        if (level == null) {
            return 0;
        }
        int removed = 0;
        try {
            for (ItemEntity item : level.getEntities(EntityTypeTest.forClass(ItemEntity.class),
                    item -> true)) {
                item.discard();
                removed++;
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[perf] could not clear item entities of {}: {}",
                    level.dimension().identifier(), t.toString());
        }
        return removed;
    }

    /**
     * Scans the lagging dimension for the item/falling-block entities of the M37 cleanup.
     *
     * <p>Returns {@code null} when the level is unknown or the scan failed; the caller then falls back
     * to the pre-M37 migration path (treating "unknown count" as "not proven entity lag").
     *
     * @param keepRadius blocks around a player whose dropped items are preserved
     */
    private static GuardEntityCleanup.Collected collectEntities(MinecraftServer server, int id,
                                                                int keepRadius) {
        ServerLevel level = levelFor(server, id);
        if (level == null) {
            return null;
        }
        return GuardEntityCleanup.collect(level, keepRadius);
    }

    /**
     * The level of the random dimension {@code id} on this server, or {@code null} when this server
     * does not own the dimension (the manager was not created by it, or the level is not present).
     */
    private static ServerLevel levelFor(MinecraftServer server, int id) {
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            return null;
        }
        return manager.levelIfPresent(id);
    }

    private static int releaseForcedChunks(MinecraftServer server, int id) {
        ServerLevel level = levelFor(server, id);
        if (level == null) {
            return 0;
        }
        int released = 0;
        try {
            var forced = level.getForceLoadedChunks();
            // Copy first: setChunkForced mutates the very set we are reading.
            long[] packed = forced.toLongArray();
            for (long value : packed) {
                if (level.setChunkForced(ChunkPos.getX(value), ChunkPos.getZ(value), false)) {
                    released++;
                }
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[perf] could not release the forced chunks of {}: {}",
                    level.dimension().identifier(), t.toString());
        }
        return released;
    }

    // ---------------------------------------------------------------------------------------
    // Former re-publish hook (kept for /infinity goto)
    // ---------------------------------------------------------------------------------------

    /**
     * Kept for {@code /infinity goto}, which used it to schedule a quarantined level back into
     * {@code MinecraftServer.levels}.
     *
     * <p>Since the guard stopped detaching levels this is a <b>no-op</b>. A level that is not in the map
     * is simply a freshly built one whose {@code END_SERVER_TICK} flush has not run yet, and
     * {@code DimensionManager} owns that insert. Only the debug switch reports the call, so a normal log
     * no longer says "outside the tick loop" for every new dimension.
     */
    public static void ensurePublished(MinecraftServer server, ServerLevel level) {
        if (server == null || level == null || !PerformanceLog.debug()) {
            return;
        }
        InfinityMod.LOGGER.info("[perf] {} is not in MinecraftServer.levels yet; the end-of-tick "
                        + "flush inserts it (the guard never detaches levels any more)",
                level.dimension().identifier());
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /** Whether the guard is configured on (the manual {@code /x} hatch always works). */
    public static boolean isEnabled() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard != null && guard.enabled;
    }

    /** The ids quarantined by the guard in this server session, in trigger order. */
    public static Set<Integer> quarantined() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? Set.of() : guard.quarantines.quarantined();
    }

    /** Whether {@code id} is currently quarantined. */
    public static boolean isQuarantined(int id) {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard != null && guard.quarantines.isQuarantined(id);
    }

    /** Whether the guard already fired for {@code id} in this session (sticky after a release). */
    public static boolean hasTriggered(int id) {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard != null && guard.quarantines.hasTriggered(id);
    }

    /** The current rolling average in milliseconds, or {@code 0.0} before the guard saw two ticks. */
    public static double averageMillis() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? 0.0 : guard.window.averageMillis();
    }

    /** How many ticks were dropped because they built a level (diagnostics). */
    public static int ignoredBuildTicks() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? 0 : guard.ignoredBuildTicks;
    }

    /**
     * How many M37 entity cleanups the guard performed this server session.
     *
     * <p>Counts successful cleanups only: a dimension where the keep rules preserved every entity
     * migrates instead and is not counted here. Zero when the guard is disabled, the branch is
     * configured off, or nothing was cleaned yet.
     */
    public static int entityCleanups() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? 0 : guard.entityCleanups;
    }

    /**
     * The last successful M37 entity cleanup, or {@code null} before the first one (diagnostics).
     *
     * @see #lastCleanupSummary()
     */
    public static GuardEntityMath.Summary lastEntityCleanup() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? null : guard.lastEntityCleanup;
    }

    /**
     * The last entity cleanup as one line, or {@code null} when none happened this session.
     *
     * <p>{@code /infinity perf guard} uses this; it is also the exact text logged at cleanup time, so a
     * support report can match the command output against the log.
     */
    public static String describeLastEntityCleanup() {
        GuardEntityMath.Summary summary = lastEntityCleanup();
        return summary == null ? null : summary.describe();
    }

    /**
     * One human-readable line of the last successful entity cleanup, for the {@code /infinity perf}
     * diagnostic: the dimension name and id followed by
     * {@link GuardEntityMath.Summary#describe()} (counts, removed, kept, threshold, mspt).
     *
     * <p>Empty string when no cleanup happened yet, so a caller can render it unconditionally.
     */
    public static String lastCleanupSummary() {
        PerformanceGuard guard = PerformanceGuard.active;
        if (guard == null || guard.lastEntityCleanup == null) {
            return "";
        }
        GuardEntityMath.Summary summary = guard.lastEntityCleanup;
        return DimensionManager.dimensionName(summary.dimensionId()) + " ("
                + summary.dimensionId() + ") " + summary.describe();
    }

    /**
     * Lifts the quarantine of {@code id}; called by {@code /infinity goto} before it builds the level.
     *
     * <p>The sticky "already fired" marker is deliberately kept: the manual path may enter the
     * dimension, but the guard will not teleport the player out again in this session.
     *
     * @return {@code true} when {@code id} was quarantined
     */
    public static boolean releaseQuarantine(int id) {
        PerformanceGuard guard = PerformanceGuard.active;
        if (guard == null) {
            return false;
        }
        boolean released = guard.quarantines.release(id);
        if (released) {
            InfinityMod.LOGGER.warn("[perf] quarantine of dimension {} lifted by manual access; the "
                    + "guard will not fire for it again this session", id);
        }
        return released;
    }

    // ---------------------------------------------------------------------------------------
    // M39 diagnostics (lead wires these into /infinity perf; command file not owned here)
    // ---------------------------------------------------------------------------------------

    /**
     * The per-dimension tick timings, one line (cold path, for {@code /infinity perf}).
     *
     * <p>Format: {@code rolling20t top: infinity:dim_123=42.3(last=...,max=...,20t) ...; levels=N
     * sum=... ms lifetime=... ms}. The highest-cost dimensions come first, so this line is what
     * answers "which dimension is actually expensive" without any world query.
     */
    public static String describeLevelTimings() {
        return LevelTickTimer.describe(6);
    }

    /** Successful M39 falling-block burst kills this session. */
    public static long fallingBursts() {
        return FallBurstTracker.bursts();
    }

    /** Falling blocks discarded by burst kills this session. */
    public static long fallingBurstKilled() {
        return FallBurstTracker.killedTotal();
    }

    /** The last burst as one line, or an empty string when none happened this session. */
    public static String describeLastFallingBurst() {
        return FallBurstTracker.describeLastBurst();
    }

    /** Successful fast strict item cleanups this session. */
    public static long itemFastCleanups() {
        return ItemBurstCleanup.cleanups();
    }

    /** Items discarded by the fast path this session. */
    public static long itemFastRemoved() {
        return ItemBurstCleanup.removedTotal();
    }

    /** The last fast cleanup as one line, or an empty string when none happened this session. */
    public static String describeLastItemCleanup() {
        return ItemBurstCleanup.describeLastCleanup();
    }

    /** The last M39 attribution decision (with its target and reason), or an empty string. */
    public static String describeAttribution() {
        PerformanceGuard guard = PerformanceGuard.active;
        GuardAttributionMath.Decision decision = guard == null ? null : guard.lastAttributionDecision;
        return decision == null ? "" : decision.describe();
    }

    /** Successful M39 in-place cleanups driven by the attribution decision. */
    public static int attributionCleanups() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? 0 : guard.attributionCleanups;
    }

    /** Successful M39 migrations of the measured suspect. */
    public static int attributionMigrations() {
        PerformanceGuard guard = PerformanceGuard.active;
        return guard == null ? 0 : guard.attributionMigrations;
    }

    /**
     * One combined diagnostic line of the M39 guard state, for the {@code /infinity perf} summary
     * row: timings, burst/item counters and the last attribution decision.
     *
     * <p>{@code /infinity perf} should print this <b>and</b> {@link #describeLevelTimings()} (the
     * timing list is long on purpose; keeping the two lines separate lets the command truncate the
     * second one when the chat line is too long).
     */
    public static String describeGuardDiagnostics() {
        return "attribution=" + describeAttribution()
                + " fallingBursts=" + fallingBursts() + " burstKilled=" + fallingBurstKilled()
                + " lastBurst=[" + describeLastFallingBurst() + "]"
                + " itemCleanups=" + itemFastCleanups() + " itemRemoved=" + itemFastRemoved()
                + " lastItemCleanup=[" + describeLastItemCleanup() + "]"
                + " attributionCleanups=" + attributionCleanups()
                + " attributionMigrations=" + attributionMigrations();
    }

    // ---------------------------------------------------------------------------------------
    // Teleport helper (also used by /x and /infinity escape)
    // ---------------------------------------------------------------------------------------

    /** The overworld spawn, on top of the surface, as a teleport position. */
    public static Vec3 overworldSpawn(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        BlockPos base = BlockPos.ZERO;
        LevelData.RespawnData respawn = server.getRespawnData();
        if (respawn != null && overworld.dimension().equals(respawn.dimension()) && respawn.pos() != null) {
            base = respawn.pos();
        }
        int y;
        try {
            y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.getX(), base.getZ());
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[perf] heightmap lookup at the overworld spawn failed: {}",
                    t.toString());
            y = overworld.getSeaLevel() + 1;
        }
        if (y <= overworld.getMinY()) {
            y = Math.max(overworld.getMinY() + 1, overworld.getSeaLevel() + 1);
        }
        return new Vec3(base.getX() + 0.5, y, base.getZ() + 0.5);
    }

    /**
     * Moves {@code player} to the overworld spawn.
     *
     * @param reason log prefix ({@code "performance guard"} / {@code "escape command"})
     * @return {@code true} when the teleport happened; {@code false} when 26.3 refused it (the player
     *         is removed/dying), which the callers treat as "try again later, do not quarantine"
     */
    public static boolean teleportToOverworldSpawn(MinecraftServer server, ServerPlayer player,
                                                   String reason) {
        if (server == null || player == null) {
            return false;
        }
        String from = player.level().dimension().identifier().toString();
        try {
            ServerLevel overworld = server.overworld();
            Vec3 position = overworldSpawn(server);
            TeleportTransition transition = new TeleportTransition(
                    overworld,
                    position,
                    Vec3.ZERO,
                    player.getYRot(),
                    player.getXRot(),
                    TeleportTransition.PLAY_PORTAL_SOUND);
            ServerPlayer moved = player.teleport(transition);
            if (moved == null) {
                InfinityMod.LOGGER.warn("[perf] {} could not move {} out of {} (teleport returned null)",
                        reason, player.getScoreboardName(), from);
                return false;
            }
            InfinityMod.LOGGER.info("[perf] {} moved {} from {} to the overworld spawn ({}, {}, {})",
                    reason, player.getScoreboardName(), from, position.x, position.y, position.z);
            return true;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[perf] {} failed to move {} out of {}: {}",
                    reason, player.getScoreboardName(), from, t.toString(), t);
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Formatting
    // ---------------------------------------------------------------------------------------

    private static String format(double millis) {
        // Double.isFinite guard: a 200-tick window can contain a sample so large that a broken
        // measurement reports Infinity/NaN; the log must stay readable ("mspt=∞" was a user report).
        if (!Double.isFinite(millis)) {
            return "n/a";
        }
        return String.format(java.util.Locale.ROOT, "%.1f", millis);
    }

    private static String names(List<ServerPlayer> players) {
        List<String> names = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            names.add(player.getScoreboardName());
        }
        return String.join(", ", names);
    }
}
