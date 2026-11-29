package net.jhjack.infinity.world.special;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.worldgen.InfinityChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * One of 20w14inf's 43 hard-coded {@code G}-series dimensions.
 *
 * <h2>What a batch has to write</h2>
 * One class per dimension, in its own package, following the naming convention of
 * {@link SpecialDimensions#IDS_TO_CLASSES}:
 *
 * <pre>
 * package net.jhjack.infinity.world.special.g17;
 *
 * public final class G17Dimension implements SpecialDimension {
 *     private static final G17Dimension INSTANCE = new G17Dimension();
 *
 *     public static void register() { SpecialDimensionRegistry.register(INSTANCE); }
 *
 *     &#64;Override public int id()    { return SpecialDimensionIds.G17; }
 *     &#64;Override public String name() { return "perfection"; }
 *     // optional: createType / createGenerator / spawn / holes / platformAtSpawn
 * }
 * </pre>
 *
 * and nothing else: {@link SpecialDimensions#bootstrap()} finds the class by name, calls its
 * {@code static void register()}, and {@code DimensionManager}/{@code DimensionTypeFactory} route the
 * id through this interface from then on. <b>No framework file has to change per batch.</b>
 *
 * <h2>Defaults</h2>
 * Everything except {@link #id()} and {@link #name()} has a sensible default, so a dimension whose
 * 20w14 behaviour only differs in the generator overrides exactly that method:
 *
 * <ul>
 *   <li>{@link #createType} → the generic spec-derived {@code DimensionType}
 *       ({@link DimensionTypeFactory#createGeneric});</li>
 *   <li>{@link #createGenerator} → the generic {@link InfinityChunkGenerator} with
 *       {@link GeneratorSpec#from(DimensionSpec)} (the same generator every random dimension uses);</li>
 *   <li>{@link #spawn} → {@code null}, meaning "use {@code SpawnFinder} like every dimension";</li>
 *   <li>{@link #usesGeneratedBiomes} → {@code true}: the dimension gets the {@code _generated} biomes
 *       and wrapper structures of its {@code DimensionSpec} (G06 returns {@code false}, it is void).</li>
 * </ul>
 *
 * <h2>Lifecycle</h2>
 * Instances are created by the batch's own class (usually a static final singleton) at bootstrap time,
 * never by the framework. Registration is id-keyed and "first wins" (see
 * {@link SpecialDimensionRegistry}), which keeps a re-run of {@code bootstrap()} harmless.
 */
public interface SpecialDimension {

    /** The 20w14 dimension id (one of the 43 in {@link SpecialDimensionIds}). */
    int id();

    /** The canonical short name ({@code shapes}, {@code checkerboard}, …). */
    String name();

    /**
     * Builds the {@code DimensionType} of this dimension.
     *
     * <p>Called from {@code DimensionTypeFactory#create} when the id is special, i.e. before the
     * level exists. The {@code registry} parameter is the live {@code DIMENSION_TYPE} registry; use
     * it to read the overworld template
     * ({@code registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value()}) rather than hard-coding
     * 26.3's structural fields.
     */
    default DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return DimensionTypeFactory.createGeneric(registry, spec);
    }

    /**
     * Builds the chunk generator of this dimension.
     *
     * <p>Called by {@code DimensionManager#buildSpecial} after the biome source is bound and, when
     * {@link #usesGeneratedBiomes()} is true, after the dimension's {@code _generated} biomes and
     * wrapper structures are registered — so the generator may use {@code biomeSource} directly or
     * ignore it and build its own (G06 does).
     *
     * @param server      the running server (registry access, level lookups)
     * @param spec        the id's pure {@link DimensionSpec}; use its seeds rather than re-deriving
     * @param biomeSource the dimension's bound biome source
     */
    default ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                           BiomeSource biomeSource) {
        return new InfinityChunkGenerator(biomeSource, spec.generatorSeed(), spec.generatorType(),
                GeneratorSpec.from(spec));
    }

    /**
     * A fixed arrival point, or {@code null} to let {@code SpawnFinder} pick one.
     *
     * <p>Only dimensions that cannot use {@code SpawnFinder} need this: G06 is a void world, where
     * the generic search would find nothing and build its own platform at y=1.
     */
    default BlockPos spawn() {
        return null;
    }

    /** True when {@code DimensionManager} should lay a 3×3 platform under {@link #spawn()}. */
    default boolean platformAtSpawn() {
        return false;
    }

    /** The block of the platform {@link #platformAtSpawn()} places (ignored otherwise). */
    default BlockState platformBlock() {
        return Blocks.STONE.defaultBlockState();
    }

    /** True for G40-shaped dimensions: the generator punches {@code HolesPass} holes after decoration. */
    default boolean holes() {
        return false;
    }

    /**
     * True when the dimension uses its {@code DimensionSpec} biomes (the generic path).
     *
     * <p>Returning {@code false} skips the {@code _generated} biome and wrapper-structure
     * registration for this id — the dimension then supplies its own biome source inside
     * {@link #createGenerator}.
     */
    default boolean usesGeneratedBiomes() {
        return true;
    }

    /**
     * The fixed vanilla biome of a dimension that does not use its {@code _generated} biomes.
     *
     * <p>The 20w14 sources pin a biome per easter egg ({@code the_void} for most of the void worlds,
     * {@code plains} for content/origin, {@code ocean} for skygrid/perfection, {@code the_end} for
     * tunnels, …). The biome is not cosmetic: it decides natural mob spawning. The ant world must use
     * {@code the_void} — with the old {@code plains} placeholder it spawned slimes and night monsters
     * that 20w14 never had.
     *
     * <p>Only read when {@link #usesGeneratedBiomes()} is {@code false}.
     */
    default ResourceKey<Biome> fixedBiome() {
        return Biomes.PLAINS;
    }

    /**
     * The dimension's post-decoration pass, run at the tail of
     * {@code ChunkGenerator#applyBiomeDecoration} (see
     * {@link net.jhjack.infinity.mixin.ChunkGeneratorDecorationMixin}).
     *
     * <p>This is the 26.3 seam for the G-series {@code OverworldLevelSource} overrides: G25's wall,
     * G30's slime layer, G35's rooms, G37's pillars, G38's decay, G39's zones and G40's holes all run
     * after the vanilla decoration, exactly like the original's {@code super.applyBiomeDecoration()}
     * followed by the gimmick. Dimensions without a pass keep the default no-op.
     */
    default void decorate(WorldGenLevel level, ChunkAccess chunk) {
    }

    /** {@code shapes (669175628)}, for the {@code [special]} log lines. */
    default String describe() {
        return name() + " (" + id() + ")";
    }
}
