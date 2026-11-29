package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The only part of M4a that a plain unit test cannot check by inspection: does
 * {@code RandomBiomeFactory.create(id)} actually produce a {@link Biome} through
 * {@code Biome.DIRECT_CODEC}?
 *
 * <p>That codec is the same one the data pack loader uses, so this test is the cheapest place to
 * catch a field rename ("has_precipitation" → …, a required "attributes" map, …). It bootstraps the
 * vanilla registry once, which is what {@code Bootstrap.bootStrap()} exists for and what makes the
 * codec's registry-backed sub-codecs resolvable.
 *
 * <p>Both sides of the connection run the same call, so if this passes on the server it also passes
 * on the client: nothing here depends on server-only state.
 */
class RandomBiomeCodecTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    void createProducesAParsableBiomeForArbitraryIds() {
        for (int oldId : new int[] {0, 1, 42, 4242, 123456789, 1852123009, Integer.MAX_VALUE}) {
            Biome biome = RandomBiomeFactory.create(oldId);
            assertNotNull(biome, "no biome for " + oldId);
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(oldId);
            assertEquals(spec.temperature(), biome.getBaseTemperature(), 1.0E-6F);
            assertEquals(spec.hasPrecipitation(), biome.hasPrecipitation(), "precipitation " + oldId);
            // 26.3 biome colours are opaque ARGB and its #rrggbb codec sets the alpha byte, so the
            // 24-bit RGB the original draws comes back with 0xFF on top (vanilla biomes behave the
            // same way). Compare the RGB bits only.
            assertEquals(spec.waterColor(), biome.getWaterColor() & 0xFFFFFF,
                    "water colour must survive the codec round trip for " + oldId);
            assertEquals(RandomBiomeFactory.BiomeSpec.opaque(spec.waterColor()),
                    biome.getWaterColor(), "the stored form is opaque ARGB (" + oldId + ")");
            // The generated biome deliberately carries no carvers/features: RandomFeatureFactory
            // attaches the random ones at generation time, so an empty list here is the contract.
            assertTrue(biome.getGenerationSettings().features().isEmpty(),
                    "generated biome must not bake generation settings (" + oldId + ")");
        }
    }

    @Test
    void createIsDeterministicThroughTheCodec() {
        Biome first = RandomBiomeFactory.create(777);
        Biome second = RandomBiomeFactory.create(777);
        assertEquals(first.getBaseTemperature(), second.getBaseTemperature());
        assertEquals(first.getWaterColor(), second.getWaterColor());
        assertFalse(first.getGenerationSettings().features().size() > 0);
    }
}
