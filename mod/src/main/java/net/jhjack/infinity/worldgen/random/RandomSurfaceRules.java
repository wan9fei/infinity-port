package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.material.MaterialRules;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.placement.CaveSurface;

/**
 * The per-biome surface rules of a random dimension, i.e. 20w14's {@code SurfaceBuilderConfig}s
 * rebuilt as 26.3 {@link MaterialRule}s.
 *
 * <h2>What the original does</h2>
 * In 1.16 every biome carries a {@code ConfiguredSurfaceBuilder}. 20w14's
 * {@code GeneratedBiome} gets a random one from
 * {@code SurfaceBuilderBaseConfiguration.random(random)} — three block names drawn from
 * {@code OverworldGeneratorSettings.SAFE_BLOCKS} in the order <b>top, filler, underwater</b> — and
 * {@code DefaultSurfaceBuilder} then writes a 1-block top layer, a ~3-block filler layer (or the
 * underwater material when the column is submerged) on top of the generator's default block.
 *
 * <h2>What this builds</h2>
 * One {@code ifTrue(isBiome(...), ...)} per biome, in table order, followed by the dimension's ground
 * block as the unconditional fallback:
 *
 * <pre>
 * sequence(
 *   ifTrue(yBlockCheck(bottom, 0), state(bedrock)),          // 1.16 bedrock floor at y=0
 *   ifTrue(isBiome(b1), sequence(state(top1) if at surface,
 *                                state(underwater1) if water above,
 *                                state(filler1) within 3 of the surface,
 *                                state(filler1))),
 *   ... one block per biome ...
 *   state(groundBlock))
 * </pre>
 *
 * <p>The order inside a biome mirrors {@code DefaultSurfaceBuilder}: the top material wins on the
 * outermost block, the underwater material wins when the block above is fluid, and the filler takes
 * everything else in the surface band. The rule count stays small (4 rules per biome + 2), which is
 * fine for the 13-biome maximum 20w14 can generate.
 *
 * <h2>Lush dimensions (M12)</h2>
 * A lush dimension (see {@link RandomWorldPlan#lush(DimensionSpec)}) keeps everything above but
 * replaces the three random materials of every <b>generated</b> biome with the overworld look:
 *
 * <pre>
 * top        grass_block
 * filler     dirt            (the 4 blocks below the top)
 * underwater dirt            (the column is submerged)
 * </pre>
 *
 * Only the surface band is painted; below it the unconditional fallback is still the dimension's
 * random ground block, so "other blocks are random" survives (the noise fill under the grass is the
 * dimension's magenta terracotta / whatever). Vanilla biomes of the table are not touched — they get
 * the preset's own rule in {@link #build}, lush or not.
 *
 * <h2>Substrate bands (M13.1)</h2>
 * The 26.3 features of {@link ModernFeatures} bring their own block-replacement rules, and two of
 * those rules cannot fire on a random dimension's random ground:
 *
 * <ul>
 *   <li>the dripstone family ({@code large_dripstone}, {@code dripstone_cluster},
 *       {@code pointed_dripstone}) replaces only {@code #minecraft:dripstone_replaceable_blocks} =
 *       {@code #minecraft:base_stone_overworld}, i.e. stone-like blocks;</li>
 *   <li>the sulfur family needs {@code minecraft:sulfur} (<code>sulfur_pool</code> requires it
 *       directly under the air pocket, {@code sulfur_spike_cluster} replaces only sulfur/cinnabar),
 *       and 26.3 vanilla only produces sulfur through a per-biome material-rule band
 *       ({@code material_rule/overworld/sulfur_cave_bands.json}) that this class replaces.</li>
 * </ul>
 *
 * So a generated biome branch can additionally paint a <b>deep substrate band</b> after its
 * top/filler/underwater rules and before the dimension's ground fallback:
 *
 * <pre>
 * ifTrue(isBiome(b1), sequence(
 *   ifTrue(stoneDepthCheck(...), sequence(top, underwater, filler)),   // the surface, as before
 *   ifTrue(y &gt;= aboveBottom(16), ifTrue(y &lt; aboveBottom(48), state(sulfur))),  // sulfur dims
 *   ifTrue(y &gt;= aboveBottom(8),  ifTrue(y &lt; aboveBottom(48), state(stone)))))  // dripstone dims
 * </pre>
 *
 * The bands are <b>flat {@code yBlockCheck} bands</b>, deliberately: {@code MaterialRules} does expose
 * {@code noiseCondition3d}, but 26.3 wires no substrate noise into a random dimension's router, and a
 * flat band is the only variant whose result is verifiable without a live level. They sit deep under
 * the surface (see {@link #SULFUR_BAND_BOTTOM}/{@link #STONE_BAND_BOTTOM}/{@link #BAND_TOP}), so the
 * top and filler layers still win and the grass/random surface is untouched; only solid blocks in the
 * band turn into sulfur/stone, which is exactly the substrate the features need. Vanilla-keyed
 * biomes never get a band (they are not in {@code surfaces}), and a dimension whose modern features
 * include neither family gets a rule that is identical to the pre-M13.1 one.
 *
 * <h2>Nether-forest surface (M14)</h2>
 * The two vanilla nether-vegetation features ({@code crimson_forest_vegetation},
 * {@code warped_forest_vegetation}) carry a {@code block_predicate_filter} that requires
 * {@code #minecraft:nylium} <b>under</b> the position, so they can never fire on a random dimension's
 * top block. A dimension that drew one of them therefore paints the whole surface band like a nether
 * forest:
 *
 * <pre>
 * top        crimson_nylium   (or warped_nylium; a dimension that drew both alternates per biome)
 * filler     netherrack       (the 4 blocks below the top)
 * underwater netherrack       (a submerged column is not nylium)
 * </pre>
 *
 * The band is the same {@code SURFACE_BAND} as every other surface, so below it the dimension's
 * random ground block is still visible — "nether on top, random blocks underneath", exactly the
 * port's established substrate philosophy. The lush flag loses to the nether flag (a dimension that
 * drew both gets nylium, not grass).
 *
 * <h2>Deviations (documented in the M9 report)</h2>
 * <ul>
 *   <li>26.3 has no per-biome surface configuration to inherit, so the <i>vanilla</i> biomes of a
 *       dimension get an id-derived random surface too instead of e.g. grass/sand. The generated
 *       biomes — which is what 20w14 magicizes — get exactly what the original draws.</li>
 *   <li>Only the floor gets a bedrock layer; the caves (nether-like) type has no bedrock roof,
 *       because 26.3 expresses it as a {@code yBlockCheck} against a fixed y and the port's
 *       dimensions are 384 blocks tall rather than 128.</li>
 * </ul>
 */
public final class RandomSurfaceRules {

    /** Raw block ids of the lush surface, for {@link #describe} and the create log. */
    public static final String LUSH_TOP_NAME = "minecraft:grass_block";
    /** Raw block id of the lush filler layer. */
    public static final String LUSH_FILLER_NAME = "minecraft:dirt";
    /** Raw block id of the lush underwater layer (a lake/ocean bed is dirt, not grass). */
    public static final String LUSH_UNDERWATER_NAME = "minecraft:dirt";

    /** Raw block id of the deep sulfur band that the sulfur features attach to. */
    public static final String SULFUR_BAND_NAME = "minecraft:sulfur";

    /** Raw block id of the deep stone band that the dripstone features attach to. */
    public static final String STONE_BAND_NAME = "minecraft:stone";

    /** Raw block id of a crimson-forest top layer. */
    public static final String CRIMSON_NYLIUM_NAME = "minecraft:crimson_nylium";

    /** Raw block id of a warped-forest top layer. */
    public static final String WARPED_NYLIUM_NAME = "minecraft:warped_nylium";

    /** Raw block id of the nether-forest filler (and underwater) layer. */
    public static final String NETHER_FILLER_NAME = "minecraft:netherrack";

    /**
     * First layer of the sulfur band, in blocks above the world bottom (inclusive).
     *
     * <p>{@code 16}, i.e. eleven layers above the 5-layer bedrock floor: high enough to clear
     * {@code bedrock} and the noise floor, low enough to stay under the surface of every preset
     * ({@code overworld} puts it at y = -48, the 128-high {@code nether}/{@code end} presets at
     * y = 16).
     */
    public static final int SULFUR_BAND_BOTTOM = 16;

    /**
     * First layer of the stone band, in blocks above the world bottom (inclusive).
     *
     * <p>{@code 8}: three layers above the 5-layer bedrock floor, so dripstone gets a substrate a
     * little lower than the sulfur one (the two bands overlap, and the sulfur rule runs first).
     */
    public static final int STONE_BAND_BOTTOM = 8;

    /**
     * First layer <b>above</b> every substrate band, in blocks above the world bottom (exclusive).
     *
     * <p>{@code 48} = 32 layers of sulfur ({@link #SULFUR_BAND_BOTTOM}) and 40 of stone
     * ({@link #STONE_BAND_BOTTOM}), the range the M13 review asked for; on the 384-high overworld
     * preset that is y = -48..-17, i.e. 47+ blocks below the vanilla sea level.
     */
    public static final int BAND_TOP = 48;

    /** A modern feature id containing this means "the dimension needs a sulfur band". */
    public static final String SULFUR_FEATURE_MARKER = "sulfur";

    /** A modern feature id containing this means "the dimension needs a stone band". */
    public static final String DRIPSTONE_FEATURE_MARKER = "dripstone";

    /** A modern feature id containing this means "the dimension wants a crimson-nylium surface". */
    public static final String CRIMSON_FOREST_MARKER = "crimson";

    /** A modern feature id containing this means "the dimension wants a warped-nylium surface". */
    public static final String WARPED_FOREST_MARKER = "warped";

    /**
     * The nether-forest family of a dimension: which nylium its generated biomes paint.
     *
     * <p>{@link #BOTH} means the dimension drew both vanilla vegetation features; its generated
     * biomes then alternate crimson/warped nylium by their index in the biome table, so the
     * dimension really contains both forests instead of one arbitrary winner.
     */
    public enum NetherForest {
        /** No nether-forest feature was drawn. */
        NONE,
        /** Only {@code crimson_forest_vegetation} was drawn. */
        CRIMSON,
        /** Only {@code warped_forest_vegetation} was drawn. */
        WARPED,
        /** Both vegetation features were drawn. */
        BOTH;

        /** Combines the two marker booleans. */
        public static NetherForest of(boolean crimson, boolean warped) {
            if (crimson && warped) {
                return BOTH;
            }
            return crimson ? CRIMSON : warped ? WARPED : NONE;
        }

        /** {@code true} when at least one nether-forest feature was drawn. */
        public boolean any() {
            return this != NONE;
        }

        /** {@code true} when the crimson nylium should be painted. */
        public boolean crimson() {
            return this == CRIMSON || this == BOTH;
        }

        /** {@code true} when the warped nylium should be painted. */
        public boolean warped() {
            return this == WARPED || this == BOTH;
        }

        /**
         * The nylium of one generated-biome branch.
         *
         * @param index the 0-based index among the dimension's <b>generated</b> biome branches (a
         *              vanilla-keyed biome in between does not consume an index); {@link #BOTH}
         *              alternates on it
         */
        public BlockState nyliumFor(int index) {
            return switch (this) {
                case NONE -> throw new IllegalStateException(
                        "no nether forest: the caller must check NetherForest#any()");
                case CRIMSON -> Blocks.CRIMSON_NYLIUM.defaultBlockState();
                case WARPED -> Blocks.WARPED_NYLIUM.defaultBlockState();
                case BOTH -> (index & 1) == 0
                        ? Blocks.CRIMSON_NYLIUM.defaultBlockState()
                        : Blocks.WARPED_NYLIUM.defaultBlockState();
            };
        }

        /** The raw block id matching {@link #nyliumFor(int)}, for the create log. */
        public String surfaceName(int index) {
            return switch (this) {
                case NONE -> throw new IllegalStateException(
                        "no nether forest: the caller must check NetherForest#any()");
                case CRIMSON -> CRIMSON_NYLIUM_NAME;
                case WARPED -> WARPED_NYLIUM_NAME;
                case BOTH -> (index & 1) == 0 ? CRIMSON_NYLIUM_NAME : WARPED_NYLIUM_NAME;
            };
        }

        /** {@code crimson} / {@code warped} / {@code both} / {@code none}, for the create log. */
        public String describe() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The substrate features a generated biome branch may add.
     *
     * <p>Derived from the dimension's {@link ModernFeatures} picks ({@link #of}), never from the
     * config: a dimension that drew {@code sulfur_pool}/{@code rooted_sulfur_spring}/
     * {@code sulfur_spike_cluster} gets a sulfur band, one that drew {@code large_dripstone}/
     * {@code dripstone_cluster}/{@code pointed_dripstone} gets a stone band, one that drew
     * {@code crimson_forest_vegetation}/{@code warped_forest_vegetation} gets a nether-forest
     * surface, and a dimension that drew none of them gets {@link #NONE} and a rule byte-identical
     * to the pre-M13.1 one.
     *
     * <p>The two basalt features ({@code basalt_pillar}, {@code large_basalt_columns}) deliberately
     * add <b>no</b> band: they grow from air and ordinary ground (26.3's own predicates only exclude
     * a handful of blocks), so a basalt dimension keeps its random surface — see
     * {@code 29-nether-decoration.md} §5.4.
     */
    public record Substrate(boolean sulfurBand, boolean stoneBand, NetherForest netherForest) {

        /** The flags of a dimension that drew neither a band nor a nether-forest feature. */
        public static final Substrate NONE = new Substrate(false, false, NetherForest.NONE);

        /** The pre-M14 two-flag form, i.e. no nether-forest surface. */
        public Substrate(boolean sulfurBand, boolean stoneBand) {
            this(sulfurBand, stoneBand, NetherForest.NONE);
        }

        public Substrate {
            if (netherForest == null) {
                throw new IllegalArgumentException("netherForest must not be null");
            }
        }

        /**
         * The flags of a list of modern feature ids.
         *
         * <p>Pure substring matching on the id, so it needs no registry and no
         * {@link ModernFeatures.Pick}: {@code "sulfur"} selects the sulfur band (covering
         * {@code sulfur_pool}, {@code rooted_sulfur_spring} and {@code sulfur_spike_cluster}),
         * {@code "dripstone"} the stone band (covering the three dripstone features), and
         * {@code "crimson"}/{@code "warped"} the nether-forest surfaces (covering
         * {@code crimson_forest_vegetation} and {@code warped_forest_vegetation}). Namespaces are
         * irrelevant; the match is case-insensitive.
         *
         * @param modernIds bare or namespaced modern feature ids, or {@code null}
         */
        public static Substrate of(@org.jspecify.annotations.Nullable Collection<String> modernIds) {
            if (modernIds == null || modernIds.isEmpty()) {
                return NONE;
            }
            boolean sulfur = false;
            boolean stone = false;
            boolean crimson = false;
            boolean warped = false;
            for (String raw : modernIds) {
                if (raw == null) {
                    continue;
                }
                String id = raw.toLowerCase(Locale.ROOT);
                sulfur |= id.contains(SULFUR_FEATURE_MARKER);
                stone |= id.contains(DRIPSTONE_FEATURE_MARKER);
                crimson |= id.contains(CRIMSON_FOREST_MARKER);
                warped |= id.contains(WARPED_FOREST_MARKER);
            }
            NetherForest forest = NetherForest.of(crimson, warped);
            return sulfur || stone || forest.any()
                    ? new Substrate(sulfur, stone, forest)
                    : NONE;
        }

        /** {@code true} when at least one band or nether-forest surface is requested. */
        public boolean any() {
            return sulfurBand || stoneBand || netherForest.any();
        }

        /** {@code true} when the surface band is painted as a nether forest. */
        public boolean hasNetherForest() {
            return netherForest.any();
        }

        /** {@code sulfurBand=false stoneBand=false netherForest=none}, the {@code [worldplan]} payload. */
        public String describe() {
            return "sulfurBand=" + sulfurBand + " stoneBand=" + stoneBand
                    + " netherForest=" + netherForest.describe();
        }
    }

    /**
     * One biome's three surface materials plus the raw 1.16 names (for logs) and the substrate bands
     * its rule branch adds.
     */
    public record BiomeSurface(ResourceKey<Biome> key, String topName, String fillerName,
                               String underwaterName, BlockState top, BlockState filler,
                               BlockState underwater, Substrate substrate) {}

    private RandomSurfaceRules() {}

    /**
     * Builds the {@code SurfaceBuilderConfig} of every table entry, with the 20w14 draw.
     *
     * @param keys   the dimension's biome keys, in table order
     * @param oldIds the 1.16 ids aligned with {@code keys}; {@code -1} means "no id" (the synthetic
     *               fallback biome), which gets the dimension's ground block as its surface
     * @param ground the dimension's default block, used for id-less entries
     */
    public static List<BiomeSurface> surfaces(List<ResourceKey<Biome>> keys, List<Integer> oldIds,
                                              BlockState ground) {
        return surfaces(keys, oldIds, ground, false, Substrate.NONE);
    }

    /**
     * Builds the {@code SurfaceBuilderConfig} of every table entry.
     *
     * <p>With {@code lush == false} this is exactly the 20w14 draw ({@link #surfaces(List, List,
     * BlockState)}); with {@code lush == true} every generated biome gets the overworld look
     * ({@link #LUSH_TOP_NAME}/{@link #LUSH_FILLER_NAME}/{@link #LUSH_UNDERWATER_NAME}) instead, and
     * the random draw is not consulted. Vanilla biomes are skipped either way — they keep the
     * preset's own material rule.
     *
     * @param keys   the dimension's biome keys, in table order
     * @param oldIds the 1.16 ids aligned with {@code keys}; {@code -1} means "no id" (the synthetic
     *               fallback biome), which gets the dimension's ground block as its surface
     * @param ground the dimension's default block, used for id-less entries
     * @param lush   {@code true} for a grass-topped dimension
     */
    public static List<BiomeSurface> surfaces(List<ResourceKey<Biome>> keys, List<Integer> oldIds,
                                              BlockState ground, boolean lush) {
        return surfaces(keys, oldIds, ground, lush, Substrate.NONE);
    }

    /**
     * Builds the {@code SurfaceBuilderConfig} of every table entry, with the substrate additions.
     *
     * <p>{@code substrate} is dimension-wide (see {@link Substrate#of}) but stored per generated
     * surface, because the bands are part of <i>that biome's</i> branch of the material rule: a
     * vanilla-keyed biome never gets one. {@link Substrate#NONE} reproduces the pre-M13.1 list
     * exactly (the old overloads delegate to this one with {@code NONE}).
     *
     * <p>Precedence: a nether-forest flag paints nylium/netherrack instead of the lush grass and
     * instead of the 20w14 random triple; it only changes the <b>top/filler/underwater</b> layers of
     * the surface band, never the substrate bands themselves.
     *
     * @param keys      the dimension's biome keys, in table order
     * @param oldIds    the 1.16 ids aligned with {@code keys}; {@code -1} means "no id"
     * @param ground    the dimension's default block, used for id-less entries
     * @param lush      {@code true} for a grass-topped dimension
     * @param substrate the deep sulfur/stone bands (and the nether-forest surface) every generated
     *                  biome branch adds
     */
    public static List<BiomeSurface> surfaces(List<ResourceKey<Biome>> keys, List<Integer> oldIds,
                                              BlockState ground, boolean lush, Substrate substrate) {
        List<BiomeSurface> surfaces = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            // Vanilla biomes keep their vanilla surface (grass/sand/…); only the biomes 20w14
            // magicizes (_generated:<id>) get the id-derived random surface builder config.
            if (!net.jhjack.infinity.worldgen.RandomBiomeRegistry.isGeneratedKey(keys.get(i))) {
                continue;
            }
            if (substrate.hasNetherForest()) {
                // M14: a nether-forest dimension paints the whole surface band as nylium/netherrack,
                // both so the vanilla vegetation predicates (#minecraft:nylium under the position)
                // can fire and so the 20w14 huge fungi have a recognisably nether floor to stand on.
                // A dimension that drew both vegetation features alternates the two nylium kinds
                // per generated biome branch (not per raw table index, so a vanilla biome in the
                // middle of the table cannot skew the alternation).
                int branch = surfaces.size();
                BlockState nylium = substrate.netherForest().nyliumFor(branch);
                String nyliumName = substrate.netherForest().surfaceName(branch);
                surfaces.add(new BiomeSurface(keys.get(i), nyliumName, NETHER_FILLER_NAME,
                        NETHER_FILLER_NAME, nylium,
                        Blocks.NETHERRACK.defaultBlockState(),
                        Blocks.NETHERRACK.defaultBlockState(),
                        substrate));
                continue;
            }
            if (lush) {
                // Grass on top, dirt underneath, dirt under water; the noise fill below the surface
                // band is untouched, so the dimension's random ground block stays the subsurface.
                surfaces.add(new BiomeSurface(keys.get(i),
                        LUSH_TOP_NAME, LUSH_FILLER_NAME, LUSH_UNDERWATER_NAME,
                        Blocks.GRASS_BLOCK.defaultBlockState(),
                        Blocks.DIRT.defaultBlockState(),
                        Blocks.DIRT.defaultBlockState(),
                        substrate));
                continue;
            }
            int oldId = i < oldIds.size() ? oldIds.get(i) : -1;
            if (oldId < 0 || oldId == net.jhjack.infinity.worldgen.RandomBiomeRegistry.UNKNOWN_OLD_ID) {
                surfaces.add(new BiomeSurface(keys.get(i), "-", "-", "-", ground, ground, ground,
                        substrate));
                continue;
            }
            RandomBiomeFactory.BiomeSpec.Surface surface = RandomBiomeFactory.surface(oldId);
            surfaces.add(new BiomeSurface(keys.get(i),
                    surface.topBlock(), surface.fillerBlock(), surface.underwaterBlock(),
                    modelHeavySafe(net.jhjack.infinity.worldgen.BlockMapper.resolve(surface.topBlock())),
                    modelHeavySafe(net.jhjack.infinity.worldgen.BlockMapper.resolve(surface.fillerBlock())),
                    modelHeavySafe(net.jhjack.infinity.worldgen.BlockMapper.resolve(surface.underwaterBlock())),
                    substrate));
        }
        return surfaces;
    }

    /**
     * Maps a drawn surface material through {@link ShapeMaterial#solidFallback}.
     *
     * <p><b>M27.2 perf fix.</b> 20w14's {@code SurfaceBuilderBaseConfiguration#random} draws the
     * top, filler and underwater blocks from the same {@code SAFE_BLOCKS} pool the decorative
     * features use, and that pool contains the model-heavy families (flower pots, glass panes,
     * walls, stairs, slabs, fences, ...). A biome whose top/filler draw one of those paints the
     * whole terrain surface with blocks that do not occlude, so the client meshes every single one
     * of them: a measured world had 1 063 flower pots per chunk (3 758 360 in one dimension),
     * 517 stairs per chunk and 254 glass panes per chunk, dropping the client to ~0.3 fps.
     *
     * <p>The substitution is the same deterministic registry-id mapping the shape, column and bulk
     * feature paths already use, so: (a) no RNG is consumed and the dimension stays byte-for-byte
     * deterministic; (b) the biome spec and the golden block-name vectors keep the originally
     * drawn name (only the runtime {@code MaterialRule} sees the substituted state); (c) a real
     * fluid (water/lava) is returned unchanged, so oceans and lakes keep their own-face culling.
     *
     * @param state the resolved drawn surface state
     * @return the same state for an air/occluding/full-cube/fluid block, otherwise the opaque
     *         full-block fallback
     */
    static BlockState modelHeavySafe(BlockState state) {
        return ShapeMaterial.terrainOrGlassFallback(state);
    }

    /**
     * Wraps the surfaces into the material rule of a
     * {@link net.minecraft.world.level.levelgen.NoiseGeneratorSettings}.
     *
     * <p><b>Condition semantics that matter</b> (verified against the 26.3 bytecode of
     * {@code YCondition}, {@code StoneDepthCondition} and {@code WaterCondition}):
     *
     * <ul>
     *   <li>{@code stoneDepthCheck(0, false, FLOOR)} matches the outermost solid block of a column;</li>
     *   <li>{@code stoneDepthCheck(0, true, n, FLOOR)} matches the {@code n}-block band below it;</li>
     *   <li>{@code waterBlockCheck(-1, 0)} matches the blocks the aquifer reports as submerged;</li>
     *   <li>{@code yBlockCheck(bottom(), 0)} is the wrong tool for a bedrock floor — it compiles to
     *       {@code y >= bottom}, i.e. "always true", and would turn every solid block into bedrock
     *       (observed on the first M9 acceptance run). The vanilla floor is a
     *       {@link MaterialRules#verticalGradient} instead, and that is what is used here.</li>
     * </ul>
     *
     * <p>Every biome branch is additionally bounded to the surface band, so a stray water/filler rule
     * can never repaint a whole column; below the band the unconditional {@code state(fallback)}
     * restores the generator's own default block (a no-op, since that is what the noise fill wrote).
     *
     * <p>The deep substrate bands of {@link BiomeSurface#substrate()} are appended <b>inside</b> each
     * generated biome branch, after the surface rules; they are {@code MaterialRule}s of their own and
     * are only emitted when a band is flagged, so an unflagged rule is unchanged.
     *
     * @param surfaces the per-biome surfaces (see {@link #surfaces})
     * @param biomes   the biome registry, used by {@code MaterialRules.isBiome}
     * @param fallback the dimension's ground block: the unconditional last rule
     */
    public static Holder<MaterialRule> build(List<BiomeSurface> surfaces, HolderGetter<Biome> biomes,
                                             BlockState fallback) {
        return build(surfaces, List.of(), biomes, fallback, null);
    }

    /**
     * Builds the rule with the vanilla preset's material rule kept for <b>vanilla</b> biomes.
     *
     * <p>20w14 only magicizes unregistered biome ids; a dimension whose climate table picked
     * {@code minecraft:plains} really has plains (grass, flowers, vanilla surface). The port used to
     * give every biome an id-derived random surface, which is why grass/plants never showed up in
     * those dimensions. This overload emits the id-derived branches only for the generated biomes and
     * lets the preset's own rule paint the vanilla ones (bounded to the same surface band, with the
     * dimension's ground block still underneath).
     */
    public static Holder<MaterialRule> build(List<BiomeSurface> surfaces,
                                             List<ResourceKey<Biome>> vanillaKeys,
                                             HolderGetter<Biome> biomes, BlockState fallback,
                                             @org.jspecify.annotations.Nullable MaterialRule vanillaRule) {
        return build(surfaces, vanillaKeys, biomes, fallback, vanillaRule, true);
    }

    /**
     * M39 variant with an explicit bedrock-floor switch.
     *
     * <p>{@code bedrockFloor=false} is used by a <b>floating</b> dimension whose plan has
     * {@code world.floating.dropToMinY=true}: the user asked for island bodies that actually reach
     * {@code minY=-64}, and the usual {@code -64..-60} bedrock layer would replace exactly those
     * blocks with bedrock. The floor is the only thing removed — the surface/filler rules and the
     * ground fallback are unchanged. (The End-style preset never had a bedrock floor either.)
     *
     * @param bedrockFloor {@code true} = the pre-M39 behaviour (bedrock at the bottom five layers)
     */
    public static Holder<MaterialRule> build(List<BiomeSurface> surfaces,
                                             List<ResourceKey<Biome>> vanillaKeys,
                                             HolderGetter<Biome> biomes, BlockState fallback,
                                             @org.jspecify.annotations.Nullable MaterialRule vanillaRule,
                                             boolean bedrockFloor) {
        List<MaterialRule> rules = new ArrayList<>(surfaces.size() + 2);
        // The 1.16 nether/overworld generators put a bedrock floor at y=0; the 26.3 equivalent is the
        // bottom five layers of the dimension, with the usual random gradient. M39: a dropping
        // floating dimension skips it so its islands can really touch minY (see javadoc above).
        if (bedrockFloor) {
            rules.add(MaterialRules.ifTrue(
                    MaterialRules.verticalGradient("infinity_bedrock_floor",
                            VerticalAnchor.bottom(), VerticalAnchor.aboveBottom(5)),
                    MaterialRules.state(Blocks.BEDROCK.defaultBlockState())));
        }
        int applied = 0;
        for (BiomeSurface surface : surfaces) {
            if (biomes.get(surface.key()).isEmpty()) {
                // Never happens for a bound table; skipping keeps the rule valid if it ever does.
                continue;
            }
            MaterialRule painted = MaterialRules.ifTrue(
                    surfaceDepth(),
                    MaterialRules.sequence(
                            MaterialRules.ifTrue(
                                    MaterialRules.stoneDepthCheck(0, false, CaveSurface.FLOOR),
                                    MaterialRules.state(surface.top())),
                            MaterialRules.ifTrue(
                                    MaterialRules.waterBlockCheck(-1, 0),
                                    MaterialRules.state(surface.underwater())),
                            MaterialRules.ifTrue(
                                    MaterialRules.stoneDepthCheck(0, true, FILLER_DEPTH,
                                            CaveSurface.FLOOR),
                                    MaterialRules.state(surface.filler())),
                            MaterialRules.state(surface.filler())));
            // The deep substrate bands come *after* the surface rules (so the top/filler layers
            // always win where the terrain surface sits inside the band) and inside the biome
            // branch (so a vanilla-keyed biome never gets one). With Substrate.NONE nothing is
            // appended and the branch is bit-for-bit the pre-M13.1 one.
            List<MaterialRule> bands = bandRules(surface.substrate());
            rules.add(MaterialRules.ifTrue(
                    MaterialRules.isBiome(biomes, surface.key()),
                    bands.isEmpty()
                            ? painted
                            : MaterialRules.sequence(painted, MaterialRules.sequence(bands))));
            applied++;
        }
        if (vanillaRule != null) {
            for (ResourceKey<Biome> key : vanillaKeys) {
                if (biomes.get(key).isEmpty()) {
                    continue;
                }
                // Vanilla biomes keep the preset's surface (grass/sand/snow/…) but only inside the
                // same surface band; below it the dimension's ground block stays.
                rules.add(MaterialRules.ifTrue(
                        MaterialRules.isBiome(biomes, key),
                        MaterialRules.ifTrue(
                                surfaceDepth(),
                                vanillaRule)));
                applied++;
            }
        }
        rules.add(MaterialRules.state(fallback));
        InfinityMod.LOGGER.debug("[surface] built {} biome rule(s) + bedrock floor + fallback {}",
                applied, fallback.getBlock());
        return Holder.direct(MaterialRules.sequence(rules));
    }

    /**
     * Far below a floor and above every bottom band, all branches converge to the same
     * fallback. Skip the eight-corner biome zoom and the whole biome table in this case.
     * The predicate uses the very same depth test (including secondary surface noise)
     * as the generated and vanilla branches, so it covers cave floors too. Keep the
     * original tree intact for every other block, including the bedrock gradient.
     */
    static Holder<MaterialRule> forTerrain(List<BiomeSurface> surfaces, List<ResourceKey<Biome>> vanillaKeys,
                                           HolderGetter<Biome> biomes, BlockState fallback,
                                           @org.jspecify.annotations.Nullable MaterialRule vanillaRule,
                                           boolean bedrockFloor) {
        var full = build(surfaces, vanillaKeys, biomes, fallback, vanillaRule, bedrockFloor);
        int bottom = bedrockFloor ? 5 : 0;
        for (var surface : surfaces) {
            var bands = surface.substrate();
            if (bands != null && (bands.sulfurBand() || bands.stoneBand())) {
                bottom = BAND_TOP;
                break;
            }
        }
        MaterialRule interior = MaterialRules.ifTrue(
                MaterialRules.not(surfaceDepth()), MaterialRules.state(fallback));
        if (bottom > 0) interior = MaterialRules.ifTrue(yAtOrAbove(bottom), interior);
        return Holder.direct(MaterialRules.sequence(interior, full.value()));
    }

    private static MaterialCondition surfaceDepth() {
        return MaterialRules.stoneDepthCheck(0, true, SURFACE_BAND, CaveSurface.FLOOR);
    }

    /** How far below the surface a biome may paint (1.16's surface builder band is ~5). */
    private static final int SURFACE_BAND = 8;

    /**
     * The deep substrate band rules of one generated biome branch, in application order (sulfur
     * first, so sulfur wins where the two bands overlap).
     *
     * <p>Empty for {@link Substrate#NONE} and for a dimension that only requested a nether-forest
     * <b>surface</b> (that one is applied in {@link #surfaces}, not here); this is what keeps an
     * unflagged dimension's rule bit-for-bit identical to the pre-M13.1 one. The nether-forest flag
     * must not add a top-level rule either: its nylium/netherrack layers are the branch's ordinary
     * top/filler/underwater rules, so the shape of the tree is unchanged.
     */
    private static List<MaterialRule> bandRules(Substrate substrate) {
        if (substrate == null || (!substrate.sulfurBand() && !substrate.stoneBand())) {
            return List.of();
        }
        List<MaterialRule> bands = new ArrayList<>(2);
        if (substrate.sulfurBand()) {
            bands.add(band(SULFUR_BAND_BOTTOM, Blocks.SULFUR.defaultBlockState()));
        }
        if (substrate.stoneBand()) {
            bands.add(band(STONE_BAND_BOTTOM, Blocks.STONE.defaultBlockState()));
        }
        return bands;
    }

    /**
     * {@code state} on every solid block in {@code [aboveBottom(bottom), aboveBottom(BAND_TOP))}.
     *
     * <p>One flat {@code yBlockCheck} band, not a noise band: see the class javadoc. The upper bound
     * is a negation because {@code MaterialRules} has no {@code and}, and {@code yBlockCheck(anchor,
     * n)} cannot express "below" — its second argument is a {@code surfaceDepth} multiplier
     * (verified in the 26.3 bytecode of {@code YCondition}: the condition is {@code y >= anchorY +
     * surfaceDepth * n + (addStoneDepth ? stoneDepthAbove : 0)}), not a band height.
     */
    private static MaterialRule band(int bottomAboveBottom, BlockState state) {
        return MaterialRules.ifTrue(
                yAtOrAbove(bottomAboveBottom),
                MaterialRules.ifTrue(
                        MaterialRules.not(yAtOrAbove(BAND_TOP)),
                        MaterialRules.state(state)));
    }

    /** {@code y >= aboveBottom(blocks)}. */
    private static MaterialCondition yAtOrAbove(int aboveBottom) {
        return MaterialRules.yBlockCheck(VerticalAnchor.aboveBottom(aboveBottom), 0);
    }

    /** Number of filler layers below the top material (1.16 uses a depth of 3). */
    private static final int FILLER_DEPTH = 4;

    /** {@code minecraft:grass_block ...} debug line for the create log. */
    public static String describe(List<BiomeSurface> surfaces) {
        StringBuilder sb = new StringBuilder();
        for (BiomeSurface surface : surfaces) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(surface.key().identifier().getPath()).append('=')
                    .append(surface.topName()).append('/')
                    .append(surface.fillerName()).append('/')
                    .append(surface.underwaterName());
        }
        return sb.toString();
    }
}
