package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.worldgen.loot.SingleItemPool;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MegastructureLightsTest {
    @BeforeAll
    static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void oneLightPerSurvivalBlockIncludingLitAndCompositeStates() {
        var survival = new HashSet<>(SingleItemPool.bundledTokens());
        var expected = new HashSet<Block>();
        for (Block block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getNamespace().equals("minecraft")) continue;
            if (!survival.contains(id.toString()) && !id.getPath().endsWith("candle_cake")
                    && block != Blocks.CAVE_VINES && block != Blocks.LAVA_CAULDRON) continue;
            if (block.getStateDefinition().getPossibleStates().stream().anyMatch(s -> s.getLightEmission() > 0)) {
                expected.add(block);
            }
        }
        assertEquals(94, expected.size());
        for (var state : MegastructureLights.states()) {
            assertTrue(expected.remove(state.getBlock()), state::toString);
            assertTrue(state.getLightEmission() > 0, state::toString);
            int peak = state.getBlock().getStateDefinition().getPossibleStates().stream()
                    .mapToInt(BlockState::getLightEmission).max().orElseThrow();
            assertEquals(peak, state.getLightEmission(), state::toString);
            assertEquals(state.is(Blocks.SEA_PICKLE), !state.getFluidState().isEmpty(), state::toString);
            if (state.getBlock() instanceof CopperBulbBlock) {
                assertFalse(state.getValue(BlockStateProperties.POWERED));
            }
            if (state.is(Blocks.GLOW_LICHEN)) assertTrue(state.getValue(BlockStateProperties.DOWN));
            if (state.is(Blocks.CAVE_VINES)) assertFalse(state.isRandomlyTicking());
        }
        assertTrue(expected.isEmpty(), expected::toString);
    }

    @Test
    void backupsAreSolidAndRequireNoFuelSupportOrBlockEntity() {
        var all = Set.of(MegastructureLights.states());
        var stable = Set.of(MegastructureLights.stableStates());
        assertEquals(16, stable.size());
        assertTrue(all.containsAll(stable));
        for (var state : stable) {
            assertFalse(state.hasBlockEntity());
            assertTrue(state.getFluidState().isEmpty());
            assertTrue(state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            assertFalse(state.is(Blocks.RESPAWN_ANCHOR) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.REDSTONE_LAMP) || state.is(Blocks.DRAGON_EGG));
            if (!(state.getBlock() instanceof CopperBulbBlock)) {
                assertTrue(state.getBlock().defaultBlockState().getLightEmission() > 0);
            }
        }
    }
}
