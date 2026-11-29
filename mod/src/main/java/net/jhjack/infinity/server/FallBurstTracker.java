package net.jhjack.infinity.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;

/**
 * Per-level falling-block/item tick counters, the rolling sample series of the cubic burst detector
 * and the post-kill hold window (M39).
 *
 * <h2>The measurement</h2>
 *
 * <p>{@code EntityTickCountMixin} calls {@link #countEntity(ServerLevel, Entity)} at
 * {@code ServerLevel#tickNonPassenger} HEAD: one counter for {@code FallingBlockEntity} and one for
 * {@code ItemEntity}. The counts are reset for each level tick by {@link #beginLevelTick(ServerLevel)}
 * (called from {@code ServerLevelTickTimingMixin} HEAD) and closed by
 * {@link #onLevelTickEnd(ServerLevel)} (RETURN/TAIL). The closed counts are both the detector's sample
 * series and the O(1) "how many item entities are ticking" query of the fast cleanup, so neither the
 * detector nor the item path ever scans the entity list on a normal tick.
 *
 * <p>Counts are <b>per level tick</b>, not per server tick: every {@code ServerLevel} is ticked inside
 * {@code MinecraftServer#tickChildren}, one after another, so a sample of 120 means "120 falling
 * entities were ticked during this dimension's own tick". That is also the cost signal: an entity
 * that is frozen by {@code ServerLevelIdleTickMixin} does not tick and does not cost, and the
 * positional freeze ({@code GravityFreezeRadius}) prevents new ones from appearing at all.
 *
 * <h2>The burst action</h2>
 *
 * <p>When {@link FallBurstMath#detect(int[], int, double)} reports a burst, the tracker
 * <b>immediately</b> discards every loaded {@code FallingBlockEntity} of that dimension
 * ({@link GuardEntityCleanup#killFallingBlocks(ServerLevel)}). It deliberately does <b>not</b> wait for
 * the guard's MSPT window and is <b>not</b> subject to the guard's {@code hasTriggered}/{@code settled}
 * gates: those gates are why the 2026-11-24 play-test let {@code dim_770826703} burn for sixteen
 * seconds while it quarantined an innocent dimension instead. The kill runs a few microseconds after
 * the rise becomes statistically visible.
 *
 * <p>The kill is followed by a {@code guard.fallingBurstHoldTicks} (default 100 = 5 s) protection
 * window: for every gravity block of that dimension {@link GravityFreezeRadius#freeze} returns
 * {@code true} (see there), so the blocks stay in place even with a player standing next to them and
 * the burst cannot respawn. When the window expires nothing is thawed automatically: a block that is
 * already floating stays floating exactly like vanilla's generated floating sand, but the next
 * <b>player-triggered</b> NC update schedule behaves normally again (back to the
 * {@code gravityFreezeRadius} semantics).
 *
 * <h2>No-player dimensions</h2>
 *
 * <p>The detector and the kill never look at the player list: a dimension whose burst is still being
 * counted (the idle freeze is off, the burst began before the players left, or the count injection
 * runs before the idle cancellation) is cleaned anyway and the log says
 * {@code players=0 (no players, cleaned only)}. Cleaning a no-player burst is free insurance for the
 * moment a player returns.
 *
 * <h2>Cost</h2>
 *
 * <ul>
 *   <li>{@link #countEntity}: two {@code instanceof} checks for non-target entities (most entities
 *       return immediately); for a falling block/item one identity-hashed map lookup and one
 *       {@code int} increment,</li>
 *   <li>{@link #beginLevelTick}/{@link #onLevelTickEnd}: a few field writes plus one ring store pe r
 *       level and tick; the shape test only runs when the latest count reached
 *       {@code guard.fallingBurstMinEntities}, and allocates one window copy only then,</li>
 *   <li>the {@code killFallingBlocks} O(n) scan only runs on a detected burst.</li>
 * </ul>
 */
public final class FallBurstTracker {

    /** Per-level sample window plus the current tick's counts. */
    private static final class State {
        private final int[] fallingSamples;
        private final int[] itemSamples;
        private int cursor;
        private int size;
        private boolean open;
        private long tickIndex;
        private int currentFalling;
        private int currentItem;
        private volatile int closedFalling;
        private volatile int closedItem;
        private long holdUntilTick;
        private long lastBurstTick = -1L;
        private int lastBurstKilled;
        private int bursts;

        private State(int capacity) {
            this.fallingSamples = new int[capacity];
            this.itemSamples = new int[capacity];
        }

        private void push(int falling, int items) {
            this.fallingSamples[this.cursor] = falling;
            this.itemSamples[this.cursor] = items;
            this.cursor = (this.cursor + 1) % this.fallingSamples.length;
            if (this.size < this.fallingSamples.length) {
                this.size++;
            }
            this.closedFalling = falling;
            this.closedItem = items;
        }

        private int[] window() {
            int[] out = new int[this.size];
            int start = (this.cursor - this.size + this.fallingSamples.length)
                    % this.fallingSamples.length;
            for (int i = 0; i < this.size; i++) {
                out[i] = this.fallingSamples[(start + i) % this.fallingSamples.length];
            }
            return out;
        }
    }

    private static final Map<ResourceKey<Level>, State> STATES = new ConcurrentHashMap<>();
    private static final AtomicLong BURSTS = new AtomicLong();
    private static final AtomicLong KILLED_TOTAL = new AtomicLong();

    /** The last burst, for the {@code /infinity perf} diagnostic line. */
    public record Burst(int dimensionId, int n, int elapsedTicks, double cubicThreshold,
                        double effectiveThreshold, int growth, int growthThreshold,
                        FallBurstMath.Criterion criterion, int killed, int players, long tickIndex,
                        long holdTicks) {

        /** Stable, greppable log body: {@code dim=... n=... elapsed=... cubic=... threshold=...}. */
        public String describe() {
            return "dim=" + this.dimensionId + " n=" + this.n + " elapsed=" + this.elapsedTicks
                    + " cubic=" + format(this.cubicThreshold)
                    + " threshold=" + format(this.effectiveThreshold)
                    + " growth=" + this.growth + "/" + this.growthThreshold
                    + " criterion=" + this.criterion.name().toLowerCase(java.util.Locale.ROOT)
                    + " killed=" + this.killed + " players=" + this.players
                    + " holdTicks=" + this.holdTicks;
        }

        private static String format(double value) {
            return LevelTickMath.format(value);
        }
    }

    private static volatile Burst lastBurst;

    private FallBurstTracker() {}

    // ---------------------------------------------------------------------------------------
    // Tick lifecycle (called by ServerLevelTickTimingMixin / EntityTickCountMixin)
    // ---------------------------------------------------------------------------------------

    /** Resets this level's current-tick counters; called at HEAD of {@code ServerLevel#tick}. */
    public static void beginLevelTick(ServerLevel level) {
        if (level == null || !RandomDimensions.isRandomDimension(level)) {
            return;
        }
        beginTick(level.dimension());
    }

    /**
     * Counts one entity tick; called at HEAD of {@code ServerLevel#tickNonPassenger}.
     *
     * <p>The {@code instanceof} dispatch comes first so a mob/player tick (the overwhelming
     * majority) returns without touching the map. The state is only created for random dimensions
     * ({@link #beginLevelTick} ran), so a vanilla overworld item tick returns at the map lookup
     * (which is {@code null}) without any namespace/generator test.
     */
    public static void countEntity(ServerLevel level, Entity entity) {
        if (!(entity instanceof FallingBlockEntity) && !(entity instanceof ItemEntity)) {
            return;
        }
        State state = level == null ? null : STATES.get(level.dimension());
        if (state == null || !state.open) {
            return;
        }
        if (entity instanceof FallingBlockEntity) {
            state.currentFalling++;
        } else {
            state.currentItem++;
        }
    }

    /** Closes this level's tick: stores the sample and runs the burst detector. */
    public static void onLevelTickEnd(ServerLevel level) {
        if (level == null || !RandomDimensions.isRandomDimension(level)) {
            return;
        }
        FallBurstMath.Detection detection = endTick(level.dimension());
        if (detection != null && detection.burst()) {
            State state = STATES.get(level.dimension());
            if (state == null) {
                return;
            }
            killAndHold(level, state, detection);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Pure-ish core, package-visible for tests (no ServerLevel needed)
    // ---------------------------------------------------------------------------------------

    /** Tests: begins a tick for a synthetic dimension key. */
    static void beginTick(ResourceKey<Level> key) {
        if (key == null) {
            return;
        }
        State state = state(key);
        state.open = true;
        state.currentFalling = 0;
        state.currentItem = 0;
        state.tickIndex++;
    }

    /** Tests: records one counted entity without a {@code ServerLevel}. */
    static void recordCount(ResourceKey<Level> key, boolean falling) {
        State state = state(key);
        if (falling) {
            state.currentFalling++;
        } else {
            state.currentItem++;
        }
    }

    /**
     * Closes one level tick: pushes the sample and returns the detector's result, or {@code null}
     * when the counter was not open / the detector did not even look (count below the gate).
     */
    static FallBurstMath.Detection endTick(ResourceKey<Level> key) {
        State state = key == null ? null : STATES.get(key);
        if (state == null || !state.open) {
            return null;
        }
        state.open = false;
        int falling = state.currentFalling;
        int items = state.currentItem;
        state.push(falling, items);
        if (!GuardTuning.fallingBurstArmed()) {
            return null;
        }
        int minEntities = GuardTuning.fallingBurstMinEntities();
        if (falling < minEntities) {
            return null;
        }
        return FallBurstMath.detect(state.window(), new FallBurstMath.Criteria(
                minEntities, GuardTuning.fallingBurstCubicFactor(),
                GuardTuning.fallingBurstFastOnset(), GuardTuning.fallingBurstGrowthPerWindow(),
                GuardTuning.fallingBurstFastWindowTicks()));
    }

    /** Tests: whether the synthetic dimension is inside its hold window today. */
    static boolean inHold(ResourceKey<Level> key) {
        State state = key == null ? null : STATES.get(key);
        return state != null && inHoldState(state);
    }

    /** Tests: the current sample window (oldest first) of a synthetic dimension. */
    static int[] fallingWindow(ResourceKey<Level> key) {
        State state = key == null ? null : STATES.get(key);
        return state == null ? new int[0] : state.window();
    }

    /** Tests: the per-level tick counter (also the clock the hold window uses). */
    static long tickIndex(ResourceKey<Level> key) {
        State state = key == null ? null : STATES.get(key);
        return state == null ? 0L : state.tickIndex;
    }

    /** Tests: force a burst/hold on a synthetic dimension (same tick math as {@link #killAndHold}). */
    static void forceHold(ResourceKey<Level> key, long ticks) {
        State state = state(key);
        state.holdUntilTick = ticks <= 0L ? state.tickIndex : state.tickIndex + ticks + 1L;
    }

    private static void killAndHold(ServerLevel level, State state, FallBurstMath.Detection detection) {
        int killed = 0;
        try {
            GuardEntityCleanup.Removed removed = GuardEntityCleanup.killFallingBlocks(level);
            killed = removed.falling();
        } catch (Throwable t) {
            // Never let the cleanup crash the level tick; the hold window below still protects the
            // dimension from new falling entities.
            InfinityMod.LOGGER.warn("[guard] falling burst kill of {} failed: {}",
                    level.dimension().identifier(), t.toString());
        }
        long holdTicks = GuardTuning.fallingBurstHoldTicks();
        state.holdUntilTick = holdTicks <= 0L ? state.tickIndex : state.tickIndex + holdTicks + 1L;
        state.lastBurstTick = state.tickIndex;
        state.lastBurstKilled = killed;
        state.bursts++;
        BURSTS.incrementAndGet();
        KILLED_TOTAL.addAndGet(killed);
        int players;
        try {
            players = level.players().size();
        } catch (Throwable t) {
            players = 0;
        }
        Integer id = DimensionIds.of(level.dimension());
        int dimensionId = id == null ? DimensionManager.NO_ID : id;
        Burst burst = new Burst(dimensionId, detection.n(), detection.elapsedTicks(),
                detection.cubicThreshold(), detection.effectiveThreshold(), detection.growth(),
                detection.growthThreshold(), detection.criterion(), killed, players, state.tickIndex,
                holdTicks);
        lastBurst = burst;
        InfinityMod.LOGGER.warn("[guard] falling burst: dim={} n={} elapsed={} cubic={} "
                        + "threshold={} criterion={} growth={}/{} killed={} players={} holdTicks={}; "
                        + "the dimension's gravity blocks stay frozen until the hold expires{}",
                dimensionId, detection.n(), detection.elapsedTicks(),
                LevelTickMath.format(detection.cubicThreshold()),
                LevelTickMath.format(detection.effectiveThreshold()),
                detection.criterion().name().toLowerCase(java.util.Locale.ROOT),
                detection.growth(), detection.growthThreshold(), killed, players, holdTicks,
                players == 0 ? " (no players, cleaned only)" : "");
    }

    private static State state(ResourceKey<Level> key) {
        return state(key, true);
    }

    private static State state(ResourceKey<Level> key, boolean create) {
        if (key == null) {
            throw new IllegalArgumentException("level key must not be null");
        }
        State state = STATES.get(key);
        if (state != null) {
            return state;
        }
        if (!create) {
            return null;
        }
        return STATES.computeIfAbsent(key,
                ignored -> new State(GuardTuning.fallingBurstWindowTicks()));
    }

    private static boolean inHoldState(State state) {
        return state.holdUntilTick > state.tickIndex;
    }

    // ---------------------------------------------------------------------------------------
    // Queries (O(1))
    // ---------------------------------------------------------------------------------------

    /** Whether this dimension is inside the post-burst protection window right now. */
    public static boolean inHold(ServerLevel level) {
        if (level == null) {
            return false;
        }
        State state = STATES.get(level.dimension());
        return state != null && inHoldState(state);
    }

    /** How many more level ticks the hold window lasts (0 = not in hold). */
    public static long holdRemainingTicks(ServerLevel level) {
        if (level == null) {
            return 0L;
        }
        State state = STATES.get(level.dimension());
        if (state == null || state.holdUntilTick <= state.tickIndex) {
            return 0L;
        }
        return state.holdUntilTick - state.tickIndex;
    }

    /** The last closed tick's falling-entity tick count of this dimension (0 before any tick). */
    public static int lastFallingTickCount(ServerLevel level) {
        if (level == null) {
            return 0;
        }
        State state = STATES.get(level.dimension());
        return state == null ? 0 : state.closedFalling;
    }

    /** The last closed tick's item-entity tick count of this dimension (the fast path's O(1) input). */
    public static int lastItemTickCount(ServerLevel level) {
        if (level == null) {
            return 0;
        }
        State state = STATES.get(level.dimension());
        return state == null ? 0 : state.closedItem;
    }

    /** Successful burst kills this session (diagnostics). */
    public static long bursts() {
        return BURSTS.get();
    }

    /** Falling blocks discarded by burst kills this session (diagnostics). */
    public static long killedTotal() {
        return KILLED_TOTAL.get();
    }

    /** The last burst, or {@code null} before the first one (diagnostics). */
    public static Burst lastBurst() {
        return lastBurst;
    }

    /** The last burst as one line, or an empty string when none happened this session. */
    public static String describeLastBurst() {
        Burst burst = lastBurst;
        return burst == null ? "" : burst.describe();
    }

    /** Drops all per-level state and counters; called when a server stops. */
    public static void clear() {
        STATES.clear();
        BURSTS.set(0L);
        KILLED_TOTAL.set(0L);
        lastBurst = null;
    }

    /** How many levels are tracked right now (diagnostics / tests). */
    public static int trackedLevels() {
        return STATES.size();
    }

    /** Builds a synthetic dimension key for tests (kept here so tests need no Minecraft bootstrap). */
    static ResourceKey<Level> testKey(int id) {
        return ResourceKey.create(Registries.DIMENSION,
                net.minecraft.resources.Identifier.fromNamespaceAndPath(DimensionIds.NAMESPACE,
                        DimensionIds.PATH_PREFIX + id));
    }
}
