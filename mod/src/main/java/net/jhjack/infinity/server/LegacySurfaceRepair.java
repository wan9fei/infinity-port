package net.jhjack.infinity.server;

import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * Repairs <b>already generated</b> random-dimension chunks while they load (M27.2 follow-up).
 *
 * <h2>Why this exists</h2>
 * The M27.2 generator fix stops <i>new</i> chunks from drawing a model-heavy surface material
 * (flower pots, glass panes, walls, stairs, slabs, fences, ...), but a saved chunk stores blocks, not
 * a regenerated surface: a user's existing world keeps its 3.7M flower pots and 992k panes. The
 * {@code /infinity cleanup modelheavy} command can rewrite an area, but it only sees loaded chunks and
 * has to be run by hand. This hook makes a normal play session repair the world as the player
 * explores: every random {@code infinity:dim_<id>} chunk loaded from disk is scanned, and its
 * model-heavy surface band is queued for repair.
 *
 * <h2>Why the repair is deferred to the end of the tick</h2>
 * {@code ServerChunkEvents.CHUNK_LOAD} runs <b>inside</b> the chunk status task. Writing a block
 * there ({@code Level#setBlock}) asks the chunk source for the chunk again, which re-enters chunk
 * loading and the load callback recursively: the M27.2 dev-server verification deadlocked the server
 * thread and tripped the Watchdog. The load callback therefore only <b>reads</b> (the scan) and
 * enqueues a pending repair; the actual writes run from {@link ServerTickEvents#END_SERVER_TICK},
 * where the chunk is resident and {@code setBlock} is the normal, safe path (clients get the change
 * and the chunk is marked unsaved).
 *
 * <h2>What is touched (and what is not)</h2>
 * <ul>
 *   <li>random {@code infinity:dim_<id>} dimensions only (overworld/nether/end/43 G dimensions are
 *       untouched);</li>
 *   <li>only chunks loaded <b>from disk</b> ({@code generated == false}); a freshly generated chunk
 *       already uses the clean M27.2 surface, so it is never touched;</li>
 *   <li>only columns whose <b>topmost solid block</b> is model-heavy - the legacy-pollution
 *       signature - and only downward while the blocks stay model-heavy. A normal grass/dirt/snow
 *       surface, a player build or a structure floor has an occluding top block, so its column is
 *       skipped and nothing below it is ever touched;</li>
 *   <li>a chunk is only rewritten when its scan finds at least {@link #MIN_BLOCKS_PER_CHUNK}
 *       repairable blocks, so a player who placed a couple of flower pots on a clean surface keeps
 *       them;</li>
 *   <li>blocks with a block entity are skipped (no stale DUMMY block entities), fluids are left
 *       alone, and the write is fully silent ({@code UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE |
 *       UPDATE_SKIP_ON_PLACE | UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS}): no {@code onPlace}, no
 *       neighbour/shape update cascade, no drop, no light-engine storm. M36.8 tightened this - the
 *       pre-M36.8 flags were {@code UPDATE_CLIENTS} alone, which still ran
 *       {@code Level#setBlock}'s shape-update phase on all six neighbours (that is what scheduled
 *       gravity-block ticks and helped the M36.7 avalanche).</li>
 * </ul>
 *
 * <h2>Cost and logging</h2>
 * One scan is {@code 256 columns × depth} {@code getBlockState} calls (depth default 8) and the
 * writes are bounded to {@value #MAX_CHUNKS_PER_TICK} chunks per tick. The first
 * {@value #MAX_INDIVIDUAL_LOG} repaired chunks log one line each, then a per-dimension summary is
 * logged at most once every 100 repaired chunks. Clean chunks log nothing.
 *
 * <p>Controlled by {@code repairLegacyModelSurfaces} (default {@code true}, system property
 * {@code -Dinfinity.repairLegacyModelSurfaces=false} disables) and
 * {@code repairLegacyModelSurfacesDepth} (default 8, 1..32).
 */
public final class LegacySurfaceRepair {

    /** A chunk must have at least this many repairable surface blocks to be rewritten. */
    static final int MIN_BLOCKS_PER_CHUNK = 24;

    /** Maximum number of chunks repaired per server tick (bounds the end-of-tick cost). */
    static final int MAX_CHUNKS_PER_TICK = 8;

    /** First N repaired chunks log individually; the rest are summarised. */
    private static final int MAX_INDIVIDUAL_LOG = 10;

    /** Cap of the pending queue, so a mass chunk load cannot grow it without bound. */
    private static final int MAX_PENDING = 4096;

    private record PendingRepair(ResourceKey<Level> dimension, int chunkX, int chunkZ, int depth) {}

    private static final Queue<PendingRepair> PENDING = new ConcurrentLinkedQueue<>();

    /** Per-dimension [chunks, replaced] counters, used on the server thread only. */
    private static final Map<String, int[]> STATS = new HashMap<>();

    private static boolean registered;

    private LegacySurfaceRepair() {}

    /** Registers the chunk-load hook and the end-of-tick repair drain. Idempotent. */
    public static void registerEvents() {
        if (registered) {
            return;
        }
        registered = true;
        ServerChunkEvents.CHUNK_LOAD.register(LegacySurfaceRepair::onChunkLoad);
        ServerTickEvents.END_SERVER_TICK.register(LegacySurfaceRepair::onEndServerTick);
        InfinityMod.LOGGER.info(
                "[repair] legacy model-heavy surface repair {} (depth={}, "
                        + "-Dinfinity.repairLegacyModelSurfaces=false disables)",
                InfinityConfig.repairLegacyModelSurfaces() ? "enabled" : "disabled",
                InfinityConfig.repairLegacyModelSurfacesDepth());
    }

    /**
     * Read-only scan + queue. MUST NOT write blocks here: this runs inside the chunk status task and
     * a {@code Level#setBlock} would re-enter chunk loading (see the class javadoc).
     */
    private static void onChunkLoad(ServerLevel level, LevelChunk chunk, boolean generated) {
        if (generated || !InfinityConfig.repairLegacyModelSurfaces()
                || !RandomDimensions.isRandomDimension(level)) {
            return;
        }
        // Reopening a freshly generated relay level loads saved chunks. They cannot contain
        // pre-M27 surfaces, and a player's new build can resemble the old material pattern.
        var manager = InfinityMod.manager();
        if (manager == null || !manager.existedAtStartup(level.dimension())) return;
        int depth = InfinityConfig.repairLegacyModelSurfacesDepth();
        int candidates = countRepairable(chunk, depth);
        if (candidates < MIN_BLOCKS_PER_CHUNK) {
            // Clean chunk, or only a couple of player-placed models: leave it alone.
            return;
        }
        if (PENDING.size() >= MAX_PENDING) {
            return;
        }
        int chunkX = chunk.getPos().getMinBlockX() >> 4;
        int chunkZ = chunk.getPos().getMinBlockZ() >> 4;
        PENDING.add(new PendingRepair(level.dimension(), chunkX, chunkZ, depth));
    }

    /** Drains up to {@link #MAX_CHUNKS_PER_TICK} queued repairs on the server thread. */
    private static void onEndServerTick(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        for (int i = 0; i < MAX_CHUNKS_PER_TICK && !PENDING.isEmpty(); i++) {
            PendingRepair pending = PENDING.poll();
            if (pending == null) {
                return;
            }
            var manager = InfinityMod.manager();
            if (manager == null || manager.server() != server) return;
            ServerLevel level = manager.levelIfPresent(DimensionManager.idFromKey(pending.dimension()));
            if (level == null || !RandomDimensions.isRandomDimension(level)) {
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(pending.chunkX(), pending.chunkZ());
            if (chunk == null) {
                // Unloaded before the drain: nothing to repair, it will be re-queued on the next load.
                continue;
            }
            int replaced = repairLoadedChunk(level, chunk, pending.depth());
            if (replaced <= 0) {
                continue;
            }
            chunk.markUnsaved();
            String dimension = level.dimension().identifier().toString();
            int[] stats = STATS.computeIfAbsent(dimension, key -> new int[2]);
            stats[0]++;
            stats[1] += replaced;
            if (stats[0] <= MAX_INDIVIDUAL_LOG) {
                InfinityMod.LOGGER.info(
                        "[repair] legacy surface chunk {} in {}: replaced {} block(s) (depth {})",
                        chunk.getPos(), dimension, replaced, pending.depth());
            } else if (stats[0] % 100 == 0) {
                InfinityMod.LOGGER.info(
                        "[repair] legacy surface {}: {} chunk(s) repaired, {} block(s) replaced so far",
                        dimension, stats[0], stats[1]);
            }
        }
    }

    /** Counts the repairable surface blocks of a chunk without writing anything. */
    static int countRepairable(LevelChunk chunk, int depth) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int count = 0;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int topSolid = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz) - 1;
                for (int i = 0; i < depth; i++) {
                    pos.set(minX + dx, topSolid - i, minZ + dz);
                    if (repairTarget(chunk.getBlockState(pos)) == null) {
                        break;
                    }
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Writes the repair for one resident chunk (called from the end-of-tick drain only).
     *
     * @return number of blocks replaced (0 = clean chunk, nothing was written)
     */
    static int repairLoadedChunk(ServerLevel level, LevelChunk chunk, int depth) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int replaced = 0;
        int[] xs = new int[512];
        int[] ys = new int[512];
        int[] zs = new int[512];
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = minX + dx;
                int z = minZ + dz;
                int topSolid = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz) - 1;
                for (int i = 0; i < depth; i++) {
                    int y = topSolid - i;
                    pos.set(x, y, z);
                    BlockState state = chunk.getBlockState(pos);
                    BlockState repaired = repairTarget(state);
                    if (repaired == null) {
                        break;
                    }
                    // M36.8: fully silent write. UPDATE_CLIENTS keeps clients in sync, while
                    // UPDATE_KNOWN_SHAPE (16) suppresses Level#setBlock's neighbour shape updates and
                    // UPDATE_SKIP_ON_PLACE (512) suppresses onPlace. Before M36.8 the write used
                    // UPDATE_CLIENTS alone, which still ran `blockState.updateNeighbourShapes` on all
                    // six neighbours (Level#setBlock skips it only when bit 16 is set) - and
                    // FallingBlock#updateShape schedules a tick on any shape update, so repairing a
                    // model-heavy surface in a sand/gravel/concrete-powder dimension scheduled every
                    // adjacent unsupported gravity block. On the live server that repair ran over 900
                    // chunks / 190,059 blocks while the player arrived in dim_905125888, and the M36.7
                    // incident (28,559 falling entities, watchdog kill) measured it. A repair is not a
                    // player action: like a worldgen write it must not run gameplay physics.
                    level.setBlock(pos, repaired,
                            Block.UPDATE_CLIENTS
                                    | Block.UPDATE_KNOWN_SHAPE
                                    | Block.UPDATE_SKIP_ON_PLACE
                                    | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
                    replaced++;
                }
            }
        }
        return replaced;
    }

    /**
     * The replacement state for a legacy surface block, or {@code null} when the block must stay.
     *
     * <p>Package-private so the unit test can exercise the decision without a world: air, fluids,
     * block-entity blocks and already-occluding blocks stay; model-heavy blocks become the same
     * deterministic opaque fallback the shape/surface/bulk paths use.
     *
     * @param state the block at the surface position
     * @return the opaque replacement, or {@code null} to leave the block alone
     */
    static @Nullable BlockState repairTarget(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()
                || ShapeMaterial.isSolidGlassCube(state)) {
            return null;
        }
        if (!ShapeMaterial.isModelHeavy(state)) {
            return null;
        }
        BlockState fallback = ShapeMaterial.solidFallback(state);
        return fallback == state ? null : fallback;
    }
}
