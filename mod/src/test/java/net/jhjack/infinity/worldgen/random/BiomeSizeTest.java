package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M39 {@code biome.size.min/max}: the climate cell size -> perlin octave mapping.
 *
 * <p>The pre-M39 constants are {@code CLIMATE_FIRST_OCTAVE=-8} / {@code ALTITUDE_FIRST_OCTAVE=-9},
 * i.e. a 1024-block temperature cell and a 2048-block altitude cell. The M39 knob is expressed in
 * <b>blocks</b> (the user's "reduce biome size / raise biome density" request) and maps back onto the
 * exact octaves: 1024 -> -8/-9 (bit-identical default), 512 -> -7/-8 (smaller, more biomes),
 * 2048 -> -9/-10 (larger).
 */
class BiomeSizeTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        // ClimateBiomeSource extends BiomeSource, whose static initialiser needs the vanilla registry
        // bootstrap (the other worldgen tests do the same in their @BeforeAll).
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    void theBlockSizeMapsOntoThePreM39Octaves() {
        assertEquals(-8, PlanTuning.climateFirstOctaveFor(1024),
                "1024 blocks must be exactly the pre-M39 CLIMATE_FIRST_OCTAVE");
        assertEquals(ClimateBiomeSource.CLIMATE_FIRST_OCTAVE, PlanTuning.climateFirstOctaveFor(1024));
        assertEquals(-9, PlanTuning.climateFirstOctaveFor(1024) - 1,
                "the altitude field is one octave coarser (pre-M39 -9)");
        assertEquals(-7, PlanTuning.climateFirstOctaveFor(512));
        assertEquals(-6, PlanTuning.climateFirstOctaveFor(256));
        assertEquals(-9, PlanTuning.climateFirstOctaveFor(2048));
        assertEquals(-10, PlanTuning.climateFirstOctaveFor(4096));
        assertEquals(-4, PlanTuning.climateFirstOctaveFor(64));
        // Clamped into PerlinNoise116's accepted range.
        for (int size = 64; size <= 16384; size *= 2) {
            int octave = PlanTuning.climateFirstOctaveFor(size);
            assertTrue(octave >= -16 && octave <= -1, "octave out of range for " + size + ": " + octave);
        }
    }

    @Test
    void defaultConfigKeepsTheFixedOneThousandTwentyFourBlockCell() {
        int[] range = PlanTuning.biomeSizeRange();
        assertEquals(1024, range[0]);
        assertEquals(1024, range[1]);
        // A degenerate range is a constant for every dimension seed (pre-M39).
        for (int id = 0; id <= 100; id++) {
            assertEquals(1024, PlanTuning.pick(range, id, PlanTuning.BIOME_SIZE_SALT));
        }
        ResolvedPlan plan = ResolvedPlanResolver.legacy(net.jhjack.infinity.core.DimensionSpec.from(7));
        assertEquals(1024, plan.biomeSizeBlocks());
    }

    @Test
    void perDimensionSizesAreDeterministicAndInsideTheConfiguredRange() {
        TuningSupport.override("biome.size.min", 256);
        TuningSupport.override("biome.size.max", 2048);
        int[] range = PlanTuning.biomeSizeRange();
        assertEquals(256, range[0]);
        assertEquals(2048, range[1]);
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int seed = 0; seed <= 200; seed++) {
            long biomeSeed = (long) seed * 0x1234_5678L + 99L;
            int size = PlanTuning.pick(range, biomeSeed, PlanTuning.BIOME_SIZE_SALT);
            assertTrue(size >= 256 && size <= 2048, "size out of range: " + size);
            assertEquals(size, PlanTuning.pick(range, biomeSeed, PlanTuning.BIOME_SIZE_SALT),
                    "the size must be a pure function of the biome seed");
            min = Math.min(min, size);
            max = Math.max(max, size);
        }
        assertTrue(max - min > 512, "the range must really vary (min=" + min + ", max=" + max + ")");
    }

    @Test
    void theClimateSourceUsesTheDerivedOctaves() {
        ClimateBiomeSource source = new ClimateBiomeSource(List.of(), 4242L);
        assertEquals(1024, source.biomeSizeBlocks());
        assertEquals(-8, source.climateFirstOctave());
        assertEquals("temp=8/8 hum=8/8 alt=9/9 weird=8/8", source.describeNoises(),
                "default 1024 blocks must keep the pre-M39 eight/ nine-level noises");
        ClimateBiomeSource explicit = new ClimateBiomeSource(List.of(), 4242L, 1024);
        assertEquals(source.describeNoises(), explicit.describeNoises(),
                "the default constructor and the explicit 1024 constructor must be identical");
        // 512-block cells: one octave finer (7 temperature levels, 8 altitude levels).
        ClimateBiomeSource smaller = new ClimateBiomeSource(List.of(), 4242L, 512);
        assertEquals(-7, smaller.climateFirstOctave());
        assertEquals("temp=7/7 hum=7/7 alt=8/8 weird=7/7", smaller.describeNoises());
        // The smaller cell size is a different climate scale; the perlin octave assertions above are
        // what the resolver consumes. (Sampling needs a bound biome registry, covered by the existing
        // ClimateBiomeSourceTest.)
        assertEquals(1024, new ClimateBiomeSource(List.of(), 4242L).biomeSizeBlocks());
    }

    @Test
    void persistedPlanSizeWinsOverTheConfig() {
        // A recorded plan (old dimension) must keep its 1024 even while the config asks for 512.
        TuningSupport.override("biome.size.min", 512);
        TuningSupport.override("biome.size.max", 512);
        ClimateBiomeSource fromPlan = new ClimateBiomeSource(List.of(), 4242L, 1024);
        assertEquals(-8, fromPlan.climateFirstOctave(),
                "a persisted 1024-block plan must not be re-scaled by the current config");
        ClimateBiomeSource fromConfig = new ClimateBiomeSource(List.of(), 4242L);
        assertEquals(-7, fromConfig.climateFirstOctave());
    }
}
