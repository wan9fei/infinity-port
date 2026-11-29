package net.jhjack.infinity.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Per-tick budget for falling-block starts in a random dimension (M36.7).
 *
 * <h2>Why</h2>
 * A random dimension can draw a <b>gravity block</b> as its ground/filler ({@code palette=all} makes
 * {@code sand} a legal pick). A {@code caves}-shaped dimension of sand then has enormous unsupported
 * masses, and as soon as a player arrives every one of those columns starts a
 * {@link net.minecraft.world.entity.item.FallingBlockEntity} in the same few ticks.
 *
 * <p>Measured on the live server 2026-11-21 21:26 ({@code crash-2026-11-21_21.26.36-server.txt}):
 * {@code dim_905125888} (preset {@code caves}, {@code ground=sand}) reached
 * <b>28,559 falling_block entities</b>, 60,075 block ticks and 2,910 loaded chunks; the single tick
 * that processed them blew past the 60 s watchdog and the server was killed, with the main thread
 * inside {@code ChunkMap.move -> TrackedEntity.getEffectiveRange} (the per-player entity tracking
 * sweep over all of those entities).
 *
 * <h2>What it does</h2>
 * Counts how many falling-block starts a dimension performs per game tick. Past
 * {@link InfinityConfig#fallingBlockMaxPerTick()} the block is simply <b>left in place</b>
 * ({@link net.minecraft.world.level.block.FallingBlock#tick} is cancelled), so no entity is created
 * at all: no entity tick, no chunk tracking, no watchdog. The terrain keeps the sand, it just stops
 * flowing — which is what a random dimension does everywhere else anyway
 * ({@code worldgenSilentUpdates} keeps generated blocks from self-destructing).
 *
 * <h2>M36.8: this is the backstop, not the fix</h2>
 * The root fix is {@link GravityTickGuard}: generation-time, chunk-promotion and loaded gravity-block
 * ticks are dropped <b>at schedule time</b>, so a random dimension generated here has no falling
 * tick at all (vanilla's floating-sand behaviour) and an already saved sand dimension cannot replay
 * its 60,075 pending ticks when the player arrives. This budget stays armed as the last-resort bound
 * for what the freeze cannot classify: a cascade the player genuinely started with one edit, a
 * foreign mod scheduling ticks, or a future vanilla path. See
 * {@code docs/research/69-gravity-blocks-nc-update.md}.
 *
 * <h2>Cost</h2>
 * One {@code ConcurrentHashMap} lookup plus one {@code AtomicInteger} increment per falling-block
 * start, i.e. only on the blocks that are about to fall. Nothing is counted for dimensions that are
 * not random, and {@code fallingBlockMaxPerTick=0} turns the guard off entirely.
 */
public final class FallingBlockGuard {

    /** Timestamps of the current budget window, one per dimension. */
    private static final Map<ResourceKey<Level>, Window> WINDOWS = new ConcurrentHashMap<>();

    /** One dimension's current tick window. */
    private static final class Window {
        private final long tick;
        private final AtomicInteger starts = new AtomicInteger();

        private Window(long tick) {
            this.tick = tick;
        }
    }

    private FallingBlockGuard() {}

    /**
     * Whether this falling-block start must be dropped, i.e. whether the dimension has already spent
     * its budget for the current tick.
     *
     * @param level the level the block is falling in
     * @return {@code true} when the caller must leave the block in place
     */
    public static boolean overBudget(ServerLevel level) {
        int cap = InfinityConfig.fallingBlockMaxPerTick();
        if (cap <= 0 || level == null || !RandomDimensions.isRandomDimension(level)) {
            return false;
        }
        long tick = level.getGameTime();
        Window window = WINDOWS.get(level.dimension());
        if (window == null || window.tick != tick) {
            window = new Window(tick);
            WINDOWS.put(level.dimension(), window);
        }
        return window.starts.incrementAndGet() > cap;
    }

    /** The pure decision, so the budget arithmetic is unit-testable without a level. */
    public static boolean overBudget(int cap, int startsThisTickBefore) {
        return cap > 0 && startsThisTickBefore >= cap;
    }

    /** How many dimensions are tracked right now (diagnostics / tests). */
    public static int trackedDimensions() {
        return WINDOWS.size();
    }

    /** Drops the bookkeeping; called when a server stops. */
    public static void clear() {
        WINDOWS.clear();
    }
}
