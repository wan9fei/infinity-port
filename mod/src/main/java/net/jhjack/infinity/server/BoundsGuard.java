package net.jhjack.infinity.server;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;

/**
 * The one place that answers "is this y outside the level's build height?" for both defensive fixes
 * of M36.8: the out-of-bounds worldgen write drop and the out-of-bounds POI update skip.
 *
 * <h2>Why a shared pure function</h2>
 *
 * <p>Two mixins enforce the same arithmetic on different arguments: {@code WorldGenRegion#setBlock}
 * (y of the written position, bounds of the generation region) and
 * {@code ServerLevel#updatePOIOnBlockStateChange} (y of the POI update, bounds of the POI storage,
 * which is the level's own height accessor). Keeping the predicate here means the boundary cases
 * ({@code y == minY}, {@code y == minY + height}, negative minY, an integer overflow on a malformed
 * height) are unit-tested once instead of twice, and the two mixins cannot drift apart.
 *
 * <p>The height range is half-open: {@code minY} is inside, {@code minY + height - 1} is the last
 * inside block, {@code minY + height} is outside. {@link net.minecraft.world.level.LevelHeightAccessor
 * LevelHeightAccessor} documents the same range ({@code isOutsideBuildHeight(y)} is
 * {@code y < minY || y > minY + height - 1}).
 */
public final class BoundsGuard {

    /** {@code -Dinfinity.debug.bounds=true} logs the first dropped writes / skipped POI updates. */
    private static final boolean DEBUG = Boolean.getBoolean("infinity.debug.bounds");

    private static final int MAX_DEBUG_LINES = 100;
    private static final int SUMMARY_EVERY = DEBUG ? 1_000 : 100_000;

    private static final AtomicInteger DEBUG_LOGGED = new AtomicInteger();
    private static final AtomicLong DROPPED_WRITES = new AtomicLong();
    private static final AtomicLong SKIPPED_POI = new AtomicLong();

    private BoundsGuard() {}

    /**
     * Whether {@code y} is outside the half-open build-height range {@code [minY, minY + height)}.
     *
     * <p>The sum is computed in {@code long} so a corrupt or negative {@code height} cannot wrap into
     * a negative bound and make every position look valid.
     */
    public static boolean outsideBuildHeight(int minY, int height, int y) {
        long maxExclusive = (long) minY + (long) height;
        return y < minY || (long) y >= maxExclusive;
    }

    /**
     * Whether a world-generation write at {@code y} must be dropped instead of applied.
     *
     * <p>26.3's {@code WorldGenRegion#setBlock} does not bounds-check the y it forwards to
     * {@code LevelChunk#setBlockState}; the proto-chunk path silently discards out-of-bounds writes,
     * but the live-chunk path (a feature writing into an already generated neighbour) would run
     * {@code updatePOIOnBlockStateChange} unconditionally and queue a POI task for a section that the
     * POI storage does not contain. That task then throws
     * {@code IllegalArgumentException: sectionPos out of bounds} on the next main-thread task poll, and
     * the exception stack is logged - thousands of times per tick in the live incident
     * (2026-11-22 00:24, 1.1 GB of log in 84 s, watchdog killed the server while it flushed the log).
     *
     * <p>Dropping the write is not a behaviour change: vanilla's {@code ProtoChunk#setBlockState}
     * already returns {@code VOID_AIR} for the same position and stores nothing. The only difference
     * is that the live-chunk path no longer stores a dummy block entity and no longer queues a POI
     * update for a position that cannot hold a block.
     */
    public static boolean shouldDropWrite(int minY, int height, int y) {
        return outsideBuildHeight(minY, height, y);
    }

    /**
     * Whether {@code ServerLevel#updatePOIOnBlockStateChange} must skip this position.
     *
     * <p>This is the defensive half of the same fix: even if some other code path writes an
     * out-of-bounds block state (another mod, a future vanilla change, a structure piece the write
     * drop does not see), a POI "update" there is meaningless. The POI manager's section storage
     * throws {@code IllegalArgumentException: sectionPos out of bounds} for it, and
     * {@code updatePOIOnBlockStateChange} only queues the task when a POI type was added or removed,
     * so the skip is invisible for every valid position.
     */
    public static boolean shouldSkipPoi(int minY, int height, int y) {
        return outsideBuildHeight(minY, height, y);
    }

    // ---------------------------------------------------------------------------------------
    // Evidence counters (one increment per dropped write / skipped POI update; no allocation in
    // the common case; keep detailed logging opt-in even during mass chunk generation).
    // ---------------------------------------------------------------------------------------

    /** Records a dropped world-generation write for the evidence log. */
    public static void recordWriteDrop(WorldGenRegion region, BlockPos pos) {
        long total = DROPPED_WRITES.incrementAndGet();
        if (DEBUG && DEBUG_LOGGED.getAndIncrement() < MAX_DEBUG_LINES) {
            InfinityMod.LOGGER.info("[bounds] dropped out-of-bounds write {} in {} (minY={}, height={})",
                    pos, region.getLevel().dimension().identifier(), region.getMinY(),
                    region.getHeight());
        }
        if (total % SUMMARY_EVERY == 0) {
            InfinityMod.LOGGER.info("[bounds] {} out-of-bounds write(s) dropped, {} POI update(s) skipped",
                    total, SKIPPED_POI.get());
        }
    }

    /** Records a skipped out-of-bounds POI update for the evidence log. */
    public static void recordPoiSkip(ServerLevel level, BlockPos pos) {
        long total = SKIPPED_POI.incrementAndGet();
        if (DEBUG && DEBUG_LOGGED.getAndIncrement() < MAX_DEBUG_LINES) {
            InfinityMod.LOGGER.info("[bounds] skipped out-of-bounds POI update {} in {} (minY={}, height={})",
                    pos, level.dimension().identifier(), level.getMinY(), level.getHeight());
        }
        if (total % SUMMARY_EVERY == 0) {
            InfinityMod.LOGGER.info("[bounds] {} out-of-bounds write(s) dropped, {} POI update(s) skipped",
                    DROPPED_WRITES.get(), total);
        }
    }

    /** Dropped world-generation writes since the last {@link #clear()}. */
    public static long droppedWrites() {
        return DROPPED_WRITES.get();
    }

    /** Skipped out-of-bounds POI updates since the last {@link #clear()}. */
    public static long skippedPoiUpdates() {
        return SKIPPED_POI.get();
    }

    /** Resets the evidence counters (server stop / unit tests). */
    public static void clear() {
        DROPPED_WRITES.set(0L);
        SKIPPED_POI.set(0L);
        DEBUG_LOGGED.set(0);
    }
}
