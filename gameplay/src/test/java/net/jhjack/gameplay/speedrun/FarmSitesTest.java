package net.jhjack.gameplay.speedrun;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FarmSitesTest {
    @BeforeAll static void bootstrap() { VanillaTestItems.bootstrap(); }

    @Test void cropSurvivalInsteadOfRandomTickLightThreshold() {
        for (int i = 0; i <= 15; i++) assertEquals(i >= 8, FarmSites.lit(i));
    }

    @Test void soilDistinguishesPlantingOneHoeActionAndTwoHoeActions() {
        assertEquals(FarmSites.PLANT, FarmSites.soil(Blocks.FARMLAND.defaultBlockState()));
        for (var soil : List.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.DIRT_PATH,
                Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT))
            assertEquals(FarmSites.till(RunItems.block(soil)), FarmSites.soil(soil.defaultBlockState()));
        for (var other : List.of(Blocks.STONE, Blocks.PODZOL, Blocks.MOSS_BLOCK, Blocks.MYCELIUM))
            assertNull(FarmSites.soil(other.defaultBlockState()));
    }

    @Test void placedCropsAreHarvestableOnlyAtTheirOwnMaximumAge() {
        for (var block : List.of(Blocks.POTATOES, Blocks.CARROTS, Blocks.WHEAT, Blocks.BEETROOTS)) {
            String id = RunItems.block(block);
            var plant = (CropBlock) block;
            for (int age = 0; age <= plant.getMaxAge(); age++) {
                var state = plant.getStateForAge(age);
                boolean mature = age == plant.getMaxAge();
                assertEquals(mature, FarmSites.collect(state, true, id, Map.of()));
                assertTrue(FarmSites.collect(state, false, id, Map.of()));
                assertEquals(mature, FarmSites.collect(state, false, id, Map.of(FarmSites.harvest(id), BlockPos.ZERO)));
            }
        }
        assertFalse(FarmSites.collect(Blocks.DIRT.defaultBlockState(), true, "dirt", Map.of()));
    }

    @Test void onlyAddGuaranteedMatureVegetablePools() {
        for (var block : List.of(Blocks.POTATOES, Blocks.CARROTS, Blocks.WHEAT, Blocks.BEETROOTS)) {
            var plant = (CropBlock) block;
            String item = block == Blocks.POTATOES ? "potato" : block == Blocks.CARROTS ? "carrot"
                    : block == Blocks.WHEAT ? "wheat_seeds" : "beetroot_seeds";
            var base = new HarvestIndex.Drop(item, "", Map.of(), List.of());
            var extra = new HarvestIndex.Drop(item, "", Map.of("age", String.valueOf(plant.getMaxAge())), List.of());
            var drops = List.of(base, extra);
            var mature = plant.getStateForAge(plant.getMaxAge());
            assertEquals(1, FarmSites.minimum(plant.getStateForAge(0), base, drops));
            assertEquals(1, FarmSites.minimum(mature, base, List.of(base)));
            int count = block == Blocks.POTATOES || block == Blocks.CARROTS ? 2 : 1;
            for (var drop : drops) assertEquals(count, FarmSites.minimum(mature, drop, drops));
        }
    }

    @Test void dirtPlacementUsesTheActualSolidSupportAndSkipsWorkstations() {
        assertTrue(FarmSites.supportBlock(Blocks.STONE.defaultBlockState()));
        assertTrue(FarmSites.supportBlock(Blocks.GLASS.defaultBlockState()));
        for (var other : List.of(Blocks.WATER, Blocks.AIR, Blocks.BARRIER, Blocks.CRAFTING_TABLE, Blocks.CHEST,
                Blocks.SHULKER_BOX, Blocks.FURNACE, Blocks.RESPAWN_ANCHOR, Blocks.TNT))
            assertFalse(FarmSites.supportBlock(other.defaultBlockState()));
        assertEquals("", FarmSites.support(Map.of()));
        assertEquals("", FarmSites.support(Map.of(FarmSites.PLACE, BlockPos.ZERO, "$farm/place/stone", BlockPos.ZERO.above())));
        assertEquals("stone", FarmSites.support(Map.of(FarmSites.PLACE, BlockPos.ZERO, "$farm/place/stone", BlockPos.ZERO)));
    }
}
