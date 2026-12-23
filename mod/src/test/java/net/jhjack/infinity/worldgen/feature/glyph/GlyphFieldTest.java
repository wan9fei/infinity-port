package net.jhjack.infinity.worldgen.feature.glyph;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GlyphFieldTest {
    private static final BlockPos ORIGIN = new BlockPos(-17, -64, 30);

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static CharFeature field(char glyph, int orientation, int density) {
        // Air providers used to render invisible glyphs.
        var draw = new CharFeature(new ShapeMaterial.Constant(Blocks.AIR.defaultBlockState()), glyph, orientation);
        for (int biome = 0; biome < 100; biome++) {
            var bound = draw.forBiome(biome);
            if (bound.density() == density) return bound;
        }
        throw new AssertionError("No biome with requested density");
    }

    private static WorldGenLevel fieldLevel(int biome, int ceiling, boolean blocked, Map<BlockPos, BlockState> ink) {
        var owner = Holder.Reference.createStandAlone(new HolderOwner<>() {}, RandomBiomeRegistry.keyFor(biome));
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMinY" -> -64;
                    case "getMaxY" -> 127;
                    case "getHeight" -> ceiling < 128 ? 128 : 64;
                    case "getBiome" -> owner;
                    case "getBlockState" -> {
                        int y = ((BlockPos) args[0]).getY();
                        yield (blocked ? Blocks.CHEST : y < 64 || y >= ceiling ? Blocks.STONE : Blocks.AIR)
                                .defaultBlockState();
                    }
                    case "setBlock" -> {
                        BlockPos point = ((BlockPos) args[0]).immutable();
                        assertEquals(ORIGIN.getX() >> 4, point.getX() >> 4);
                        assertEquals(ORIGIN.getZ() >> 4, point.getZ() >> 4);
                        assertTrue(point.getY() >= 64 && point.getY() < ceiling);
                        assertEquals(Block.UPDATE_CLIENTS, args[2]);
                        var state = (BlockState) args[1];
                        assertFalse(state.isAir());
                        assertNull(ink.put(point, state));
                        yield true;
                    }
                    default -> throw new AssertionError(method.getName());
                });
    }

    @Test void denseStandingEightsKeepEveryPixelAndRestOnTerrainEvenUnderRoofs() {
        for (int orientation = 0; orientation < 4; orientation++) {
            var field = field('8', orientation, 3);
            for (int ceiling : new int[]{128, 120}) {
                var ink = new HashMap<BlockPos, BlockState>();
                assertTrue(field.place(fieldLevel(field.biomeId(), ceiling, false, ink), null, RandomSource.create(9), ORIGIN));
                assertEquals(4 * 17, ink.size());
                assertEquals(64, ink.keySet().stream().mapToInt(BlockPos::getY).min().orElseThrow());
                assertEquals(70, ink.keySet().stream().mapToInt(BlockPos::getY).max().orElseThrow());
            }
        }
    }

    @Test void sparseHorizontalBetaFloatsInAnUnbrokenPlane() {
        for (int orientation = 4; orientation < 8; orientation++) {
            var field = field('β', orientation, 1);
            var ink = new HashMap<BlockPos, BlockState>();
            var level = fieldLevel(field.biomeId(), 128, false, ink);
            var random = RandomSource.create(456);
            int placed = 0;
            for (int i = 0; i < 200; i++) {
                ink.clear();
                if (!field.place(level, null, random, ORIGIN)) continue;
                placed++;
                assertEquals(26, ink.size());
                assertEquals(1, ink.keySet().stream().mapToInt(BlockPos::getY).distinct().count());
                assertTrue(ink.keySet().iterator().next().getY() >= 74);
            }
            assertTrue(placed >= 20 && placed <= 60);
        }
    }

    @Test void noWritesIntoForeignBiomesOrExistingGeometry() {
        var field = field('8', 0, 2);
        var ink = new HashMap<BlockPos, BlockState>();
        assertFalse(field.place(fieldLevel(-1, 128, false, ink), null, RandomSource.create(1), ORIGIN));
        assertFalse(field.place(fieldLevel(field.biomeId(), 128, true, ink), null, RandomSource.create(1), ORIGIN));
        assertTrue(ink.isEmpty());
    }

    @Test void fontOrderMatchesFileAndScenicDrawsExcludeFaintMarks() {
        assertEquals('¡', CharFeature.glyphKeys().getFirst().charValue());
        var random = RandomSource.create(42);
        var material = new ShapeMaterial.Constant(Blocks.STONE.defaultBlockState());
        int eights = 0, betas = 0;
        for (int i = 0; i < 10000; i++) {
            char c = CharFeature.scenic(material, random).glyph();
            assertTrue(GlyphField.legible(CharFeature.bitmap(c)));
            if (c == '8') eights++;
            if (c == 'β') betas++;
        }
        assertTrue(eights >= 100 && betas >= 100);
    }
}
