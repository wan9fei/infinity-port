package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProtectedBlockProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * The 20w14∞ {@code fossil} feature (palette index 33), rebuilt on <b>26.3's own vanilla fossil</b>.
 *
 * <h2>What vanilla does (verbatim from the 26.3 jar)</h2>
 * Vanilla ships <b>two</b> configured features and three processor lists
 * ({@code data/minecraft/worldgen/...}), and they are the whole implementation:
 *
 * <pre>
 * feature/fossil_upper.json   -> fossil_coal      placed_feature/fossil_upper.json
 *                                rarity 1/64, in_square, height uniform(absolute 0 .. below_top 0)
 * feature/fossil_lower.json   -> fossil_diamonds  placed_feature/fossil_lower.json
 *                                rarity 1/64, in_square, height uniform(above_bottom 0 .. absolute -8)
 *
 * processor_list/fossil_rot.json      = [ block_rot(0.9), protected_blocks(#features_cannot_replace) ]
 * processor_list/fossil_coal.json     = [ block_rot(0.1), protected_blocks(#features_cannot_replace) ]
 * processor_list/fossil_diamonds.json = [ block_rot(0.1),
 *                                         rule(coal_ore -> deepslate_diamond_ore),
 *                                         protected_blocks(#features_cannot_replace) ]
 * </pre>
 *
 * <p>{@code FossilFeature#place} itself only: picks a rotation, picks template index {@code i}, takes
 * the SAME {@code i} from the overlay list, reads the footprint's {@code OCEAN_FLOOR_WG} height,
 * computes {@code targetY = max(floor - 15 - nextInt(10), minY + 10)}, fails when more than
 * {@code max_empty_corners_allowed} corners are empty, then places the skeleton with
 * {@code fossil_processors} and the overlay with {@code overlay_processors}.
 *
 * <p>So the visible rules are exactly what the data says:
 *
 * <ul>
 *   <li>the skeleton is bone blocks placed with {@code block_rot(0.9)} — <b>about 10 % of the bone
 *       blocks are randomly removed</b>;</li>
 *   <li>the overlay template (which is solid {@code coal_ore}) is placed with {@code block_rot(0.1)}
 *       — <b>about 10 % of those become coal ore</b> in the skeleton, i.e. a few bones are replaced by
 *       coal;</li>
 *   <li>the lower variant runs the same overlay through {@code rule(coal_ore -> deepslate_diamond_ore)},
 *       so below its band the surviving coal-ore positions are <b>deepslate diamond ore</b> instead.</li>
 * </ul>
 *
 * <h2>What this class adds, and what it deliberately no longer does</h2>
 * The M37 first cut replaced "the bone blocks the overlay touches" with <b>a randomly drawn ore from a
 * 16-entry pool</b>, which is not vanilla's behaviour at all: vanilla never draws an ore, it uses the
 * two fixed processor lists above. This class now builds <b>exactly those processors</b> at placement
 * time (from the level's own {@code #minecraft:features_cannot_replace} tag) and picks the
 * coal or the diamonds variant from the fossil's y, mirroring vanilla's two placed-feature bands:
 * the <b>lower</b> variant (diamonds) for {@code y <= }{@value #DIAMOND_MAX_Y}, the <b>upper</b>
 * variant (coal) otherwise.
 *
 * <p>Only two things are the port's own:
 *
 * <ol>
 *   <li>{@code fossilFloating} — vanilla always digs the fossil down 15-24 blocks from the surface, so
 *       a random dimension (whose surface may be at y=-40 or y=250) would hide every fossil; with the
 *       switch on, the target y is drawn from the whole build box instead, which is what lets a
 *       skeleton hang in the sky. The vanilla formula is kept for {@code fossilFloating=false}.</li>
 *   <li>{@code fossilDiamonds} — vanilla picks the variant through <i>which placed feature ran</i>
 *       (upper vs lower); the port has one palette entry, so the variant is picked from the placed y
 *       with the same two thresholds. {@code false} forces the coal overlay everywhere.</li>
 * </ol>
 *
 * <h2>Why the processors are built here instead of being palette fields</h2>
 * {@code TerrainGroupA} (the 20w14 palette) has no registry access, and
 * {@code protected_blocks(#minecraft:features_cannot_replace)} needs a
 * {@link HolderSet} from the live registries. {@code place()} has the level, so the three lists are
 * built there. Fossil placement is 1 in 64 chunks, so building three small processor lists per attempt
 * is irrelevant next to reading three structure templates.
 */
public record PortFossilFeature(
        List<Identifier> fossilStructures,
        List<Identifier> overlayStructures,
        int maxEmptyCornersAllowed,
        boolean floating,
        boolean diamonds) implements Feature {

    /** The 1.16 {@code Feature.FOSSIL} skeleton list, in pairing order with the overlays. */
    public static final List<Identifier> LEGACY_FOSSIL_STRUCTURES = List.of(
            Identifier.withDefaultNamespace("fossil/spine_1"),
            Identifier.withDefaultNamespace("fossil/spine_2"),
            Identifier.withDefaultNamespace("fossil/spine_3"),
            Identifier.withDefaultNamespace("fossil/spine_4"),
            Identifier.withDefaultNamespace("fossil/skull_1"),
            Identifier.withDefaultNamespace("fossil/skull_2"),
            Identifier.withDefaultNamespace("fossil/skull_3"),
            Identifier.withDefaultNamespace("fossil/skull_4"));

    /** The {@code *_coal} overlay paired with each skeleton, in the same order. */
    public static final List<Identifier> LEGACY_FOSSIL_OVERLAYS = List.of(
            Identifier.withDefaultNamespace("fossil/spine_1_coal"),
            Identifier.withDefaultNamespace("fossil/spine_2_coal"),
            Identifier.withDefaultNamespace("fossil/spine_3_coal"),
            Identifier.withDefaultNamespace("fossil/spine_4_coal"),
            Identifier.withDefaultNamespace("fossil/skull_1_coal"),
            Identifier.withDefaultNamespace("fossil/skull_2_coal"),
            Identifier.withDefaultNamespace("fossil/skull_3_coal"),
            Identifier.withDefaultNamespace("fossil/skull_4_coal"));

    /** 26.3's vanilla {@code max_empty_corners_allowed} for a fossil. */
    public static final int DEFAULT_MAX_EMPTY_CORNERS = 4;

    /** {@code processor_list/fossil_rot.json}: the skeleton survives at 90 %. */
    public static final float FOSSIL_INTEGRITY = 0.9F;

    /**
     * {@code processor_list/fossil_coal.json} and {@code .../fossil_diamonds.json}: the coal overlay is
     * kept at <b>10 %</b>, so only a few of the skeleton's blocks become ore.
     */
    public static final float OVERLAY_INTEGRITY = 0.1F;

    /**
     * {@code placed_feature/fossil_lower.json}'s {@code max_inclusive: absolute -8}: at or below this y
     * vanilla runs the {@code fossil_diamonds} variant.
     */
    public static final int DIAMOND_MAX_Y = -8;

    /**
     * The ore the {@code fossil_diamonds} overlay rule turns {@code coal_ore} into
     * ({@code processor_list/fossil_diamonds.json}).
     */
    public static final BlockState DIAMOND_ORE = Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState();

    /**
     * Codec registered by {@code InfinityMod} as {@code infinity:random_fossil}.
     *
     * <p>Runtime-only like the other port features, but a real codec keeps a level/structure dump
     * honest. It encodes the <b>data</b> of the vanilla implementation (structures, overlays, the two
     * switches, the corner limit) and not the processor lists, because those are rebuilt at placement
     * time from the live {@code #features_cannot_replace} tag.
     */
    public static final MapCodec<PortFossilFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Identifier.CODEC.listOf().fieldOf("fossil_structures")
                            .forGetter(PortFossilFeature::fossilStructures),
                    Identifier.CODEC.listOf().fieldOf("overlay_structures")
                            .forGetter(PortFossilFeature::overlayStructures),
                    Codec.intRange(0, 7).fieldOf("max_empty_corners_allowed")
                            .forGetter(PortFossilFeature::maxEmptyCornersAllowed),
                    Codec.BOOL.fieldOf("floating").forGetter(PortFossilFeature::floating),
                    Codec.BOOL.fieldOf("diamonds").forGetter(PortFossilFeature::diamonds)
            ).apply(instance, PortFossilFeature::new)
    );

    public PortFossilFeature {
        fossilStructures = List.copyOf(fossilStructures == null ? List.of() : fossilStructures);
        overlayStructures = List.copyOf(overlayStructures == null ? List.of() : overlayStructures);
        if (fossilStructures.isEmpty()) {
            throw new IllegalArgumentException("a fossil needs at least one skeleton template");
        }
        if (fossilStructures.size() != overlayStructures.size()) {
            throw new IllegalArgumentException("fossil and overlay lists must be the same length ("
                    + fossilStructures.size() + " != " + overlayStructures.size() + ")");
        }
        if (maxEmptyCornersAllowed < 0 || maxEmptyCornersAllowed > 7) {
            throw new IllegalArgumentException(
                    "max_empty_corners_allowed out of range: " + maxEmptyCornersAllowed);
        }
    }

    @Override
    public MapCodec<PortFossilFeature> codec() {
        return CODEC;
    }

    /** The feature the random-dimension palette uses, with the two config switches applied. */
    public static PortFossilFeature legacy(boolean floating, boolean diamonds) {
        return new PortFossilFeature(LEGACY_FOSSIL_STRUCTURES, LEGACY_FOSSIL_OVERLAYS,
                DEFAULT_MAX_EMPTY_CORNERS, floating, diamonds);
    }

    /**
     * {@code fossilFloating}; falls back to the documented default ({@code true}) when the config
     * cannot be read (a unit-test JVM without a Fabric loader), like the rest of the palette.
     */
    public static boolean floatingEnabled() {
        try {
            return InfinityConfig.fossilFloating();
        } catch (Throwable t) {
            return true;
        }
    }

    /** {@code fossilDiamonds}, with the same safe fallback as {@link #floatingEnabled()}. */
    public static boolean diamondsEnabled() {
        try {
            return InfinityConfig.fossilDiamonds();
        } catch (Throwable t) {
            return true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics counters
    // ---------------------------------------------------------------------------------------

    /**
     * Process-wide counters for {@code /infinity perf fossils}.
     *
     * <p>Fossils are palette index 33 out of 75, and only about 32 draws happen per biome, so a fossil
     * is rare per chunk and a {@code fill ... replace bone_block} scan cannot prove anything either way
     * (and 20w14's random-block features can place bone blocks by accident). Counting placements is
     * the only way to tell "the feature never ran" from "it ran and the spot was rejected", exactly
     * like the ore counters added for the same reason.
     */
    private static final java.util.concurrent.atomic.AtomicLong PLACED =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong REJECTED_CORNERS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong COAL_VARIANT =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong DIAMOND_VARIANT =
            new java.util.concurrent.atomic.AtomicLong();

    /** How many times {@link #place} was called at all. */
    public static long placements() {
        return PLACED.get();
    }

    /** How many attempts were rejected by {@code max_empty_corners_allowed}. */
    public static long rejectedCorners() {
        return REJECTED_CORNERS.get();
    }

    /** How many placed fossils used the vanilla {@code fossil_coal} overlay (upper band). */
    public static long coalVariants() {
        return COAL_VARIANT.get();
    }

    /** How many placed fossils used the vanilla {@code fossil_diamonds} overlay (lower band). */
    public static long diamondVariants() {
        return DIAMOND_VARIANT.get();
    }

    /** {@code /infinity perf fossils} / log line. */
    public static String describeCounters() {
        return "placements=" + placements()
                + " coalVariants=" + coalVariants()
                + " diamondVariants=" + diamondVariants()
                + " rejectedCorners=" + rejectedCorners();
    }

    /** Clears the counters (tests / a fresh A-B run). */
    public static void resetCounters() {
        PLACED.set(0);
        REJECTED_CORNERS.set(0);
        COAL_VARIANT.set(0);
        DIAMOND_VARIANT.set(0);
    }

    // ---------------------------------------------------------------------------------------
    // Place
    // ---------------------------------------------------------------------------------------

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random,
                         BlockPos origin) {
        if (level == null || origin == null) {
            return false;
        }
        Rotation rotation = Rotation.getRandom(random);
        int index = random.nextInt(this.fossilStructures.size());
        StructureTemplateManager templateManager = level.getServer().getStructureTemplateManager();
        StructureTemplate template = templateManager.getOrCreate(this.fossilStructures.get(index));
        StructureTemplate overlay = templateManager.getOrCreate(this.overlayStructures.get(index));
        ChunkPos chunk = ChunkPos.containing(origin);
        BoundingBox box = new BoundingBox(
                chunk.getMinBlockX() - 16, level.getMinY(), chunk.getMinBlockZ() - 16,
                chunk.getMaxBlockX() + 16, level.getMaxY(), chunk.getMaxBlockZ() + 16);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setRotation(rotation)
                .setBoundingBox(box)
                .setRandom(random);
        Vec3i size = template.getSize(rotation);
        BlockPos centre = origin.offset(-size.getX() / 2, 0, -size.getZ() / 2);
        int targetY;
        if (this.floating) {
            // Port switch: the whole build box, so a skeleton can hang in the sky of a wild dimension.
            targetY = floatingTargetY(random, level.getMinY(), level.getMaxY(), size.getY());
        } else {
            // Vanilla 26.3 FossilFeature: surface-relative, origin.y ignored.
            int floor = origin.getY();
            for (int dx = 0; dx < size.getX(); dx++) {
                for (int dz = 0; dz < size.getZ(); dz++) {
                    floor = Math.min(floor, level.getHeight(OrePalette.GROUND_HEIGHTMAP,
                            centre.getX() + dx, centre.getZ() + dz));
                }
            }
            targetY = Math.max(floor - 15 - random.nextInt(10), level.getMinY() + 10);
        }
        BlockPos zero = template.getZeroPositionWithTransform(centre.atY(targetY), Mirror.NONE,
                rotation);
        PLACED.incrementAndGet();
        if (!this.floating && countEmptyCorners(level, template.getBoundingBox(settings, zero))
                > this.maxEmptyCornersAllowed) {
            REJECTED_CORNERS.incrementAndGet();
            return false;
        }
        // The vanilla processor lists, rebuilt from the live registries (see the class javadoc).
        HolderSet<Block> protectedBlocks = level.registryAccess()
                .lookupOrThrow(Registries.BLOCK)
                .getOrThrow(BlockTags.FEATURES_CANNOT_REPLACE);
        placeTemplate(level, template, zero, settings,
                skeletonProcessors(protectedBlocks), random);
        boolean diamondVariant = useDiamonds(targetY, this.diamonds);
        if (diamondVariant) {
            DIAMOND_VARIANT.incrementAndGet();
        } else {
            COAL_VARIANT.incrementAndGet();
        }
        placeTemplate(level, overlay, zero, settings,
                overlayProcessors(protectedBlocks, diamondVariant), random);
        return true;
    }

    /**
     * Whether the fossil at {@code targetY} takes the vanilla {@code fossil_diamonds} overlay.
     *
     * <p>Vanilla has two placed features and their height bands do not overlap: the coal one starts at
     * {@code absolute 0}, the diamonds one ends at {@code absolute -8}. The port has a single palette
     * entry, so the variant is picked from the fossil's own y: {@code y <= -8} is the lower band.
     * {@code diamonds == false} forces the coal overlay everywhere (the pre-M37 look).
     *
     * <p>Note the -8/0 band is 26.3's own data ({@code placed_feature/fossil_upper.json} and
     * {@code fossil_lower.json}); it is not a port invention.
     */
    public static boolean useDiamonds(int targetY, boolean diamonds) {
        return diamonds && targetY <= DIAMOND_MAX_Y;
    }

    // ---------------------------------------------------------------------------------------
    // The three vanilla processor lists
    // ---------------------------------------------------------------------------------------

    /**
     * {@code processor_list/fossil_rot.json}: {@code block_rot(0.9)} + {@code protected_blocks}.
     *
     * <p>{@code block_rot(0.9)} is what removes "some of the bone blocks": each skeleton block is kept
     * with 90 % probability. {@code protected_blocks(#features_cannot_replace)} keeps bedrock, air,
     * fluids, etc. from being overwritten by the template.
     */
    public static StructureProcessorList skeletonProcessors(HolderSet<Block> protectedBlocks) {
        return new StructureProcessorList(List.of(
                new BlockRotProcessor(FOSSIL_INTEGRITY),
                new ProtectedBlockProcessor(protectedBlocks)));
    }

    /**
     * {@code processor_list/fossil_coal.json} (the upper band) or
     * {@code processor_list/fossil_diamonds.json} (the lower band).
     *
     * <p>Both start with {@code block_rot(0.1)}: the overlay template is solid {@code coal_ore}, so 10 %
     * of its blocks are kept — that is the "some bone blocks are replaced by coal ore" rule. The
     * diamonds variant then runs {@code rule(coal_ore -> deepslate_diamond_ore)} over exactly those
     * surviving blocks, and both end with {@code protected_blocks}.
     *
     * @param diamonds {@code true} for the {@code fossil_diamonds} list
     */
    public static StructureProcessorList overlayProcessors(HolderSet<Block> protectedBlocks,
                                                          boolean diamonds) {
        List<StructureProcessor> processors = new ArrayList<>(3);
        processors.add(new BlockRotProcessor(OVERLAY_INTEGRITY));
        if (diamonds) {
            processors.add(new RuleProcessor(List.of(new ProcessorRule(
                    new BlockMatchTest(Blocks.COAL_ORE), AlwaysTrueTest.INSTANCE, DIAMOND_ORE))));
        }
        processors.add(new ProtectedBlockProcessor(protectedBlocks));
        return new StructureProcessorList(List.copyOf(processors));
    }

    /** Places one template with exactly the given processor list, reusing one settings object. */
    private static void placeTemplate(WorldGenLevel level, StructureTemplate template, BlockPos zero,
                                      StructurePlaceSettings settings,
                                      StructureProcessorList processors, RandomSource random) {
        settings.clearProcessors();
        for (StructureProcessor processor : processors.list()) {
            settings.addProcessor(processor);
        }
        // 260 is the flag value vanilla 26.3 FossilFeature passes (verified with javap).
        template.placeInWorld(level, zero, zero, settings, random, 260);
    }

    // ---------------------------------------------------------------------------------------
    // Pure helpers (unit-tested without a server; see RandomDimensionContentTest)
    // ---------------------------------------------------------------------------------------

    /**
     * The starting y of a floating fossil, uniform over every start position where the template still
     * fits: {@code [minY, maxY - templateHeight]}.
     *
     * <p>{@code maxY} is {@code LevelHeightAccessor#getMaxY()} (one above the top block), so a
     * template of height {@code h} placed at {@code y} occupies {@code [y, y+h-1]}; the largest legal
     * start is therefore {@code maxY - h}. A template taller than the build box is pinned to
     * {@code minY} (it will be clipped by the placement bounding box, like any structure).
     */
    public static int floatingTargetY(RandomSource random, int minY, int maxY, int templateHeight) {
        int height = Math.max(1, templateHeight);
        int lastStart = maxY - height;
        if (lastStart <= minY) {
            return minY;
        }
        return minY + random.nextInt(lastStart - minY + 1);
    }

    /** A corner counts as empty when the template would place into air or a fluid. */
    public static boolean isEmptyCorner(BlockState state) {
        return state == null || state.isAir() || !state.getFluidState().isEmpty();
    }

    /** How many of the template's footprint corners are empty ({@code 0..4}). */
    public static int countEmptyCorners(WorldGenLevel level, BoundingBox box) {
        int empty = 0;
        if (isEmptyCorner(level.getBlockState(new BlockPos(box.minX(), box.minY(), box.minZ())))) {
            empty++;
        }
        if (isEmptyCorner(level.getBlockState(new BlockPos(box.maxX(), box.minY(), box.minZ())))) {
            empty++;
        }
        if (isEmptyCorner(level.getBlockState(new BlockPos(box.minX(), box.minY(), box.maxZ())))) {
            empty++;
        }
        if (isEmptyCorner(level.getBlockState(new BlockPos(box.maxX(), box.minY(), box.maxZ())))) {
            empty++;
        }
        return empty;
    }

    /**
     * The rule list of the {@code fossil_diamonds} overlay, exposed for the test: exactly one rule,
     * {@code coal_ore -> deepslate_diamond_ore}, and nothing else (26.3's own data has one rule).
     */
    public static List<ProcessorRule> diamondOverlayRules() {
        return List.of(new ProcessorRule(new BlockMatchTest(Blocks.COAL_ORE),
                AlwaysTrueTest.INSTANCE, DIAMOND_ORE));
    }
}
