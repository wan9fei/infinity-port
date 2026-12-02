package net.jhjack.infinity.worldgen.random.palette;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.FeaturePalette;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.HugeBrownMushroomFeature;
import net.minecraft.world.level.levelgen.feature.HugeRedMushroomFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies huge mushroom features (palette indices 34 and 35):
 * <ol>
 *   <li>their ground predicate allows floating generation (no solid floor required);</li>
 *   <li>both cap and stem materials are drawn from random blocks rather than hard-coded mushroom
 *       blocks;</li>
 *   <li>drawn materials still obey {@code bulkState()} safety (no block entities).</li>
 * </ol>
 */
class HugeMushroomFeatureTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void hugeMushroomsAllowFloatingAndRandomCapStemMaterials() {
        Set<Block> redCaps = new HashSet<>();
        Set<Block> redStems = new HashSet<>();
        Set<Block> brownCaps = new HashSet<>();
        Set<Block> brownStems = new HashSet<>();

        for (int seed = 0; seed < 32; seed++) {
            HugeRedMushroomFeature red = assertInstanceOf(HugeRedMushroomFeature.class,
                    FeaturePalette.create(34, new DrawContext(RandomSource.create(1000L + seed), 1, 0))
                            .feature().value());
            assertTrue(red.canPlaceOn().test(null, BlockPos.ZERO),
                    "huge_red_mushroom must accept air below so it can float");
            BlockState redCap = extractState(red.capProvider().value());
            BlockState redStem = extractState(red.stemProvider().value());
            assertFalse(redCap.hasBlockEntity(), "cap must not carry a block entity: " + redCap);
            assertFalse(redStem.hasBlockEntity(), "stem must not carry a block entity: " + redStem);
            redCaps.add(redCap.getBlock());
            redStems.add(redStem.getBlock());

            HugeBrownMushroomFeature brown = assertInstanceOf(HugeBrownMushroomFeature.class,
                    FeaturePalette.create(35, new DrawContext(RandomSource.create(2000L + seed), 1, 0))
                            .feature().value());
            assertTrue(brown.canPlaceOn().test(null, BlockPos.ZERO),
                    "huge_brown_mushroom must accept air below so it can float");
            BlockState brownCap = extractState(brown.capProvider().value());
            BlockState brownStem = extractState(brown.stemProvider().value());
            assertFalse(brownCap.hasBlockEntity(), "cap must not carry a block entity: " + brownCap);
            assertFalse(brownStem.hasBlockEntity(), "stem must not carry a block entity: " + brownStem);
            brownCaps.add(brownCap.getBlock());
            brownStems.add(brownStem.getBlock());
        }

        assertTrue(redCaps.size() >= 10, "expected varied red mushroom caps, got " + redCaps);
        assertTrue(redStems.size() >= 10, "expected varied red mushroom stems, got " + redStems);
        assertTrue(brownCaps.size() >= 10, "expected varied brown mushroom caps, got " + brownCaps);
        assertTrue(brownStems.size() >= 10, "expected varied brown mushroom stems, got " + brownStems);

        assertFalse(redCaps.equals(Set.of(Blocks.RED_MUSHROOM_BLOCK)),
                "red mushroom caps must not stay hardcoded");
        assertFalse(brownCaps.equals(Set.of(Blocks.BROWN_MUSHROOM_BLOCK)),
                "brown mushroom caps must not stay hardcoded");
        assertFalse(redStems.equals(Set.of(Blocks.MUSHROOM_STEM)),
                "mushroom stems must not stay hardcoded");
    }

    private static BlockState extractState(Object provider) {
        SimpleStateProvider simple = assertInstanceOf(SimpleStateProvider.class, provider);
        return simple.state();
    }
}
