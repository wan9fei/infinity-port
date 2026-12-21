package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.jspecify.annotations.Nullable;

/**
 * The ore pool and the host-agnostic plumbing shared by the random-dimension ore vein pass and the
 * fossil overlay randomisation.
 *
 * <h2>Why a random dimension needs its own ore pass</h2>
 * 26.3's own ore features ({@code OreFeature} with the vanilla {@code #stone_ore_replaceables} /
 * {@code #deepslate_ore_replaceables} rule tests) only replace a <b>hard-coded</b> set of stone-like
 * blocks ({@code docs/research/26-modern-features.md}). A 20w14 random dimension builds its
 * underground out of one arbitrarily drawn 1.16 ground block (plus the {@code sulfur}/{@code stone}
 * deep bands), so a {@code minecraft:ore_iron} placement almost never finds a legal target: the
 * dimension has no ores at all apart from the 20w14 "replace any block with a random decorative
 * block" features (palette indices 30/47/66), which are not real mineable ores.
 *
 * <p>This class therefore describes a pass that is <b>independent of the host material</b>: any block
 * that is not air, not a fluid and not replaceable (grass, flowers, torches, …) counts as "the
 * dimension's rock" and can be turned into an ore. The ore block itself is drawn from
 * {@link #POOL}, which contains the vanilla Overworld ores <i>and</i> their deepslate variants — so a
 * random dimension can contain deepslate diamond ore even though it has no deepslate terrain.
 *
 * <h2>Determinism</h2>
 * Everything here is a pure function of the arguments. {@link #pick(RandomSource)},
 * {@link #veinSize(int, int, RandomSource)} and {@link #veinOffsets(int)} are used from
 * {@link RandomOreFeature#place}, which 26.3 seeds per placed feature per chunk
 * ({@code WorldgenRandom#setFeatureSeed(decorationSeed, indexInStep, step)}, see
 * {@code ChunkGenerator#applyBiomeDecoration}), so the same dimension id always generates the same
 * veins in the same chunk: no {@code Math.random()}, no config read, no cache.
 *
 * <h2>Height rule</h2>
 * The placement pipeline ({@link #orePlacement()}) samples the whole build box's column height and
 * then goes a surface-relative depth below it ({@link SurfaceRelativeY}, tuned by
 * {@code ore.depth.min/max}); the feature itself applies the cheap "underground" gate of
 * {@link #isUnderground(int, int)}: a vein may only start below the local column top. Air candidates
 * are rejected by the host test anyway, but the gate keeps "ore in the open sky" impossible even
 * where a column has no terrain at all.
 *
 * <h2>Which feature uses it</h2>
 * Since the M40 change the default vein is {@link VanillaShapeOreFeature} (the vanilla
 * {@code OreFeature} ellipsoid chain with a random-pool replacement, see {@link OrePool}); this
 * class's legacy geometry ({@link #veinOffsets(int)}, the squashed sphere) is still the
 * {@code ore.veinModel=legacy} fallback through {@link RandomOreFeature}.
 */
public final class OrePalette {

    /**
     * The vanilla Overworld ores a random dimension can draw, including every deepslate variant.
     *
     * <p>Since M40 this is no longer the default vein material: {@link VanillaShapeOreFeature} draws
     * its blocks from {@link OrePool} (the dimension's own ground palette, which itself contains nine
     * of these ores). This list is the {@code ore.pool=ore} option and the fallback used for the
     * share of a vein that {@code ore.replacement.chance} leaves as a real ore.
     *
     * <p>{@code docs/research/75-random-ores-fossils-chorus.md} §2 explains the choice: the task
     * requires "deepslate diamond ore" to be possible in a dimension that has no deepslate. Nether
     * ores are deliberately not in the pool — a random dimension is a fake Overworld, and
     * {@code nether_quartz_ore}/{@code nether_gold_ore} would be the only "Nether" blocks in it.
     * Reordering this list changes which dimension gets which ore only through the per-chunk RNG
     * (the draw is {@code nextInt(POOL.size())}), so the order is not golden-locked.
     */
    public static final List<BlockState> POOL = List.of(
            Blocks.COAL_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_COAL_ORE.defaultBlockState(),
            Blocks.IRON_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(),
            Blocks.COPPER_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState(),
            Blocks.GOLD_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState(),
            Blocks.REDSTONE_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState(),
            Blocks.LAPIS_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState(),
            Blocks.DIAMOND_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(),
            Blocks.EMERALD_ORE.defaultBlockState(),
            Blocks.DEEPSLATE_EMERALD_ORE.defaultBlockState());

    /** Smallest vein of one placement ({@code docs/research/75-random-ores-fossils-chorus.md} §2). */
    public static final int MIN_VEIN_SIZE = 4;
    /** Largest vein of one placement; the vein stops after this many accepted host blocks. */
    public static final int MAX_VEIN_SIZE = 12;

    /** Fewest ore placements attempted per chunk (vanilla {@code ore_coal} is 20). */
    public static final int MIN_PLACEMENTS_PER_CHUNK = 12;
    /** Most ore placements attempted per chunk. */
    public static final int MAX_PLACEMENTS_PER_CHUNK = 24;

    /**
     * A vein may only start this many blocks below the first-free block of its column.
     *
     * <p>{@link #isUnderground(int, int)} therefore rejects the surface layer and everything above
     * it; with the maximum vein radius of 3 no block of the vein can reach the local surface either,
     * so a random-dimension ground plane never sprouts visible ore.
     */
    public static final int SURFACE_MARGIN = 4;

    /** {@code Heightmap.Types#OCEAN_FLOOR_WG}: the top of the solid/water column, the port's "ground". */
    public static final Heightmap.Types GROUND_HEIGHTMAP = Heightmap.Types.OCEAN_FLOOR_WG;

    private OrePalette() {}

    /** The ore pool, for tests and for the fossil overlay (see {@link PortFossilFeature}). */
    public static List<BlockState> pool() {
        return POOL;
    }

    /**
     * One ore state drawn uniformly from {@link #POOL}; deterministic for a given RNG stream.
     *
     * <p>Consumes exactly one {@code nextInt}. A {@code null} random (a test, or a future caller that
     * has no stream) yields {@link #DEFAULT_ORE} instead of throwing: the pass then still produces a
     * visible vein rather than skipping the placement.
     */
    public static BlockState pick(@Nullable RandomSource random) {
        if (random == null) {
            return DEFAULT_ORE;
        }
        return POOL.get(random.nextInt(POOL.size()));
    }

    /** The ore a caller with no RNG stream gets ({@code coal_ore}, the fossil overlay's own block). */
    public static final BlockState DEFAULT_ORE = Blocks.COAL_ORE.defaultBlockState();

    /**
     * The number of blocks this vein of one placement tries to write, drawn in {@code [min, max]}.
     *
     * <p>Consumes exactly one {@code nextInt} from {@code random}, so a caller can rely on the RNG
     * stream shape (see {@link RandomOreFeature#place}).
     */
    public static int veinSize(int min, int max, RandomSource random) {
        if (min <= 0 || max < min) {
            throw new IllegalArgumentException("invalid vein size range " + min + ".." + max);
        }
        return min + random.nextInt(max - min + 1);
    }

    /**
     * Whether {@code state} is a legal host block for a vein.
     *
     * <p>The task's rule: not air, not a fluid, not replaceable. This is deliberately
     * material-agnostic — stone, deepslate, dirt, sand, terracotta, wool, glass, ... all count — which
     * is the entire point of the pass: the random dimension's rock is an arbitrary block.
     *
     * <p>{@code canBeReplaced()} is the right API for "not replaceable": it is what the game itself
     * asks before letting a block be placed into another one, so grass, flowers, torches, snow
     * layers, water and air all return true and are skipped, while every full/craftable block returns
     * false. It does not require a level or a position, so this stays a pure function.
     */
    public static boolean isHost(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        // A vein may pass through an earlier structure. Leave workstations, chests, archaeology
        // blocks and all other indexed positions intact, including their associated metadata.
        if (indexed(state)) return false;
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.is(BlockTags.REPLACEABLE)) {
            // The tag is the game's own definition of "a block something else may be placed into":
            // grass, ferns, torches, snow layers, fire, vines, ... Nothing in that set is rock, so a
            // vein must never turn any of it into ore (that is what "replace the stone that the
            // random ground took the place of" means).
            return false;
        }
        return !state.canBeReplaced();
    }

    static boolean indexed(BlockState state) {
        return state.hasBlockEntity() || PoiTypes.hasPoi(state);
    }

    /**
     * Whether a vein starting at {@code originY} is "underground" in a column whose heightmap value is
     * {@code columnHeight}.
     *
     * <p>{@code columnHeight} is the first-free y of the column
     * ({@link Heightmap.Types#OCEAN_FLOOR_WG}, i.e. one above the top solid/water block), so the
     * surface layer is {@code columnHeight - 1} and the rule "start at least {@link #SURFACE_MARGIN}
     * blocks below the first-free block" becomes {@code originY <= columnHeight - SURFACE_MARGIN}.
     * Everything above — including the open air of a floating dimension — is rejected before any
     * block is read, which is what keeps the pass cheap in sky-heavy presets.
     */
    public static boolean isUnderground(int originY, int columnHeight) {
        return originY <= columnHeight - SURFACE_MARGIN;
    }

    /**
     * The block offsets of one vein, in write order, nearest to the origin first.
     *
     * <p>A squashed sphere (vertical radius {@code 0.75 × horizontal}, so veins read as horizontal
     * blobs like vanilla ore) rasterised on the integer lattice. {@link RandomOreFeature} writes the
     * first {@code <= veinSize} offsets whose world block passes {@link #isHost(BlockState)}; the
     * offsets themselves are RNG-free, which makes the geometry testable without a level.
     *
     * <p>The radius grows with the vein size: sizes 4–7 use radius 1 (5 lattice points), 8–11 use
     * radius 2 (33 points) and 12 uses radius 3 (~85 points), so a size-12 vein has enough candidates
     * to find up to 12 host blocks in almost any underground.
     *
     * @param veinSize 4..12 (see {@link #MIN_VEIN_SIZE}/{@link #MAX_VEIN_SIZE}); clamped defensively
     * @return an immutable, deterministic list of offsets
     */
    public static List<BlockPos> veinOffsets(int veinSize) {
        int size = Math.max(1, veinSize);
        int radius = veinRadius(size);
        double verticalRadius = radius * 0.75D;
        List<BlockPos> offsets = new ArrayList<>();
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    double x = dx / (double) radius;
                    double y = dy / verticalRadius;
                    double z = dz / (double) radius;
                    if (x * x + y * y + z * z <= 1.0D) {
                        offsets.add(new BlockPos(dx, dy, dz));
                    }
                }
            }
        }
        offsets.sort(Comparator
                .comparingInt((BlockPos pos) -> pos.getX() * pos.getX()
                        + pos.getY() * pos.getY() + pos.getZ() * pos.getZ())
                .thenComparingInt(BlockPos::getY)
                .thenComparingInt(BlockPos::getX)
                .thenComparingInt(BlockPos::getZ));
        return List.copyOf(offsets);
    }

    /**
     * The integer horizontal radius used by {@link #veinOffsets(int)} (0 is never returned).
     *
     * <p>Chosen so the rasterised ellipsoid always offers <b>at least</b> {@code veinSize} lattice
     * points. Measured on the actual rasterisation ({@link #veinOffsets}, vertical radius
     * {@code 0.75 ×} horizontal):
     *
     * <pre>
     *   radius 1 ->  5 points (the y=0 plane only: the squashed sphere is one block tall)
     *   radius 2 -> 23 points
     *   radius 3 -> 63 points
     * </pre>
     *
     * so radius 1 covers sizes 4..5 and radius 2 covers 6..12. The unit test pins the "at least
     * {@code veinSize} candidates" property for the whole 4..12 band, so a future change to either
     * the radius table or the rasterisation fails loudly instead of silently producing short veins.
     */
    public static int veinRadius(int veinSize) {
        int size = Math.max(1, veinSize);
        if (size <= 5) {
            return 1;
        }
        if (size <= 12) {
            return 2;
        }
        return 3;
    }

    /**
     * The placement pipeline of the ore pass: count, in-square, <b>surface-relative</b> height, biome
     * filter.
     *
     * <h2>Why the height is relative to the column's surface, not to the build box</h2>
     * The first implementation used {@code HeightRangePlacement.triangle(above_bottom(4),
     * below_top(8))}, i.e. an <b>absolute</b> band whose peak sits at the middle of the build box
     * (~y=125 in the -64..319 overworld shape). The live check on 2026-11-23 then found <b>no ore at
     * all</b>: a generated surface dimension has its ground at y≈46, so almost every sampled origin
     * landed in the open <b>air above the terrain</b> and {@link #isUnderground(int, int)} rejected it
     * before a single block was read. Only dimensions whose terrain reached the middle of the box
     * (caves / nether presets) ever produced a vein.
     *
     * <p>The fix is {@link HeightmapPlacement#onHeightmap(Heightmap.Types)} followed by a
     * {@link HeightRangePlacement} expressed as <b>offsets below the surface</b>: the pass samples the
     * column's first-free y ({@code OCEAN_FLOOR_WG}) and then goes a random depth down. That is
     * correct for every preset (surface, caves, floating islands, void with shapes) because it never
     * assumes where the ground is. {@link #SURFACE_MARGIN} still guards the shallowest possible
     * origin.
     *
     * <p>Since the vanilla-shaped pass ({@link VanillaShapeOreFeature}) came in, the count and the
     * depth band come from {@link OreTuning}: {@code ore.placements.min/max} (default 12..24, unchanged)
     * and {@code ore.depth.min/max} (default 12..60, deeper than the old 4..40 so the largest vanilla
     * vein, whose bounding box is five blocks tall, cannot reach the surface). The legacy constants
     * {@link #MIN_PLACEMENTS_PER_CHUNK}/{@link #MAX_PLACEMENTS_PER_CHUNK} and
     * {@link #MIN_DEPTH_BELOW_SURFACE}/{@link #MAX_DEPTH_BELOW_SURFACE} stay as the documented
     * pre-change defaults.
     *
     * <p>Like every placed feature the port attaches to a generated biome, the list ends with
     * {@link BiomeFilter} so the pass cannot leak into a neighbouring vanilla biome.
     */
    public static List<PlacementModifier> orePlacement() {
        int[] placements = OreTuning.placements();
        int[] depths = OreTuning.depths();
        return List.of(
                CountPlacement.of(UniformInt.of(placements[0], placements[1])),
                InSquarePlacement.spread(),
                // The column's first free block, then a deterministic depth below it. A custom
                // modifier is required: HeightRangePlacement only accepts VerticalAnchor (absolute
                // y), and the whole point of this pass is that the depth is relative to the column.
                new SurfaceRelativeY(GROUND_HEIGHTMAP, depths[0], depths[1]),
                BiomeFilter.biome());
    }

    /** Shallowest depth of a vein origin below the column's surface (blocks). */
    public static final int MIN_DEPTH_BELOW_SURFACE = SURFACE_MARGIN;

    /**
     * Deepest depth of a vein origin below the column's surface (blocks).
     *
     * <p>40 keeps the pass inside the rock of every preset: a surface dimension is 60-100 blocks deep,
     * a caves dimension's band is well over 40, and a floating island's column height is measured from
     * its own island surface rather than from the world floor.
     */
    public static final int MAX_DEPTH_BELOW_SURFACE = 40;

    /**
     * The y a vein origin should be at for a column whose first free block is {@code columnHeight}.
     *
     * <p>Pure arithmetic, extracted so the unit test can pin the depth rule without a level:
     * {@code columnHeight - depth}, clamped into the build box by the caller. A column with no solid
     * block at all ({@code columnHeight == minY}) yields {@code minY} and the caller then places
     * nothing, which is the correct behaviour for a pure void dimension.
     *
     * @param columnHeight the column's first-free y ({@link Heightmap.Types#OCEAN_FLOOR_WG})
     * @param depth        4..40, clamped
     * @return the origin y
     */
    public static int originYBelowSurface(int columnHeight, int depth) {
        int clamped = Math.max(MIN_DEPTH_BELOW_SURFACE, Math.min(MAX_DEPTH_BELOW_SURFACE, depth));
        return columnHeight - clamped;
    }
}
