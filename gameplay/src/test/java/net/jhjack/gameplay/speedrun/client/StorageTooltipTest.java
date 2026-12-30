package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.jhjack.gameplay.speedrun.client.StorageTooltip.Route;
import net.minecraft.client.StringSplitter;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageTooltipTest {
    private static final StringSplitter FONT = new StringSplitter((c, style) -> c < 128 ? 5 : 9);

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

    @Test void oneMaterialKeepsEachCardsCountAndOrderedPath() {
        var ladder = new Reason(22, "", "ladder", 2, List.of("$log", "oak_planks", "stick", "ladder"));
        var door = new Reason(3, "木门", "oak_door", 6, List.of("$log", "oak_planks", "oak_door"));
        var names = Map.of("oak_log", "橡木原木", "oak_planks", "橡木木板", "stick", "木棍",
                "ladder", "梯子", "oak_door", "橡木门");
        var routes = StorageTooltip.routes(Map.of("$log", "oak_log"),
                Map.of("$log", List.of(ladder, door, ladder)), names::get);
        assertEquals(List.of(new Route(3, "木门", 6, List.of("橡木原木", "橡木木板", "橡木门")),
                new Route(22, "梯子", 2, List.of("橡木原木", "橡木木板", "木棍", "梯子"))), routes);
        var pages = StorageTooltip.layout(routes, FONT, 256, 4);
        assertEquals(1, pages.size());
        assertEquals(List.of("Bingo #3  木门", "所需 ×6  橡木原木 → 橡木木板 → 橡木门",
                        "Bingo #22  梯子", "所需 ×2  橡木原木 → 橡木木板 → 木棍 → 梯子"),
                pages.getFirst().stream().map(Component::getString).toList());
    }

    @Test void translatedTitleAndPrivateProgressDoNotExposeInternalKeys() {
        String title = "advancements.story.mine_stone.title";
        var advancement = new Reason(11, title, "stone_pickaxe", 1,
                List.of("$pick0", "^custom:private_mining_goal"));
        var routes = StorageTooltip.routes(Map.of("$pick0", "wooden_pickaxe"),
                Map.of("$pick0", List.of(advancement)), key -> "木镐");
        String translated = Language.getInstance().getOrDefault(title);
        assertNotEquals(title, translated);
        assertEquals(new Route(11, translated, 1, List.of("木镐", translated)), routes.getFirst());
    }

    @Test void directItemsAndStarterGearDoNotInventACraftOrCardZero() {
        var lines = StorageTooltip.layout(List.of(new Route(1, "圆石", 8, List.of("圆石")),
                new Route(0, "装备升级", 2, List.of("铁锭", "铁剑"))), FONT, 256, 10).getFirst();
        assertEquals(List.of("Bingo #1  圆石", "所需 ×8  圆石 · 直接收集", "装备升级", "所需 ×2  铁锭 → 铁剑"),
                lines.stream().map(Component::getString).toList());
    }

    @Test void narrowPagesKeepAllStepsAndAllTwentyFiveCards() {
        var path = IntStream.range(1, 40).mapToObj(i -> "材料" + i).toList();
        var cards = IntStream.rangeClosed(1, 25).mapToObj(i -> new Route(i, "目标", i,
                i == 1 ? path : List.of("材料", "目标"))).toList();
        var pages = StorageTooltip.layout(cards, FONT, 110, 5);
        assertTrue(pages.size() > 1);
        for (var page : pages) {
            assertTrue(page.size() <= 5);
            assertTrue(page.getLast().getString().contains("PgUp"));
            for (var line : page) assertTrue(FONT.stringWidth(line) <= 110, line.getString());
        }
        String all = pages.stream().flatMap(page -> page.subList(0, page.size() - 1).stream())
                .map(Component::getString).collect(Collectors.joining()).replace(" ", "");
        assertTrue(all.contains(String.join("→", path)));
        for (int i = 1; i <= 25; i++) assertTrue(all.contains("Bingo#" + i + "目标所需×" + i));
    }
}
