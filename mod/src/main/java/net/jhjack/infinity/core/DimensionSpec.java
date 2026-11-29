package net.jhjack.infinity.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Everything that can be derived from a single 20w14inf dimension id.
 *
 * <p>This is a <b>line-by-line transliteration</b> of the original
 * {@code net.minecraft.world.level.dimension.DimensionGenerator} RNG sequence, as captured by
 * {@code tools/SpecDump.java} and validated against the executable 20w14 jar (208 ids,
 * 3744 field checks, 0 differences). The call order below is load bearing: calling one RNG method
 * more or less than the original shifts every subsequent field.
 *
 * <h2>Two independent streams</h2>
 * <pre>
 * id stream  : new Random(id)     -&gt; zoomer = nextInt(3), skyLight = nextBoolean(), genSeed = nextInt()
 * spec stream: new Random(genSeed) -&gt; the 23-step field sequence below
 * </pre>
 *
 * <p>This class intentionally imports <b>no</b> Minecraft types: it is pure JVM code and is the
 * subject of {@code SpecGoldenTest}.
 */
public record DimensionSpec(
        int id,
        int zoomer,
        boolean skyLight,
        int genSeed,
        float brightnessMix,
        boolean ultraWarm,
        boolean hasCeiling,
        boolean fixedTime,
        float fixedTimeValue,
        boolean natural,
        boolean endSky,
        double ticksPerDay,
        double[] fogA,
        double[] fogB,
        boolean foggy,
        float sunSize,
        float moonSize,
        double[] sunTint,
        double[] moonTint,
        int cloudHeight,
        int biomeSettingsSeed,
        List<Integer> biomeIds,
        int extraBiomes,
        double[] customShade,
        boolean lightmapNoise,
        double[] tintVariants,
        int generatorSeed,
        int generatorType) {

    /** Biomes registered by 20w14inf; used only to advance the RNG for extra vanilla biomes. */
    public static final int VANILLA_BIOME_COUNT = 81;

    /** {@code zoomer}: {@code FuzzyOffset}. */
    public static final int ZOOMER_FUZZY_OFFSET = 0;
    /** {@code zoomer}: {@code FuzzyOffsetConstantColumn}. */
    public static final int ZOOMER_FUZZY_OFFSET_CONSTANT_COLUMN = 1;
    /** {@code zoomer}: {@code NearestNeighbor}. */
    public static final int ZOOMER_NEAREST_NEIGHBOR = 2;

    /** {@code generatorType}: surface (overworld-like). */
    public static final int GENERATOR_SURFACE = 0;
    /** {@code generatorType}: caves (nether-like). */
    public static final int GENERATOR_CAVES = 1;
    /** {@code generatorType}: floating (end-like). */
    public static final int GENERATOR_FLOATING = 2;

    /** Base block shade per face: DOWN, UP, NORTH, SOUTH, WEST, EAST (original constants). */
    private static final double[] SHADE_BASE = {0.5, 1.0, 0.8, 0.8, 0.6, 0.6};

    /**
     * Derives the full spec for {@code id}, following the original RNG call order exactly.
     *
     * @param id any 31-bit dimension id (negative values work too, matching {@code new Random(id)})
     */
    public static DimensionSpec from(int id) {
        // ---- stream 1: the id stream (DimensionGenerator.perform) ----
        Random idRandom = new Random(id);
        int zoomer = idRandom.nextInt(3);
        boolean skyLight = idRandom.nextBoolean();
        int genSeed = idRandom.nextInt();

        // ---- stream 2: the spec stream (GeneratedDimension constructor), seeded with genSeed ----
        Random r = new Random(genSeed);

        // 1. super(level, type, r.nextFloat()) - brightness blend of the sky/fog colour
        float brightnessMix = r.nextFloat();
        // 2/3. ultraWarm (1/5) then hasCeiling (1/2)
        boolean ultraWarm = r.nextInt(5) == 0;
        boolean hasCeiling = r.nextBoolean();
        // 4/5. fixed time + the fixed time value
        boolean fixedTime = r.nextBoolean();
        float fixedTimeValue = r.nextFloat();
        // 6. naturalDimension
        boolean natural = r.nextBoolean();
        // 7. end sky (1/8)
        boolean endSky = r.nextInt(8) == 0;
        // 8. ticks per day: max(100, gaussian * 3 * 24000)
        double ticksPerDay = Math.max(100.0, r.nextGaussian() * 3.0 * 24000.0);
        // 9/10/11. fog colour base A, base B, foggy flag
        double[] fogA = {r.nextDouble(), r.nextDouble(), r.nextDouble()};
        double[] fogB = {r.nextDouble(), r.nextDouble(), r.nextDouble()};
        boolean foggy = r.nextBoolean();
        // 12/13. sun and moon size
        float sunSize = (float) Math.max(5.0, 30.0 * (1.0 + 4.0 * r.nextGaussian()));
        float moonSize = (float) Math.max(5.0, 20.0 * (1.0 + 4.0 * r.nextGaussian()));
        // 14/15. sun and moon tint
        double[] sunTint = tint(r);
        double[] moonTint = tint(r);
        // 16. cloud height (0..254)
        int cloudHeight = r.nextInt(255);
        // 17. multi-noise biome source settings seed
        int biomeSettingsSeed = r.nextInt();
        // 18. biome map: 0..12 entries, each abs(nextInt()) followed by a climate-parameter list
        int n = r.nextInt(15);
        int biomeCount = Math.max(0, n - 2);
        List<Integer> biomeIds = new ArrayList<>(Math.max(biomeCount, 0));
        for (int i = 0; i < biomeCount; i++) {
            biomeIds.add(Math.abs(r.nextInt()));
            randomList(r);
        }
        // 19. extra vanilla biomes: while (nextBoolean()) { pick a vanilla biome, add a climate list }
        int extraBiomes = 0;
        while (r.nextBoolean()) {
            r.nextInt(VANILLA_BIOME_COUNT); // Biomes.getRandomVanillaBiome
            randomList(r);
            extraBiomes++;
        }
        // 20. custom block shade (1/7), six gaussian-jittered faces clamped to [0, 1]
        double[] customShade = null;
        if (r.nextInt(7) == 0) {
            customShade = new double[6];
            for (int i = 0; i < 6; i++) {
                customShade[i] = clamp(SHADE_BASE[i] + r.nextGaussian(), 0.0, 1.0);
            }
        }
        // 21. lightmap noise (1/4): three perlin noise instances consume the stream, nothing is kept
        boolean lightmapNoise = r.nextInt(4) == 0;
        if (lightmapNoise) {
            consumePerlin(r, -3); // IntStream.rangeClosed(-3, 0)
            consumePerlin(r, -2); // IntStream.rangeClosed(-2, 4)
            consumePerlin(r, -5); // IntStream.rangeClosed(-5, 0)
        }
        // 22. extra tint variants (1/3): 2..7 RGB triples
        double[] tintVariants = null;
        if (r.nextInt(3) == 0) {
            int count = r.nextInt(6) + 2;
            tintVariants = new double[count * 3];
            for (int i = 0; i < tintVariants.length; i++) {
                tintVariants[i] = r.nextFloat();
            }
        }
        // 23. generator seed + type
        int generatorSeed = r.nextInt();
        int generatorType = r.nextInt(3);

        return new DimensionSpec(
                id,
                zoomer,
                skyLight,
                genSeed,
                brightnessMix,
                ultraWarm,
                hasCeiling,
                fixedTime,
                fixedTimeValue,
                natural,
                endSky,
                ticksPerDay,
                fogA,
                fogB,
                foggy,
                sunSize,
                moonSize,
                sunTint,
                moonTint,
                cloudHeight,
                biomeSettingsSeed,
                List.copyOf(biomeIds),
                extraBiomes,
                customShade,
                lightmapNoise,
                tintVariants,
                generatorSeed,
                generatorType);
    }

    /** {@code Biome.ClimateParameters.randomList}: {@code do { 5 x nextFloat } while (nextBoolean())}. */
    private static void randomList(Random r) {
        do {
            for (int i = 0; i < 5; i++) {
                r.nextFloat();
            }
        } while (r.nextBoolean());
    }

    /**
     * Advanced perlin noise construction consumes {@code 262 * (i + 1)} draws of the main RNG,
     * where {@code i = -firstOctave}; the negative octaves use their own {@link Random}.
     */
    private static void consumePerlin(Random r, int firstOctave) {
        int levels = -firstOctave + 1;
        for (int i = 0; i < levels * 262; i++) {
            r.nextInt();
        }
    }

    /** {@code generateTint}: half of all dimensions get a random RGB, half stay white. */
    private static double[] tint(Random r) {
        if (r.nextBoolean()) {
            return new double[] {r.nextFloat(), r.nextFloat(), r.nextFloat()};
        }
        return new double[] {1.0, 1.0, 1.0};
    }

    private static double clamp(double value, double lo, double hi) {
        return value < lo ? lo : (value > hi ? hi : value);
    }

    // ---------------------------------------------------------------------------------------
    // Derived helpers (not part of the record state, never consume RNG)
    // ---------------------------------------------------------------------------------------

    /** Number of mixed biomes; always equal to {@code biomeIds.size()} (recorded in the golden vectors). */
    public int biomeCount() {
        return biomeIds.size();
    }

    /** The {@code ResourcePath} of the dimension: {@code dim_&lt;id&gt;}. */
    public String dimensionPath() {
        return "dim_" + id;
    }

    /** Human readable zoomer name, matching the original 1.16 classes. */
    public String zoomerName() {
        return switch (zoomer) {
            case ZOOMER_FUZZY_OFFSET -> "FuzzyOffset";
            case ZOOMER_FUZZY_OFFSET_CONSTANT_COLUMN -> "FuzzyOffsetConstantColumn";
            case ZOOMER_NEAREST_NEIGHBOR -> "NearestNeighbor";
            default -> "Unknown(" + zoomer + ")";
        };
    }

    /** Human readable generator name, matching the original 1.16 generators. */
    public String generatorTypeName() {
        return switch (generatorType) {
            case GENERATOR_SURFACE -> "surface";
            case GENERATOR_CAVES -> "caves";
            case GENERATOR_FLOATING -> "floating";
            default -> "unknown(" + generatorType + ")";
        };
    }

    /** True when the sky/fog tint is not the neutral white. */
    public boolean hasCustomSunTint() {
        return !Arrays.equals(sunTint, new double[] {1.0, 1.0, 1.0});
    }

    // ---------------------------------------------------------------------------------------
    // Arrays make records identity-comparable by default; make value semantics explicit.
    // ---------------------------------------------------------------------------------------

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DimensionSpec other)) {
            return false;
        }
        return id == other.id
                && zoomer == other.zoomer
                && skyLight == other.skyLight
                && genSeed == other.genSeed
                && Float.compare(brightnessMix, other.brightnessMix) == 0
                && ultraWarm == other.ultraWarm
                && hasCeiling == other.hasCeiling
                && fixedTime == other.fixedTime
                && Float.compare(fixedTimeValue, other.fixedTimeValue) == 0
                && natural == other.natural
                && endSky == other.endSky
                && Double.compare(ticksPerDay, other.ticksPerDay) == 0
                && Arrays.equals(fogA, other.fogA)
                && Arrays.equals(fogB, other.fogB)
                && foggy == other.foggy
                && Float.compare(sunSize, other.sunSize) == 0
                && Float.compare(moonSize, other.moonSize) == 0
                && Arrays.equals(sunTint, other.sunTint)
                && Arrays.equals(moonTint, other.moonTint)
                && cloudHeight == other.cloudHeight
                && biomeSettingsSeed == other.biomeSettingsSeed
                && biomeIds.equals(other.biomeIds)
                && extraBiomes == other.extraBiomes
                && Arrays.equals(customShade, other.customShade)
                && lightmapNoise == other.lightmapNoise
                && Arrays.equals(tintVariants, other.tintVariants)
                && generatorSeed == other.generatorSeed
                && generatorType == other.generatorType;
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(
                id, zoomer, skyLight, genSeed, brightnessMix, ultraWarm, hasCeiling, fixedTime,
                fixedTimeValue, natural, endSky, ticksPerDay, foggy, sunSize, moonSize,
                cloudHeight, biomeSettingsSeed, biomeIds, extraBiomes, lightmapNoise,
                generatorSeed, generatorType);
        result = 31 * result + Arrays.hashCode(fogA);
        result = 31 * result + Arrays.hashCode(fogB);
        result = 31 * result + Arrays.hashCode(sunTint);
        result = 31 * result + Arrays.hashCode(moonTint);
        result = 31 * result + Arrays.hashCode(customShade);
        result = 31 * result + Arrays.hashCode(tintVariants);
        return result;
    }

    @Override
    public String toString() {
        return "DimensionSpec[id=" + id
                + ", zoomer=" + zoomer
                + ", skyLight=" + skyLight
                + ", genSeed=" + genSeed
                + ", brightnessMix=" + brightnessMix
                + ", ultraWarm=" + ultraWarm
                + ", hasCeiling=" + hasCeiling
                + ", fixedTime=" + fixedTime
                + ", fixedTimeValue=" + fixedTimeValue
                + ", natural=" + natural
                + ", endSky=" + endSky
                + ", ticksPerDay=" + ticksPerDay
                + ", fogA=" + Arrays.toString(fogA)
                + ", fogB=" + Arrays.toString(fogB)
                + ", foggy=" + foggy
                + ", sunSize=" + sunSize
                + ", moonSize=" + moonSize
                + ", sunTint=" + Arrays.toString(sunTint)
                + ", moonTint=" + Arrays.toString(moonTint)
                + ", cloudHeight=" + cloudHeight
                + ", biomeSettingsSeed=" + biomeSettingsSeed
                + ", biomeIds=" + biomeIds
                + ", extraBiomes=" + extraBiomes
                + ", customShade=" + Arrays.toString(customShade)
                + ", lightmapNoise=" + lightmapNoise
                + ", tintVariants=" + Arrays.toString(tintVariants)
                + ", generatorSeed=" + generatorSeed
                + ", generatorType=" + generatorType
                + "]";
    }

    /** Read-only view helper used by tests and diagnostics. */
    public List<Integer> biomeIdList() {
        return Collections.unmodifiableList(biomeIds);
    }
}
