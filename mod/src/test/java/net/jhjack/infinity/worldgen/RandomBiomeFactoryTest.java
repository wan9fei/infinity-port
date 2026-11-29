package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@code magicize(id)} must be a pure function of the id — the client rebuilds the same biome from
 * the same number when the server tells it a dimension uses a generated biome.
 */
class RandomBiomeFactoryTest {

    @Test
    void sameIdYieldsTheSameSpec() {
        assertEquals(RandomBiomeFactory.spec(123456789), RandomBiomeFactory.spec(123456789));
        assertEquals(RandomBiomeFactory.spec(0), RandomBiomeFactory.spec(0));
        assertEquals(RandomBiomeFactory.spec(-42), RandomBiomeFactory.spec(-42));
    }

    @Test
    void differentIdsDiffer() {
        assertNotEquals(RandomBiomeFactory.spec(1), RandomBiomeFactory.spec(2));
        assertNotEquals(RandomBiomeFactory.spec(0x1234), RandomBiomeFactory.spec(0x5678));
    }

    @Test
    void rangesMatchTheOriginalDraws() {
        for (int id = 0; id < 500; id++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(id);
            assertTrue(spec.temperature() >= 0.0F && spec.temperature() < 3.0F,
                    "temperature out of range for " + id + ": " + spec.temperature());
            assertTrue(spec.downfall() >= 0.0F && spec.downfall() < 2.0F,
                    "downfall out of range for " + id + ": " + spec.downfall());
            assertTrue(spec.waterColor() >= 0 && spec.waterColor() <= 0xFFFFFF);
            assertTrue(spec.fogColor() >= 0 && spec.fogColor() <= 0xFFFFFF);
            assertTrue(spec.skyColor() >= 0 && spec.skyColor() <= 0xFFFFFF);
        }
    }

    @Test
    void effectsAreNotAllWhiteOrBlack() {
        Set<Integer> water = new HashSet<>();
        for (int id = 0; id < 200; id++) {
            water.add(RandomBiomeFactory.spec(id).waterColor());
        }
        // 200 distinct ids must not collapse onto a handful of colours.
        assertTrue(water.size() > 180, "water colours collapsed: " + water.size());
    }

    @Test
    void skyColourIsDerivedFromTemperature() {
        // 1.16 Biome#calculateSkyColor: hotter biomes shift hue and saturation, never pure black.
        int cold = RandomBiomeFactory.BiomeSpec.skyColorFor(0.0F);
        int hot = RandomBiomeFactory.BiomeSpec.skyColorFor(2.5F);
        assertTrue((cold & 0xFFFFFF) != 0);
        assertTrue((hot & 0xFFFFFF) != 0);
        assertNotEquals(cold, hot);
    }

    @Test
    void precipitationIsAThirdOfTheIds() {
        int withPrecipitation = 0;
        for (int id = 0; id < 900; id++) {
            if (RandomBiomeFactory.spec(id).hasPrecipitation()) {
                withPrecipitation++;
            }
        }
        // 2 of the 3 precipitation values are rain/snow, so roughly two thirds should be wet.
        assertTrue(withPrecipitation > 450 && withPrecipitation < 750,
                "unexpected precipitation ratio: " + withPrecipitation + "/900");
        assertFalse(withPrecipitation == 0);
    }
}
