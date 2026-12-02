package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 玻璃地形与 Shapes 生成策略单测：
 * <ol>
 *   <li>纯色玻璃方块（glass / *_stained_glass / tinted_glass）可保留用于地形、地表与形状；</li>
 *   <li>普通/非条纹玻璃板与花盆、箱子等仍回退为不透明整块；</li>
 *   <li>客户端实测条纹玻璃/玻璃板 Shapes 帧率远高于 30 FPS 后，{@code Rainbow} 彩色条纹玻璃与
 *       彩色条纹玻璃板在对应群系 Shapes 中保留原方块，条纹地毯等非玻璃类仍回退。</li>
 * </ol>
 */
class GlassGenerationPolicyTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("terrainOrGlassFallback keeps 1x1x1 glass cubes and still replaces panes/models")
    void pureGlassCubesAreKeptForTerrainAndSurfacesWhilePanesRemainBlocked() {
        for (Block glass : new Block[] {
                Blocks.GLASS, Blocks.STAINED_GLASS.white(), Blocks.STAINED_GLASS.magenta(), Blocks.TINTED_GLASS
        }) {
            BlockState state = glass.defaultBlockState();
            assertTrue(ShapeMaterial.isSolidGlassCube(state));
            assertSame(state, ShapeMaterial.terrainOrGlassFallback(state),
                    "pure-colour glass terrain/surface block must be preserved: " + glass);
        }

        for (Block blocked : new Block[] {
                Blocks.GLASS_PANE, Blocks.STAINED_GLASS_PANE.red(), Blocks.FLOWER_POT, Blocks.BELL
        }) {
            BlockState state = blocked.defaultBlockState();
            assertFalse(ShapeMaterial.isSolidGlassCube(state));
            BlockState fallback = ShapeMaterial.terrainOrGlassFallback(state);
            assertNotEquals(blocked, fallback.getBlock(),
                    "non-cube pane/model must still fall back: " + blocked);
            assertTrue(fallback.canOcclude());
        }
    }

    @Test
    @DisplayName("shapeOptimizeFallback preserves rainbow stained glass and stained glass panes")
    void stripedRainbowGlassAndPaneShapesArePreservedWhileRainbowCarpetsFallBack() {
        List<BlockState> stainedGlass = ColoredBlocks.STAINED_GLASS.stream()
                .map(Block::defaultBlockState).toList();
        ShapeMaterial rainbowGlass = ShapeMaterial.rainbow(stainedGlass);
        for (BlockState state : stainedGlass) {
            assertSame(state, ShapeMaterial.shapeOptimizeFallback(rainbowGlass, state));
        }

        List<BlockState> stainedPanes = ColoredBlocks.STAINED_GLASS_PANES.stream()
                .map(Block::defaultBlockState).toList();
        ShapeMaterial rainbowPanes = ShapeMaterial.rainbow(stainedPanes);
        for (BlockState state : stainedPanes) {
            assertSame(state, ShapeMaterial.shapeOptimizeFallback(rainbowPanes, state));
        }

        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        ShapeMaterial stairsMat = ShapeMaterial.constant(stairs);
        BlockState mappedStairs = ShapeMaterial.shapeOptimizeFallback(stairsMat, stairs);
        assertNotEquals(Blocks.OAK_STAIRS, mappedStairs.getBlock(),
                "non-glass model-heavy shapes must still fall back to opaque cubes");
        assertTrue(mappedStairs.canOcclude());

        ShapeMaterial singleGlass = ShapeMaterial.constant(Blocks.STAINED_GLASS.lime().defaultBlockState());
        assertEquals(Blocks.STAINED_GLASS.lime(),
                ShapeMaterial.shapeOptimizeFallback(singleGlass, singleGlass.states().get(0)).getBlock());

        ShapeMaterial singlePane = ShapeMaterial.constant(Blocks.GLASS_PANE.defaultBlockState());
        assertNotEquals(Blocks.GLASS_PANE,
                ShapeMaterial.shapeOptimizeFallback(singlePane, singlePane.states().get(0)).getBlock());
    }

    @Test
    @DisplayName("random dimension biome plans naturally draw both rainbow stained glass and pane shapes")
    void randomBiomePlansContainBothStripedStainedGlassAndStripedPaneShapes() {
        int foundGlassBiomeShapes = 0;
        int foundPaneBiomeShapes = 0;
        RandomSource dummy = RandomSource.create(1L);
        BlockPos samplePos = new BlockPos(1, 2, 3);

        for (int oldBiomeId = 0; oldBiomeId < 400; oldBiomeId++) {
            for (var placedFeature : RandomFeatureFactory.featuresFor(oldBiomeId)) {
                var feature = placedFeature.feature().value();
                if (feature instanceof ShapeFeature shape
                        && shape.material() instanceof ShapeMaterial.Rainbow rainbow) {
                    BlockState raw = rainbow.stateAt(dummy, samplePos);
                    BlockState placed = ShapeMaterial.shapeOptimizeFallback(rainbow, raw);
                    if (placed.getBlock() instanceof StainedGlassBlock) {
                        foundGlassBiomeShapes++;
                    } else if (placed.getBlock() instanceof StainedGlassPaneBlock) {
                        foundPaneBiomeShapes++;
                    }
                }
            }
        }
        assertTrue(foundGlassBiomeShapes > 0, "expected biome plans with rainbow stained glass shapes");
        assertTrue(foundPaneBiomeShapes > 0, "expected biome plans with rainbow stained glass pane shapes");
    }
}
