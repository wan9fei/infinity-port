package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.NoOpFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Coverage of the 75-entry palette: every index that has a 26.3 counterpart must resolve to a real
 * feature, and the no-op share of a random biome must stay at the original's ~23% (the 17 structure
 * entries plus {@code no_op}).
 *
 * <p>This is the regression net for the "implement the research" milestone: it fails if a group is
 * removed from {@link FeaturePalette}, if an index falls through to the fallback, or if a delegation
 * starts recursing instead of producing a feature.
 */
class PaletteCoverageTest {

    /** Indices that are deliberately a no-op: the 17 structure features (0–16) and {@code no_op} (17). */
    private static final int STRUCTURE_INDICES = 17;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everyIndexResolvesToAFeature() {
        Map<Integer, String> resolved = new TreeMap<>();
        for (int index = 0; index < DrawContext.FEATURE_COUNT; index++) {
            Feature feature = resolve(index);
            resolved.put(index, feature.getClass().getSimpleName());
            // 71/72 (decorated) delegate to a child draw, so the resolved class can legitimately be a NoOp.
            if (index <= STRUCTURE_INDICES) {
                assertEquals("NoOpFeature", feature.getClass().getSimpleName(),
                        "index " + index + " should be a no-op");
            } else if (index == 71 || index == 72) {
                // The child draw decides, so accept anything.
            } else {
                assertNotEquals("NoOpFeature", feature.getClass().getSimpleName(),
                        "index " + index + " fell through to the fallback (class="
                                + feature.getClass().getSimpleName() + ")");
            }
        }
        // A palette that collapsed to a handful of classes would still pass the loop above; the
        // port's whole point is the variety, so pin a lower bound on distinct implementations.
        long distinct = resolved.values().stream().distinct().count();
        assertTrue(distinct >= 25, "only " + distinct + " distinct feature classes: " + resolved);
    }

    @Test
    void noOpShareMatchesTheOriginal() {
        // 2000 biome ids x 32 draws = 64000 draws. 17/75 of the indices are structurally no-ops.
        int draws = 0;
        int noOps = 0;
        for (int oldId = 0; oldId < 2_000; oldId++) {
            for (net.jhjack.infinity.worldgen.RandomFeatureFactory.Prepared prepared
                    : net.jhjack.infinity.worldgen.RandomFeatureFactory.plan(oldId)) {
                draws++;
                if (prepared.feature().feature().value() instanceof NoOpFeature) {
                    noOps++;
                }
            }
        }
        double share = noOps / (double) draws;
        assertTrue(share > 0.20 && share < 0.30,
                "no-op share was " + share + " (" + noOps + "/" + draws + ")");
    }

    @Test
    void paletteTableForTheDocs() throws java.io.IOException {
        Map<Integer, String> table = new LinkedHashMap<>();
        for (int index = 0; index < DrawContext.FEATURE_COUNT; index++) {
            table.put(index, resolve(index).getClass().getSimpleName());
        }
        StringBuilder text = new StringBuilder("# 20w14 feature index -> 26.3 class\n");
        table.forEach((index, name) -> text.append(index).append('\t').append(name).append('\n'));
        java.nio.file.Path out = java.nio.file.Path.of("build", "palette-table.txt");
        java.nio.file.Files.createDirectories(out.getParent());
        java.nio.file.Files.writeString(out, text.toString());
    }

    private static Feature resolve(int index) {
        DrawContext ctx = new DrawContext(RandomSource.create(0x5EED_0000L + index), 1, 0);
        PlacedFeature placed = FeaturePalette.create(index, ctx);
        return placed.feature().value();
    }
}
