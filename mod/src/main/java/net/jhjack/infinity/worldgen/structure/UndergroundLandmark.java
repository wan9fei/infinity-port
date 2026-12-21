package net.jhjack.infinity.worldgen.structure;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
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
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.level.levelgen.structure.structures.JungleTemplePiece;

/**
 * Real vanilla pieces and vanilla NBT. Only the anchor and the preparation of the cavern
 * differ. ScopedValue is thread-local and unwinds even on a C2ME worker throwing an exception.
 */
public final class UndergroundLandmark extends Structure {
    public static final MapCodec<UndergroundLandmark> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Structure.CODEC.fieldOf("delegate").forGetter(s -> s.delegate),
                    Biome.LIST_CODEC.fieldOf("biomes").forGetter(UndergroundLandmark::biomes)
            ).apply(instance, UndergroundLandmark::new));
    public static final StructureType<UndergroundLandmark> TYPE = () -> CODEC;
    public static final ScopedValue<Integer> FLOOR = ScopedValue.newInstance();

    private final Holder<Structure> delegate;
    private final String typeName;
    private volatile HolderSet<Biome> eligible;

    public UndergroundLandmark(Holder<Structure> delegate, HolderSet<Biome> biomes) {
        super(new StructureSettings(biomes, delegate.value().spawnOverrides(),
                GenerationStep.Decoration.TOP_LAYER_MODIFICATION, TerrainAdjustment.NONE));
        this.delegate = delegate;
        this.typeName = delegate.unwrapKey().orElseThrow().identifier().getPath();
        this.eligible = biomes;
    }

    /** New Infinity biomes are registered while the server is running. Publish an immutable snapshot. */
    public void updateBiomes(HolderSet<Biome> biomes) { eligible = biomes; }

    @Override public HolderSet<Biome> biomes() { return eligible; }
    @Override public StructureType<?> type() { return TYPE; }
    @Override public BoundingBox adjustBoundingBox(BoundingBox b) { return b.inflatedBy(8, 12, 8); }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        if (!(ctx.chunkGenerator() instanceof RandomNoiseChunkGenerator generator)
                || generator.inverted() || generator.packedVoid()) return Optional.empty();
        int x = ctx.chunkPos().getMiddleBlockX();
        int z = ctx.chunkPos().getMiddleBlockZ();
        long hash = UndergroundSites.siteSeed(ctx.seed() ^ generator.seed(), x, z);
        if (!typeName.equals(UndergroundSites.choose(hash))) return Optional.empty();
        NoiseColumn column = generator.getBaseColumn(x, z, ctx.heightAccessor(), ctx.randomState());
        int min = Math.max(ctx.heightAccessor().getMinY(), generator.getMinY());
        int max = Math.min(ctx.heightAccessor().getMaxY(), generator.getMinY() + generator.getGenDepth() - 1);
        int bottom = min;
        var climate = generator.dimensionContext();
        if (climate != null && climate.netherStyle() && !generator.settings().defaultFluid().isAir()) {
            // A small island of rock under an open lava sea is unsafe even if its centre is dry.
            bottom = Math.max(min, generator.getSeaLevel() + 4 - 19);
        }
        int floor = UndergroundSites.floor(hash, bottom, max, UndergroundSites.clearance(typeName),
                y -> column.getBlock(y).isSolidRender() && column.getBlock(y).getFluidState().isEmpty(),
                y -> !column.getBlock(y).getFluidState().isEmpty());
        if (floor == UndergroundSites.ABSENT) return Optional.empty();
        var biome = ctx.biomeResolver().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(floor),
                QuartPos.fromBlock(z));
        var key = biome.unwrapKey();
        if (key.isEmpty() || !UndergroundSites.accepted(hash, key.get().identifier().toString())) {
            return Optional.empty();
        }

        // Scattered temples normally require the ground to be above sea level. Create their
        // standard pieces directly, retaining all the traps, archaeology and loot placement.
        StructurePiecesBuilder pieces;
        int x0 = ctx.chunkPos().getMinBlockX(), z0 = ctx.chunkPos().getMinBlockZ();
        if (typeName.endsWith("_pyramid")) {
            StructurePiece temple = typeName.equals("desert_pyramid")
                    ? new DesertPyramidPiece(ctx.random(), x0, z0)
                    : new JungleTemplePiece(ctx.random(), x0, z0);
            temple.move(0, floor - temple.getBoundingBox().minY(), 0);
            pieces = new StructurePiecesBuilder();
            pieces.addPiece(temple);
        } else {
            // Jigsaw expansion is lazy. Resolve both the anchor and all projected roads while
            // the same underground floor is bound. No deferred builder escapes this scope.
            pieces = ScopedValue.where(FLOOR, floor).call(() -> delegate.value().findValidGenerationPoint(ctx)
                    .map(GenerationStub::getPiecesBuilder).orElse(null));
            if (pieces == null || pieces.isEmpty()) return Optional.empty();
        }
        var bounds = pieces.getBoundingBox();
        if (bounds.minY() <= min + 4 || bounds.maxY() + 7 > max
                || bounds.maxY() + 5 > floor + UndergroundSites.clearance(typeName)) {
            return Optional.empty();
        }
        return Optional.of(new GenerationStub(new BlockPos(x, floor, z), Either.right(pieces)));
    }

    public static int floor(StructurePiece first) {
        int y = first.getBoundingBox().minY();
        return first instanceof PoolElementStructurePiece pool ? y + pool.getGroundLevelDelta() : y;
    }

    @Override
    public void afterPlace(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
            RandomSource random, BoundingBox clip, ChunkPos pos, PiecesContainer pieces) {
        delegate.value().afterPlace(level, structures, generator, random, clip, pos, pieces);
    }
}
