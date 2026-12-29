package net.jhjack.gameplay.speedrun;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayConfig.SpeedrunOptions;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunPlanner.Point;
import net.jhjack.gameplay.speedrun.RunPlanner.View;
import net.jhjack.gameplay.speedrun.SpeedWire.*;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class SpeedrunOptionsTest {
    @Test void fullCraftUsesItsOwnBooleanChannel() {
        assertNotEquals(CollectPreference.TYPE, FullCraftPreference.TYPE);
        assertNotEquals(UpgradePreference.TYPE, FullCraftPreference.TYPE);
        var buffer = Unpooled.buffer();
        try {
            for (boolean enabled : new boolean[]{true, false}) {
                var packet = new FullCraftPreference(enabled);
                assertEquals(FullCraftPreference.TYPE, packet.type());
                FullCraftPreference.CODEC.encode(buffer, packet);
                assertEquals(1, buffer.readableBytes());
                assertEquals(packet, FullCraftPreference.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            }
        } finally {
            buffer.release();
        }
    }

    private static Frame frame(boolean restricted) {
        var current = new Step(3, "beef", Action.PICK_UP, "beef", "beef", 1, "", true, 1, 2, 5, 42);
        var tile = new Tile(3, "Beef", "beef", 1, List.of(current), List.of());
        return new Frame(32, 0, current, "Beef", List.of(tile), Map.of("iron_pickaxe", 1),
                1 << 24, restricted, 5, false, 2);
    }

    @Test void summaryReusesOnlyMaterialsAndKeepsTheLastCell() {
        var f = frame(false);
        var json = new Gson().toJson(f.summary(true));
        assertFalse(json.contains("iron_pickaxe"));
        var restored = new Gson().fromJson(json, Frame.class).restored(f);
        assertEquals(f.summary(false), restored);
        assertEquals(42, restored.current().entityId());
        assertTrue(restored.disabled(25));
        assertFalse(restored.disabled(1));
        assertFalse(restored.disabled(0));
        assertFalse(restored.disabled(26));
        assertTrue(restored.enhanced());
    }

    @Test void sharedSlotsTravelWithTheHintEvenWhenUsefulItemsAreReused() {
        var single = frame(false);
        var shared = new Frame(33, 0, single.current(), "Beef", single.tiles(), single.useful(), 2,
                false, 0, false, 2, 1 | 2 | 1 << 24, "beef");
        var gson = new Gson();
        var summary = gson.fromJson(gson.toJson(shared.summary(true)), Frame.class).restored(single);
        assertTrue(summary.tiles().isEmpty());
        assertEquals("beef", summary.icon());
        for (int slot = 0; slot <= 26; slot++)
            assertEquals(slot == 1 || slot == 3 || slot == 25, summary.highlightsSlot(slot));
        var changed = single.summary(true).restored(summary);
        assertEquals(1 << 2, changed.relatedSlots());
        assertEquals("", changed.icon());
        var restricted = new Frame(34, 0, shared.current(), "Beef", shared.tiles(), shared.useful(), 0,
                true, 0, false, 2, -1, "beef");
        assertEquals(0, restricted.relatedSlots());
        assertEquals("", restricted.icon());
        assertEquals(0, Frame.EMPTY.relatedSlots());
    }

    @Test void oldServerStillMarksOnlyTheOwnerAndStarterNeverMarksACard() {
        var gson = new Gson();
        var old = gson.toJsonTree(frame(false)).getAsJsonObject();
        old.remove("relatedSlots");
        old.remove("icon");
        var frame = gson.fromJson(old, Frame.class);
        assertEquals(1 << 2, frame.relatedSlots());
        assertEquals("", frame.icon());
        var starter = new Step(0, "wooden_pickaxe", Action.COLLECT, "oak_log", "oak_log", 3, "", true, 0, 1, 2);
        var start = new Frame(34, 0, starter, "", List.of(), Map.of(), 0, false, 0, false, 2, -1, "");
        assertEquals(0, start.relatedSlots());
    }

    @Test void restrictedNeverSendsMenuMaterialsOrSoundAndSuppressesOldOutlines() {
        var f = frame(true).summary(true).restored(frame(false));
        assertTrue(f.restricted());
        assertTrue(f.tiles().isEmpty());
        assertTrue(f.useful().isEmpty());
        assertEquals(0, f.disabled());
        assertFalse(new Gson().toJson(f).contains("sounds"));
        assertFalse(f.enhanced());
        assertFalse(f.legacy().current().located());
        assertEquals(0, f.legacy().current().entityId());
        assertEquals(Action.PICK_UP, f.legacy().current().action());
    }

    @Test void settingsSurviveUpdateAndRestart(@TempDir Path root) throws Exception {
        var path = root.resolve("infinity-gameplay.json");
        Files.writeString(path, """
                {"speedrun":true, "speedrunOptions":{"sounds":true,"upgrades":true}}
                """);
        var logger = LoggerFactory.getLogger("options");
        var cfg = GameplayConfig.load(path, logger);
        assertTrue(cfg.speedrun);
        assertEquals(new SpeedrunOptions(false, false), cfg.speedrunOptions);
        cfg.speedrunOptions = new SpeedrunOptions(true, false);
        assertTrue(cfg.save(path, logger));
        assertFalse(Files.readString(path).contains("\"upgrades\""));
        assertFalse(Files.readString(path).contains("\"sounds\""));
        assertFalse(Files.readString(path).contains("\"fullCraft\""));
        assertEquals(cfg.speedrunOptions, GameplayConfig.load(path, logger).speedrunOptions);
    }

    @Test void upgradesNeedAccessibleSourcesAndNeverDowngrade() {
        var origin = BlockPos.ZERO;
        var nearby = Map.of("iron_block", List.of(new Point(origin,"iron_block",Action.MINE,"$pick2",1)),
                "$log", List.of(new Point(origin,"oak_log",Action.COLLECT,"",1)));
        var pick = List.of("pickaxe");
        assertEquals("wooden_pickaxe", UpgradePlan.candidates(new View(Map.of(), nearby, Map.of(), origin), pick, null).getFirst());
        var stone = new View(Map.of("stone_pickaxe",1,"$pick2",1), nearby, Map.of(), origin);
        assertEquals("iron_pickaxe", UpgradePlan.candidates(stone, pick, null).getFirst());
        var diamond = new View(Map.of("diamond_pickaxe",1,"$pick2",1), nearby, Map.of(), origin);
        assertTrue(UpgradePlan.candidates(diamond, pick, null).isEmpty());
        assertEquals("iron_chestplate", UpgradePlan.candidates(diamond, List.of("chestplate"), null).getFirst());
    }

    @Test void netheriteUpgradeNeedsTemplateAndBase() {
        var pick = List.of("pickaxe");
        var base = Map.of("diamond_pickaxe",1,"netherite_block",1);
        assertTrue(UpgradePlan.candidates(new View(base,Map.of(),Map.of(),BlockPos.ZERO),pick,null).isEmpty());
        var ready = Map.of("diamond_pickaxe",1,"netherite_block",1,"netherite_upgrade_smithing_template",1);
        assertEquals("netherite_pickaxe", UpgradePlan.candidates(new View(ready,Map.of(),Map.of(),BlockPos.ZERO),pick,null).getFirst());
    }

    @Test void idleSkipsAnUnobtainableDiamondChestplate() {
        var inventory = Map.of("diamond_pickaxe",1,"diamond",1,"iron_ingot",8,"crafting_table",1);
        var scene = new View(inventory, Map.of(), Map.of(), BlockPos.ZERO);
        assertEquals(List.of("iron_chestplate"), UpgradePlan.candidates(scene, List.of("chestplate"), null));
    }
}
