package net.jhjack.infinity.recon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlanResolver;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Recon-only (M39b): verify the seven-way weighted draw produces the configured ratios over a large
 * id range and write the counts to {@code ../run/recon/m39b-weight-ratio.csv}. Not shipped.
 */
class WeightRatioDumpTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("dump the seven-way weighted kind shares for ids 0..30000")
    void dumpRatio() throws IOException {
        // The exact config gameplay writes (see GameplayPreLaunch MAIN_MOD_PLAN_DEFAULTS).
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.surface", 6);
        TuningSupport.override("plan.weight.caves", 6);
        TuningSupport.override("plan.weight.floating", 6);
        TuningSupport.override("plan.weight.void", 2);
        TuningSupport.override("plan.weight.flat", 0);
        TuningSupport.override("plan.weight.noodle", 3);
        TuningSupport.override("plan.weight.linePlane", 2);
        try {
            long[] counts = new long[9]; // surface, caves, floating, void, flat, noodle, line, amplified, total
            StringBuilder csv = new StringBuilder("id,kind,generatorType,amplified,noodle,linePlane\n");
            for (int id = 0; id <= 30000; id++) {
                if (SpecialDimensionIds.isSpecial(id)) {
                    continue;
                }
                ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
                counts[8]++;
                String kind;
                if (plan.noodle()) {
                    kind = "noodle";
                    counts[5]++;
                } else if (plan.linePlane()) {
                    kind = "lineplane";
                    counts[6]++;
                } else if (plan.voidPreset()) {
                    kind = "void";
                    counts[3]++;
                } else if (plan.flatPreset()) {
                    kind = "flat";
                    counts[4]++;
                } else {
                    switch (plan.generatorType()) {
                        case DimensionSpec.GENERATOR_SURFACE -> {
                            kind = plan.amplified() ? "amplified" : "surface";
                            counts[0]++;
                            if (plan.amplified()) {
                                counts[7]++;
                            }
                        }
                        case DimensionSpec.GENERATOR_CAVES -> {
                            kind = "nether";
                            counts[1]++;
                        }
                        case DimensionSpec.GENERATOR_FLOATING -> {
                            kind = plan.styleName().equals("end") ? "end" : "floating_islands";
                            counts[2]++;
                        }
                        default -> kind = "unknown-" + plan.generatorType();
                    }
                }
                if (id < 400) {
                    csv.append(id).append(',').append(kind).append(',')
                            .append(plan.generatorType()).append(',')
                            .append(plan.amplified()).append(',')
                            .append(plan.noodle()).append(',')
                            .append(plan.linePlane()).append('\n');
                }
            }
            Path out = Path.of("..", "run", "recon", "m39b-weight-ratio.csv");
            Files.createDirectories(out.getParent());
            Files.writeString(out, csv.toString());
            double total = counts[8];
            System.out.printf("[M39b] total=%d surface=%.3f%% caves=%.3f%% floating=%.3f%% "
                            + "void=%.3f%% flat=%.3f%% noodle=%.3f%% lineplane=%.3f%% amplified=%.3f%%%n",
                    counts[8], 100.0 * counts[0] / total, 100.0 * counts[1] / total,
                    100.0 * counts[2] / total, 100.0 * counts[3] / total,
                    100.0 * counts[4] / total, 100.0 * counts[5] / total,
                    100.0 * counts[6] / total, 100.0 * counts[7] / total);
            Files.writeString(Path.of("..", "run", "recon", "m39b-weight-summary.txt"),
                    "total=" + counts[8] + "\nsurface=" + counts[0] + "\ncaves=" + counts[1]
                            + "\nfloating=" + counts[2] + "\nvoid=" + counts[3] + "\nflat=" + counts[4]
                            + "\nnoodle=" + counts[5] + "\nlineplane=" + counts[6]
                            + "\namplified=" + counts[7] + "\n");
        } finally {
            TuningSupport.clearOverrides();
        }
    }
}
