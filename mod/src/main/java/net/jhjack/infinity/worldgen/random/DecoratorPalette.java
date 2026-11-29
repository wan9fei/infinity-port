package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.heightproviders.BiasedToBottomHeight;
import net.minecraft.world.level.levelgen.heightproviders.VeryBiasedToBottomHeight;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.NoiseBasedCountPlacement;
import net.minecraft.world.level.levelgen.placement.NoiseThresholdCountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.RandomChancePlacement;
import net.minecraft.world.level.levelgen.placement.RarityFilter;

/**
 * 20w14's 38 {@code FeatureDecorator}s, mapped onto 26.3 {@link PlacementModifier} pipelines.
 *
 * <h2>Why this class decides the "feel" of a random dimension</h2>
 * In the original every one of the 32 feature draws then draws a decorator index
 * ({@code nextInt(38)}) and that decorator's own random configuration; the decorator decides how
 * many times and where the feature is placed inside the chunk. {@code COUNT_HEIGHTMAP} places the
 * feature up to 30 times on the surface, {@code DUNGEONS} places it 10–49 times anywhere in the
 * column, {@code COUNT_RANGE} 1–16 times in a height band. That is the real reason the wiki's
 * "geometric shapes everywhere / dungeon every few blocks" happens — it is the decorator, times
 * whatever the feature does internally, times the nesting of the selector features.
 *
 * <p>Every case below therefore reproduces the original's <b>expected count</b> and height rule
 * instead of picking a generic rarity:
 *
 * <table>
 *   <tr><th>original</th><th>positions per chunk</th><th>26.3 pipeline</th></tr>
 *   <tr><td>{@code nope}</td><td>1</td><td>empty list</td></tr>
 *   <tr><td>{@code count_heightmap}</td><td>1–30, on the surface</td>
 *       <td>{@code CountPlacement} + {@code InSquarePlacement} + {@code HeightmapPlacement}</td></tr>
 *   <tr><td>{@code dungeons}</td><td>10–49, anywhere in the column</td>
 *       <td>{@code CountPlacement(chance)} + uniform height band</td></tr>
 *   <tr><td>{@code chance_heightmap}</td><td>1, with probability 1/chance</td>
 *       <td>{@code RarityFilter} + …</td></tr>
 * </table>
 *
 * <h2>RNG contract</h2>
 * Each case draws exactly the values its 1.16 configuration factory drew ({@code
 * FrequencyDecoratorConfiguration#random} etc.), in the same order, so the draw stream inside one
 * feature draw keeps the original shape. Decorator <i>runtime</i> draws (e.g. the extra end island
 * of {@code 1/4}) are materialised at build time, which is distributionally identical because each
 * PlacedFeature is rebuilt from the same seed.
 *
 * <h2>Approximations</h2>
 * 26.3 has no height provider relative to the surface, so the original's
 * {@code random.nextInt(heightmap + 32)} becomes a uniform band over the port's world height. This
 * keeps "scattered through the column" without over-constraining the terrain.
 */
public final class DecoratorPalette {

    /** 26.3 world floor; the original's y=0 is the port's y=-64 for "underground" decorators. */
    private static final int WORLD_MIN = -64;
    /** Top of the port's playable band; the original's 0..255 maps onto -64..191. */
    private static final int WORLD_MAX = 320;
    /** 1.16 sea level, used by the magma decorator. */
    private static final int SEA_LEVEL = 63;

    private DecoratorPalette() {}

    /**
     * Builds the placement of one decorator draw.
     *
     * @param index  the 20w14 decorator index (0..37)
     * @param random the draw's RNG; consumed exactly as the original decorator's
     *               {@code random(Random)} factory did
     */
    public static List<PlacementModifier> build(int index, RandomSource random) {
        return switch (index) {
            // 0 nope: one position, the chunk origin.
            case 0 -> List.of();

            // 1 count_heightmap: n = nextInt(30) + 1 surfaces.
            case 1 -> surface(CountPlacement.of(random.nextInt(30) + 1), Heightmap.Types.WORLD_SURFACE_WG);

            // 2 count_top_solid: n = nextInt(30) + 1 ocean floors.
            case 2 -> surface(CountPlacement.of(random.nextInt(30) + 1), Heightmap.Types.OCEAN_FLOOR_WG);

            // 3 count_heightmap_32: n times, y = nextInt(surface + 32).
            case 3 -> band(CountPlacement.of(random.nextInt(30) + 1), WORLD_MIN, 160);

            // 4 count_heightmap_double: n times, y = nextInt(surface * 2).
            case 4 -> band(CountPlacement.of(random.nextInt(30) + 1), WORLD_MIN, 200);

            // 5 count_height_64: n times at y = 64.
            case 5 -> {
                int count = random.nextInt(30) + 1;
                yield fixedY(CountPlacement.of(count), 64);
            }

            // 6 noise_heightmap_32: noise threshold switches below/above counts.
            case 6 -> {
                int below = random.nextInt(10);
                double level = random.nextDouble() * 2.0 - 1.0;
                int above = below + random.nextInt(10);
                yield band(NoiseThresholdCountPlacement.of(level, below, above), WORLD_MIN, 160);
            }

            // 7 noise_heightmap_double.
            case 7 -> {
                int below = random.nextInt(10);
                double level = random.nextDouble() * 2.0 - 1.0;
                int above = below + random.nextInt(10);
                yield band(NoiseThresholdCountPlacement.of(level, below, above), WORLD_MIN, 200);
            }

            // 8 chance_heightmap: one surface position with probability 1/chance.
            case 8 -> surface(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10),
                    Heightmap.Types.WORLD_SURFACE_WG);

            // 9 chance_heightmap_double.
            case 9 -> band(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10), WORLD_MIN, 200);

            // 10 chance_passthrough: the chunk origin with probability 1/chance.
            case 10 -> List.of(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10),
                    BiomeFilter.biome());

            // 11 chance_top_solid_heightmap.
            case 11 -> surface(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10),
                    Heightmap.Types.OCEAN_FLOOR_WG);

            // 12 count_extra_heightmap: count, plus extraCount with probability extraChance.
            case 12 -> {
                int count = random.nextInt(20) + 1;
                float extraChance = random.nextFloat() / 20.0F;
                int extraCount = random.nextInt(10);
                int extra = random.nextFloat() < extraChance ? extraCount : 0;
                yield surface(CountPlacement.of(count + extra), Heightmap.Types.WORLD_SURFACE_WG);
            }

            // 13 count_range: count positions in [bottom, max - top).
            case 13 -> {
                int count = random.nextInt(16) + 1;
                int bottom = random.nextInt(11) + 1;
                int top = random.nextInt(11) + 1;
                int max = bottom + top + random.nextInt(70) + 1;
                yield band(CountPlacement.of(count), bottom, max - top);
            }

            // 14 count_biased_range: same band, biased towards the bottom.
            case 14 -> {
                int count = random.nextInt(16) + 1;
                int bottom = random.nextInt(11) + 1;
                int top = random.nextInt(11) + 1;
                int max = bottom + top + random.nextInt(70) + 1;
                yield biased(CountPlacement.of(count), bottom, max - top, false);
            }

            // 15 count_very_biased_range: strongly bottom-biased.
            case 15 -> {
                int count = random.nextInt(16) + 1;
                int bottom = random.nextInt(11) + 1;
                int top = random.nextInt(11) + 1;
                int max = bottom + top + random.nextInt(70) + 1;
                yield biased(CountPlacement.of(count), bottom, max - top, true);
            }

            // 16 random_count_range: nextInt(count) positions.
            case 16 -> {
                int count = random.nextInt(16) + 1;
                int bottom = random.nextInt(11) + 1;
                int top = random.nextInt(11) + 1;
                int max = bottom + top + random.nextInt(70) + 1;
                yield band(CountPlacement.of(UniformInt.of(0, Math.max(1, count) - 1)),
                        bottom, max - top);
            }

            // 17 chance_range: one position in the band with probability chance.
            case 17 -> {
                int bottom = random.nextInt(11);
                int topOffset = random.nextInt(11);
                float chance = random.nextFloat();
                int top = bottom + topOffset + random.nextInt(70);
                yield band(RarityFilter.onAverageOnceEvery(rarity(chance)),
                        bottom, top - topOffset);
            }

            // 18 count_chance_heightmap: count draws, each kept with probability chance.
            case 18 -> {
                int count = random.nextInt(10) + 1;
                float chance = random.nextFloat() / 1.2F;
                yield List.copyOf(withBiome(List.of(CountPlacement.of(count),
                        new RandomChancePlacement(chance),
                        InSquarePlacement.spread(),
                        HeightmapPlacement.onHeightmap(Heightmap.Types.WORLD_SURFACE_WG))));
            }

            // 19 count_chance_heightmap_double.
            case 19 -> {
                int count = random.nextInt(10) + 1;
                float chance = random.nextFloat() / 1.2F;
                yield List.copyOf(withBiome(List.of(CountPlacement.of(count),
                        new RandomChancePlacement(chance),
                        InSquarePlacement.spread(), uniform(WORLD_MIN, 200))));
            }

            // 20 count_depth_average: count positions around a baseline, triangular spread.
            case 20 -> {
                int count = random.nextInt(10) + 1;
                int baseline = random.nextInt(16);
                int spread = random.nextInt(16) + 1;
                yield List.copyOf(withBiome(List.of(CountPlacement.of(count), InSquarePlacement.spread(),
                        HeightRangePlacement.triangle(offset(baseline - spread), offset(baseline + spread)))));
            }

            // 21 top_solid_heightmap: exactly one ocean floor position.
            case 21 -> surface(CountPlacement.of(1), Heightmap.Types.OCEAN_FLOOR_WG);

            // 22 top_solid_heightmap_range: min..max positions on the ocean floor.
            case 22 -> {
                int min = random.nextInt(10);
                int max = min + random.nextInt(20) + 1;
                yield surface(CountPlacement.of(UniformInt.of(min, Math.max(min, max - 1))),
                        Heightmap.Types.OCEAN_FLOOR_WG);
            }

            // 23 top_solid_heightmap_noise_biased: noise decides the count.
            case 23 -> {
                int ratio = random.nextInt(80);
                int factor = random.nextInt(80);
                double offset = random.nextFloat() / 4.0F;
                Heightmap.Types type = random.nextBoolean()
                        ? Heightmap.Types.WORLD_SURFACE_WG : Heightmap.Types.OCEAN_FLOOR_WG;
                yield surface(NoiseBasedCountPlacement.of(ratio, factor, offset), type);
            }

            // 24 carving_mask: original walks the carving mask; approximated by an underground band.
            case 24 -> {
                random.nextInt(2);          // GenerationStep.Carving
                random.nextFloat();         // probability
                yield band(CountPlacement.of(UniformInt.of(1, 8)), WORLD_MIN, 64);
            }

            // 25 forest_rock: nextInt(count) surface positions.
            case 25 -> {
                int count = random.nextInt(30) + 1;
                yield surface(CountPlacement.of(UniformInt.of(0, count - 1)),
                        Heightmap.Types.WORLD_SURFACE_WG);
            }

            // 26 hell_fire: 1..count positions, y = nextInt(120) + 4.
            case 26 -> {
                int count = random.nextInt(30) + 1;
                yield band(CountPlacement.of(UniformInt.of(1, count)), 4, 124);
            }

            // 27 magma: count positions around half the sea level.
            case 27 -> {
                int count = random.nextInt(30) + 1;
                int middle = SEA_LEVEL / 2 + 1;
                yield band(CountPlacement.of(count), middle - 5, middle + 6);
            }

            // 28 emerald_ore: 3..8 positions at y = nextInt(28) + 4.
            case 28 -> band(CountPlacement.of(UniformInt.of(3, 8)), 4, 32);

            // 29 lava_lake: one deep position with probability 1/(chance / 10).
            case 29 -> {
                int chance = random.nextInt(40) + 10;
                yield band(RarityFilter.onAverageOnceEvery(Math.max(1, chance / 10)), WORLD_MIN, 40);
            }

            // 30 water_lake: one position anywhere with probability 1/chance.
            case 30 -> band(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10), WORLD_MIN, 200);

            // 31 dungeons: chance (10..49) positions anywhere — the "dungeon every few blocks" case.
            case 31 -> band(CountPlacement.of(random.nextInt(40) + 10), WORLD_MIN, 200);

            // 32 dark_oak_tree: exactly 16 surface positions on a jittered 4x4 grid.
            case 32 -> surface(CountPlacement.of(16), Heightmap.Types.WORLD_SURFACE_WG);

            // 33 iceberg: one position with probability 1/chance, 4..11 blocks inside the chunk.
            case 33 -> surface(RarityFilter.onAverageOnceEvery(random.nextInt(40) + 10),
                    Heightmap.Types.WORLD_SURFACE_WG);

            // 34 light_gem_chance: nextInt(nextInt(count) + 1) positions.
            case 34 -> {
                int count = random.nextInt(30) + 1;
                yield band(CountPlacement.of(UniformInt.of(0, Math.max(1, count) - 1)), 4, 124);
            }

            // 35 end_island: 1/14 chance of one island, 1/4 chance of a second, y = 55 + nextInt(16).
            case 35 -> {
                int islands = random.nextInt(4) == 0 ? 2 : 1;
                yield band(CountPlacement.of(islands), 55, 71, RarityFilter.onAverageOnceEvery(14));
            }

            // 36 chorus_plant: nextInt(5) surface positions, one block above the ground.
            case 36 -> surface(CountPlacement.of(UniformInt.of(0, 4)), Heightmap.Types.WORLD_SURFACE_WG);

            // 37 end_gateway: 1/700 chance, y = surface + 3 + nextInt(7).
            case 37 -> surface(RarityFilter.onAverageOnceEvery(700), Heightmap.Types.WORLD_SURFACE_WG);

            default -> List.of();
        };
    }

    // ---------------------------------------------------------------------------------------
    // Shape count cap
    // ---------------------------------------------------------------------------------------

    /**
     * Clamps every {@link CountPlacement} of {@code modifiers} to {@code cap} placements.
     *
     * <p>This is the fix for the 49× multiplier: 20w14 draws the decorator independently of the
     * feature, so a {@code shape} draw (index 73) that happens to draw {@code dungeons} (index 31,
     * 10–49 positions) or any of the other count decorators places its solid up to 49 times in one
     * chunk. {@code shapeMaxCount} (default 6) bounds that, while every other feature keeps its
     * original density — only shape features are clamped, see
     * {@link DrawContext#drawDecorated()}.
     *
     * <h2>RNG contract</h2>
     * The clamp is applied <b>after</b> {@link #build(int, RandomSource)} has consumed the decorator's
     * configuration, and it clamps the <em>sampled</em> value ({@link ClampedIntProvider#sample}) instead
     * of replacing the provider with a constant. {@code UniformInt.sample} therefore still draws the
     * same single value from the chunk's decorator stream, so no other feature of the chunk moves.
     *
     * @param modifiers the pipeline built by {@link #build(int, RandomSource)}
     * @param cap       maximum placements per chunk; a non-positive value returns {@code modifiers}
     * @return a new list with the clamped count, or {@code modifiers} when nothing had to change
     */
    public static List<PlacementModifier> clampCounts(List<PlacementModifier> modifiers, int cap) {
        if (cap <= 0 || modifiers.isEmpty()) {
            return modifiers;
        }
        List<PlacementModifier> clamped = null;
        for (int i = 0; i < modifiers.size(); i++) {
            PlacementModifier modifier = modifiers.get(i);
            if (modifier instanceof CountPlacement count) {
                if (count.count().maxInclusive() <= cap) {
                    continue;
                }
                if (clamped == null) {
                    clamped = new ArrayList<>(modifiers);
                }
                clamped.set(i, CountPlacement.of(new ClampedIntProvider(count.count(), cap)));
            }
        }
        return clamped == null ? modifiers : List.copyOf(clamped);
    }

    /**
     * An {@link IntProvider} that samples its delegate unchanged and only lowers the result.
     *
     * <p>{@link #sample(RandomSource)} deliberately calls the delegate first: the draw happens even
     * when the value is clipped, which is what keeps the RNG stream identical.
     */
    public record ClampedIntProvider(IntProvider delegate, int cap) implements IntProvider {

        public ClampedIntProvider {
            if (delegate == null) {
                throw new IllegalArgumentException("delegate must not be null");
            }
            if (cap <= 0) {
                throw new IllegalArgumentException("cap must be positive, got " + cap);
            }
        }

        @Override
        public int sample(RandomSource random) {
            return Math.min(this.cap, Math.max(0, this.delegate.sample(random)));
        }

        @Override
        public int minInclusive() {
            return Math.min(this.cap, Math.max(0, this.delegate.minInclusive()));
        }

        @Override
        public int maxInclusive() {
            return Math.min(this.cap, Math.max(0, this.delegate.maxInclusive()));
        }

        /**
         * The delegate's codec: the clamp is a runtime-only cost cap, and a serialised placed feature
         * keeps the exact shape the 20w14 palette drew.
         */
        @Override
        public MapCodec<? extends IntProvider> codec() {
            return this.delegate.codec();
        }

        @Override
        public String toString() {
            return "clamped(" + this.delegate + ",<=" + this.cap + ")";
        }
    }

    // ---------------------------------------------------------------------------------------
    // Pipeline helpers
    // ---------------------------------------------------------------------------------------

    /**
     * The safe subset of a decorator pipeline for a <b>nested</b> feature.
     *
     * <p>20w14 applies a decorator a second time inside {@code decorated}/{@code random_selector}:
     * the outer decorator picks a position in the chunk, the inner one spreads again from there. In
     * 1.16 that was harmless because features simply wrote wherever they landed. 26.3's
     * {@code WorldGenRegion} only contains the generating chunk and one ring of neighbours, so a
     * second spread can push the position two chunks away, and the feature then fails with
     * {@code Requested chunk unavailable} (or 26.3 logs "unsafe terrain read ... distance: 2").
     *
     * <p>Keeping only the position-preserving filters preserves what a nested decorator means for
     * 20w14 — "place it again, here, if this block/rarity still matches" — without moving the
     * position out of the write radius. The counts of the outer decorator are unaffected, so the
     * visible density still comes from the top-level draw.
     *
     * <p>{@link BiomeFilter} is deliberately dropped as well: when a parent feature places a child
     * {@code PlacedFeature}, 26.3 has no registered top-level feature for the child (it is a
     * {@code Holder.direct}), and {@code BiomeFilter} throws
     * {@code "Tried to biome check an unregistered feature"}. The parent already ran the biome
     * check at the top level, so the child cannot leave the biome anyway.
     */
    public static List<PlacementModifier> anchored(List<PlacementModifier> modifiers) {
        List<PlacementModifier> kept = new ArrayList<>(modifiers.size());
        for (PlacementModifier modifier : modifiers) {
            if (modifier instanceof BiomeFilter) {
                continue;
            }
            if (modifier instanceof net.minecraft.world.level.levelgen.placement.PlacementFilter) {
                kept.add(modifier);
            }
        }
        return List.copyOf(kept);
    }

    /** count + in-square + heightmap + biome filter. */
    private static List<PlacementModifier> surface(PlacementModifier first, Heightmap.Types type) {
        return List.copyOf(withBiome(List.of(first, InSquarePlacement.spread(),
                HeightmapPlacement.onHeightmap(type))));
    }

    /** count + in-square + uniform band + biome filter. */
    private static List<PlacementModifier> band(PlacementModifier first, int min, int max) {
        return List.copyOf(withBiome(List.of(first, InSquarePlacement.spread(), uniform(min, max))));
    }

    /** count + in-square + fixed y + biome filter. */
    private static List<PlacementModifier> fixedY(PlacementModifier first, int y) {
        return List.copyOf(withBiome(List.of(first, InSquarePlacement.spread(), uniform(y, y))));
    }

    /** rarity + count + in-square + band + biome filter (the end-island shape). */
    private static List<PlacementModifier> band(PlacementModifier count, int min, int max,
                                                PlacementModifier rarity) {
        return List.copyOf(withBiome(List.of(rarity, count, InSquarePlacement.spread(), uniform(min, max))));
    }

    /** count + bottom-biased height provider. */
    private static List<PlacementModifier> biased(PlacementModifier count, int min, int max,
                                                  boolean veryBiased) {
        VerticalAnchor low = offset(min);
        VerticalAnchor high = offset(max);
        var provider = veryBiased
                ? VeryBiasedToBottomHeight.of(low, high, 1)
                : BiasedToBottomHeight.of(low, high, 1);
        return List.copyOf(withBiome(List.of(count, InSquarePlacement.spread(),
                HeightRangePlacement.of(provider))));
    }

    private static PlacementModifier uniform(int min, int max) {
        return HeightRangePlacement.uniform(offset(min), offset(max));
    }

    private static VerticalAnchor offset(int y) {
        return VerticalAnchor.absolute(y);
    }

    /** {@code 1/chance} as a rarity, clamped so a zero chance never becomes an infinite one. */
    private static int rarity(float chance) {
        if (chance <= 0.0F) {
            return 1;
        }
        return Math.max(1, Math.round(1.0F / chance));
    }

    /**
     * Appends the biome filter that makes a placed feature only run in the biome of its position.
     *
     * <p>The original gets that for free: features belong to a biome's feature list and are only
     * scheduled in chunks of that biome. 26.3's {@code PlacedFeature} is resolved for a whole chunk,
     * so the explicit filter is what keeps a shared palette (the same 32 features attached to every
     * generated biome) from leaking into a neighbour.
     */
    private static List<PlacementModifier> withBiome(List<PlacementModifier> modifiers) {
        List<PlacementModifier> all = new ArrayList<>(modifiers.size() + 1);
        all.addAll(modifiers);
        all.add(BiomeFilter.biome());
        return all;
    }
}
