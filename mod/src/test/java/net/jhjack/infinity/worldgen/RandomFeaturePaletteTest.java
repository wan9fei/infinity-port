package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import net.jhjack.infinity.worldgen.feature.glyph.CharFeature;
import net.jhjack.infinity.worldgen.feature.OncePerChunkFeature;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.feature.BonusChestFeature;
import net.minecraft.world.level.levelgen.feature.EndGatewayFeature;
import net.jhjack.infinity.worldgen.feature.end.PortEndSpikeFeature;
import net.jhjack.infinity.worldgen.feature.end.RandomEndIslandFeature;

import net.minecraft.world.level.levelgen.feature.Feature;
import net.jhjack.infinity.worldgen.feature.ChunkAnchoredFeature;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The 75-index palette reaches the features that cover the user's observations: characters, the
 * 16×16 layer platform, the ten-pillar spike, the end island/gateway and the bonus chest.
 *
 * <p>The distribution is deterministic (same biome id → same list), so the assertions below are
 * stable: 2,000 biome ids × 32 draws is far above the 1/75 tail probability of an empty bucket.
 */
class RandomFeaturePaletteTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everyMappedKindAppearsAcrossBiomeIds() {
        Map<Class<?>, Integer> counts = new java.util.HashMap<>();
        for (int oldId = 0; oldId < 2_000; oldId++) {
            for (PlacedFeature placed : RandomFeatureFactory.featuresFor(oldId)) {
                Feature feature = placed.feature().value();
                if (feature instanceof OncePerChunkFeature limited) {
                    assertTrue(switch (limited.kind()) {
                        case GATEWAY -> limited.delegate() instanceof EndGatewayFeature;
                        case BONUS_CHEST -> limited.delegate() instanceof BonusChestFeature;
                        case ICEBERG -> limited.delegate() instanceof net.minecraft.world.level.levelgen.feature.IcebergFeature;
                    });
                    feature = limited.delegate();
                }
                counts.merge(feature.getClass(), 1, Integer::sum);
            }
        }
        assertAtLeast(counts, CharFeature.class, 200);
        assertAtLeast(counts, ChunkAnchoredFeature.class, 800);
        assertAtLeast(counts, PortEndSpikeFeature.class, 200);
        assertAtLeast(counts, RandomEndIslandFeature.class, 200);
        assertAtLeast(counts, EndGatewayFeature.class, 200);
        assertAtLeast(counts, BonusChestFeature.class, 200);
        assertAtLeast(counts, SimpleBlockFeature.class, 1_000);
    }

    private static void assertAtLeast(Map<Class<?>, Integer> counts, Class<?> kind, int minimum) {
        int actual = counts.getOrDefault(kind, 0);
        assertTrue(actual >= minimum,
                kind.getSimpleName() + " appeared " + actual + " times, expected at least " + minimum
                        + " (counts=" + counts + ")");
    }

    @Test
    void paletteIsDeterministicPerBiomeId() {
        for (int oldId : new int[] {0, 1, 42, 4242, 123_456_789}) {
            var first = RandomFeatureFactory.featuresFor(oldId);
            var second = RandomFeatureFactory.featuresFor(oldId);
            assertTrue(first.size() == second.size());
            for (int i = 0; i < first.size(); i++) {
                assertTrue(first.get(i).feature().value().getClass()
                        == second.get(i).feature().value().getClass());
            }
        }
    }
}
