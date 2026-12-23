package net.jhjack.infinity.worldgen.structure;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.Codec;
import java.util.List;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

/**
 * Real vanilla pieces and vanilla NBT. Only the anchor and the preparation of the cavern
 * differ. ScopedValue is thread-local and unwinds even on a C2ME worker throwing an exception.
 */
public final class UndergroundLandmark extends Structure {
    public static final MapCodec<UndergroundLandmark> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Structure.CODEC.fieldOf("delegate").forGetter(s -> s.delegate),
                    Biome.LIST_CODEC.fieldOf("biomes").forGetter(UndergroundLandmark::biomes),
                    Codec.STRING.xmap(LandmarkMode::valueOf, LandmarkMode::name)
                            .optionalFieldOf("mode", LandmarkMode.UNDERGROUND).forGetter(s -> s.mode),
                    Codec.BOOL.optionalFieldOf("dense", false).forGetter(UndergroundLandmark::dense)
            ).apply(instance, UndergroundLandmark::new));
    public static final StructureType<UndergroundLandmark> TYPE = () -> CODEC;
    public static final ScopedValue<Integer> FLOOR = ScopedValue.newInstance();

    public static final ScopedValue<LandmarkMode> PLACEMENT = ScopedValue.newInstance();
    private final LandmarkMode mode;
    private final boolean dense;
    private final Holder<Structure> delegate;
    private final String typeName;
    private volatile HolderSet<Biome> eligible;

    public UndergroundLandmark(Holder<Structure> delegate, HolderSet<Biome> biomes, LandmarkMode mode, boolean dense) {
        super(new StructureSettings(biomes, delegate.value().spawnOverrides(),
                GenerationStep.Decoration.TOP_LAYER_MODIFICATION, TerrainAdjustment.NONE));
        this.mode = mode;
        this.dense = dense;
        this.delegate = delegate;
        this.typeName = delegate.unwrapKey().orElseThrow().identifier().getPath();
        this.eligible = biomes;
    }

    /** New Infinity biomes are registered while the server is running. Publish an immutable snapshot. */
    public void updateBiomes(HolderSet<Biome> biomes) { eligible = biomes; }

    public boolean dense() { return dense; }
    public LandmarkMode mode() { return mode; }
    public String typeName() { return typeName; }
    @Override public HolderSet<Biome> biomes() { return eligible; }
    @Override public StructureType<?> type() { return TYPE; }
    @Override public BoundingBox adjustBoundingBox(BoundingBox b) {
        // A dense house never reaches a neighbouring chunk, including its one-block foundation.
        if (dense && typeName.startsWith("village_")) return b.inflatedBy(1, 2, 1);
        return b.inflatedBy(8, 12, 8);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        if (!(ctx.chunkGenerator() instanceof RandomNoiseChunkGenerator generator)
                || generator.inverted() || generator.packedVoid()) return Optional.empty();
        int x = ctx.chunkPos().getMiddleBlockX();
        int z = ctx.chunkPos().getMiddleBlockZ();
        long hash = UndergroundSites.siteSeed(ctx.seed() ^ generator.seed(), x, z);
        var regional = generator.regionalLandmarks();
        var biome = ctx.biomeResolver().getNoiseBiome(QuartPos.fromBlock(x), 0, QuartPos.fromBlock(z));
        if (regional != null) {
            if (!regional.accepts(biome, typeName, mode, dense, ctx.chunkPos().x(), ctx.chunkPos().z())) {
                return Optional.empty();
            }
        } else if (mode != LandmarkMode.UNDERGROUND || !typeName.equals(UndergroundSites.choose(hash))
                || biome.unwrapKey().isEmpty()
                || !UndergroundSites.accepted(hash, biome.unwrapKey().get().identifier().toString())) {
            return Optional.empty();
        }

        // Do not build a single template or sample a terrain column until the biome, grid,
        // variant and retention checks have all passed.
        StructurePiecesBuilder pieces = dense && typeName.startsWith("village_")
                ? RegionalPieces.house(typeName, ctx) : RegionalPieces.build(typeName, delegate.value(), ctx);
        if (pieces == null || pieces.isEmpty()) return Optional.empty();
        var list = pieces.build().pieces();
        if (list.size() > 768) return Optional.empty();
        var bounds = pieces.getBoundingBox();
        int plane = floor(list);
        int below = Math.max(plane - bounds.minY(), switch (typeName) {
            case "desert_pyramid" -> 16;
            case "jungle_pyramid" -> 6;
            case "buried_treasure" -> 4;
            default -> 2;
        });
        int above = Math.max(3, bounds.maxY() - plane);
        int min = Math.max(ctx.heightAccessor().getMinY(), generator.getMinY());
        int max = Math.min(ctx.heightAccessor().getMaxY(), generator.getMinY() + generator.getGenDepth() - 1);
        int lavaLine = min;
        var climate = generator.dimensionContext();
        if (mode != LandmarkMode.FLOATING && climate != null && climate.netherStyle()
                && !generator.settings().defaultFluid().isAir()) lavaLine = generator.getSeaLevel() + 4;
        NoiseColumn column = generator.getBaseColumn(x, z, ctx.heightAccessor(), ctx.randomState());
        int floor = VerticalSite.choose(mode, hash, min, max, below, above, lavaLine,
                y -> column.getBlock(y).getFluidState().isEmpty()
                        && column.getBlock(y).isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO),
                y -> !column.getBlock(y).getFluidState().isEmpty());
        if (floor == UndergroundSites.ABSENT) return Optional.empty();
        pieces.offsetPiecesVertically(floor - plane);
        return Optional.of(new GenerationStub(new BlockPos(x, floor, z), Either.right(pieces)));
    }

    public int floor(List<StructurePiece> pieces) {
        return RegionalPieces.floor(typeName, pieces);
    }

    @Override
    public void afterPlace(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
            RandomSource random, BoundingBox clip, ChunkPos pos, PiecesContainer pieces) {
        // The mansion hook otherwise extends every exposed pillar to the bottom of a void.
        if (mode == LandmarkMode.FLOATING && typeName.equals("mansion")) return;
        delegate.value().afterPlace(level, structures, generator, random, clip, pos, pieces);
    }
}
