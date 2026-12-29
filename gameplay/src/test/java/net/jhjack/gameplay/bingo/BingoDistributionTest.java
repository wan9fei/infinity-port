package net.jhjack.gameplay.bingo;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.jhjack.gameplay.GameplayConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import static org.junit.jupiter.api.Assertions.*;

class BingoDistributionTest {
    @Test void v8MigratesOnlyOnce(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("gameplay.json");
        var log = LoggerFactory.getLogger("test");
        Files.writeString(file, """
            {"configVersion":8, "bingo":{"filter":"+infinity_all_items +infinity_extra_goals -unobtainable",
             "itemDistribution":[1,4,3,2,15], "itemCountMax":7}}""");
        var migrated = GameplayConfig.load(file, log);
        assertEquals(10, migrated.configVersion);
        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, migrated.bingo.filter);
        assertArrayEquals(new int[]{1,5,0,1,1,2,15}, migrated.bingo.itemDistribution);
        assertEquals(7,migrated.bingo.itemCountMax);
        for (int[] counts : new int[][]{{1,4,3,0,2,0,15},{0,0,0,0,0,0,25},{20,0,0,0,1,4,0}}) {
            migrated.bingo.itemDistribution = counts;
            assertTrue(migrated.save(file,log));
            assertArrayEquals(counts,GameplayConfig.load(file, log).bingo.itemDistribution);
        }
    }

    @Test void fullProgressBankAndLimitedFallbackKeepStoredWeights() {
        var config = new GameplayConfig.Bingo();
        config.applyFilter = true;
        config.filter = GameplayConfig.DEFAULT_BINGO_FILTER;
        int[] defaults = {1,5,0,4,15};
        assertArrayEquals(defaults, BingoDistribution.counts(config, 7, true));
        assertEquals(25, BingoDistribution.capacity(true));
        assertEquals(12, BingoDistribution.capacity(false));
        config.itemDistribution = new int[]{0,0,0,25,0,0,0};
        assertArrayEquals(new int[]{0,0,0,25,0}, BingoDistribution.counts(config, 7, true));
        assertArrayEquals(new int[]{0,0,0,25,0,0,0}, config.itemDistribution);
        config.probabilityMode = true;
        config.slotWeights = new int[]{0,0,0,0,0,100,0};
        assertArrayEquals(new int[]{0,0,0,25,0}, BingoDistribution.counts(config, 7, true));
        assertArrayEquals(new int[]{0,0,0,12,13}, BingoDistribution.counts(config, 7, false));
        assertArrayEquals(new int[]{0,0,0,0,0,100,0}, config.slotWeights);
        config.filter = "+custom";
        assertArrayEquals(new int[]{0,0,0,25,0}, BingoDistribution.counts(config, 7, false));
    }

    @Test void catalogueMatchesEveryProgressTileAndItsChineseLabel() throws Exception {
        String base = "/data/infinity_bingo/yet-another-minecraft-bingo/";
        var tiers = resource(base + "tierlists/infinity_relay_goals.tierlist.json");
        var expected = new java.util.HashSet<String>();
        var goals = resource("/infinity/bingo_bac_goals.json").getAsJsonArray("goals");
        assertTrue(goals.size() >= 25, "A full progress board needs 25 unique tasks");
        for (var item : goals) {
            var goal = item.getAsJsonObject();
            String path = BingoDistribution.privateId(goal.get("id").getAsString()).getPath().substring("bac/".length());
            String key = "bac_" + path.replace('/', '_');
            assertTrue(expected.add("infinity_bingo:" + key));
            var tile = resource(base + "objectives/" + key + ".json");
            assertEquals("infinity_bingo:bac/" + path, tile.get("advancement").getAsString());
            var display = tile.getAsJsonObject("display");
            assertEquals(goal.get("icon"), display.get("item"));
            assertEquals(goal.get("name"), display.getAsJsonObject("name").get("text"));
            if (goal.has("details")) {
                var details = goal.getAsJsonArray("details");
                for (int i = 0; i < details.size(); i++) {
                    assertEquals(details.get(i), display.getAsJsonArray("lore").get(i).getAsJsonObject().get("text"));
                }
            }
        }
        for (var kill : resource(base+"tierlists/infinity_extra_goals.tierlist.json").getAsJsonArray("C")) {
            assertTrue(expected.add(kill.getAsString()));
        }
        assertEquals(164, expected.size());
        assertEquals(expected.size(), BingoDistribution.poolSize(true));
        var pairs = new java.util.HashSet<java.util.Set<String>>();
        for (var v : resource("/infinity/bingo_progress_conflicts.json").getAsJsonArray("pairs")) {
            var pair = v.getAsJsonArray();
            assertEquals(2, pair.size());
            var ids = java.util.Set.of(pair.get(0).getAsString(), pair.get(1).getAsString());
            assertTrue(expected.containsAll(ids));
            assertTrue(pairs.add(ids));
            for (String member : ids) {
                var blocked = new java.util.HashSet<String>();
                blocked.add(member);
                BingoDistribution.excludeConflicts(blocked, member);
                assertTrue(blocked.containsAll(ids));
            }
        }
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:bac_monsters_camouflage", "infinity_bingo:bac_monsters_spider_skeleton")));
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:bac_monsters_camouflage", "infinity_bingo:bac_monsters_ooh_baby")));
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:bac_weaponry_shield_luck", "infinity_bingo:bac_monsters_blast_shield")));
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:kill_enderman", "infinity_bingo:bac_adventure_slenderman")));
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:kill_spider", "infinity_bingo:bac_monsters_spider_skeleton")));
        assertTrue(pairs.contains(java.util.Set.of("infinity_bingo:kill_skeleton", "infinity_bingo:bac_monsters_camouflage")));
        for (var entry : tiers.getAsJsonArray("C")) {
            assertTrue(expected.remove(entry.getAsString()), entry.toString());
        }
        assertTrue(expected.isEmpty(), expected.toString());
    }

    @Test void allStructureVariantsUseTheCorrectDiscoveryFamily() throws Exception {
        var found = new java.util.HashSet<String>();
        var families = new java.util.HashSet<String>();
        for (var item : resource("/infinity/bingo_bac_goals.json").getAsJsonArray("goals")) {
            var goal = item.getAsJsonObject();
            if (!goal.has("structures")) continue;
            String id = goal.get("id").getAsString();
            assertTrue(families.add(id));
            for (var x : goal.getAsJsonArray("structures")) {
                assertTrue(found.add(x.getAsString()));
                assertEquals(BingoDistribution.privateId(id), BingoDistribution.structureGoal(x.getAsString()));
            }
        }
        assertEquals(52, found.size());
        assertEquals(22, families.size());
        assertEquals(BingoDistribution.structureGoal("village_savanna"), BingoDistribution.structureGoal("village_plains"));
        assertNotEquals(BingoDistribution.structureGoal("fortress"), BingoDistribution.structureGoal("stronghold"));
        assertNull(BingoDistribution.structureGoal("unknown"));
    }

    private static JsonObject resource(String path) throws java.io.IOException {
        try (var stream = BingoDistributionTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return com.google.gson.JsonParser.parseString(new String(stream.readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void staleVanillaDListCannotReintroduceCopperBlocksOrSeparateCompositeMembers() throws Exception {
        net.jhjack.gameplay.VanillaTestItems.bootstrap();
        var base = "/data/infinity_bingo/yet-another-minecraft-bingo/";
        var pool = new java.util.HashSet<String>();
        resource(base + "tierlists/infinity_all_items.tierlist.json").getAsJsonArray("D")
                .forEach(item -> pool.add(item.getAsString()));
        int copperBlocks = 0, copperMaterials = 0;
        for (var key : net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet()) {
            String id = key.toString();
            if (!id.contains("copper") && !id.endsWith("lightning_rod")) continue;
            if (id.equals("minecraft:copper_golem_spawn_egg")) {
                assertFalse(pool.contains(id), "Creative-only items stay outside the survival pool");
                assertFalse(BingoDistribution.allowedSingleItem(id));
                continue;
            }
            boolean block = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(key).orElseThrow()
                    instanceof net.minecraft.world.item.BlockItem;
            if (block) copperBlocks++;
            else copperMaterials++;
            assertEquals(!block, pool.contains(id), id);
            assertEquals(!block, BingoDistribution.allowedSingleItem(id), id);
            assertEquals(block, RetiredGoalGuard.isRetiredObjective(id), id);
        }
        assertEquals(124, copperBlocks); // 15×8 + ore, deepslate ore, raw copper block, torch
        assertEquals(15, copperMaterials); // equipment and crafting materials
        assertTrue(pool.stream().allMatch(BingoDistribution::allowedSingleItem));
        for (String old : java.util.List.of("minecraft:waxed_weathered_copper", "minecraft:exposed_copper_chest",
                "minecraft:dragon_egg", "minecraft:dragon_breath", "minecraft:heavy_core", "minecraft:mace",
                "minecraft:music_disc_cat", "minecraft:zombie_head", "minecraft:woodland_mansion_map"))
            assertFalse(BingoDistribution.allowedSingleItem(old), old);
        assertTrue(BingoDistribution.allowedSingleItem("custom:copper_trophy"));
        assertTrue(BingoDistribution.allowedSingleItem("infinity_bingo:copper_set_copper_chain"));
        assertEquals(8, resource(base + "objectives/copper_set_copper_chain.json").getAsJsonArray("objectives").size());
        assertTrue(resource(base + "objectives/copper_pair_4_0.json").getAsJsonArray("objectives")
                .toString().contains("minecraft:copper_torch"));
    }

    @Test void independentDrawsAreStableAndNotRoundedQuotas() {
        int[] weights = {4,20,0,4,4,8,60};
        int[] sums = new int[7];
        double sumSq = 0;
        for (int i = 0; i < 10000; i++) {
            int[] counts = BingoDistribution.sample(i, weights);
            assertEquals(25, Arrays.stream(counts).sum());
            assertArrayEquals(counts,BingoDistribution.sample(i,weights));
            assertEquals(0,counts[2]);
            sumSq += Math.pow(counts[1] - 5,2);
            for (int j=0;j<7;j++) sums[j]+=counts[j];
        }
        for (int j=0;j<7;j++) assertEquals(weights[j]*2500,sums[j],1000);
        assertEquals(4.0,sumSq/10000,0.2); // Binomial(25,0.2)
        for (int j=0;j<7;j++) {
            int[] single = new int[7]; single[j]=100;
            assertEquals(25,BingoDistribution.sample(99,single)[j]);
        }
        assertThrows(IllegalArgumentException.class,()->BingoDistribution.sample(8,new int[]{10,90,-1,1,0,0,0}));
    }

    @Test void migratesFiveTierSettingsWithoutMovingNonProgressSlots(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("gameplay.json");
        var log = LoggerFactory.getLogger("test");
        for (int c=0; c<=25; c++) {
            Files.writeString(file, """
                {"configVersion":9, "bingo":{"probabilityMode":true,
                 "itemDistribution":[0,0,0,%d,%d], "slotWeights":[0,0,0,%d,%d]}}"""
                 .formatted(c,25-c,c*4,100-c*4));
            var migrated = GameplayConfig.load(file,log).bingo;
            assertTrue(migrated.probabilityMode);
            assertArrayEquals(new int[]{0,0,0,c,25-c}, GameplayConfig.yambDistribution(migrated.itemDistribution));
            assertArrayEquals(new int[]{0,0,0,c,c,c*2,100-c*4}, migrated.slotWeights);
        }
    }

    @Test void splitQuotasEnforcedBeforeYambAndConflictsSurvive() throws Exception {
        String base = "/data/infinity_bingo/yet-another-minecraft-bingo/tierlists/";
        var all = new java.util.HashSet<String>();
        resource(base+"infinity_relay_goals.tierlist.json").getAsJsonArray("C")
                .forEach(element -> all.add(element.getAsString()));
        var c = new GameplayConfig.Bingo();
        var coverage = new java.util.HashSet<String>();
        for (int seed = 0; seed < 1200; seed++) {
            c.probabilityMode = seed % 2 != 0;
            var plan = BingoDistribution.plan(c, seed, true, java.util.Set.of());
            var open = new java.util.HashSet<>(all);
            open.removeAll(plan.excluded());
            coverage.addAll(open);
            int[] categories = BingoDistribution.categories(c,seed,true);
            assertArrayEquals(GameplayConfig.yambDistribution(categories),plan.tiers());
            int[] expected = Arrays.copyOfRange(categories,3,6);
            if (!c.probabilityMode) assertArrayEquals(new int[]{1,1,2},expected);
            int[] seen = new int[3];
            var blocked = new java.util.HashSet<String>();
            for (String id : open) {
                seen[BingoDistribution.progressCategory(id)-3]++;
                assertFalse(blocked.contains(id));
                BingoDistribution.excludeConflicts(blocked,id);
            }
            assertArrayEquals(expected,seen);
        }
        assertEquals(all, coverage);
        c.probabilityMode = true;
        c.slotWeights = new int[]{0,0,0,0,100,0,0};
        var omitted = java.util.Set.of("infinity_bingo:bac_structure_igloo");
        assertArrayEquals(new int[]{0,0,0,22,3},BingoDistribution.counts(c,5,true));
        var plan = BingoDistribution.plan(c,5,true,omitted);
        assertArrayEquals(new int[]{0,0,0,21,4},plan.tiers());
        assertTrue(plan.excluded().containsAll(omitted));
        assertArrayEquals(new int[]{0,0,0,0,100,0,0},c.slotWeights);
    }

    @Test void validateOnServerBeforeSaving() {
        var g=new Gson();
        var current=new GameplayConfig.Bingo();
        var o=g.fromJson(g.toJson(current),JsonObject.class);
        o.addProperty("revision",g.toJson(current).hashCode());
        o.addProperty("probabilityMode",true);
        var next=BingoSettingsService.parse(o.toString(),current);
        assertTrue(next.probabilityMode);
        assertFalse(current.probabilityMode);
        assertThrows(IllegalStateException.class,()->BingoSettingsService.parse(o.toString(),next));
        o.addProperty("allOfMinKinds",6);
        assertThrows(IllegalArgumentException.class,()->BingoSettingsService.parse(o.toString(),current));
        o.addProperty("allOfMinKinds",3);
        o.add("slotWeights",g.toJsonTree(new int[]{1,2,0,3,4}));
        assertThrows(IllegalArgumentException.class,()->BingoSettingsService.parse(o.toString(),current));
        o.add("slotWeights",g.toJsonTree(new int[]{0,0,0,0,0,100,0}));
        o.add("itemDistribution",g.toJsonTree(new int[]{1,4,6,12,3,0,0}));
        assertThrows(IllegalArgumentException.class,()->BingoSettingsService.parse(o.toString(),current));
    }
}
