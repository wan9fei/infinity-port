package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;

/**
 * The impure half of the fast strict dropped-item cleanup (M39): the scheduled O(1) count check, the
 * O(n) scan (only over the threshold) and the per-entity discard.
 *
 * <h2>When it runs</h2>
 *
 * <p>{@link PerformanceGuard#onEndServerTick(MinecraftServer)} calls
 * {@link #onEndServerTick(MinecraftServer)} <b>before</b> the guard's own check, so this path is the
 * first thing that reacts to a drop flood — no MSPT window, no quarantine, no teleport.
 *
 * <h2>Where the count comes from</h2>
 *
 * <p>Not from an entity scan: {@link FallBurstTracker#lastItemTickCount(ServerLevel)} is the number of
 * {@code ItemEntity} ticks the level performed in its last tick, counted at
 * {@code ServerLevel#tickNonPassenger} HEAD. That is O(1) and it is the real cost signal (the JFR
 * profile of the M37 investigation attributed 82.9 % of the server thread to item entities ticking,
 * 65 % alone to their collision scan). Items in chunks that are not entity-ticking cost nothing and
 * are not counted; a flood near the players is counted exactly.
 *
 * <h2>Keep rule</h2>
 *
 * <p>Player-thrown items are always kept ({@code ItemEntity#getOwner() instanceof Player}; the owner
 * resolves across dimensions for an online player). Everything else is kept only within
 * {@code guard.itemFastKeepRadius} blocks of a player of the dimension (default 2, versus M37's 16).
 * The scan is O(number of loaded item entities of the dimension) and only happens when the count
 * reached {@code guard.itemFastThreshold}.
 *
 * <h2>Known limit</h2>
 *
 * <p>The keep radius is deliberately small, so a dimension that keeps more than the threshold of
 * ticking drops (a large automated farm) will lose the items a player is not standing next to. That is
 * the user's requested trade-off ("更严格的数量限制"); the config can widen it. An offline player's
 * thrower does not resolve ({@code EntityReference} only has the UUID then), so those items are kept
 * only by the radius, as in the M37 path.
 */
public final class ItemBurstCleanup {

    private static final AtomicLong CLEANUPS = new AtomicLong();
    private static final AtomicLong REMOVED_TOTAL = new AtomicLong();
    private static final AtomicLong CHECKED_TOTAL = new AtomicLong();

    /** One scan/cleanup result. */
    public record Summary(int dimensionId, int items, int removed, int kept, int threshold,
                          int keepRadius, String reason) {

        /** Stable log body: {@code items=... removed=... kept=... threshold=... keepRadius=...}. */
        public String describe() {
            return "items=" + this.items + " removed=" + this.removed + " kept=" + this.kept
                    + " threshold=" + this.threshold + " keepRadius=" + this.keepRadius
                    + " reason=" + this.reason;
        }
    }

    private static volatile Summary lastCleanup;

    private ItemBurstCleanup() {}

    // ---------------------------------------------------------------------------------------
    // Fast path driver
    // ---------------------------------------------------------------------------------------

    /** Once per {@code guard.itemFastIntervalTicks}: counts O(1), cleans only over the threshold. */
    public static void onEndServerTick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        if (!GuardTuning.itemFastArmed()) {
            return;
        }
        int interval = GuardTuning.itemFastIntervalTicks();
        if (!ItemCleanupMath.due(server.getTickCount(), interval)) {
            return;
        }
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            return;
        }
        int threshold = GuardTuning.itemFastThreshold();
        int keepRadius = GuardTuning.itemFastKeepRadius();
        for (ServerLevel level : manager.builtLevels()) {
            if (level == null) {
                continue;
            }
            try {
                if (!RandomDimensions.isRandomDimension(level) || level.players().isEmpty()) {
                    // The user's request scopes the fast path to dimensions with players; a no-player
                    // dimension is handled by the idle freeze / burst tracker / attribution path.
                    continue;
                }
                int count = FallBurstTracker.lastItemTickCount(level);
                ItemCleanupMath.Plan plan = ItemCleanupMath.plan(true, threshold, count);
                if (!plan.shouldClean()) {
                    continue;
                }
                Summary summary = cleanInPlace(level, keepRadius, "fast");
                CHECKED_TOTAL.addAndGet(summary.items());
                if (summary.removed() > 0) {
                    CLEANUPS.incrementAndGet();
                    REMOVED_TOTAL.addAndGet(summary.removed());
                    lastCleanup = summary;
                    InfinityMod.LOGGER.warn("[guard] item burst cleanup: dim={} items={} removed={} "
                                    + "kept={} threshold={} keepRadius={}; players stay in the dimension",
                            summary.dimensionId(), summary.items(), summary.removed(),
                            summary.kept(), threshold, keepRadius);
                } else if (PerformanceLogDebugEnabled()) {
                    InfinityMod.LOGGER.info("[guard] item burst cleanup: dim={} counted {} ticking "
                                    + "items but removed none (all kept by the strict rule)",
                            summary.dimensionId(), summary.items());
                }
            } catch (Throwable t) {
                // A cleanup must never take the server tick down.
                InfinityMod.LOGGER.warn("[guard] item burst cleanup of {} failed: {}",
                        describe(level), t.toString());
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Scan / discard (unconditional; the caller decides whether it is worth it)
    // ---------------------------------------------------------------------------------------

    /**
     * Scans and cleans every removable {@code ItemEntity} of {@code level}.
     *
     * <p>Used by the fast path and by the attribution path (entity-pressure and no-player suspect).
     * The caller must have decided that the scan is worth it (O(n)).
     *
     * @param level      the dimension
     * @param keepRadius the strict keep radius (blocks); {@code <= 0} keeps only player-thrown items
     * @param reason     the log reason marker ({@code fast} / {@code pressure} / {@code no-players})
     * @return the scan result; a scan failure returns an empty summary instead of throwing
     */
    public static Summary cleanInPlace(ServerLevel level, int keepRadius, String reason) {
        Integer id = level == null ? null : DimensionIds.of(level.dimension());
        int dimensionId = id == null ? DimensionManager.NO_ID : id;
        if (level == null) {
            return new Summary(dimensionId, 0, 0, 0, 0, keepRadius, reason);
        }
        try {
            List<ItemEntity> items = new ArrayList<>();
            items.addAll(level.getEntities(EntityTypeTest.forClass(ItemEntity.class), item -> true));
            List<ServerPlayer> players = level.players();
            int removed = 0;
            int kept = 0;
            for (ItemEntity item : items) {
                boolean playerThrown = false;
                try {
                    playerThrown = item.getOwner() instanceof Player;
                } catch (Throwable ignored) {
                    // An unresolvable owner must not break the cleanup; the radius rule still applies.
                }
                if (ItemCleanupMath.keepItem(playerThrown, nearestPlayerDistanceSqr(item, players),
                        keepRadius)) {
                    kept++;
                    continue;
                }
                try {
                    item.discard();
                    removed++;
                } catch (Throwable t) {
                    InfinityMod.LOGGER.warn("[guard] item cleanup could not discard an item entity: {}",
                            t.toString());
                }
            }
            return new Summary(dimensionId, items.size(), removed, kept, 0, keepRadius, reason);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[guard] item cleanup could not scan {}: {}",
                    describe(level), t.toString());
            return new Summary(dimensionId, 0, 0, 0, 0, keepRadius, reason);
        }
    }

    private static double nearestPlayerDistanceSqr(ItemEntity item, List<ServerPlayer> players) {
        double nearest = Double.POSITIVE_INFINITY;
        for (ServerPlayer player : players) {
            if (player == null) {
                continue;
            }
            double distanceSqr = player.position().distanceToSqr(item.position());
            if (distanceSqr < nearest) {
                nearest = distanceSqr;
            }
        }
        return nearest;
    }

    private static boolean PerformanceLogDebugEnabled() {
        return net.jhjack.infinity.world.PerformanceLog.debug();
    }

    private static String describe(ServerLevel level) {
        try {
            return level.dimension().identifier().toString();
        } catch (Throwable ignored) {
            return "<unknown level>";
        }
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /** Fast-path cleanup runs with at least one removed item this session. */
    public static long cleanups() {
        return CLEANUPS.get();
    }

    /** Items discarded by the fast path this session. */
    public static long removedTotal() {
        return REMOVED_TOTAL.get();
    }

    /** Items the fast path scanned (only over the threshold) this session. */
    public static long checkedTotal() {
        return CHECKED_TOTAL.get();
    }

    /** The last fast cleanup, or {@code null} before the first one. */
    public static Summary lastCleanup() {
        return lastCleanup;
    }

    /** The last fast cleanup as one line, or an empty string when none happened this session. */
    public static String describeLastCleanup() {
        Summary summary = lastCleanup;
        return summary == null ? "" : summary.describe();
    }

    /** Drops counters; called when a server stops. */
    public static void clear() {
        CLEANUPS.set(0L);
        REMOVED_TOTAL.set(0L);
        CHECKED_TOTAL.set(0L);
        lastCleanup = null;
    }
}
