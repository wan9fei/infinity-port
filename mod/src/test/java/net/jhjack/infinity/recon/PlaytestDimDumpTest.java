package net.jhjack.infinity.recon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Recon-only dump (M39 investigation): turn a list of played dimension ids into a one-line CSV
 * description of the pure {@code DimensionSpec} fields, so the template ("generator") distribution of
 * a real play-test can be analysed without a running server.
 *
 * <p>Deliberately touches no Minecraft type: {@code DimensionSpec} is pure JVM code, and the
 * predicate helpers of the noodle/line-plane kinds are pure functions of the spec too. The dump
 * therefore works even when the worldgen registries are not bootstrapped.
 *
 * <p>Input: {@code ../run/recon/dim-ids.txt} (one id per line), output {@code ../run/recon/plan-dump.csv}.
 * Not part of the shipped mod.
 */
class PlaytestDimDumpTest {

    private static final Path IN = Path.of("..", "run", "recon", "dim-ids.txt");
    private static final Path OUT = Path.of("..", "run", "recon", "plan-dump.csv");

    @Test
    @DisplayName("dump the pure plan fields of every played dimension id")
    void dumpPlayedDimensions() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(IN), "no play-test dimension list at " + IN.toAbsolutePath());
        List<String> lines = Files.readAllLines(IN);
        List<String> rows = new ArrayList<>();
        rows.add("id,generatorType,generatorName,zoomer,skyLight,genSeed,generatorSeed,biomeCount,"
                + "extraBiomes,ultraWarm,hasCeiling,endSky,fixedTime,noodle,linePlane,style,lush,"
                + "singleBiome,skyIslands,voidDim,flatDim,amplified");
        int count = 0;
        for (String raw : lines) {
            String flat = raw.strip();
            if (flat.isEmpty() || flat.startsWith("#")) {
                continue;
            }
            int id = Integer.parseInt(flat);
            net.jhjack.infinity.core.DimensionSpec spec =
                    net.jhjack.infinity.core.DimensionSpec.from(id);
            boolean noodle = net.jhjack.infinity.worldgen.random.NoodleDimensions.isNoodle(spec);
            boolean linePlane =
                    net.jhjack.infinity.worldgen.random.LinePlaneDimensions.isLinePlane(spec);
            String style = noodle ? "noodle"
                    : linePlane ? "lineplane"
                    : net.jhjack.infinity.worldgen.random.RandomWorldPlan.styleName(spec);
            boolean lush = net.jhjack.infinity.worldgen.random.RandomWorldPlan.lush(spec);
            boolean single = net.jhjack.infinity.worldgen.random.RandomWorldPlan.singleBiome(spec);
            boolean sky = net.jhjack.infinity.worldgen.random.RandomWorldPlan.skyIslands(spec);
            boolean voidDim = net.jhjack.infinity.worldgen.random.RandomWorldPlan.voidDimension(spec);
            boolean flatDim = net.jhjack.infinity.worldgen.random.RandomWorldPlan.flatDimension(spec);
            boolean amplified = net.jhjack.infinity.worldgen.random.RandomWorldPlan.amplifiedFor(spec);
            rows.add(String.join(",",
                    Integer.toString(id),
                    Integer.toString(spec.generatorType()),
                    spec.generatorTypeName(),
                    Integer.toString(spec.zoomer()),
                    Boolean.toString(spec.skyLight()),
                    Integer.toString(spec.genSeed()),
                    Integer.toString(spec.generatorSeed()),
                    Integer.toString(spec.biomeCount()),
                    Integer.toString(spec.extraBiomes()),
                    Boolean.toString(spec.ultraWarm()),
                    Boolean.toString(spec.hasCeiling()),
                    Boolean.toString(spec.endSky()),
                    Boolean.toString(spec.fixedTime()),
                    Boolean.toString(noodle),
                    Boolean.toString(linePlane),
                    style,
                    Boolean.toString(lush),
                    Boolean.toString(single),
                    Boolean.toString(sky),
                    Boolean.toString(voidDim),
                    Boolean.toString(flatDim),
                    Boolean.toString(amplified)));
            count++;
        }
        Files.createDirectories(OUT.getParent());
        Files.write(OUT, rows);
        System.out.println("[recon] dumped " + count + " dimension ids to " + OUT.toAbsolutePath());
    }
}
