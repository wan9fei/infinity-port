package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;

/**
 * The impure half of the M37 entity-aware branch of {@link PerformanceGuard}: it scans a lagging
 * random dimension for {@code ItemEntity} + {@code FallingBlockEntity}, applies the keep rules of
 * {@link GuardEntityMath#keepItem(boolean, double, int)}, and discards what may go.
 *
 * <h2>When this runs</h2>
 *
 * <p>Only from {@link PerformanceGuard}'s end-of-tick check, and only when the guard's normal gates
 * (sustained MSPT, level older than the build grace, players inside long enough) all passed and the
 * entity-aware branch is armed. <b>Nothing here is called on a healthy tick</b>: the scan is O(number
 * of loaded entities of that dimension), which is acceptable once per sustained-lag episode but would
 * be waste at 20 TPS.
 *
 * <h2>What is removed and what is kept</h2>
 *
 * <ul>
 *   <li><b>{@code FallingBlockEntity}</b>: removed unconditionally. Reaching the threshold usually
 *       means tens of thousands of them (28,559 in the 2026-11-21 crash report); each one is a
 *       transient physics entity that costs an entity tick until it lands. Vanilla replaces a
 *       gravity block with a falling entity and then either drops the block item or places it; when
 *       the entity is discarded mid-fall the block it came from is gone. That "a falling sand column
 *       loses the blocks that were in the air at the moment of the rescue" is an <b>accepted trade-off
 *       of the user's request</b> (see {@code docs/research/77-watchdog-entity-cleanup.md}), chosen
 *       over "teleport the players out and quarantine the whole dimension",</li>
 *   <li><b>{@code ItemEntity}</b>: removed only when it is <i>not</i> player-thrown and <i>not</i> within
 *       {@code performanceGuardEntityKeepRadius} blocks of a player of that dimension. Player-thrown
 *       items are recognised through {@code ItemEntity#getOwner()} (26.3's replacement of the old
 *       {@code thrower} getter; the field is an {@code EntityReference} that resolves a player anywhere
 *       in the server). The radius check uses the squared distance between the player and the item
 *       positions, so it is cheap and no square root is taken,</li>
 *   <li><b>Nothing else</b> is touched: no block edits, no chunk tickets, no players moved, no
 *       quarantine. That is the whole point of the branch.</li>
 * </ul>
 *
 * <h2>Known limits</h2>
 *
 * <ul>
 *   <li>Only the <b>loaded</b> entities are seen and removed; an item in an unloaded chunk costs no
 *       tick and is invisible to this scan. That is the right trade-off (the loaded flood is the
 *       lag),</li>
 *   <li>{@code getOwner()} resolves an <b>offline</b> player to {@code null} (the entity reference
 *       only stores the UUID in that case): an item a now-offline player threw far from any online
 *       player can be removed. Both the log and the research doc call this out; the keep radius
 *       covers the common case (the owner is in the dimension while the cleanup fires),</li>
 *   <li>a non-player thrower (another mod's item entity owner) is not kept by the owner rule; only the
 *       radius protects it.</li>
 * </ul>
 */
public final class GuardEntityCleanup {

    private GuardEntityCleanup() {}

    /**
     * What one scan found: the entity lists to discard and the counts the decision needs.
     *
     * @param removableItems   {@code ItemEntity}s the keep rule allows discarding
     * @param removableFalling {@code FallingBlockEntity}s (all of them are removable)
     * @param items            every {@code ItemEntity} the scan saw
     * @param falling          every {@code FallingBlockEntity} the scan saw
     * @param keptItems        {@code ItemEntity}s the keep rule preserves
     */
    public record Collected(List<ItemEntity> removableItems, List<FallingBlockEntity> removableFalling,
                            int items, int falling, int keptItems) {

        /** How many entities the cleanup may remove (the input of {@link GuardEntityMath#plan}). */
        public int removable() {
            return this.removableItems.size() + this.removableFalling.size();
        }

        /** The counts compared against the entity threshold. */
        public GuardEntityMath.Counts counts() {
            return new GuardEntityMath.Counts(this.items, this.falling);
        }
    }

    /** How many entities were actually discarded (a per-entity failure is skipped, not fatal). */
    public record Removed(int items, int falling) {

        /** Entities discarded in total. */
        public int total() {
            return this.items + this.falling;
        }
    }

    /**
     * Scans {@code level} and classifies its item/falling-block entities with the keep rules.
     *
     * <p>Two typed entity queries are used on purpose ({@code EntityTypeTest.forClass(ItemEntity.class)}
     * and {@code EntityTypeTest.forClass(FallingBlockEntity.class)}), which is the documented 26.3
     * pattern for "all entities of one class in a level". Called only when the guard may act; see the
     * class javadoc.
     *
     * @param level      the lagging dimension's level
     * @param keepRadius the configured keep radius in blocks; {@code <= 0} keeps only player-thrown items
     * @return the scan result, or {@code null} when the level could not be queried (the caller then
     *         falls back to the pre-M37 migration path, see {@link PerformanceGuard})
     */
    public static Collected collect(ServerLevel level, int keepRadius) {
        try {
            List<ItemEntity> items = new ArrayList<>();
            items.addAll(level.getEntities(EntityTypeTest.forClass(ItemEntity.class), item -> true));
            List<FallingBlockEntity> falling = new ArrayList<>();
            falling.addAll(level.getEntities(EntityTypeTest.forClass(FallingBlockEntity.class),
                    block -> true));

            List<ServerPlayer> players = level.players();
            List<ItemEntity> removableItems = new ArrayList<>();
            int kept = 0;
            for (ItemEntity item : items) {
                if (shouldKeep(item, players, keepRadius)) {
                    kept++;
                } else {
                    removableItems.add(item);
                }
            }
            return new Collected(removableItems, falling, items.size(), falling.size(), kept);
        } catch (Throwable t) {
            // Deliberately broad: the guard must never crash the server tick. An unreadable entity
            // list means "the count is unknown", and the caller treats that as "not proven entity
            // lag" and falls back to the old migration path rather than guessing.
            InfinityMod.LOGGER.warn("[perf] guard entity cleanup could not scan {}: {}",
                    describe(level), t.toString());
            return null;
        }
    }

    /**
     * Applies the keep rule of {@link GuardEntityMath#keepItem} to one item entity.
     *
     * <p>{@code ItemEntity#getOwner()} is the 26.3 API (the old {@code getThrower()} was replaced by the
     * {@code TraceableEntity} contract; the underlying field is an {@code EntityReference} that resolves
     * the UUID against the server). A resolved owner that is a {@link Player} means "a player threw or
     * dropped this item": keep it unconditionally. Anything else is kept only when close to a player.
     */
    private static boolean shouldKeep(ItemEntity item, List<ServerPlayer> players, int keepRadius) {
        boolean playerThrown = false;
        try {
            playerThrown = item.getOwner() instanceof Player;
        } catch (Throwable ignored) {
            // An unresolvable owner must not break the cleanup; the radius rule still applies.
        }
        return GuardEntityMath.keepItem(playerThrown, nearestPlayerDistanceSqr(item, players), keepRadius);
    }

    /**
     * Squared distance from {@code item} to the nearest player of the level, or
     * {@link Double#POSITIVE_INFINITY} when there is nobody.
     *
     * <p>{@code position().distanceToSqr(position())} deliberately skips the square root: the keep
     * rule only needs the comparison against {@code keepRadius * keepRadius}.
     */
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

    /**
     * Discards <b>every</b> loaded {@code FallingBlockEntity} of {@code level}, with no keep rule.
     *
     * <p>This is the action of the M39 cubic burst detector ({@link FallBurstTracker}): a
     * {@code FallingBlockEntity} is a transient physics entity, not player-visible work, and a burst
     * means the dimension already has enough of them to lag the tick. Unlike {@link #collect} it
     * deliberately does not scan {@code ItemEntity}s (the burst path has no item keep rules and an
     * extra item scan would make the kill O(items + falling) instead of O(falling)).
     *
     * <p>Called from the {@code ServerLevel#tick} RETURN hook (all entities of that level are done
     * ticking there, just like {@code END_SERVER_TICK}), so {@code discard()} is safe. Each entity is
     * discarded individually so one broken entity cannot leave the rest of the flood in place.
     *
     * @param level the bursting dimension (may be {@code null}: returns 0)
     * @return the number of falling blocks actually discarded
     */
    public static Removed killFallingBlocks(ServerLevel level) {
        if (level == null) {
            return new Removed(0, 0);
        }
        int falling = 0;
        try {
            List<FallingBlockEntity> all = new ArrayList<>();
            all.addAll(level.getEntities(EntityTypeTest.forClass(FallingBlockEntity.class),
                    block -> true));
            for (FallingBlockEntity block : all) {
                try {
                    block.discard();
                    falling++;
                } catch (Throwable t) {
                    InfinityMod.LOGGER.warn("[guard] falling burst kill could not discard a falling "
                            + "block: {}", t.toString());
                }
            }
        } catch (Throwable t) {
            // A kill must never crash the level tick; the caller logs the failed burst.
            InfinityMod.LOGGER.warn("[guard] falling burst kill could not scan {}: {}",
                    describe(level), t.toString());
        }
        return new Removed(0, falling);
    }

    /**
     * Discards the entities of a scan result.
     *
     * <p>Called from {@code ServerTickEvents.END_SERVER_TICK}, where entities are no longer ticking, so
     * {@code discard()} is safe (it only marks the entity removed; the entity manager processes the
     * removal on the next tick). Each discard is individually guarded: one broken entity must not leave
     * the rest of the flood in place.
     */
    public static Removed discard(Collected collected) {
        int items = 0;
        int falling = 0;
        for (ItemEntity item : collected.removableItems()) {
            try {
                item.discard();
                items++;
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[perf] guard entity cleanup could not discard an item entity: {}",
                        t.toString());
            }
        }
        for (FallingBlockEntity block : collected.removableFalling()) {
            try {
                block.discard();
                falling++;
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[perf] guard entity cleanup could not discard a falling block: {}",
                        t.toString());
            }
        }
        return new Removed(items, falling);
    }

    /** Readable level name for the log ({@code String.valueOf} fallback, never throws). */
    private static String describe(ServerLevel level) {
        if (level == null) {
            return "<null level>";
        }
        try {
            return level.dimension().identifier().toString();
        } catch (Throwable ignored) {
            return "<unknown level>";
        }
    }
}
