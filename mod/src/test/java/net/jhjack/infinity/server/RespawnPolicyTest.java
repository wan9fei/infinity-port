package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.server.RespawnPolicy.Action;
import net.jhjack.infinity.server.RespawnPolicy.Decision;
import net.jhjack.infinity.server.RespawnPolicy.EntrySource;
import net.jhjack.infinity.server.RespawnPolicy.Trigger;
import net.jhjack.infinity.server.RespawnPolicy.View;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * The ten acceptance cases of the M30 respawn rewrite (analysis §4.6), as pure decision tests, plus
 * the arrival-portal migration cases.
 *
 * <p>{@link PlayerRespawnPoints} needs a running server (events, {@code ServerPlayer}, block writes),
 * so the rules were extracted into {@link RespawnPolicy}. The central regression is case 3: a player
 * moving inside the dimension must produce {@code KEEP}, never {@code WRITE_ENTRY} — the old
 * implementation wrote the point every second from {@code player.blockPosition()}, which is what made
 * every death respawn the player in place.
 */
class RespawnPolicyTest {

    /** Random dimension id used for the player's level in most cases. */
    private static final int LEVEL_ID = 7;

    /** A different random dimension id (an old session's stale point). */
    private static final int OTHER_ID = 8;

    /** The portal arrival point of {@link #LEVEL_ID} used by the migration cases. */
    private static final BlockPos ARRIVAL = new BlockPos(0, 70, 1);

    private static View view(boolean enabled, Trigger trigger, int levelId, Integer pointId,
                             boolean pointForced, boolean pointSafe, boolean savedPresent,
                             boolean savedNull, boolean spawnForAvailable) {
        // The old cases assume "the point is the arrival point", i.e. no migration.
        return view(enabled, trigger, levelId, pointId, pointForced, pointSafe, true, savedPresent,
                savedNull, spawnForAvailable);
    }

    private static View view(boolean enabled, Trigger trigger, int levelId, Integer pointId,
                             boolean pointForced, boolean pointSafe, boolean pointMatchesArrival,
                             boolean savedPresent, boolean savedNull, boolean spawnForAvailable) {
        return new View(enabled, trigger, levelId, pointId, pointForced, pointSafe,
                pointMatchesArrival, savedPresent, savedNull, spawnForAvailable);
    }

    private static Decision decide(Trigger trigger, int levelId, Integer pointId, boolean forced,
                                   boolean safe, boolean savedPresent, boolean savedNull) {
        return RespawnPolicy.decide(view(true, trigger, levelId, pointId, forced, safe, savedPresent,
                savedNull, true));
    }

    // ---------------------------------------------------------------------------------------
    // 1. entering with no point
    // ---------------------------------------------------------------------------------------

    @Test
    void enteringWithNoPointWritesTheArrivalEntry() {
        Decision decision = decide(Trigger.LEVEL_CHANGE, LEVEL_ID, null, false, false, false, false);
        assertEquals(Action.WRITE_ENTRY, decision.action());
        assertEquals(EntrySource.ARRIVAL, decision.entrySource(),
                "a level change uses the arrival position (safe spot, floor below, spawnFor fallback)");
    }

    // ---------------------------------------------------------------------------------------
    // 2. entering with an overworld bed (user, forced=false) -> save it and write the entry point
    // ---------------------------------------------------------------------------------------

    @Test
    void enteringWithABedInTheOverworldWritesTheEntryPointTheCallerSavesTheBed() {
        Decision decision = decide(Trigger.LEVEL_CHANGE, LEVEL_ID, -1, false, false, false, false);
        assertEquals(Action.WRITE_ENTRY, decision.action());
        assertEquals(EntrySource.ARRIVAL, decision.entrySource());
    }

    // ---------------------------------------------------------------------------------------
    // 3. the core regression: moving around inside the dimension must KEEP the point
    // ---------------------------------------------------------------------------------------

    @Test
    void movingInsideTheDimensionKeepsTheForcedPoint() {
        Decision decision = decide(Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, false, false);
        assertEquals(Action.KEEP, decision.action(), "the point must never follow the player");
        assertNull(decision.entrySource());
    }

    @Test
    void aLevelChangeThatFindsOurOwnPointKeepsIt() {
        Decision decision = decide(Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, true, true, false, false);
        assertEquals(Action.KEEP, decision.action());
    }

    // ---------------------------------------------------------------------------------------
    // 4. a user point (forced=false) is respected, and leaving must not overwrite it
    // ---------------------------------------------------------------------------------------

    @Test
    void aUserPointInsideTheDimensionIsNeverOverwritten() {
        Decision tick = decide(Trigger.TICK, LEVEL_ID, LEVEL_ID, false, false, false, false);
        assertEquals(Action.KEEP, tick.action(), "forced=false points are the user's choice");
        assertEquals(true, tick.discardSaved(),
                "a user point inside the dimension must drop our saved pre-entry config");
        Decision join = decide(Trigger.JOIN, LEVEL_ID, LEVEL_ID, false, true, false, false);
        assertEquals(Action.KEEP, join.action());
        Decision respawn = decide(Trigger.RESPAWN, LEVEL_ID, LEVEL_ID, false, false, false, false);
        assertEquals(Action.KEEP, respawn.action());
    }

    @Test
    void leavingWithAUserPointKeepsItAndDropsTheSavedValue() {
        View view = view(true, Trigger.LEAVE, -1, -1, false, false, true, true,
                false);
        Decision decision = RespawnPolicy.decide(view);
        assertEquals(Action.KEEP, decision.action());
        assertEquals(true, decision.discardSaved(),
                "a user point must not be replaced by the saved pre-entry config on leave");
    }

    // ---------------------------------------------------------------------------------------
    // 5. a damaged point is repaired at its own column, not followed
    // ---------------------------------------------------------------------------------------

    @Test
    void aDamagedPointIsRepaired() {
        Decision tick = decide(Trigger.TICK, LEVEL_ID, LEVEL_ID, true, false, false, false);
        assertEquals(Action.REPAIR, tick.action());
        assertNull(tick.entrySource(), "REPAIR reuses the point's own x/z, so it has no entry source");

        Decision respawn = decide(Trigger.RESPAWN, LEVEL_ID, LEVEL_ID, true, false, false, false);
        assertEquals(Action.REPAIR, respawn.action());
    }

    // ---------------------------------------------------------------------------------------
    // 6. missingRespawnBlock cleared the config -> write the dimension's spawnFor, not the player
    // ---------------------------------------------------------------------------------------

    @Test
    void aMissingConfigIsRepointedAtTheDimensionEntry() {
        Decision tick = decide(Trigger.TICK, LEVEL_ID, null, false, false, false, false);
        assertEquals(Action.WRITE_ENTRY, tick.action());
        assertEquals(EntrySource.SPAWN_FOR, tick.entrySource());

        Decision respawn = decide(Trigger.RESPAWN, LEVEL_ID, null, false, false, false, false);
        assertEquals(Action.WRITE_ENTRY, respawn.action());
        assertEquals(EntrySource.SPAWN_FOR, respawn.entrySource());
    }

    @Test
    void aMissingConfigWithoutASpawnForPointIsLeftAlone() {
        View view = view(true, Trigger.RESPAWN, LEVEL_ID, null, false, false, false, false, false);
        assertEquals(Action.KEEP, RespawnPolicy.decide(view).action());
    }

    // ---------------------------------------------------------------------------------------
    // 7. leaving restores only a point this feature wrote
    // ---------------------------------------------------------------------------------------

    @Test
    void leavingWithOurPointRestoresTheSavedConfig() {
        View view = view(true, Trigger.LEAVE, -1, LEVEL_ID, true, false, true, false, false);
        assertEquals(Action.RESTORE, RespawnPolicy.decide(view).action());
    }

    @Test
    void leavingWithOurPointAndNoSavedConfigClearsThePoint() {
        View view = view(true, Trigger.LEAVE, -1, LEVEL_ID, true, false, true, true, false);
        assertEquals(Action.CLEAR, RespawnPolicy.decide(view).action());
    }

    @Test
    void leavingWithAStaleForcedPointAndNothingSavedClearsIt() {
        // A session that logged out inside the dimension loses SAVED; a remaining forced point that
        // points into a random dimension would otherwise send an overworld death back there.
        View view = view(true, Trigger.LEAVE, -1, LEVEL_ID, true, false, false, false, false);
        assertEquals(Action.CLEAR, RespawnPolicy.decide(view).action());
    }

    @Test
    void leavingWithoutAnyPointDoesNothing() {
        View view = view(true, Trigger.LEAVE, -1, null, false, false, false, false, false);
        assertEquals(Action.KEEP, RespawnPolicy.decide(view).action());
    }

    @Test
    void leavingAfterTheUserClearedThePointDoesNotResurrectIt() {
        // /clearspawnpoint inside the dimension: the current config is gone. The saved pre-entry
        // config must not be re-applied over the user's explicit clear.
        View view = view(true, Trigger.LEAVE, -1, null, false, false, true, false, false);
        Decision decision = RespawnPolicy.decide(view);
        assertEquals(Action.KEEP, decision.action());
        assertEquals(true, decision.discardSaved(), "the stale saved value is dropped");
    }

    // ---------------------------------------------------------------------------------------
    // 8. the switch: disabled means restore/clear, never write
    // ---------------------------------------------------------------------------------------

    @Test
    void disabledRestoresTheSavedPoint() {
        View view = view(false, Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, true, false, true);
        assertEquals(Action.RESTORE, RespawnPolicy.decide(view).action());
    }

    @Test
    void disabledClearsWhenThereWasNoSavedPoint() {
        View view = view(false, Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, true, true, true);
        assertEquals(Action.CLEAR, RespawnPolicy.decide(view).action());
    }

    @Test
    void disabledNeverWritesAnEntry() {
        for (Trigger trigger : Trigger.values()) {
            View view = view(false, trigger, LEVEL_ID, null, false, false, false, false, true);
            assertEquals(Action.KEEP, RespawnPolicy.decide(view).action(),
                    "disabled must not write a point for trigger " + trigger);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 9. the G-series / lastpage dimensions are not random dimensions: leave them alone
    // ---------------------------------------------------------------------------------------

    @Test
    void specialDimensionsAreNotTouched() {
        // Level id -1 = overworld / G-series / lastpage: nothing to write, nothing saved.
        View view = view(true, Trigger.LEVEL_CHANGE, -1, null, false, false, false, false, true);
        assertEquals(Action.KEEP, RespawnPolicy.decide(view).action());
    }

    @Test
    void specialDimensionsRestoreAPointThatWasOurs() {
        View view = view(true, Trigger.LEAVE, -1, LEVEL_ID, true, false, true, false, false);
        assertEquals(Action.RESTORE, RespawnPolicy.decide(view).action());
    }

    // ---------------------------------------------------------------------------------------
    // 10. a stale forced point of another random dimension is replaced by this dimension's entry
    // ---------------------------------------------------------------------------------------

    @Test
    void anOldSessionPointOfAnotherRandomDimensionIsReplaced() {
        Decision decision = decide(Trigger.TICK, LEVEL_ID, OTHER_ID, true, false, false, false);
        assertEquals(Action.WRITE_ENTRY, decision.action());
        assertEquals(EntrySource.SPAWN_FOR, decision.entrySource());
    }

    // ---------------------------------------------------------------------------------------
    // Join semantics (never the player's current position)
    // ---------------------------------------------------------------------------------------

    @Test
    void joiningInsideTheDimensionKeepsAnEntryPointThatBelongsToIt() {
        Decision decision = decide(Trigger.JOIN, LEVEL_ID, LEVEL_ID, true, true, false, false);
        assertEquals(Action.KEEP, decision.action());
    }

    @Test
    void joiningWithAUserBedElsewhereRespectsTheUser() {
        Decision decision = decide(Trigger.JOIN, LEVEL_ID, -1, false, false, false, false);
        assertEquals(Action.KEEP, decision.action());
    }

    @Test
    void joiningWithNoPointWritesTheDimensionsSpawnFor() {
        Decision decision = decide(Trigger.JOIN, LEVEL_ID, null, false, false, false, false);
        assertEquals(Action.WRITE_ENTRY, decision.action());
        assertEquals(EntrySource.SPAWN_FOR, decision.entrySource());
    }

    @Test
    void joiningWithoutASpawnForPointIsLeftAlone() {
        View view = view(true, Trigger.JOIN, LEVEL_ID, null, false, false, false, false, false);
        assertEquals(Action.KEEP, RespawnPolicy.decide(view).action());
    }

    // ---------------------------------------------------------------------------------------
    // Entry-point reuse when the point already belongs to this dimension
    // ---------------------------------------------------------------------------------------

    @Test
    void aUserPointInsideTheDimensionIsKeptOnReentry() {
        Decision decision = decide(Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, false, true, false,
                false);
        assertEquals(Action.KEEP, decision.action());
    }

    // ---------------------------------------------------------------------------------------
    // 11. arrival-portal migration: an old forced point of this dimension that is not the portal
    //     arrival point is rewritten to the arrival point (see the arrival-portal change)
    // ---------------------------------------------------------------------------------------

    @Test
    void aLegacyForcedPointFarFromThePortalIsMigratedOnALevelChange() {
        View view = view(true, Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, true, true, false, false,
                false, true);
        Decision decision = RespawnPolicy.decide(view);
        assertEquals(Action.WRITE_ENTRY, decision.action(),
                "a point of an older build must be rewritten to the portal arrival point");
        assertEquals(EntrySource.SPAWN_FOR, decision.entrySource(),
                "the migration target is the dimension's arrival point, never the player position");
    }

    @Test
    void deepColumnRepairIsLocalToTheExactPointAndLevel() {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(5, -35, 3);
        var repair = new RespawnPolicy.Repair(LEVEL_ID, cursor);
        cursor.setY(66);
        BlockPos point = new BlockPos(5, -35, 3);
        assertFalse(RespawnPolicy.matchesArrival(point, cursor, 16, 32));
        assertTrue(repair.matches(LEVEL_ID, point));
        assertFalse(repair.matches(OTHER_ID, point));
        assertFalse(repair.matches(LEVEL_ID, point.below()));
        for (Trigger trigger : new Trigger[]{Trigger.TICK, Trigger.RESPAWN}) {
            for (boolean safe : new boolean[]{true, false}) {
                var view = view(true, trigger, LEVEL_ID, LEVEL_ID, true, safe,
                        repair.matches(LEVEL_ID, point), true, true, true);
                assertEquals(safe ? Action.KEEP : Action.REPAIR, RespawnPolicy.decide(view).action());
            }
        }
    }

    @Test
    void aLegacyForcedPointFarFromThePortalIsMigratedByTheRepairCheck() {
        View tick = view(true, Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, false, false, false,
                true);
        Decision decision = RespawnPolicy.decide(tick);
        assertEquals(Action.WRITE_ENTRY, decision.action());
        assertEquals(EntrySource.SPAWN_FOR, decision.entrySource());

        View respawn = view(true, Trigger.RESPAWN, LEVEL_ID, LEVEL_ID, true, false, false, false,
                false, true);
        assertEquals(Action.WRITE_ENTRY, RespawnPolicy.decide(respawn).action(),
                "a damaged legacy point is migrated rather than repaired at the old column");
    }

    @Test
    void aPointAtThePortalArrivalIsKeptIdempotently() {
        View levelChange = view(true, Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, true, true, true,
                false, false, true);
        assertEquals(Action.KEEP, RespawnPolicy.decide(levelChange).action(),
                "the migration must be idempotent: no rewrite when the point is already the arrival");
        View tick = view(true, Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, true, false, false,
                true);
        assertEquals(Action.KEEP, RespawnPolicy.decide(tick).action());
    }

    @Test
    void aUserPointFarFromThePortalIsNeverMigrated() {
        View levelChange = view(true, Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, false, true, false,
                false, false, true);
        assertEquals(Action.KEEP, RespawnPolicy.decide(levelChange).action(),
                "forced=false is the user's choice (bed/anchor//spawnpoint/another mod)");
        View tick = view(true, Trigger.TICK, LEVEL_ID, LEVEL_ID, false, true, false, false, false,
                true);
        assertEquals(Action.KEEP, RespawnPolicy.decide(tick).action());
    }

    @Test
    void aLegacyPointWithoutASpawnForPointIsLeftAlone() {
        View levelChange = view(true, Trigger.LEVEL_CHANGE, LEVEL_ID, LEVEL_ID, true, true, false,
                false, false, false);
        assertEquals(Action.KEEP, RespawnPolicy.decide(levelChange).action(),
                "nothing to migrate to: no pointless rewrite");
        View tick = view(true, Trigger.TICK, LEVEL_ID, LEVEL_ID, true, true, false, false, false,
                false);
        assertEquals(Action.KEEP, RespawnPolicy.decide(tick).action());
    }

    // ---------------------------------------------------------------------------------------
    // The distance test behind pointMatchesArrival
    // ---------------------------------------------------------------------------------------

    @Test
    void matchesArrivalUsesTheHorizontalAndVerticalTolerance() {
        int horizontal = RespawnPolicy.ARRIVAL_MATCH_HORIZONTAL;
        int vertical = RespawnPolicy.ARRIVAL_MATCH_VERTICAL;
        assertTrue(RespawnPolicy.matchesArrival(ARRIVAL, ARRIVAL, horizontal, vertical));
        assertTrue(RespawnPolicy.matchesArrival(ARRIVAL.offset(horizontal, 0, 0), ARRIVAL,
                horizontal, vertical), "the tolerance itself is still a match");
        assertTrue(RespawnPolicy.matchesArrival(ARRIVAL.offset(0, vertical, 0), ARRIVAL,
                horizontal, vertical));
        assertFalse(RespawnPolicy.matchesArrival(ARRIVAL.offset(horizontal + 1, 0, 0), ARRIVAL,
                horizontal, vertical), "one block outside the horizontal radius is not a match");
        assertFalse(RespawnPolicy.matchesArrival(ARRIVAL.offset(0, vertical + 1, 0), ARRIVAL,
                horizontal, vertical), "the same x/z at a different height is not a match");
        assertFalse(RespawnPolicy.matchesArrival(ARRIVAL, null, horizontal, vertical),
                "an unavailable arrival point never matches");
        assertFalse(RespawnPolicy.matchesArrival(null, ARRIVAL, horizontal, vertical));
    }
}
