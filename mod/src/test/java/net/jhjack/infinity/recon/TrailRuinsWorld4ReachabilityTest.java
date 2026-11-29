package net.jhjack.infinity.recon;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.testutil.MiniJson;
import net.jhjack.infinity.worldgen.BiomeMap;
import net.jhjack.infinity.worldgen.GeneratedStructureRegistry;
import net.jhjack.infinity.worldgen.RandomStructureSelection;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Recon dump (M42 item 5): turn the fourth play-test's dimension list into an offline answer to
 * "does this world contain a dimension whose {@code trail_ruins} wrapper can generate, and where
 * should the runtime acceptance run {@code /locate}?".
 *
 * <p>Input: {@code run/m42/remote/dimensions-world4.json} (the persisted dimension plan index
 * captured from the fourth internal play-test server). Output:
 * {@code run/m42/tnt/trail-world4-reachability.txt}. The test is skipped when the evidence file is
 * absent (it lives outside the mod source tree and is captured by the lead, not generated here),
 * and it deliberately touches no Minecraft registry: {@link DimensionSpec} and the structure draw
 * are pure JVM code.
 *
 * <p>The biome ids of a random dimension are not persisted: they are the deterministic
 * {@link DimensionSpec#biomeIds()} of the dimension id, mapped to {@code _generated:<oldId>} by
 * {@code DimensionManager.biomePlan} for every id outside {@code BiomeMap}. That is exactly the
 * list {@code DimensionManager#registerGeneratedStructures} iterates to register the per-biome
 * wrappers, so the dump reproduces the same biome gates the game built.
 */
class TrailRuinsWorld4ReachabilityTest {

    private static final Path WORLD4 = Path.of("run", "m42", "remote", "dimensions-world4.json");
    private static final Path OUT = Path.of("run", "m42", "tnt", "trail-world4-reachability.txt");
    private static final String TRAIL = "trail_ruins";
    /** The default {@code structurePool=all} candidate count: 17 1.16 ids + 14 M65 modern ids. */
    private static final int ALL_POOL = 31;

    @Test
    @DisplayName("dump the trail_ruins reachability of every fourth-play-test dimension")
    void dumpWorld4TrailReachability() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(WORLD4),
                "no fourth play-test dimension index at " + WORLD4.toAbsolutePath());
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) MiniJson.parse(
                Files.readString(WORLD4, StandardCharsets.UTF_8));
        @SuppressWarnings("unchecked")
        List<Object> visited = (List<Object>) root.get("visited");
        assertTrue(visited != null && !visited.isEmpty(), "the index must list visited dimensions");

        List<Integer> dimensions = new ArrayList<>(visited.size());
        for (Object value : visited) {
            dimensions.add(((Double) value).intValue());
        }

        int dimsWithTrail = 0;
        int totalTrailBiomes = 0;
        StringBuilder report = new StringBuilder();
        report.append("# trail_ruins reachability of the fourth play-test dimensions\n");
        report.append("# source: ").append(WORLD4).append(" (").append(dimensions.size())
                .append(" visited dimensions)\n");
        report.append("# draw: structurePool=all -> trail_ruins share per _generated biome = ")
                .append(3 * 100.0 / ALL_POOL)
                .append(" % (")
                .append(3).append('/').append(ALL_POOL)
                .append("); placement copied from vanilla trail_ruins set = spacing 34 / separation "
                        + "8 / salt 83469867 -> 1 candidate chunk per 1156\n");
        report.append("# columns: dimId | trail biome ids | wrapper ids | locate commands\n");
        int dimsWithGeneratedBiomes = 0;
        for (int dim : dimensions) {
            DimensionSpec spec = DimensionSpec.from(dim);
            List<Integer> trailBiomes = new ArrayList<>();
            int generatedBiomes = 0;
            for (int oldId : spec.biomeIds()) {
                if (BiomeMap.isMapped(oldId)) {
                    continue;
                }
                generatedBiomes++;
                if (GeneratedStructureRegistry.structureIds(oldId, true).contains(TRAIL)) {
                    trailBiomes.add(oldId);
                }
            }
            if (generatedBiomes > 0) {
                dimsWithGeneratedBiomes++;
            }
            if (trailBiomes.isEmpty()) {
                continue;
            }
            dimsWithTrail++;
            totalTrailBiomes += trailBiomes.size();
            Map<String, String> locate = new LinkedHashMap<>();
            report.append(dim).append(" | ").append(trailBiomes).append(" | ");
            List<String> wrappers = new ArrayList<>();
            for (int biome : trailBiomes) {
                String wrapper = "infinity:gen_" + biome + "_trail_ruins";
                wrappers.add(wrapper);
                locate.put(wrapper, "/execute in infinity:dim_" + dim
                        + " run locate structure " + wrapper);
            }
            report.append(wrappers).append(" |");
            report.append('\n');
            for (String command : locate.values()) {
                report.append("    ").append(command).append('\n');
            }
        }
        report.append("# summary: dimensions visited=").append(dimensions.size())
                .append(", with generated biomes=").append(dimsWithGeneratedBiomes)
                .append(", with >=1 trail_ruins biome=").append(dimsWithTrail)
                .append(", trail biomes=").append(totalTrailBiomes)
                .append('\n');
        Files.createDirectories(OUT.getParent());
        Files.writeString(OUT, report.toString(), StandardCharsets.UTF_8);
        assertTrue(dimsWithTrail > 0,
                "the fourth play-test world must contain at least one trail_ruins wrapper "
                        + "(expected ~36 % of random dimensions); dump: " + OUT.toAbsolutePath());
        System.out.println("[trail] world4 reachability: dims=" + dimensions.size()
                + " withTrail=" + dimsWithTrail + " trailBiomes=" + totalTrailBiomes
                + " -> " + OUT);
    }

    /**
     * Second dump: the measured pure-function statistics (the same formulas the in-game code uses)
     * over the 0..4095 id space, written next to the world4 dump so the report can quote measured
     * numbers instead of only the theory. Uses no Minecraft registry.
     */
    @Test
    @DisplayName("dump the measured pure trail_ruins statistics over the 0..4095 id space")
    void dumpPureStatistics() throws IOException {
        final int scan = 4096;
        int allHits = 0;
        int allDrawn = 0;
        int legacyHits = 0;
        int modernOnlyHits = 0;
        int dimsWithTrail = 0;
        int trailBiomes = 0;
        List<Integer> exampleDims = new ArrayList<>();
        for (int id = 0; id < scan; id++) {
            List<String> all = GeneratedStructureRegistry.structureIds(id, true);
            allDrawn += all.size();
            if (all.contains(TRAIL)) {
                allHits++;
            }
            if (GeneratedStructureRegistry.structureIds(id, false).contains(TRAIL)) {
                legacyHits++;
            }
            if (RandomStructureSelection.modernOnly(id).contains(TRAIL)) {
                modernOnlyHits++;
            }
        }
        for (int dim = 0; dim < scan; dim++) {
            DimensionSpec spec = DimensionSpec.from(dim);
            java.util.LinkedHashSet<Integer> generated = new java.util.LinkedHashSet<>();
            for (int oldId : spec.biomeIds()) {
                if (!BiomeMap.isMapped(oldId)) {
                    generated.add(oldId);
                }
            }
            int hit = 0;
            for (int oldId : generated) {
                if (GeneratedStructureRegistry.structureIds(oldId, true).contains(TRAIL)) {
                    hit++;
                }
            }
            if (hit > 0) {
                dimsWithTrail++;
                trailBiomes += hit;
                if (exampleDims.size() < 10) {
                    exampleDims.add(dim);
                }
            }
        }
        double p = 3.0 / ALL_POOL;
        double expectedDimShare = 0.0;
        for (int n = 0; n <= 14; n++) {
            int k = Math.max(0, n - 2);
            expectedDimShare += (1.0 - Math.pow(1.0 - p, k)) / 15.0;
        }
        StringBuilder stats = new StringBuilder();
        stats.append("# measured pure-function trail_ruins statistics (M42-C item 5)\n");
        stats.append("# scan: 0..4095 generated-biome / dimension ids; all numbers are measured, not theory\n");
        stats.append("all-pool     : trail hits = ").append(allHits).append('/').append(scan)
                .append(" = ").append(allHits * 100.0 / scan).append(" % (theory 3/31 = ")
                .append(p * 100.0).append(" %)\n");
        stats.append("all-pool     : average drawn structure ids per biome = ")
                .append(allDrawn / (double) scan).append(" (theory 3.0)\n");
        stats.append("legacy pool  : trail hits = ").append(legacyHits).append('/').append(scan)
                .append(" (structurePool=legacy never draws it)\n");
        stats.append("modernOnly   : trail hits = ").append(modernOnlyHits).append('/').append(scan)
                .append(" = ").append(modernOnlyHits * 100.0 / scan)
                .append(" % (theory 1/14 = 7.14 %)\n");
        stats.append("dimensions   : with >=1 trail-drawing generated biome = ").append(dimsWithTrail)
                .append('/').append(scan).append(" = ").append(dimsWithTrail * 100.0 / scan)
                .append(" % (theory ").append(expectedDimShare * 100.0).append(" %)\n");
        stats.append("dimensions   : trail-drawing biomes total = ").append(trailBiomes).append('\n');
        stats.append("dimensions   : first measured examples = ").append(exampleDims).append('\n');
        stats.append("density      : wrapper path = p/spacing^2 = ").append(p / 1156.0)
                .append(" per chunk = 1 per ").append(1156.0 / p).append(" chunks = 1 per ")
                .append(Math.round(Math.sqrt(1156.0 / p) * 16.0)).append(" x ")
                .append(Math.round(Math.sqrt(1156.0 / p) * 16.0)).append(" blocks\n");
        Path out = Path.of("run", "m42", "tnt", "trail-reachability-stats.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, stats.toString(), StandardCharsets.UTF_8);
        System.out.println("[trail] pure statistics -> " + out + "\n" + stats);
    }
}
