package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.jhjack.gameplay.speedrun.client.StorageTooltip.Route;
import net.jhjack.gameplay.speedrun.client.StorageTooltip.Step;
import net.minecraft.locale.Language;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageTooltipTest {
    private static int width(String text) { return text.codePoints().map(c -> c < 128 ? 6 : 9).sum(); }

    @Test void usefulInventoryRemainsVisibleWithoutANearbyActionOnlyForEligiblePlayers() {
        var playing = new Frame(1, 0, null, "", List.of(), Map.of("diamond", 2), 0, false, 0, false, 2);
        var watching = new Frame(1, 0, null, "", List.of(), playing.useful(), 0, false, 0, false, 2,
                0, "", Map.of(), List.of(), true);
        var restricted = new Frame(1, 0, null, "", List.of(), playing.useful(), 0, true, 0, false, 2,
                0, "", Map.of(), List.of(), true);
        assertTrue(StorageHighlight.visible(playing, false));
        assertFalse(StorageHighlight.visible(playing, true));
        assertTrue(StorageHighlight.visible(watching, true));
        assertFalse(StorageHighlight.visible(restricted, true));
        assertFalse(StorageHighlight.visible(Frame.EMPTY, false));
    }

    @Test void oneMaterialKeepsEachCardsCountsAndIconsInOrder() {
        var ladder = new Reason(22, "", "ladder", 2, List.of("$log", "oak_planks", "stick", "ladder"), List.of(2, 8, 14, 6));
        var door = new Reason(3, "木门", "oak_door", 6, List.of("$log", "oak_planks", "oak_door"), List.of(6, 24, 12));
        var names = Map.of("oak_log", "橡木原木", "oak_planks", "橡木木板", "stick", "木棍",
                "ladder", "梯子", "oak_door", "橡木门");
        var routes = StorageTooltip.routes(Map.of("$log", "oak_log"),
                Map.of("$log", List.of(ladder, door, ladder)), names::get);
        assertEquals(List.of(3,22), routes.stream().map(Route::slot).toList());
        assertEquals(List.of("木门","梯子"), routes.stream().map(Route::title).toList());
        assertEquals(List.of("oak_log", "oak_planks", "stick", "ladder"),
                routes.getLast().path().stream().map(Step::key).toList());
        assertEquals(List.of("橡木原木", "橡木木板", "木棍", "梯子"),
                routes.getLast().path().stream().map(Step::label).toList());
        assertEquals(List.of("2", "8", "14", "6"), routes.getLast().path().stream().map(Step::number).toList());
        var pages = StorageTooltip.layout(routes, StorageTooltipTest::width, 220, 160, "K");
        assertEquals(1, pages.size());
        var view = pages.getFirst();
        assertEquals("[K] 查看合成树", view.binding);
        assertEquals("", view.turn);
        assertEquals(List.of("6", "24", "12"), view.rows.getFirst().steps().stream().map(Step::number).toList());
    }

    @Test void translatedTitleAndPrivateProgressDoNotExposeInternalKeys() {
        String title = "advancements.story.mine_stone.title";
        var advancement = new Reason(11, title, "stone_pickaxe", 1, List.of("$pick0", "^custom:private_mining_goal"));
        var routes = StorageTooltip.routes(Map.of("$pick0", "wooden_pickaxe"),
                Map.of("$pick0", List.of(advancement)), key -> "木镐");
        String translated = Language.getInstance().getOrDefault(title);
        assertNotEquals(title, translated);
        assertEquals(new Route(11, translated, List.of(new Step("wooden_pickaxe", "木镐", 1),
                new Step("stone_pickaxe", translated, 0))), routes.getFirst());
        assertEquals("", routes.getFirst().path().getLast().number());
    }

    @Test void directItemsAndStarterGearDoNotInventACraftOrCardZero() {
        var pages = StorageTooltip.layout(List.of(new Route(1, "圆石", List.of(new Step("cobblestone", "圆石", 8))),
                new Route(0, "装备升级", List.of(new Step("iron_ingot", "铁锭", 2), new Step("iron_sword", "铁剑", 1)))),
                StorageTooltipTest::width, 256, 120, "");
        var page = pages.getFirst();
        assertTrue(page.rows.getFirst().direct());
        assertEquals("Bingo #1  ", page.rows.getFirst().badge());
        assertEquals("", page.rows.getLast().badge());
        assertEquals("", page.binding);
        assertEquals("1", page.rows.getLast().steps().getLast().number());
    }

    @Test void narrowPagesKeepAllStepsAndAllTwentyFiveCards() {
        var path = IntStream.range(1, 40).mapToObj(i -> new Step("id" + i, "材料" + i, i * 1000)).toList();
        var cards = IntStream.rangeClosed(1, 25).mapToObj(i -> new Route(i, "目标" + i,
                i == 1 ? path : path.subList(0, 2))).toList();
        var pages = StorageTooltip.layout(cards, StorageTooltipTest::width, 126, 114, "K");
        assertTrue(pages.size() > 1);
        for (var page : pages) {
            assertTrue(page.height <= 114);
            assertTrue(page.width <= 126);
            assertFalse(page.rows.getFirst().title().isEmpty());
            assertTrue(page.turn.contains("PgUp"));
            for (var row : page.rows) assertTrue(row.width() <= 126);
        }
        var all = pages.stream().flatMap(page -> page.rows.stream()).flatMap(row -> row.steps().stream()).toList();
        assertEquals(cards.stream().flatMap(c -> c.path().stream()).toList(), all);
        for (var route : cards)
            assertTrue(pages.stream().flatMap(page -> page.rows.stream()).anyMatch(r -> r.title().equals(route.title())));
    }

    @Test void noPageMayHideVanillaContents() {
        var cards = List.of(new Route(1, "圆石", List.of(new Step("cobblestone", "圆石", 8))));
        assertTrue(StorageTooltip.layout(cards, StorageTooltipTest::width, 126, 13, "").isEmpty());
        var tiny = StorageTooltip.layout(cards, StorageTooltipTest::width, 126, 39, "K");
        assertEquals(39, tiny.getFirst().height);
        assertEquals("", tiny.getFirst().binding);
    }
}
