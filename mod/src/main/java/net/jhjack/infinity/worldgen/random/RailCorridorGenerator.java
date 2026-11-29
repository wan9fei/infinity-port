package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.MapCodec;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

/**
 * M42-G sample generator: the endless three-track cobblestone corridor of
 * {@code /infinity test rails} (geometry in {@link RailCorridor}).
 *
 * <p>Like the inverted sample this is a <b>test dimension</b> ({@code infinity:test_rails_*}): no
 * random-dimension kind exists for it, so its random-pool weight is zero by construction. The
 * generator writes the tunnel band itself and leaves everything else as air: no ores, no structures,
 * no features, no minecart entities, no original-mob spawning. It is a static-geometry sample, as
 * agreed for the first version of the motif.
 *
 * <p>The world box is the vanilla overworld one ({@code min_y=-64, height=384, sea level=63}) because
 * the test dimension uses the {@code minecraft:overworld} dimension type (the same choice
 * {@code TestDimensions} makes for its other comparison presets).
 */
public final class RailCorridorGenerator extends ChunkGenerator {

    /** The overworld box the sample is built in. */
    public static final int MIN_Y = -64;

    /** Height of the overworld box. */
    public static final int HEIGHT = 384;

    /** Sea level of the overworld box (informational; the corridor floats above it). */
    public static final int SEA_LEVEL = 63;

    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState STONE_BRICKS = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState SEA_LANTERN = Blocks.SEA_LANTERN.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState RAIL = Blocks.RAIL.defaultBlockState()
            .setValue(RailBlock.SHAPE, RailShape.EAST_WEST);

    public RailCorridorGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** As in {@link InvertedTerrainGenerator}: only needed for the chunk datafixer type name. */
    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return NoiseBasedChunkGenerator.CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        int minBlockX = chunk.getPos().getMinBlockX();
        int minBlockZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        MirrorTerrain.BlockView view = new MirrorTerrain.BlockView() {
            @Override
            public BlockState get(int x, int y, int z) {
                return chunk.getBlockState(cursor.set(x, y, z));
            }

            @Override
            public void set(int x, int y, int z, BlockState state) {
                chunk.setBlockState(cursor.set(x, y, z), state);
            }
        };
        fillChunk(view, minBlockX, minBlockZ, chunk.getMinY(), chunk.getMaxY());
        MirrorTerrain.reprimeHeightmaps(chunk);
        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * Writes one chunk of the corridor into {@code view} and returns the number of writes.
     *
     * <p>Bounded: the corridor band is at most {@link RailCorridor#STATION_HALF_WIDTH} blocks wide
     * and 10 blocks tall, and the only blocks outside the band are the world-bottom bedrock floor
     * (16x16). The unit test asserts the result stays under
     * {@link RailCorridor#MAX_WRITES_PER_CHUNK}.
     */
    public static int fillChunk(MirrorTerrain.BlockView view, int minBlockX, int minBlockZ, int minY,
                                int maxY) {
        int writes = 0;
        // Arrival safety floor: one bedrock layer at the world bottom for every column.
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                view.set(minBlockX + x, minY, minBlockZ + z, BEDROCK);
                writes++;
            }
        }
        for (int x = 0; x < 16; x++) {
            int worldX = minBlockX + x;
            for (int z = 0; z < 16; z++) {
                int worldZ = minBlockZ + z;
                for (int y = RailCorridor.FLOOR_Y;
                        y <= RailCorridor.STATION_CEILING_Y && y <= maxY; y++) {
                    BlockState state = stateFor(RailCorridor.partAt(worldX, y, worldZ));
                    if (state != null) {
                        view.set(worldX, y, worldZ, state);
                        writes++;
                    }
                }
            }
        }
        return writes;
    }

    /** The block of one cross-section part; {@code null} means "leave air" (no write). */
    public static @Nullable BlockState stateFor(RailCorridor.Part part) {
        return switch (part) {
            case COBBLESTONE -> COBBLESTONE;
            case STONE_BRICKS -> STONE_BRICKS;
            case RAIL -> RAIL;
            case SEA_LANTERN -> SEA_LANTERN;
            case GLOWSTONE -> GLOWSTONE;
            case NONE, AIR -> null;
        };
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        // no features, no structures: static geometry only
    }

    @Override
    public void createStructures(RegistryAccess registryAccess,
                                 ChunkGeneratorStructureState structureState,
                                 StructureManager structureManager, ChunkAccess chunk,
                                 StructureTemplateManager templateManager, ResourceKey<Level> levelKey) {
        // no structures
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structureManager,
                                 ChunkAccess chunk) {
        // no structures
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
        // no generation-time mobs (the sample has no minecart entities by design either)
    }

    @Override
    public void validate() {
        // nothing to validate: decoration is disabled
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return RailCorridor.topSolidY(x, z, MIN_Y) + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        BlockState[] column = new BlockState[HEIGHT];
        for (int local = 0; local < HEIGHT; local++) {
            int worldY = MIN_Y + local;
            if (worldY == MIN_Y) {
                column[local] = BEDROCK;
            } else if (worldY >= RailCorridor.FLOOR_Y
                    && worldY <= RailCorridor.STATION_CEILING_Y) {
                BlockState state = stateFor(RailCorridor.partAt(x, worldY, z));
                column[local] = state == null ? Blocks.AIR.defaultBlockState() : state;
            } else {
                column[local] = Blocks.AIR.defaultBlockState();
            }
        }
        return new NoiseColumn(MIN_Y, column);
    }

    @Override
    public void addDebugScreenInfo(java.util.List<String> result, RandomState randomState,
                                   BlockPos feetPos, SamplerContext samplerContext) {
        result.add("infinity rails: axis=+X tracks=" + RailCorridor.RAIL_COUNT
                + " floorY=" + RailCorridor.FLOOR_Y);
    }

    @Override
    public int getGenDepth() {
        return HEIGHT;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        return ChunkPos.ZERO;
    }
}
