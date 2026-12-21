package net.jhjack.infinity.server;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.portal.ArrivalPortal;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import org.jspecify.annotations.Nullable;

/**
 * Keeps a player's <b>personal respawn point</b> inside a random {@code infinity:dim_<id>} dimension.
 *
 * <h2>Problem</h2>
 *
 * <p>Since 1.16 vanilla every dimension can carry its own respawn rules, and 20w14's
 * {@code GeneratedDimension#mayRespawn()} returns {@code false}: in the original a random dimension
 * has no usable respawn point, so dying there sends the player to the world spawn in the overworld.
 * This port reproduces that bed behaviour on purpose (see {@code DimensionTypeFactory}: the bed rule
 * is the nether's destroy-on-use one, the respawn anchor does not work), but the "die and lose the
 * dimension" half is not what players of this port expect.
 *
 * <p>The fix is not a bed rule (beds must still explode, that is faithful) — it is the
 * <b>personal respawn point</b> 26.3 stores per player
 * ({@link ServerPlayer#getRespawnConfig()}/{@link ServerPlayer#setRespawnPosition}). Setting it to the
 * arrival position of the random dimension, with {@code forced = true}, makes
 * {@code ServerPlayer#findRespawnPositionAndUseSpawnBlock} ignore the "no respawn block" rule and
 * respawn the player exactly there.
 *
 * <h2>M30 rewrite: write once on entry, repair only, never follow</h2>
 *
 * <p>The M25 version reconciled the point <b>every second</b> from {@code player.blockPosition()}, so
 * the point followed the player around and every death respawned them where they stood (the reported
 * bug), and it also overwrote {@code forced = false} points set by a bed/{@code /spawnpoint}/another
 * mod. The rules now live in the pure decision class {@link RespawnPolicy}; this class only wires the
 * events and performs the writes:
 *
 * <ul>
 *   <li>{@code AFTER_PLAYER_CHANGE_LEVEL} into a random dimension — the <b>only</b> trigger that
 *       writes the entry point (arrival position, saved as <code>forced=true</code>); the previous
 *       config is remembered so leaving can restore it. Covers {@code /infinity goto}, the Funky
 *       Portal book, {@code PendingTeleports}, the gameplay sub-modules and a relay hop;</li>
 *   <li>{@code JOIN} — a login inside a random dimension: keep a point that belongs to this dimension
 *       or was set by the user; otherwise write the dimension's cached
 *       {@link DimensionManager#spawnFor(int) arrival point}. <b>Never</b>
 *       {@code player.blockPosition()};</li>
 *   <li>a repair check every {@value #CHECK_INTERVAL_TICKS} ticks — a safe point is left alone, a point
 *       whose blocks were mined/buried is repaired <b>at its own x/z</b>
 *       ({@code SpawnFinder.findGroundBelow}, log {@code (tick-repair)}), and the player's current
 *       position is never written;</li>
 *   <li>{@code AFTER_RESPAWN} — a safe point is left alone, a damaged point is repaired at its own
 *       column (and the player is moved out of the wall/void to that repaired floor, the M25 rescue
 *       teleport kept), a cleared config ({@code missingRespawnBlock}) is re-pointed at
 *       {@code spawnFor(id)}; a respawn that vanilla dumped outside the dimension is recovered back
 *       into the death dimension at its cached entry point instead of leaving the player in the
 *       overworld;</li>
 *   <li>leaving the dimension (any level change/join outside a random dimension) or disabling the
 *       feature — restore the config the player had before entering. A user {@code forced = false}
 *       point is kept; only a point this feature wrote is restored;</li>
 *   <li><b>portal arrival</b> — a random dimension's arrival point is the nether portal built by
 *       {@link ArrivalPortal} (20w14's scheme), so the written entry point is the feet position
 *       <i>in front of</i> that portal: {@link ArrivalPortal#outsideOfPortal} moves a player who
 *       arrived inside the portal plane out of it first, otherwise every respawn would teleport them
 *       again immediately;</li>
 *   <li><b>legacy migration</b> — a forced entry point of this dimension that is not the arrival point
 *       was written by an older build ({@code SpawnFinder} points, often on a canopy or far above the
 *       ground). It is rewritten to the portal arrival point, which is what upgrades the
 *       {@code playerdata} of a world created before the portal arrival existed.</li>
 * </ul>
 *
 * <h2>Scope and switch</h2>
 *
 * <p>Only random dimensions are touched: {@link DimensionManager#idFromKey} plus
 * {@link SpecialDimensionIds#isSpecial} reject the 43 hard-coded G-series ids and the {@code lastpage}
 * id, so their curated behaviour (including their own respawn handling) is untouched.
 * {@code -Dinfinity.randomRespawn=false} disables the feature; the repair check then restores the
 * saved points, so turning it off does not strand anybody inside a dimension.
 */
public final class PlayerRespawnPoints {

    /** System property that disables the feature when set to {@code false} (default: on). */
    public static final String ENABLED_PROPERTY = "infinity.randomRespawn";

    /**
     * Repair-check cadence: 5 ticks (four checks per second).
     *
     * <p>Shorter than the old 20-tick reconcile on purpose: the point is no longer followed, so the
     * only cost is a few block reads, and a shorter window means a mined respawn block is repaired
     * before the player can die on top of it (the vanilla {@code missingRespawnBlock} path).
     */
    public static final int CHECK_INTERVAL_TICKS = 5;

    /**
     * The respawn point a player had before this feature overrode it.
     *
     * <p>Keyed by UUID: a respawn creates a new {@link ServerPlayer} instance for the same player. The
     * value may hold a {@code null} config, which means "there was no personal point, restore the
     * vanilla world-spawn fallback".
     */
    private static final Map<UUID, Saved> SAVED = new ConcurrentHashMap<>();

    /** Guards {@link #registerEvents()} against a double call from an entry point. */
    private static volatile boolean registered;

    /** Keeps a repeated failure from filling the log once per repair check. */
    private static final AtomicBoolean ERROR_LOGGED = new AtomicBoolean();

    /** Keeps "the point has no ground below" from filling the log once per repair check. */
    private static final AtomicBoolean REPAIR_FAILED = new AtomicBoolean();

    private PlayerRespawnPoints() {}

    /** One saved respawn config; {@code config == null} means "no personal respawn point". */
    private record Saved(ServerPlayer.@Nullable RespawnConfig config, RespawnPolicy.@Nullable Repair repair) {
        boolean repairedHere(int id, BlockPos feet) {
            return repair != null && repair.matches(id, feet);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Event wiring
    // ---------------------------------------------------------------------------------------

    /**
     * Registers the Fabric API hooks. Called once from the common {@code ModInitializer}.
     *
     * <p>No mixin is involved: level change, join, respawn and the tick poll are all public events.
     */
    public static void registerEvents() {
        if (registered) {
            return;
        }
        registered = true;

        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
                (player, origin, destination) ->
                        handle(player, destination, RespawnPolicy.Trigger.LEVEL_CHANGE));
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) ->
                        handle(handler.player, handler.player.level(), RespawnPolicy.Trigger.JOIN));
        ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> onRespawn(oldPlayer, newPlayer));
        ServerTickEvents.END_SERVER_TICK.register(PlayerRespawnPoints::onEndServerTick);
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> SAVED.remove(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> SAVED.clear());

        InfinityMod.LOGGER.info("[respawn] random-dimension respawn points {} ({} = false disables, "
                        + "repair-only scan every {} ticks)", enabled() ? "enabled" : "disabled",
                ENABLED_PROPERTY, CHECK_INTERVAL_TICKS);
    }

    /** Whether the feature is enabled; only an explicit {@code false} disables it. */
    public static boolean enabled() {
        String value = System.getProperty(ENABLED_PROPERTY);
        return value == null || !"false".equalsIgnoreCase(value.strip());
    }

    // ---------------------------------------------------------------------------------------
    // Periodic "repair only, never follow" check
    // ---------------------------------------------------------------------------------------

    /** Every {@value #CHECK_INTERVAL_TICKS} ticks: repair a damaged point, never follow the player. */
    private static void onEndServerTick(MinecraftServer server) {
        if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                handle(player, player.level(), RespawnPolicy.Trigger.TICK);
            } catch (Throwable t) {
                if (ERROR_LOGGED.compareAndSet(false, true)) {
                    InfinityMod.LOGGER.error("[respawn] could not repair the respawn point of {}",
                            player.getScoreboardName(), t);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Decision plumbing
    // ---------------------------------------------------------------------------------------

    /** The one event entry point: build the view for {@link RespawnPolicy} and apply its decision. */
    private static void handle(ServerPlayer player, ServerLevel level,
                               RespawnPolicy.Trigger trigger) {
        if (player == null || level == null) {
            return;
        }
        int levelId = randomId(level.dimension());
        ServerPlayer.RespawnConfig current = player.getRespawnConfig();
        boolean inRandom = levelId != DimensionManager.NO_ID;
        boolean pointInThisDimension = inRandom && current != null
                && level.dimension().equals(current.respawnData().dimension());
        boolean active = enabled();
        boolean owned = active && pointInThisDimension && current.forced();
        boolean poll = trigger == RespawnPolicy.Trigger.TICK;
        DimensionManager manager = managerFor(level.getServer());
        BlockPos arrival = inRandom && poll && manager != null ? manager.cachedSpawn(levelId) : null;
        if (owned && poll) {
            // Do not keep the arrival column loaded behind a travelling player. Death,
            // entry and login are still synchronous and have their own validation.
            BlockPos pos = current.respawnData().pos();
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                return;
            }
        }
        Saved saved = SAVED.get(player.getUUID());
        boolean repaired = owned && saved != null && saved.repairedHere(levelId, current.respawnData().pos());
        boolean matches = repaired || owned && (poll
                ? RespawnPolicy.matchesArrival(current.respawnData().pos(), arrival,
                        RespawnPolicy.ARRIVAL_MATCH_HORIZONTAL, RespawnPolicy.ARRIVAL_MATCH_VERTICAL)
                : trigger == RespawnPolicy.Trigger.LEVEL_CHANGE
                        && matchesArrival(current, levelId, level.getServer()));
        boolean pointSafe = owned && poll && SpawnFinder.isSafeStand(level, current.respawnData().pos());
        RespawnPolicy.View view = new RespawnPolicy.View(
                active,
                trigger,
                inRandom ? levelId : -1,
                current == null ? null : pointId(current.respawnData().dimension()),
                current != null && current.forced(),
                pointSafe,
                matches,
                saved != null,
                saved != null && saved.config() == null,
                poll ? arrival != null : manager != null);
        RespawnPolicy.Decision decision = RespawnPolicy.decide(view);
        apply(player, level, trigger, decision, arrival);
    }

    /**
     * Whether the current point is this dimension's portal arrival point (see
     * {@link RespawnPolicy#matchesArrival}); {@code false} when {@code spawnFor} is unavailable.
     */
    private static boolean matchesArrival(ServerPlayer.@Nullable RespawnConfig current, int id,
                                          MinecraftServer server) {
        if (current == null || id == DimensionManager.NO_ID) {
            return false;
        }
        BlockPos arrival = spawnFor(id, server);
        return RespawnPolicy.matchesArrival(current.respawnData().pos(), arrival,
                RespawnPolicy.ARRIVAL_MATCH_HORIZONTAL, RespawnPolicy.ARRIVAL_MATCH_VERTICAL);
    }

    /**
     * Applies one {@link RespawnPolicy} decision and returns the position written for an entry/repair
     * (or {@code null} when nothing was written), so the respawn path can rescue the player onto it.
     */
    private static @Nullable BlockPos apply(ServerPlayer player, ServerLevel level,
                                            RespawnPolicy.Trigger trigger,
                                            RespawnPolicy.Decision decision, @Nullable BlockPos cached) {
        switch (decision.action()) {
            case KEEP -> {
                if (decision.discardSaved()) {
                    SAVED.remove(player.getUUID());
                }
                return null;
            }
            case WRITE_ENTRY -> {
                int id = randomId(level.dimension());
                BlockPos spot;
                if (decision.entrySource() == RespawnPolicy.EntrySource.SPAWN_FOR) {
                    // Do not run the portal/terrain search from the five-tick maintenance loop.
                    // A real entry or death can still regenerate a lost landing.
                    if (trigger == RespawnPolicy.Trigger.TICK) {
                        if (cached == null || !SpawnFinder.isLoadedLandingSafe(level, cached)) return null;
                        spot = cached;
                    } else {
                        spot = spawnFor(id, level.getServer());
                    }
                    if (spot == null) {
                        return null; // never fall back to the player's current position here
                    }
                    logMigration(player, level, spot);
                } else {
                    spot = arrivalSpot(player, level, id);
                    if (spot == null) {
                        return null;
                    }
                }
                write(player, level, spot, false, entryReason(trigger));
                return spot;
            }
            case REPAIR -> {
                ServerPlayer.RespawnConfig current = player.getRespawnConfig();
                if (current == null) {
                    return null;
                }
                BlockPos point = current.respawnData().pos();
                BlockPos repaired = SpawnFinder.findGroundBelow(level, point.getX(), point.getZ(),
                        point.getY());
                if (repaired == null) {
                    if (REPAIR_FAILED.compareAndSet(false, true)) {
                        InfinityMod.LOGGER.warn("[respawn] no safe floor below the respawn point of "
                                        + "{} at {}; leaving the point alone", player.getScoreboardName(),
                                format(point));
                    }
                    return null;
                }
                write(player, level, repaired, true,
                        trigger == RespawnPolicy.Trigger.TICK ? "tick-repair" : "respawn-repair");
                return repaired;
            }
            case RESTORE -> {
                restore(player, reason(trigger));
                return null;
            }
            case CLEAR -> {
                clear(player, reason(trigger));
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Death path
    // ---------------------------------------------------------------------------------------

    /**
     * The death path: validate/repair the point at its own column, keep a safe point untouched, and
     * recover the player into the dimension when vanilla used {@code missingRespawnBlock} to dump a
     * dead random-dimension player into the overworld world spawn.
     */
    private static void onRespawn(ServerPlayer oldPlayer, ServerPlayer player) {
        try {
            ServerLevel level = player.level();
            int levelId = randomId(level.dimension());
            if (!enabled()) {
                handle(player, level, RespawnPolicy.Trigger.LEAVE);
                return;
            }
            if (levelId != DimensionManager.NO_ID) {
                ServerPlayer.RespawnConfig current = player.getRespawnConfig();
                boolean pointInThisDimension = current != null
                        && level.dimension().equals(current.respawnData().dimension());
                boolean pointSafe = current != null && current.forced() && pointInThisDimension
                        && SpawnFinder.isSafeStand(level, current.respawnData().pos());
                Saved saved = SAVED.get(player.getUUID());
                RespawnPolicy.View view = new RespawnPolicy.View(true,
                        RespawnPolicy.Trigger.RESPAWN, levelId,
                        current == null ? null : pointId(current.respawnData().dimension()),
                        current != null && current.forced(), pointSafe,
                        pointInThisDimension && current.forced()
                                && (saved != null && saved.repairedHere(levelId, current.respawnData().pos())
                                    || matchesArrival(current, levelId, level.getServer())),
                        saved != null,
                        saved != null && saved.config() == null,
                        managerFor(level.getServer()) != null);
                RespawnPolicy.Decision decision = RespawnPolicy.decide(view);
                BlockPos repaired = apply(player, level, RespawnPolicy.Trigger.RESPAWN, decision, null);
                // M25 rescue teleport, kept: vanilla placed the player at the (possibly damaged)
                // point; if the terrain there is gone or covered, the repaired floor is the only safe
                // answer. This is a repair destination, never the player's current position.
                BlockPos feet = player.blockPosition();
                if (!SpawnFinder.isSafeStand(level, feet) && repaired != null) {
                    player.teleportTo(repaired.getX() + 0.5, repaired.getY(), repaired.getZ() + 0.5);
                    InfinityMod.LOGGER.info("[respawn] moved {} to a safe floor at ({}, {}, {}) "
                                    + "after respawning in {}", player.getScoreboardName(),
                            repaired.getX(), repaired.getY(), repaired.getZ(),
                            level.dimension().identifier());
                }
                return;
            }
            // The player respawned outside a random dimension. If they died inside one, this is
            // vanilla's missingRespawnBlock escape: put the entry point back and recover them into
            // the death dimension instead of leaving the trip lost.
            int deathId = oldPlayer == null ? DimensionManager.NO_ID
                    : randomId(oldPlayer.level().dimension());
            if (deathId != DimensionManager.NO_ID) {
                recoverMissingRespawnBlock(player, oldPlayer.level(), deathId);
                return;
            }
            // An ordinary death in the overworld/a G dimension: restore whatever we saved.
            handle(player, level, RespawnPolicy.Trigger.LEAVE);
        } catch (Throwable t) {
            if (ERROR_LOGGED.compareAndSet(false, true)) {
                InfinityMod.LOGGER.error("[respawn] could not handle the respawn of {}",
                        player.getScoreboardName(), t);
            }
        }
    }

    /**
     * {@code missingRespawnBlock}: vanilla cleared the new player's respawn config and sent them to
     * the overworld world spawn. Re-point the config at the death dimension's cached entry point and
     * move the player back there, so a death in a random dimension does not cost the dimension.
     */
    private static void recoverMissingRespawnBlock(ServerPlayer player, ServerLevel deathLevel,
                                                   int deathId) {
        BlockPos spawn = spawnFor(deathId, deathLevel.getServer());
        if (spawn == null) {
            return;
        }
        write(player, deathLevel, spawn, false, "respawn-recovered");
        boolean teleported = player.teleportTo(deathLevel, spawn.getX() + 0.5, spawn.getY(),
                spawn.getZ() + 0.5, Set.<Relative>of(), player.getYRot(), player.getXRot(), false);
        InfinityMod.LOGGER.info("[respawn] recovered {} into {} at ({}, {}, {}) after a missing "
                        + "respawn block (teleported={})", player.getScoreboardName(),
                deathLevel.dimension().identifier(), spawn.getX(), spawn.getY(), spawn.getZ(),
                teleported);
    }

    // ---------------------------------------------------------------------------------------
    // Writes / restore
    // ---------------------------------------------------------------------------------------

    /** Remembers the pre-entry config once; a config that already points into a random dim is null. */
    private static void remember(ServerPlayer player, RespawnPolicy.@Nullable Repair repair) {
        Saved previous = SAVED.get(player.getUUID());
        ServerPlayer.RespawnConfig original = previous == null ? player.getRespawnConfig() : previous.config();
        if (previous == null && original != null
                && randomId(original.respawnData().dimension()) != DimensionManager.NO_ID) {
            original = null;
        }
        SAVED.put(player.getUUID(), new Saved(original, repair));
    }

    /**
     * The arrival position of a level change: the player's own block when standable, else the first
     * safe floor below it, else the dimension's cached {@code spawnFor}.
     *
     * <p>A player who arrives <b>through</b> a portal stands inside the portal plane, and a respawn
     * point written there would immediately teleport them away again on the next death. The position is
     * therefore moved out of the portal first ({@link ArrivalPortal#outsideOfPortal}), which answers
     * the feet position one block in front of the frame.
     */
    private static @Nullable BlockPos arrivalSpot(ServerPlayer player, ServerLevel level, int id) {
        BlockPos feet = ArrivalPortal.outsideOfPortal(level, player.blockPosition());
        if (SpawnFinder.isSafeStand(level, feet)) {
            return feet;
        }
        BlockPos ground = SpawnFinder.findGroundBelow(level, feet.getX(), feet.getZ(), feet.getY());
        if (ground != null) {
            return ground;
        }
        return spawnFor(id, level.getServer());
    }

    /** The cached arrival point of a random dimension; {@code null} when this server has no manager. */
    private static @Nullable BlockPos spawnFor(int id, MinecraftServer server) {
        DimensionManager manager = managerFor(server);
        if (manager == null || id == DimensionManager.NO_ID) {
            return null;
        }
        return manager.spawnFor(id);
    }

    /**
     * Logs a legacy entry-point migration: the point was a forced point of this dimension but not the
     * dimension's portal arrival point, so {@link RespawnPolicy} rewrote it (see the class doc).
     */
    private static void logMigration(ServerPlayer player, ServerLevel level, BlockPos spot) {
        ServerPlayer.RespawnConfig current = player.getRespawnConfig();
        if (current == null || !current.forced()
                || !level.dimension().equals(current.respawnData().dimension())) {
            return;
        }
        BlockPos old = current.respawnData().pos();
        InfinityMod.LOGGER.info("[respawn] migrated legacy entry point of {} in {}: {} -> {} "
                        + "(portal arrival, distance {})", player.getScoreboardName(),
                level.dimension().identifier(), format(old), format(spot),
                (long) Math.sqrt(old.distSqr(spot)));
    }

    private static @Nullable DimensionManager managerFor(MinecraftServer server) {
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || server == null || manager.server() != server) {
            return null;
        }
        return manager;
    }

    /** Stores one respawn point and logs it; {@code forced} makes it independent of any block. */
    private static void write(ServerPlayer player, ServerLevel level, BlockPos pos, boolean repaired,
                             String reason) {
        remember(player, repaired ? new RespawnPolicy.Repair(randomId(level.dimension()), pos) : null);
        LevelData.RespawnData data = LevelData.RespawnData.of(level.dimension(), pos,
                player.getYRot(), player.getXRot());
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(data, true), false);
        InfinityMod.LOGGER.info("[respawn] {} respawn point {} -> ({}, {}, {}) forced=true ({})",
                player.getScoreboardName(), level.dimension().identifier(), pos.getX(), pos.getY(),
                pos.getZ(), reason);
    }

    /** Restores the saved pre-entry config (or clears the point when there was none). */
    private static void restore(ServerPlayer player, String reason) {
        Saved saved = SAVED.remove(player.getUUID());
        if (saved == null) {
            return;
        }
        if (saved.config() == null) {
            if (player.getRespawnConfig() == null) {
                return;
            }
            player.setRespawnPosition(null, false);
            InfinityMod.LOGGER.info("[respawn] cleared the personal respawn point of {} ({}); "
                    + "vanilla world spawn applies again", player.getScoreboardName(), reason);
            return;
        }
        player.setRespawnPosition(saved.config(), false);
        InfinityMod.LOGGER.info("[respawn] restored respawn point of {} to {} ({}, {}, {}) ({})",
                player.getScoreboardName(), saved.config().respawnData().dimension().identifier(),
                saved.config().respawnData().pos().getX(),
                saved.config().respawnData().pos().getY(),
                saved.config().respawnData().pos().getZ(), reason);
    }

    /** Clears a stale point that this feature wrote but cannot restore. */
    private static void clear(ServerPlayer player, String reason) {
        SAVED.remove(player.getUUID());
        if (player.getRespawnConfig() == null) {
            return;
        }
        player.setRespawnPosition(null, false);
        InfinityMod.LOGGER.info("[respawn] cleared the personal respawn point of {} ({}); vanilla "
                + "world spawn applies again", player.getScoreboardName(), reason);
    }

    // ---------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------

    /** The random dimension id of a level key, or {@link DimensionManager#NO_ID}. */
    private static int randomId(ResourceKey<Level> key) {
        int id = DimensionManager.idFromKey(key);
        if (id == DimensionManager.NO_ID || SpecialDimensionIds.isSpecial(id)) {
            return DimensionManager.NO_ID;
        }
        return id;
    }

    /** The {@link RespawnPolicy.View} convention: a random id, or {@code -1} for any other dimension. */
    private static int pointId(ResourceKey<Level> key) {
        int id = randomId(key);
        return id == DimensionManager.NO_ID ? -1 : id;
    }

    private static String entryReason(RespawnPolicy.Trigger trigger) {
        return switch (trigger) {
            case LEVEL_CHANGE -> "level-change";
            case JOIN -> "join";
            case TICK -> "tick-entry";
            case RESPAWN -> "respawn-entry";
            case LEAVE -> "leave";
        };
    }

    private static String reason(RespawnPolicy.Trigger trigger) {
        return switch (trigger) {
            case LEVEL_CHANGE -> "level-change";
            case JOIN -> "join";
            case TICK -> "tick";
            case RESPAWN -> "respawn";
            case LEAVE -> "leave";
        };
    }

    private static String format(BlockPos pos) {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }
}
