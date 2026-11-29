package net.jhjack.infinity.world.special.g21;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G21} ({@code /warp terminal}): a sixteen-block-tall slab of
 * black concrete with the {@code command.com} DOS terminal placed on top of it at the origin.
 *
 * <p>See {@link G21TerminalPlan} for the transcribed original body and {@link G21TerminalTemplate}
 * for the structure/palette handling. This class is the 26.3 plumbing only.
 *
 * <h2>Decoration</h2>
 * The original places the template from {@code applyBiomeDecoration} when the decorated region is
 * chunk {@code (0, 0)}, and its biome is {@code minecraft:the_void} (no features). This generator
 * keeps both: no {@code super} call (the void biome has nothing to place, and a stray feature would
 * punch holes into the terminal slab), and the template is placed exactly once, in chunk {@code (0,0)}.
 */
public final class G21TerminalGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g21_terminal");

    /** Only the biome source is needed to rebuild the generator; the template is a mod resource. */
    public static final MapCodec<G21TerminalGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G21TerminalGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = G21TerminalPlan.SPAWN_HEIGHT;

    /** Original {@code NoneGeneratorSettings} sea level: there is no sea. */
    public static final int SEA_LEVEL = 0;

    /** Guards the {@code CHUNK_GENERATOR} registration (bootstrap may run twice). */
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Dimensions whose terminal template has already been placed (one-shot, server thread). */
    private static final Set<ResourceKey<Level>> TERMINAL_PLACED = ConcurrentHashMap.newKeySet();

    /**
     * The {@code command.com} template, or {@code null} when the resource could not be loaded.
     *
     * <p>Loaded lazily on the decoration of chunk {@code (0, 0)}: the template has to be read through
     * the <b>server's</b> resource manager (see {@link G21TerminalTemplate}), which only exists once
     * the level does. {@code attempted} keeps a broken asset from being retried per generation.
     */
    @Nullable
    private volatile StructureTemplate terminal;

    private boolean terminalAttempted;

    /** {@code placeInWorld(..., 4)}: {@code UPDATE_CLIENTS}. */
    private static final int PLACE_FLAGS = 4;

    /**
     * @param biomeSource the dimension's biome source (the original fixes it to
     *                    {@code minecraft:the_void}); the terrain does not read it
     */
    public G21TerminalGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Registers the codec, so {@code ChunkGenerator.CODEC} can resolve the level stem. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} (G21 terminal)", ID);
        } catch (Throwable t) {
            REGISTERED.set(false);
            InfinityMod.LOGGER.warn("[worldgen] could not register {}: {}", ID, t.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * {@code fillFromNoise} of the original: black concrete on {@code y = 0 .. 15}, air above.
     *
     * <p>Heightmaps are primed with the slab top so the vanilla height sources agree with the blocks.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        int x0 = chunkPos.getMinBlockX();
        int z0 = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState concrete = Blocks.CONCRETE.black().defaultBlockState();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int x = x0 + localX;
                int z = z0 + localZ;
                for (int y = 0; y < G21TerminalPlan.FILL_DEPTH; y++) {
                    chunk.setBlockState(cursor.set(x, y, z), concrete, 0);
                }
                oceanFloor.update(localX, G21TerminalPlan.FILL_TOP_Y, localZ, concrete);
                worldSurface.update(localX, G21TerminalPlan.FILL_TOP_Y, localZ, concrete);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * Places the {@code command.com} terminal on chunk {@code (0, 0)}, like the original.
     *
     * <p>Deliberately no {@code super}: the dimension's fixed {@code minecraft:the_void} biome has no
     * features, and running the (placeholder) source's features would disturb the slab.
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G21TerminalPlan.isTerminalChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        StructureTemplate template = terminal(level);
        if (template == null || template.getSize().getX() <= 0) {
            return;
        }
        BlockPos origin = new BlockPos(G21TerminalPlan.STRUCTURE_X, G21TerminalPlan.STRUCTURE_Y,
                G21TerminalPlan.STRUCTURE_Z);
        // The template is 32 blocks wide (chunks 0..1). Placing it from inside chunk generation makes
        // the worldgen thread read chunk [1,0] (and, with the bounding box, [2,0]) before it is
        // loaded, which both logs "unsafe terrain read" and can deadlock the server thread (watchdog,
        // observed 2026-11-11). Defer to the server thread: chunk loading there is safe and ordered.
        ServerLevel serverLevel = level.getLevel();
        ResourceKey<Level> dimension = serverLevel.dimension();
        if (!TERMINAL_PLACED.add(dimension)) {
            return;
        }
        serverLevel.getServer().execute(() -> {
            try {
                template.placeInWorld(serverLevel, origin, origin, new StructurePlaceSettings(),
                        RandomSource.create(origin.asLong()), PLACE_FLAGS);
                InfinityMod.LOGGER.info("[g21] placed {} at {} ({})", G21TerminalPlan.structureId(),
                        origin, verifyPlacement(serverLevel, template, origin));
            } catch (Throwable t) {
                TERMINAL_PLACED.remove(dimension);
                InfinityMod.LOGGER.error("[g21] could not place {} at {}: {}",
                        G21TerminalPlan.structureId(), origin, t.toString());
            }
        });
    }

    /** Loads the template on first use (chunk generation is multi-threaded, hence the lock). */
    @Nullable
    private StructureTemplate terminal(WorldGenLevel level) {
        StructureTemplate cached = this.terminal;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (!terminalAttempted) {
                terminalAttempted = true;
                this.terminal = G21TerminalTemplate.load(level.getLevel());
            }
            return this.terminal;
        }
    }

    /**
     * Reads the freshly written blocks back and describes the cursor, e.g.
     * {@code 16/16 infinity:cursor block(s) present}.
     *
     * <p>Cheap (16 lookups) and the only way to tell "the palette kept the cursor" from "the template
     * was parsed but placed as air" without an external client: if the 1.16 {@code minecraft:cursor}
     * name is not remapped, {@code StructureTemplate} turns those 16 blocks into air and this line
     * says {@code 0/16}.
     */
    private static String verifyPlacement(ServerLevel level, StructureTemplate template,
                                          BlockPos origin) {
        Identifier cursorId = Identifier.tryParse(G21TerminalPlan.CURSOR_BLOCK_263);
        Block cursor = cursorId == null ? null
                : BuiltInRegistries.BLOCK.getOptional(cursorId).orElse(null);
        if (cursor == null) {
            return G21TerminalPlan.CURSOR_BLOCK_263 + " is not registered";
        }
        int expected = 0;
        int present = 0;
        for (StructureTemplate.StructureBlockInfo info : template.filterBlocks(BlockPos.ZERO,
                new StructurePlaceSettings(), cursor)) {
            expected++;
            if (level.getBlockState(origin.offset(info.pos())).getBlock() == cursor) {
                present++;
            }
        }
        String state = present == expected ? "present" : "MISSING";
        return present + "/" + expected + " " + G21TerminalPlan.CURSOR_BLOCK_263
                + " block(s) " + state;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 0: the heightmap of a terminal world is meaningless. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return 0;
    }

    /** The original returns {@code EmptyBlockGetter}: every column query is air. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(0, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G21 terminal (black slab y=0.." + G21TerminalPlan.FILL_TOP_Y
                + ", " + G21TerminalPlan.structureId() + " at "
                + G21TerminalPlan.STRUCTURE_X + "," + G21TerminalPlan.STRUCTURE_Y + ","
                + G21TerminalPlan.STRUCTURE_Z + ")");
    }

    @Override
    public int getGenDepth() {
        return 256;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** No structures in the original: a flat state with an empty structure stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The loaded template, or {@code null} (tests / diagnostics). */
    public StructureTemplate terminal() {
        return terminal;
    }

    @Override
    public String toString() {
        return "G21TerminalGenerator[black slab 0.." + G21TerminalPlan.FILL_TOP_Y + ", terminal="
                + (terminal == null ? "missing" : terminal.getSize()) + "]";
    }
}
