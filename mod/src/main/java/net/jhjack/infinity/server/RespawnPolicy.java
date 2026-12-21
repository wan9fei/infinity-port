package net.jhjack.infinity.server;

import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/**
 * The pure decision half of {@link PlayerRespawnPoints} (M30 rewrite).
 *
 * <p>The old implementation reconciled <b>every second</b> by calling
 * {@code safeSpot(..., player.blockPosition())}, which rewrote the forced personal respawn point to
 * wherever the player was standing. Dying then respawned the player next to their death position —
 * the reported "every death respawns me in place" bug. It also overwrote a {@code forced = false}
 * config (a bed/anchor/command/other mod), because the "already correct" fast path only looked at
 * {@code forced} configs.
 *
 * <p>The corrected semantics are:
 *
 * <ul>
 *   <li><b>write once on entry</b> — a level change into a random {@code infinity:dim_<id>} writes the
 *       forced entry point (the arrival position, saved as {@link Action#WRITE_ENTRY}
 *       {@link EntrySource#ARRIVAL});</li>
 *   <li><b>never follow the player</b> — the periodic check only <i>repairs</i> the point at its own
 *       column when the terrain there was mined/buried ({@link Action#REPAIR}); a safe point is
 *       {@link Action#KEEP};</li>
 *   <li><b>user points win</b> — a {@code forced = false} point is never overwritten by a tick/join/
 *       respawn check, and leaving the dimension keeps it (and drops our saved value);</li>
 *   <li><b>restore on leave</b> — only a forced point written by this feature is restored to the
 *       config the player had before entering ({@link Action#RESTORE}, or {@link Action#CLEAR} when
 *       there was none);</li>
 *   <li><b>missing config</b> — the vanilla {@code missingRespawnBlock} path clears the config;
 *       writing the dimension's cached {@code spawnFor(id)} keeps the next death inside the
 *       dimension (again at the entry point, not at the player);</li>
 *   <li><b>special dimensions (G-series/lastpage)</b> are not random dimensions, so they take the
 *       leave/restore branch and are never overwritten;</li>
 *   <li><b>legacy migration</b> — a forced entry point of this dimension that is not the dimension's
 *       arrival point was written by an older build (the {@code SpawnFinder} era, whose points were
 *       often high above the ground or on a canopy) and is rewritten to the arrival point
 *       ({@link #EntrySource#SPAWN_FOR}); a {@code forced = false} point is never migrated.</li>
 * </ul>
 *
 * <p>{@code PlayerRespawnPoints} still owns the events, the {@code SAVED} map and the block writes;
 * this class only answers <i>what</i> to do, which makes the whole rule set unit-testable without a
 * {@code ServerPlayer}.
 */
public final class RespawnPolicy {

    /** What {@link PlayerRespawnPoints} should do for one player. */
    public enum Action {
        /** Leave the current config (and everything else) alone. */
        KEEP,
        /** Write a {@code forced = true} entry point at {@link EntrySource}; the previous config is saved. */
        WRITE_ENTRY,
        /** The point is ours and still in this dimension but its blocks are gone: repair the same column. */
        REPAIR,
        /** Restore the saved pre-entry config ({@code setRespawnPosition(saved, false)}). */
        RESTORE,
        /** Clear the personal point ({@code setRespawnPosition(null, false)}), vanilla world spawn applies. */
        CLEAR
    }

    /** Which event asked for the decision. */
    public enum Trigger {
        /** {@code AFTER_PLAYER_CHANGE_LEVEL}: the only trigger that writes the arrival point. */
        LEVEL_CHANGE,
        /** {@code ServerPlayConnectionEvents.JOIN}: a login inside a random dimension. */
        JOIN,
        /** The periodic "repair only, never follow" check. */
        TICK,
        /** {@code ServerPlayerEvents.AFTER_RESPAWN}. */
        RESPAWN,
        /** A level/join event outside a random dimension, or the feature switch turned off. */
        LEAVE
    }

    /** Where a written entry point comes from. */
    public enum EntrySource {
        /** The player's arrival position (safe spot, else the floor below it, else {@code spawnFor}). */
        ARRIVAL,
        /** The dimension's cached {@code DimensionManager#spawnFor} point, never the player position. */
        SPAWN_FOR
    }

    /**
     * Everything the decision needs, in plain values.
     *
     * @param levelId   random dimension id of the level the player is in, or {@code -1} when the level
     *                  is not a random {@code infinity:dim_<id>} (overworld, G-series, lastpage, ...)
     * @param pointId   random dimension id of the current respawn config, or {@code null} when there
     *                  is no config, or {@code -1} when the config points into a non-random dimension
     * @param pointSafe whether {@code SpawnFinder.isSafeStand} holds at the point (only meaningful when
     *                  the point is in the current dimension)
     * @param pointMatchesArrival whether the point is the dimension's portal arrival point, i.e. within
     *                  {@link #ARRIVAL_MATCH_HORIZONTAL} blocks (and
     *                  {@link #ARRIVAL_MATCH_VERTICAL} blocks vertically) of
     *                  {@code DimensionManager#spawnFor(id)}. {@code false} when {@code spawnFor} is
     *                  unavailable, but a {@code false} alone never triggers a migration — the caller
     *                  must also report {@code spawnForAvailable}.
     */
    public record View(boolean enabled, Trigger trigger, int levelId,
                       @Nullable Integer pointId, boolean pointForced, boolean pointSafe,
                       boolean pointMatchesArrival, boolean savedPresent, boolean savedNull,
                       boolean spawnForAvailable) {

        /** True when the player is inside a random {@code infinity:dim_<id>} dimension. */
        public boolean inRandomDimension() {
            return this.levelId >= 0;
        }

        /** True when a personal respawn config exists at all. */
        public boolean pointPresent() {
            return this.pointId != null;
        }

        /** True when the config points at the level the player is currently in. */
        public boolean pointInThisDimension() {
            return this.levelId >= 0 && this.pointId != null && this.pointId == this.levelId;
        }

        /** True when the config points into any random infinity dimension. */
        public boolean pointIntoRandomDimension() {
            return this.pointId != null && this.pointId >= 0;
        }
    }

    /**
     * One decision. {@code discardSaved} means "there is nothing left to restore on leave, forget the
     * saved value" (it is set when a user point overrides our bookkeeping).
     */
    public record Decision(Action action, EntrySource entrySource, boolean discardSaved) {

        public static Decision keep() {
            return keep(false);
        }

        public static Decision keep(boolean discardSaved) {
            return new Decision(Action.KEEP, null, discardSaved);
        }

        public static Decision writeEntry(EntrySource source) {
            return new Decision(Action.WRITE_ENTRY, source, false);
        }

        public static Decision repair() {
            return new Decision(Action.REPAIR, null, false);
        }

        public static Decision restore() {
            return new Decision(Action.RESTORE, null, false);
        }

        public static Decision clear() {
            return new Decision(Action.CLEAR, null, false);
        }
    }

    private RespawnPolicy() {}

    /**
     * Horizontal radius that still counts as "this point is the arrival point". Generous enough for a
     * player who saved a point a few blocks away from the portal, small enough that a point on the
     * other side of a hill is migrated.
     */
    public static final int ARRIVAL_MATCH_HORIZONTAL = 16;

    /** Vertical tolerance of {@link #matchesArrival}: the same x/z at a very different y is not ours. */
    public static final int ARRIVAL_MATCH_VERTICAL = 32;

    /** A mined platform can uncover a cave well below the legacy migration tolerance. */
    record Repair(int levelId, BlockPos feet) {
        Repair {
            feet = feet.immutable();
        }

        boolean matches(int dimension, BlockPos point) {
            return dimension == levelId && feet.equals(point);
        }
    }

    /**
     * Whether {@code point} is the dimension's arrival point {@code arrival}.
     *
     * <p>Pure distance test, so the migration rule is unit-testable without a server. A {@code null}
     * argument is never a match.
     */
    public static boolean matchesArrival(@Nullable BlockPos point, @Nullable BlockPos arrival,
                                         int maxHorizontal, int maxVertical) {
        if (point == null || arrival == null) {
            return false;
        }
        long dx = (long) point.getX() - arrival.getX();
        long dz = (long) point.getZ() - arrival.getZ();
        if (dx * dx + dz * dz > (long) maxHorizontal * maxHorizontal) {
            return false;
        }
        return Math.abs(point.getY() - arrival.getY()) <= maxVertical;
    }

    /** The whole rule set; see the class documentation. Never returns {@code null}. */
    public static Decision decide(View view) {
        if (!view.enabled()) {
            return restoreOrKeep(view);
        }
        if (!view.inRandomDimension()) {
            // Overworld / G-series / lastpage: never write a point here, only undo our own.
            return restoreOrKeep(view);
        }
        return switch (view.trigger()) {
            case LEVEL_CHANGE -> levelChange(view);
            case JOIN -> join(view);
            case TICK, RESPAWN -> repairOnly(view);
            case LEAVE -> restoreOrKeep(view);
        };
    }

    /**
     * Entering a random dimension: write the entry point once. A config that already points into this
     * dimension (our previous entry or a user {@code /spawnpoint}) is kept; anything else (no config,
     * a bed in the overworld, an old entry point of another dimension) is replaced and the previous
     * config saved by the caller.
     *
     * <p><b>Legacy migration.</b> A forced point that belongs to this dimension but is nowhere near the
     * dimension's arrival point is an entry point written by an older build (the {@code SpawnFinder}
     * era, whose points were often high above the ground). It is rewritten to the arrival point, so
     * updating the mod fixes the respawn height of dimensions a player already visited — the config
     * lives in {@code playerdata}, so nothing else would ever touch it. A {@code forced = false} point
     * is the user's choice and is never migrated.
     */
    private static Decision levelChange(View view) {
        if (view.pointPresent() && view.pointInThisDimension()) {
            return migrates(view) ? Decision.writeEntry(EntrySource.SPAWN_FOR) : Decision.keep();
        }
        return Decision.writeEntry(EntrySource.ARRIVAL);
    }

    /**
     * True when the current point is a forced entry point of this dimension that predates the arrival
     * portal. Requires a usable {@code spawnFor}, otherwise there is nothing to migrate to and a
     * pointless rewrite is avoided.
     */
    private static boolean migrates(View view) {
        return view.pointForced() && !view.pointMatchesArrival() && view.spawnForAvailable();
    }

    /**
     * A login inside a random dimension: keep any point that either belongs to this dimension or is a
     * user point (never overwrite {@code forced = false}); otherwise write this dimension's cached
     * entry point — never the player's current block position.
     */
    private static Decision join(View view) {
        if (view.pointPresent() && view.pointInThisDimension()) {
            return Decision.keep();
        }
        if (view.pointPresent() && !view.pointForced()) {
            return Decision.keep(); // a bed/anchor/command point: the user's choice wins
        }
        if (!view.spawnForAvailable()) {
            return Decision.keep();
        }
        return Decision.writeEntry(EntrySource.SPAWN_FOR);
    }

    /**
     * The periodic check (and the after-respawn validation): never follow the player. A safe point is
     * kept, a damaged point is repaired at its own x/z, a {@code forced = false} point is respected,
     * and a missing/stale point is replaced by the dimension's entry point.
     *
     * <p>A forced point of this dimension that is not the arrival point is migrated exactly like in
     * {@link #levelChange} — that is what upgrades a {@code playerdata} point written by an older
     * build without requiring the player to leave and re-enter the dimension. Once the point <i>is</i>
     * the arrival point the migration is a no-op, so the check stays idempotent.
     */
    private static Decision repairOnly(View view) {
        if (!view.pointPresent()) {
            if (!view.spawnForAvailable()) {
                return Decision.keep();
            }
            // missingRespawnBlock cleared the config (or a mod did): re-point at the entry, not at
            // the player's current position.
            return Decision.writeEntry(EntrySource.SPAWN_FOR);
        }
        if (!view.pointForced()) {
            // A user point (bed/anchor//spawnpoint/another mod) always wins. When it is inside this
            // dimension, forget our saved pre-entry config: it must not be restored over the user
            // point when the player leaves.
            return Decision.keep(view.pointInThisDimension());
        }
        if (view.pointInThisDimension()) {
            if (view.pointMatchesArrival()) {
                return view.pointSafe() ? Decision.keep() : Decision.repair();
            }
            return migrates(view) ? Decision.writeEntry(EntrySource.SPAWN_FOR) : Decision.keep();
        }
        // A forced point of an older session that points into another dimension: replace it with
        // this dimension's entry point instead of letting it follow the player into a wrong world.
        if (!view.spawnForAvailable()) {
            return Decision.keep();
        }
        return Decision.writeEntry(EntrySource.SPAWN_FOR);
    }

    /**
     * Leaving a random dimension (or the feature being disabled): restore the config the player had
     * before entering. Only a point this feature wrote is restored — a user {@code forced = false}
     * point is kept, and a point the user cleared ({@code current == null}) must not be resurrected.
     * A stale forced point that points into a random dimension with nothing saved is cleared, because
     * leaving it would send an overworld death back into the dimension.
     */
    private static Decision restoreOrKeep(View view) {
        if (view.pointPresent() && !view.pointForced()) {
            return Decision.keep(true);
        }
        if (view.pointPresent() && view.pointForced() && view.pointIntoRandomDimension()) {
            if (view.savedPresent()) {
                return view.savedNull() ? Decision.clear() : Decision.restore();
            }
            return Decision.clear();
        }
        // No point (the user cleared it), or a forced point outside random dimensions (another
        // mod's): nothing of ours to undo, and the saved value has become stale.
        return Decision.keep(view.savedPresent());
    }
}
