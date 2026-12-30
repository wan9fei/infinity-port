package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.one;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

final class AlongTheWayTest {
    private static final Hint MAIN = new Hint(1, "sand", COLLECT, "sand", "sand", 1,
            "", BlockPos.ZERO.east(18), 0, 0);
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, Integer> needs = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<Integer, List<Hint>> rows = new HashMap<>();
    private boolean drops = true;

    private View scene() {
        return new View(bag, points, Map.of(), BlockPos.ZERO, Map.of(), drops);
    }

    private Hint add(String item, Action action, BlockPos pos) {
        return add(item, item, action, "", pos);
    }

    private Hint add(String item, String source, Action action, String tool, BlockPos pos) {
        int slot = rows.size() + 2;
        var hint = new Hint(slot, item, action, source, item, 1, tool, pos, 0, 0);
        points.computeIfAbsent(item, key -> new ArrayList<>()).add(new Point(pos, source, action, tool, 1));
        rows.put(slot, List.of(hint));
        needs.put(item, 1);
        return hint;
    }

    private List<Hint> selected() {
        return AlongTheWay.select(scene(), MAIN, rows, needs);
    }

    @Test void keepActualPlannerPointsAndLeaveTheChosenStepAlone() {
        var book = new Routes();
        book.add("torch", 4, CRAFT, "", 0, one("coal"), one("stick"));
        var drop = BlockPos.ZERO.east(2);
        points.put("stick", List.of(new Point(drop, "stick", PICK_UP, "", 1)));
        points.put("coal", List.of(new Point(BlockPos.ZERO.east(10), "coal_ore", MINE, "$plain0", 1)));
        bag.put("$plain0", 1);
        var view = scene();
        var planner = new RunPlanner(book, view);
        rows.put(1, planner.plan(new Goal(1, "", "", List.of(new Target("torch", 4)), 1)).choices());
        var useful = planner.finishBoard(rows);
        var choices = rows.get(1);
        var primary = choices.stream().filter(h -> h.action() == MINE).findFirst().orElseThrow();
        var extras = AlongTheWay.select(view, primary, rows, useful);
        assertEquals(1, extras.size());
        assertSame(drop, extras.getFirst().pos());
        assertSame(choices, rows.get(1));
        assertTrue(choices.contains(primary));
    }

    @Test void onlyShortStopsOrPointsBesideTheForwardSegment() {
        var near = add("dirt", COLLECT, BlockPos.ZERO.west(2));
        var ahead = add("poppy", COLLECT, new BlockPos(14, 0, 2));
        add("wheat", COLLECT, BlockPos.ZERO.west(8));
        add("melon", COLLECT, BlockPos.ZERO.east(20));
        add("pumpkin", COLLECT, new BlockPos(10, 0, 6));
        add("vine", COLLECT, BlockPos.ZERO.above(5));
        assertEquals(2, selected().size());
        assertTrue(selected().containsAll(List.of(near, ahead)));
        var unlocated = new Hint(1, "sand", FIND, "sand", "sand", 1, "", null, 70, 0);
        assertEquals(List.of(near), AlongTheWay.select(scene(), unlocated, rows, needs));
        assertTrue(AlongTheWay.select(scene(), null, rows, needs).isEmpty());
    }

    @Test void excludeObsoleteChoicesAndCheckTheCurrentToolAndTotalStock() {
        var ore = add("raw_iron", "iron_ore", MINE, "$plain1", BlockPos.ZERO.east(4));
        var old = add("gravel", COLLECT, BlockPos.ZERO.east(2));
        points.put("gravel", List.of(new Point(old.pos(), "suspicious_gravel", COLLECT, "", 1)));
        add("flint", COLLECT, BlockPos.ZERO.east(3));
        needs.remove("flint");
        add("ash", COLLECT, BlockPos.ZERO.east(6));
        points.remove("ash");
        add("bread", TAKE, BlockPos.ZERO.east(5));
        bag.put("$plain0", 1);
        assertTrue(selected().isEmpty());
        bag.put("$plain1", 1);
        assertEquals(List.of(ore), selected());
        bag.put("raw_iron", 1);
        assertTrue(selected().isEmpty());
        needs.put("raw_iron", 2);
        assertEquals(List.of(ore), selected());
    }

    @Test void favourPickupsAndCapDistinctProductsAndPositions() {
        add("sand", PICK_UP, BlockPos.ZERO.east(1));
        add("gravel", COLLECT, new BlockPos(18, 0, 0));
        assertTrue(selected().isEmpty());
        add("stick", COLLECT, BlockPos.ZERO.east(2));
        var pickup = add("stick", PICK_UP, BlockPos.ZERO.east(3));
        add("apple", COLLECT, new BlockPos(3, 0, 0));
        var first = add("poppy", COLLECT, BlockPos.ZERO.east(5));
        var second = add("dandelion", COLLECT, BlockPos.ZERO.east(7));
        add("cornflower", COLLECT, BlockPos.ZERO.east(9));
        assertEquals(List.of(pickup, first, second), selected());
    }

    @Test void neverMarkTheOtherBreedingPartnerForCombat() {
        var pair = new Hint(1, "^breed", PROGRESS, "$pair_cow", "^breed", 1, "", BlockPos.ZERO.east(4), 0, 0);
        add("leather", "!cow", HUNT, "", BlockPos.ZERO.east(2));
        add("!cow", KILL, BlockPos.ZERO.east(3));
        var wheat = add("wheat", PICK_UP, BlockPos.ZERO.east(1));
        assertEquals(List.of(wheat), AlongTheWay.select(scene(), pair, rows, needs));
    }

    @Test void entityIdsRequireTheActualPositionObjectFromThisScan() {
        var old = add("apple", PICK_UP, new BlockPos(2, 0, 0));
        var replacement = new BlockPos(2, 0, 0);
        assertEquals(old.pos(), replacement);
        assertNotSame(old.pos(), replacement);
        points.put("apple", List.of(new Point(replacement, "apple", PICK_UP, "", 1)));
        assertTrue(selected().isEmpty());
    }

    @Test void onlyExplicitMobObjectivesAndNeededDirectDrops() {
        var kill = add("!zombie", KILL, BlockPos.ZERO.east(2));
        needs.remove("!zombie");
        var hunt = add("leather", "!cow", HUNT, "", BlockPos.ZERO.east(4));
        add("$xp", "!creeper", KILL, "", BlockPos.ZERO.east(1));
        var other = add("feather", "!chicken", HUNT, "", BlockPos.ZERO.east(3));
        rows.put(other.slot(), List.of(new Hint(other.slot(), "arrow", HUNT, "!chicken", "feather",
                1, "", other.pos(), 15, 1)));
        assertEquals(List.of(kill, hunt), selected());
        drops = false;
        assertEquals(List.of(kill), selected());
        drops = true;
        bag.put("leather", 1);
        assertEquals(List.of(kill), selected());
    }
}
