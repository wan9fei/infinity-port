package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.worldgen.feature.PortHugeFungusFeature.Cell;
import net.jhjack.infinity.worldgen.feature.PortHugeFungusFeature.Kind;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure shape math of {@link PortHugeFungusFeature}.
 *
 * <p>Placing a feature needs a live {@code WorldGenLevel}, which a headless unit test cannot build,
 * so {@link PortHugeFungusFeature#layout(int, int, boolean)} is deliberately a pure function and is
 * tested exhaustively over its whole input space here: every legal (stem height, cap radius,
 * variant) triple, every cell within a bounded box, exactly one stem per stem layer, and no cell can
 * reach a second neighbouring chunk.
 */
class PortHugeFungusFeatureTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // The RNG ranges
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("stem height is vanilla's 4..13 and cap radius is 2..4")
    void drawnRangesAreTheReviewedOnes() {
        RandomSource random = RandomSource.create(0x5EED_1234L);
        Set<Integer> heights = new HashSet<>();
        Set<Integer> radii = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            int height = PortHugeFungusFeature.stemHeight(random);
            assertTrue(height >= PortHugeFungusFeature.MIN_STEM_HEIGHT
                            && height <= PortHugeFungusFeature.MAX_STEM_HEIGHT,
                    "stem height out of range: " + height);
            heights.add(height);

            int radius = PortHugeFungusFeature.capRadius(random);
            assertTrue(radius >= PortHugeFungusFeature.MIN_CAP_RADIUS
                            && radius <= PortHugeFungusFeature.MAX_CAP_RADIUS,
                    "cap radius out of range: " + radius);
            radii.add(radius);
        }
        // Both ends of both ranges must be reachable, otherwise the constants are a lie.
        assertEquals(Set.of(4, 5, 6, 7, 8, 9, 10, 11, 12, 13), heights);
        assertEquals(Set.of(2, 3, 4), radii);
    }

    // ---------------------------------------------------------------------------------------
    // The layout
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("every layout is one 1x1 stem plus a bounded cap and decor, with no duplicates")
    void layoutIsBoundedAndDeduplicated() {
        for (int height = PortHugeFungusFeature.MIN_STEM_HEIGHT;
                height <= PortHugeFungusFeature.MAX_STEM_HEIGHT; height++) {
            for (int radius = PortHugeFungusFeature.MIN_CAP_RADIUS;
                    radius <= PortHugeFungusFeature.MAX_CAP_RADIUS; radius++) {
                for (boolean warped : new boolean[] {false, true}) {
                    String label = "height=" + height + " radius=" + radius + " warped=" + warped;
                    List<Cell> cells = PortHugeFungusFeature.layout(height, radius, warped);
                    assertTrue(cells.size() > 1, label + " produced no tree");

                    Set<BlockOffset> seen = new HashSet<>();
                    int stems = 0;
                    int hats = 0;
                    int decors = 0;
                    int maxDy = 0;
                    for (Cell cell : cells) {
                        // Horizontal reach is the cap radius: never more than four blocks, so the
                        // feature cannot even reach the next chunk, let alone a two-chunk radius.
                        assertTrue(Math.abs(cell.dx()) <= radius,
                                label + " has dx=" + cell.dx());
                        assertTrue(Math.abs(cell.dz()) <= radius,
                                label + " has dz=" + cell.dz());
                        assertTrue(cell.dy() >= 0, label + " has a block below the base");
                        assertTrue(cell.dy() <= height + PortHugeFungusFeature.MAX_TOP_OFFSET,
                                label + " has dy=" + cell.dy());
                        assertTrue(seen.add(new BlockOffset(cell.dx(), cell.dy(), cell.dz())),
                                label + " places " + cell + " twice");
                        maxDy = Math.max(maxDy, cell.dy());
                        switch (cell.kind()) {
                            case STEM -> {
                                stems++;
                                assertTrue(cell.dx() == 0 && cell.dz() == 0,
                                        label + " stem is not 1x1: " + cell);
                                assertTrue(cell.dy() < height,
                                        label + " stem reaches into the cap: " + cell);
                            }
                            case HAT -> hats++;
                            case DECOR -> decors++;
                        }
                    }
                    assertEquals(height, stems, label + " must have exactly one stem block per layer");
                    assertTrue(hats > 0, label + " has no cap");
                    assertTrue(decors > 0, label + " has no decor");

                    // The stem really is the bottom of the tree: nothing else may sit at (0,0..h-1).
                    for (int dy = 0; dy < height; dy++) {
                        BlockOffset offset = new BlockOffset(0, dy, 0);
                        Cell stem = cells.stream()
                                .filter(cell -> cell.dx() == offset.dx()
                                        && cell.dy() == offset.dy()
                                        && cell.dz() == offset.dz())
                                .findFirst().orElseThrow();
                        assertEquals(Kind.STEM, stem.kind(), label + " overwrote the stem at " + dy);
                    }

                    // The warped silhouette is the taller one; the crimson one is the flat hat.
                    if (warped) {
                        assertEquals(height + 3, maxDy,
                                label + " must have the third cap layer + crest decor");
                    } else {
                        assertEquals(height + 1, maxDy,
                                label + " must stop at the second cap layer");
                    }

                    // Determinism: the layout is pure.
                    assertEquals(cells, PortHugeFungusFeature.layout(height, radius, warped));
                }
            }
        }
    }

    @Test
    @DisplayName("the first cap layer is a filled disk of the requested radius")
    void firstCapLayerIsADisk() {
        for (int height = PortHugeFungusFeature.MIN_STEM_HEIGHT;
                height <= PortHugeFungusFeature.MAX_STEM_HEIGHT; height++) {
            for (int radius = PortHugeFungusFeature.MIN_CAP_RADIUS;
                    radius <= PortHugeFungusFeature.MAX_CAP_RADIUS; radius++) {
                for (boolean warped : new boolean[] {false, true}) {
                    List<Cell> cells = PortHugeFungusFeature.layout(height, radius, warped);
                    // The outermost hat cell of the first layer is exactly at the radius, and
                    // nothing in that layer is outside the disk.
                    boolean sawRim = false;
                    for (Cell cell : cells) {
                        if (cell.dy() != height || cell.kind() != Kind.HAT) {
                            continue;
                        }
                        int distanceSq = cell.dx() * cell.dx() + cell.dz() * cell.dz();
                        assertTrue(distanceSq <= radius * radius,
                                "hat cell outside the disk: " + cell);
                        sawRim |= distanceSq > (radius - 1) * (radius - 1);
                    }
                    assertTrue(sawRim, "radius " + radius + " never reached its rim");
                }
            }
        }
    }

    @Test
    @DisplayName("out-of-range arguments are rejected, not silently truncated")
    void layoutRejectsOutOfRangeArguments() {
        assertThrows(IllegalArgumentException.class, () -> PortHugeFungusFeature.layout(3, 2, false));
        assertThrows(IllegalArgumentException.class, () -> PortHugeFungusFeature.layout(14, 2, false));
        assertThrows(IllegalArgumentException.class, () -> PortHugeFungusFeature.layout(5, 1, false));
        assertThrows(IllegalArgumentException.class, () -> PortHugeFungusFeature.layout(5, 5, false));
        // ... while the bounds themselves are legal.
        assertNotNull(PortHugeFungusFeature.layout(4, 2, false));
        assertNotNull(PortHugeFungusFeature.layout(13, 4, true));
    }

    // ---------------------------------------------------------------------------------------
    // The feature record
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the feature maps each kind to its stored state")
    void stateOfMapsTheThreeStates() {
        BlockState stem = Blocks.CRIMSON_STEM.defaultBlockState();
        BlockState hat = Blocks.NETHER_WART_BLOCK.defaultBlockState();
        BlockState decor = Blocks.SHROOMLIGHT.defaultBlockState();
        PortHugeFungusFeature feature = new PortHugeFungusFeature(stem, hat, decor, true);
        assertEquals(stem, feature.stateOf(Kind.STEM));
        assertEquals(hat, feature.stateOf(Kind.HAT));
        assertEquals(decor, feature.stateOf(Kind.DECOR));
        assertNotEquals(feature.stateOf(Kind.STEM), feature.stateOf(Kind.HAT));
        assertTrue(feature.warped());
        assertNotNull(feature.codec(), "the feature must expose a codec like every Feature");
        // A null state would only fail deep inside placement; reject it at construction.
        assertThrows(IllegalArgumentException.class,
                () -> new PortHugeFungusFeature(null, hat, decor, false));
    }

    /** A small value key for the duplicate check (records give us equals/hashCode). */
    private record BlockOffset(int dx, int dy, int dz) {}
}
