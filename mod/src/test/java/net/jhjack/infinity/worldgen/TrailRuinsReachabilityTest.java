package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M42 item-5 question: can {@code minecraft:trail_ruins} (古迹废墟) be drawn by the random-dimension
 * generator, and how often?
 *
 * <p>Everything here is a pure function of a 1.16 biome id, so it runs on a plain JVM without a game
 * bootstrap. The three links of the chain are pinned separately:
 *
 * <ol>
 *   <li>the draw: {@code structurePool=all} (the default, see
 *       {@code InfinityConfig.DEFAULT_STRUCTURE_POOL}) draws {@code trail_ruins} for a generated biome
 *       with probability {@code E[count]/31 = 3/31 = 9.677 %} per biome;</li>
 *   <li>the placement: {@code GeneratedStructureRegistry.placementSource("trail_ruins")} is
 *       {@link GeneratedStructureRegistry.PlacementSource#VANILLA_SET} — the port copies 26.3's
 *       {@code data/minecraft/worldgen/structure_set/trail_ruins.json} placement
 *       ({@code random_spread}, salt 83469867, spacing 34, separation 8 = one candidate chunk per
 *       1156 chunks) instead of the fallback spread;</li>
 *   <li>the biome gate: the wrapper's {@code biomes()} is the one generated biome, so the vanilla
 *       {@code #minecraft:has_structure/trail_ruins} tag (taiga/snowy taiga/old-growth taigas/
 *       old-growth birch forest/jungle — none of which a random dimension contains as a generated
 *       biome) cannot reject it. That is the same mechanism {@code BiomeWrapperStructure} documents
 *       for every 1:1 structure.</li>
 * </ol>
 *
 * <p>Effective density per chunk = {@code P(biome drew trail) / spacing² = 0.09677 / 1156} ≈
 * 1 per 11,943 chunks ≈ 1 per 1,748×1,748 block square. That is why a player can play several
 * random dimensions (a few hundred chunks each) and never see one: a 1,000×1,000-block visit is
 * expected to contain 0.33 trail ruins, a 2,000×2,000-block visit ≈ 1.
 *
 * <p>This is a <b>reachability</b> test, not a golden test: the id space is scanned, so a future
 * change that drops {@code trail_ruins} from the pool, moves it out of the vanilla-set placement
 * branch or makes the structurePool default {@code legacy} fails here immediately.
 */
class TrailRuinsReachabilityTest {

    private static final String TRAIL = "trail_ruins";

    /** How many generated-biome ids the statistics scan; 0..{@value} matches the 0..4096 id space. */
    private static final int SCAN = 4096;

    @Test
    @DisplayName("structurePool=all: trail_ruins has a 3/31 = 9.68 % per-biome draw share")
    void allPoolDrawsTrailForAboutThreeOfThirtyOneBiomes() {
        int hits = 0;
        int drawnTotal = 0;
        int nonEmpty = 0;
        int poolSize = RandomStructureSelection.ALL_CANDIDATES.size();
        for (int id = 0; id < SCAN; id++) {
            List<String> ids = GeneratedStructureRegistry.structureIds(id, true);
            if (!ids.isEmpty()) {
                nonEmpty++;
            }
            drawnTotal += ids.size();
            if (ids.contains(TRAIL)) {
                hits++;
            }
        }
        double share = hits / (double) SCAN;
        // 31 candidates, count uniform 0..6: P = E[count]/poolSize = 3/31.
        double expected = 3.0 / poolSize;
        assertEquals(expected, share, 0.02,
                "per-biome trail_ruins share must be the 3/31 all-pool share; measured " + share
                        + " over " + SCAN + " biome ids");
        assertTrue(hits > 0, "trail_ruins must be reachable at all");
        assertEquals(3.0, drawnTotal / (double) SCAN, 0.1,
                "the all pool draws 0..6 ids (mean 3, default structure.all.count.min/max)");
        assertTrue(nonEmpty > SCAN / 2, "most biomes get at least one structure (" + nonEmpty + ")");
        System.out.println("[trail] all-pool: hits=" + hits + "/" + SCAN + " share=" + share
                + " avgDraw=" + (drawnTotal / (double) SCAN) + " pool=" + poolSize);
    }

    @Test
    @DisplayName("structurePool=legacy never draws trail_ruins (faithful 20w14 pool)")
    void legacyPoolNeverDrawsTrail() {
        for (int id = 0; id < SCAN; id++) {
            assertFalse(GeneratedStructureRegistry.structureIds(id, false).contains(TRAIL),
                    "legacy pool must stay the 1.16 16-type draw; biome " + id);
        }
    }

    @Test
    @DisplayName("M65 modernOnly supplement draws trail for E[count]/14 = 1/14 = 7.14 % of biomes")
    void modernOnlySupplementShare() {
        int hits = 0;
        for (int id = 0; id < SCAN; id++) {
            if (RandomStructureSelection.modernOnly(id).contains(TRAIL)) {
                hits++;
            }
        }
        double share = hits / (double) SCAN;
        assertEquals(1.0 / 14.0, share, 0.02,
                "MODERN_CANDIDATES has 14 entries and the count is uniform 0..2 (mean 1); measured "
                        + share);
        assertTrue(hits > 0);
        System.out.println("[trail] modernOnly: hits=" + hits + "/" + SCAN + " share=" + share);
    }

    @Test
    @DisplayName("placement is copied from the vanilla trail_ruins structure_set, not invented")
    void placementIsTheVanillaSetCopy() {
        assertEquals(GeneratedStructureRegistry.PlacementSource.VANILLA_SET,
                GeneratedStructureRegistry.placementSource(TRAIL),
                "trail_ruins must copy data/minecraft/worldgen/structure_set/trail_ruins.json "
                        + "(spacing 34 / separation 8 / salt 83469867)");
        assertNull(GeneratedStructureRegistry.explicitSpread(0, TRAIL),
                "there must be no port-invented spread for trail_ruins");
    }

    @Test
    @DisplayName("a random dimension has a ~36 % chance of carrying trail_ruins in at least one biome")
    void randomDimensionsCarryTrailBiomes() {
        int dimsWithTrail = 0;
        int trailBiomes = 0;
        List<String> firstTen = new ArrayList<>();
        for (int dim = 0; dim < SCAN; dim++) {
            DimensionSpec spec = DimensionSpec.from(dim);
            List<Integer> biomes = spec.biomeIds();
            // BiomePlan deduplicates keys, so count distinct _generated ids only.
            java.util.LinkedHashSet<Integer> generated = new java.util.LinkedHashSet<>();
            for (int oldId : biomes) {
                if (!BiomeMap.isMapped(oldId)) {
                    generated.add(oldId);
                }
            }
            int inThisDimension = 0;
            for (int oldId : generated) {
                if (GeneratedStructureRegistry.structureIds(oldId, true).contains(TRAIL)) {
                    inThisDimension++;
                }
            }
            if (inThisDimension > 0) {
                dimsWithTrail++;
                trailBiomes += inThisDimension;
                if (firstTen.size() < 10) {
                    firstTen.add("dim " + dim + ": " + inThisDimension + "/" + generated.size()
                            + " biome(s)");
                }
            }
        }
        double share = dimsWithTrail / (double) SCAN;
        // Exact expectation: biomeCount = max(0, nextInt(15)-2) = 0 for 3/15 ids and uniform 1..12
        // otherwise; each biome independently gets the 3/31 draw.
        double p = 3.0 / RandomStructureSelection.ALL_CANDIDATES.size();
        double expected = 0.0;
        for (int n = 0; n <= 14; n++) {
            int k = Math.max(0, n - 2);
            expected += (1.0 - Math.pow(1.0 - p, k)) / 15.0;
        }
        assertEquals(expected, share, 0.04,
                "expected " + expected + " of random dimensions to carry a trail_ruins biome; "
                        + "measured " + share);
        assertTrue(dimsWithTrail > 0);
        System.out.println("[trail] dimensions: " + dimsWithTrail + "/" + SCAN + " (" + share + ") "
                + "carry trail; " + trailBiomes + " trail-drawing biomes total; examples: "
                + firstTen);
    }
}
