package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.worldgen.BiomeMap;

/**
 * The biome/climate table of one 20w14 dimension, replayed from the dimension RNG.
 *
 * <h2>Why a replay instead of a new field on {@link DimensionSpec}</h2>
 * 20w14's {@code DimensionGenerator.GeneratedDimension} builds a
 * {@code MultiNoiseBiomeSourceSettings} in the middle of its constructor (step 18/19 of the stream)
 * and hands it to the biome source; the <i>dimension</i> object keeps neither the climate lists nor
 * the ids of the extra vanilla biomes. {@link DimensionSpec} only records {@code biomeIds} and the
 * <i>count</i> of extras. Replaying the very same {@link Random} stream here recovers the rest without
 * touching {@code DimensionSpec} (which is pinned by golden-value tests).
 *
 * <h2>What is replayed</h2>
 * <pre>
 * new Random(genSeed)
 *   step 1      nextFloat                              brightness mix
 *   step 2      nextInt(5)                             ultra warm
 *   step 3      nextBoolean                            has ceiling
 *   step 4/5    nextBoolean, nextFloat                 fixed time + value
 *   step 6      nextBoolean                            natural
 *   step 7      nextInt(8)                             end sky
 *   step 8      nextGaussian                           ticks per day
 *   step 9/10   3 x nextDouble, 3 x nextDouble         fog A, fog B
 *   step 11     nextBoolean                            foggy
 *   step 12/13  nextGaussian, nextGaussian             sun / moon size
 *   step 14/15  nextBoolean? 3 x nextFloat : -         sun / moon tint
 *   step 16     nextInt(255)                           cloud height
 *   step 17     nextInt                                <b>biomeSettingsSeed</b>
 *   step 18     nextInt(15); 0..12 x (nextInt, rest of the climate list)
 *   step 19     while (nextBoolean()) nextInt(81) + rest of the climate list
 * </pre>
 *
 * <p>The call order is load bearing and is a line-by-line copy of {@code DimensionSpec.from(int)}; the
 * unit test replays both for hundreds of ids and asserts that the replayed ids and the extra count
 * agree, so the two cannot drift apart silently.
 *
 * <p>Pure JVM code: it imports no Minecraft types and can be exercised without bootstrapping a
 * registry.
 */
public final class BiomeClimatePlan {

    /** 20w14's {@code Biomes.VANILLA_BIOMES.size()}: {@code getRandomVanillaBiome} draws this bound. */
    public static final int VANILLA_BIOME_COUNT = DimensionSpec.VANILLA_BIOME_COUNT;

    /** {@code Biome.ClimateParameters}: four climate axes in [-1, 1] plus a weight in [0.5, 1]. */
    public record ClimatePoint(float temperature, float humidity, float altitude, float weirdness,
                               float weight) {

        /**
         * {@code Biome.ClimateParameters#fitness} — <b>smaller wins</b>, and the negative weight term
         * is what makes a high weight pull a biome towards the sample.
         */
        public float fitness(ClimatePoint target) {
            return (this.temperature - target.temperature) * (this.temperature - target.temperature)
                    + (this.humidity - target.humidity) * (this.humidity - target.humidity)
                    + (this.altitude - target.altitude) * (this.altitude - target.altitude)
                    + (this.weirdness - target.weirdness) * (this.weirdness - target.weirdness)
                    - (this.weight - target.weight) * (this.weight - target.weight);
        }

        /** The neutral point used when a dimension has no climate data at all. */
        public static ClimatePoint neutral() {
            return new ClimatePoint(0.0F, 0.0F, 0.0F, 0.0F, 1.0F);
        }
    }

    /** One biome with the climate points that make it selectable. */
    public record BiomeClimate(int oldId, List<ClimatePoint> points) {

        public BiomeClimate {
            points = List.copyOf(points);
        }
    }

    private final int genSeed;
    private final List<BiomeClimate> dimensionBiomes;
    private final List<BiomeClimate> extraBiomes;

    private BiomeClimatePlan(int genSeed, List<BiomeClimate> dimensionBiomes,
                             List<BiomeClimate> extraBiomes) {
        this.genSeed = genSeed;
        this.dimensionBiomes = List.copyOf(dimensionBiomes);
        this.extraBiomes = List.copyOf(extraBiomes);
    }

    /**
     * Replays the stream of {@code id}.
     *
     * <p>Never touches {@link DimensionSpec}'s own stream: it starts from a fresh {@link Random} seeded
     * with {@link DimensionSpec#genSeed()} and consumes exactly the same draws.
     */
    public static BiomeClimatePlan from(int id) {
        DimensionSpec spec = DimensionSpec.from(id);
        return fromSeed(spec.genSeed());
    }

    /**
     * The replay itself, for a known spec-stream seed.
     *
     * @param genSeed {@code DimensionSpec#genSeed()} — the seed of the spec stream, <b>not</b> the
     *                generator seed
     */
    public static BiomeClimatePlan fromSeed(int genSeed) {
        Random random = new Random(genSeed);

        // ---- steps 1..17: everything the dimension object keeps; only the draws matter here ----
        random.nextFloat();                 // 1  brightness mix
        random.nextInt(5);                  // 2  ultra warm
        random.nextBoolean();               // 3  has ceiling
        random.nextBoolean();               // 4  fixed time
        random.nextFloat();                 // 5  fixed time value
        random.nextBoolean();               // 6  natural
        random.nextInt(8);                  // 7  end sky
        random.nextGaussian();              // 8  ticks per day
        random.nextDouble();                // 9  fog A x
        random.nextDouble();                //    fog A y
        random.nextDouble();                //    fog A z
        random.nextDouble();                // 10 fog B x
        random.nextDouble();                //    fog B y
        random.nextDouble();                //    fog B z
        random.nextBoolean();               // 11 foggy
        random.nextGaussian();              // 12 sun size
        random.nextGaussian();              // 13 moon size
        consumeTint(random);                // 14 sun tint
        consumeTint(random);                // 15 moon tint
        random.nextInt(255);                // 16 cloud height
        random.nextInt();                   // 17 biomeSettingsSeed

        // ---- step 18: the dimension's own (mixed) biomes ----
        // 20w14: IntStream.range(2, nextInt(15)).mapToObj(i -> abs(nextInt()))
        int nextInt15 = random.nextInt(15);
        int count = Math.max(0, nextInt15 - 2);
        List<BiomeClimate> dimensionBiomes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int oldId = Math.abs(random.nextInt());
            dimensionBiomes.add(new BiomeClimate(oldId, drawClimateList(random)));
        }

        // ---- step 19: extra vanilla biomes, while (nextBoolean()) ----
        List<BiomeClimate> extraBiomes = new ArrayList<>();
        List<Integer> vanillaOrder = vanillaOrder();
        while (random.nextBoolean()) {
            int pick = random.nextInt(VANILLA_BIOME_COUNT);
            List<ClimatePoint> points = drawClimateList(random);
            // The original picks a *registered* 1.16 biome from Biomes.VANILLA_BIOMES, i.e. the
            // registration order of the 20w14 Biomes class. BiomeMap's resource preserves exactly
            // that order (it was generated from the class), so the index maps 1:1 onto an old id.
            int oldId = vanillaOrder.get(Math.min(pick, vanillaOrder.size() - 1));
            extraBiomes.add(new BiomeClimate(oldId, points));
        }
        return new BiomeClimatePlan(genSeed, dimensionBiomes, extraBiomes);
    }

    /**
     * The 81 vanilla biome ids of 20w14 in {@code Biomes.VANILLA_BIOMES} order.
     *
     * <p>{@link BiomeMap#entries()} is a {@code LinkedHashMap} in resource order, and that resource was
     * generated from the 20w14 {@code Biomes.register(int, String, Biome)} calls — so its key order is
     * the registration order the RNG indexes into. The unit test pins the size and both ends.
     */
    public static List<Integer> vanillaOrder() {
        return new ArrayList<>(BiomeMap.entries().keySet());
    }

    /** {@code Biome.ClimateParameters.randomList}: one or more points, {@code do … while (nextBoolean)}. */
    private static List<ClimatePoint> drawClimateList(Random random) {
        List<ClimatePoint> points = new ArrayList<>(1);
        do {
            points.add(drawClimatePoint(random));
        } while (random.nextBoolean());
        return points;
    }

    /** {@code Biome.ClimateParameters.random}: four {@code nextFloat()*2-1}, then {@code f/2+0.5}. */
    private static ClimatePoint drawClimatePoint(Random random) {
        return new ClimatePoint(
                random.nextFloat() * 2.0F - 1.0F,
                random.nextFloat() * 2.0F - 1.0F,
                random.nextFloat() * 2.0F - 1.0F,
                random.nextFloat() * 2.0F - 1.0F,
                random.nextFloat() / 2.0F + 0.5F);
    }

    /** {@code generateTint}: half of all dimensions get three floats, the other half none at all. */
    private static void consumeTint(Random random) {
        if (random.nextBoolean()) {
            random.nextFloat();
            random.nextFloat();
            random.nextFloat();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    /** {@code DimensionSpec#genSeed()} of the replayed stream. */
    public int genSeed() {
        return genSeed;
    }

    /** The biomes of step 18, in draw order. */
    public List<BiomeClimate> dimensionBiomes() {
        return dimensionBiomes;
    }

    /** The extra vanilla biomes of step 19, in draw order (may repeat an id). */
    public List<BiomeClimate> extraBiomes() {
        return extraBiomes;
    }

    /** The {@code biomeIds} of step 18 (must equal {@code DimensionSpec#biomeIds()}). */
    public List<Integer> biomeIds() {
        List<Integer> ids = new ArrayList<>(dimensionBiomes.size());
        for (BiomeClimate biome : dimensionBiomes) {
            ids.add(biome.oldId());
        }
        return List.copyOf(ids);
    }

    /** {@code DimensionSpec#extraBiomes()}: the number of step-19 iterations (repeats included). */
    public int extraCount() {
        return extraBiomes.size();
    }

    /**
     * The final biome table, in {@code MultiNoiseBiomeSourceSettings} order.
     *
     * <p>Step 18 comes first; step 19 then <i>overwrites</i> the entry of a biome that was already
     * present, exactly like the original's {@code Map#put} in the {@code while} loop. Duplicate ids
     * inside step 18 keep their first entry (1.16's {@code Collectors.toMap} would have thrown on a
     * duplicate key, so a real 20w14 id can never produce one).
     */
    public Map<Integer, List<ClimatePoint>> climateByBiomeId() {
        Map<Integer, List<ClimatePoint>> merged = new LinkedHashMap<>();
        for (BiomeClimate biome : dimensionBiomes) {
            merged.putIfAbsent(biome.oldId(), biome.points());
        }
        for (BiomeClimate biome : extraBiomes) {
            merged.put(biome.oldId(), biome.points());
        }
        return merged;
    }

    /**
     * A deterministic climate list for a biome id the replay does not know.
     *
     * <p>Only reachable for ids that 20w14 never put in the table: the port synthesises one biome id
     * for a dimension whose {@code biomeIds} is empty (see {@code DimensionManager#biomePlan}), and a
     * generated biome may fall back to a vanilla key. Both must still be selectable, so this derives a
     * stable point from the id itself.
     */
    public static List<ClimatePoint> derivedPoints(int oldId) {
        Random random = new Random(oldId);
        return List.of(drawClimatePoint(random));
    }

    @Override
    public String toString() {
        return "BiomeClimatePlan[genSeed=" + genSeed + ", biomes=" + dimensionBiomes.size()
                + ", extras=" + extraBiomes.size() + "]";
    }
}
