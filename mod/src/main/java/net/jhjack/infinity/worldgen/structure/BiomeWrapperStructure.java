package net.jhjack.infinity.worldgen.structure;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;

/**
 * A 26.3 structure that behaves like its vanilla delegate but is only allowed to generate inside one
 * generated biome.
 *
 * <h2>Why a wrapper is needed</h2>
 * 20w14 gives <b>every generated biome</b> its own random set of structure types:
 * {@code BiomeGenerator.GeneratedBiome} draws 0–4 distinct entries from
 * {@code Registry.STRUCTURE_FEATURE} and registers them as that biome's {@code validFeatureStarts}.
 * 26.3 instead decides per <b>structure</b>: {@code ChunkGenerator#tryGenerateStructure} builds the
 * biome predicate from {@code structure.biomes()} and hands it to {@code Structure#generate}, so the
 * only way to say "this structure may only appear in {@code _generated:12345}" is to register a
 * structure whose {@code biomes()} is exactly that holder set.
 *
 * <h2>How the delegate is reused</h2>
 * {@link #findGenerationPoint} calls {@code delegate.findValidGenerationPoint(ctx)} — the same
 * {@code GenerationContext} (chunk pos, random, height accessor, biome predicate), so the vanilla
 * placement logic, piece generation and post-processing all keep working unchanged. Only the
 * {@link StructureSettings} are rebuilt: the delegate's step/terrain adaptation/spawn overrides are
 * copied, while {@code biomes} is replaced by the generated biome.
 *
 * <h2>The one exception: ocean monument</h2>
 * {@code OceanMonumentStructure.findGenerationPoint} contains a second, hard-coded biome gate
 * ({@code BiomeTags.REQUIRED_OCEAN_MONUMENT_SURROUNDING}, checked on every biome within 29 blocks)
 * that no generated biome can ever pass, so its {@code findGenerationPoint} always returns
 * {@code Optional.empty()} outside oceans. The wrapper therefore re-implements that one method
 * without the tag check (see {@link #placeMonument}) — the rest of the vanilla monument code is
 * reused. All other 16 delegate types keep the vanilla generation point.
 *
 * <h2>Codec</h2>
 * {@link #TYPE} is registered as {@code infinity:biome_wrapper}. The codec is only ever used if a
 * data pack or a world dump serialises the structure registry; runtime registration goes through
 * {@code RegistryBridge} with a direct holder, exactly like the generated biomes themselves.
 */
public final class BiomeWrapperStructure extends Structure {

    /** {@code Structure.CODEC} is a {@code Codec<Holder<Structure>>}; {@code Biome.LIST_CODEC} a holder set. */
    public static final MapCodec<BiomeWrapperStructure> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Structure.CODEC.fieldOf("delegate").forGetter(wrapper -> wrapper.delegate),
                    Biome.LIST_CODEC.fieldOf("biomes").forGetter(wrapper -> wrapper.biomeSet)
            ).apply(instance, BiomeWrapperStructure::new));

    /** Registered into {@code BuiltInRegistries.STRUCTURE_TYPE} at mod init. */
    public static final StructureType<BiomeWrapperStructure> TYPE = () -> CODEC;

    private final Holder<Structure> delegate;
    private final HolderSet<Biome> biomeSet;

    /**
     * @param delegate the vanilla structure whose placement logic is reused
     * @param biomeSet the single generated biome this wrapper is restricted to
     */
    public BiomeWrapperStructure(Holder<Structure> delegate, HolderSet<Biome> biomeSet) {
        super(settingsOf(delegate, biomeSet));
        this.delegate = delegate;
        this.biomeSet = biomeSet;
    }

    /**
     * The delegate's settings with the biome gate replaced.
     *
     * <p>Only public accessors are used: {@code Structure.settings} is protected, and a protected
     * member is not reachable on <i>another</i> instance of a different subclass.
     */
    private static StructureSettings settingsOf(Holder<Structure> delegate, HolderSet<Biome> biomeSet) {
        Structure structure = delegate.value();
        return new StructureSettings(biomeSet, structure.spawnOverrides(), structure.step(),
                structure.terrainAdaptation());
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        Structure delegateStructure = delegate.value();
        if (delegateStructure instanceof OceanMonumentStructure) {
            // The ocean monument is the one delegate whose own findGenerationPoint cannot be reused:
            // it hard-rejects every biome that is not ocean/river (see placeMonument). Replacing its
            // generation point is the whole point of the wrapper, so the biome gate of this structure
            // is the only gate left. Every other type goes through findValidGenerationPoint, which
            // applies the *context's* predicate — built by the caller from THIS wrapper's biomes().
            return placeMonument(context);
        }
        // findValidGenerationPoint also applies the context's biome predicate, which the caller
        // (ChunkGenerator#tryGenerateStructure) built from *this* wrapper's biomes().
        return delegateStructure.findValidGenerationPoint(context);
    }

    /**
     * 26.3's {@code OceanMonumentStructure.findGenerationPoint} starts with a hard biome-tag check:
     * it collects every biome within 29 blocks of the chunk centre at sea level
     * ({@code BiomeResolver#getBiomesWithin(x, seaLevel, z, 29)}) and returns
     * {@code Optional.empty()} if <b>any</b> of them is not in
     * {@code BiomeTags.REQUIRED_OCEAN_MONUMENT_SURROUNDING} (= {@code #minecraft:is_ocean} ∪
     * {@code #minecraft:is_river}, read from the merged jar's
     * {@code data/minecraft/tags/worldgen/biome/required_ocean_monument_surrounding.json}).
     *
     * <p>A {@code _generated:<id>} biome is in neither tag, so the vanilla path can never place a
     * monument in a random dimension. The rest of that method is biome-free, and this port of it is a
     * line-for-line copy of the javap-disassembled body:
     *
     * <pre>
     * // OceanMonumentStructure.findGenerationPoint (26.3, javap -c)
     * int x = chunkPos.getBlockX(9), z = chunkPos.getBlockZ(9);
     * Set&lt;Holder&lt;Biome&gt;&gt; biomes = biomeResolver.getBiomesWithin(x, seaLevel, z, 29);
     * for (Holder&lt;Biome&gt; biome : biomes) if (!biome.is(REQUIRED_OCEAN_MONUMENT_SURROUNDING)) return empty();
     * return onTopOfChunkCenter(context, Heightmap.Types.OCEAN_FLOOR_WG, builder -&gt; generatePieces(builder, context));
     *
     * // createTopPiece(chunkPos, random) + generatePieces(builder, context)
     * Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
     * builder.addPiece(new OceanMonumentPieces.MonumentBuilding(random,
     *         chunkPos.getMinBlockX() - 29, chunkPos.getMinBlockZ() - 29, direction));
     * </pre>
     *
     * <p>Only the tag check is dropped; the height map, the piece, the offsets (29), the random
     * direction draw and its order are unchanged, so the generated monument is the vanilla one. The
     * final {@code isValidBiome} filter keeps the behavior of
     * {@code Structure#findValidGenerationPoint} (vanilla applies it after
     * {@code onTopOfChunkCenter} too).
     */
    private static Optional<GenerationStub> placeMonument(GenerationContext context) {
        ChunkPos chunkPos = context.chunkPos();
        return onTopOfChunkCenter(context, Heightmap.Types.OCEAN_FLOOR_WG, builder -> {
            Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(context.random());
            builder.addPiece(new OceanMonumentPieces.MonumentBuilding(context.random(),
                    chunkPos.getMinBlockX() - 29, chunkPos.getMinBlockZ() - 29, direction));
        }).filter(context::isValidBiome);
    }

    @Override
    public void afterPlace(net.minecraft.world.level.WorldGenLevel level,
            net.minecraft.world.level.StructureManager manager, net.minecraft.world.level.chunk.ChunkGenerator generator,
            net.minecraft.util.RandomSource random, net.minecraft.world.level.levelgen.structure.BoundingBox clip,
            ChunkPos chunk, net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer pieces) {
        delegate.value().afterPlace(level, manager, generator, random, clip, chunk, pieces);
    }

    @Override
    public StructureType<?> type() {
        return TYPE;
    }

    /** The vanilla structure this wrapper delegates to. */
    public Holder<Structure> delegate() {
        return delegate;
    }

    /** The generated biome this wrapper is restricted to (also {@code biomes()}). */
    public HolderSet<Biome> biomeSet() {
        return biomeSet;
    }

    @Override
    public String toString() {
        return "BiomeWrapperStructure[" + delegate.unwrapKey().map(key -> key.identifier().toString())
                .orElse("direct") + " @ " + biomeSet + "]";
    }
}
