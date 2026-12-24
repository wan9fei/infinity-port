package net.jhjack.gameplay.speedrun;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HarvestIndexTest {
    private static List<HarvestIndex.Drop> parse(String data) {
        return HarvestIndex.parse(JsonParser.parseString(data).getAsJsonObject());
    }

    @Test void oreAndMaterialAreMutuallyExclusiveAndIgnoreFortune() {
        var drops = parse("""
                {"pools":[{"entries":[{"type":"minecraft:alternatives","children":[
                  {"type":"minecraft:item","condition":"minecraft:tool/can_silk_touch","name":"minecraft:redstone_ore"},
                  {"type":"minecraft:item","name":"minecraft:redstone","modifier":[
                     {"type":"minecraft:set_count","count":{"type":"minecraft:uniform","min":4,"max":5}},
                     {"type":"minecraft:apply_bonus","enchantment":"minecraft:fortune"}]}
                ]}]}]}
                """);
        assertEquals(2, drops.size());
        assertEquals(Routes.SILK, drops.getFirst().tool());
        assertEquals("$plain", drops.getLast().tool());
        assertEquals(4, drops.getLast().amounts().getFirst().minimum());
    }

    @Test void poolConditionsApplyToChildrenAndRareDropsAreExcluded() {
        var drops = parse("""
                {"pools":[
                  {"condition":"minecraft:tool/can_silk_touch","entries":[{"type":"minecraft:item","name":"minecraft:dead_horn_coral_fan"}]},
                  {"condition":{"type":"minecraft:random_chance","chance":0.01},"entries":[{"type":"minecraft:item","name":"minecraft:diamond"}]},
                  {"entries":[{"type":"minecraft:item","name":"minecraft:oak_leaves",
                    "condition":{"type":"minecraft:any_of","terms":["minecraft:tool/can_shear","minecraft:tool/can_silk_touch"]}}]}
                ]}
                """);
        assertEquals(2, drops.size());
        assertEquals(Routes.SILK, drops.getFirst().tool());
        assertEquals("$shear_or_silk", drops.getLast().tool());
    }

    @Test void stateFiltersAndStackCountsAreNotUnconditional() {
        var drops = parse("""
                {"pools":[{"entries":[
                  {"type":"minecraft:item","name":"minecraft:wheat","condition":{"type":"minecraft:match_block","state":{"age":"7"}}},
                  {"type":"minecraft:item","name":"minecraft:sea_pickle","modifier":[
                    {"type":"minecraft:set_count","count":4,"condition":{"type":"minecraft:match_block","state":{"pickles":"4"}}}]}
                ]}]}
                """);
        assertEquals(Map.of("age", "7"), drops.getFirst().properties());
        var amount = drops.getLast().amounts().getFirst();
        assertEquals(Map.of("pickles", "4"), amount.properties());
        assertEquals(4, amount.minimum());
    }
}

