package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.ArrivalHeight;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.random.LinePlaneGeometry;
import net.jhjack.infinity.worldgen.random.LinePlaneMaterials;
import net.jhjack.infinity.worldgen.random.LinePlaneTuning;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The 26.3 placed feature that draws the 「直线 / 平面」world of a line/plane dimension.
 *
 * <h2>What it does per chunk</h2>
 *
 * <p>The feature is attached to <b>every</b> biome of a line/plane dimension with an empty
 * placement list (see {@code RandomNoiseChunkGenerator#linePlaneSettings}), so the vanilla
 * decoration loop calls it exactly once per chunk with the chunk origin as {@code origin}. It then
 * asks {@link LinePlaneGeometry} for the blocks of that chunk and writes each one into the chunk
 * being generated:
 *
 * <pre>
 * blocks = LinePlaneGeometry.writeChunk(dimensionId, origin.x &gt;&gt; 4, origin.z &gt;&gt; 4,
 *                                       LinePlaneTuning.params(), this::write)
 * </pre>
 *
 * <p>The geometry is a pure function of {@code (dimensionId, chunkX, chunkZ)} and the tuning params:
 * the {@code RandomSource} the decoration loop passes in is <b>deliberately unused</b>, so a chunk
 * always contains the same planes/lines, in the same session and on every machine, and a saved chunk
 * can never disagree with a freshly generated one.
 *
 * <h2>M39: several blocks per dimension, not one</h2>
 *
 * <p>The user asked for "the blocks of every line/plane should be drawn from a random pool of several
 * blocks, either per line/plane or per area". This class implements both granularities:
 *
 * <ul>
 *   <li>{@code LinePlaneMaterials.Mode.PER_FAMILY} (the default): every family owns 1-2 materials from
 *       the dimension's pool, every individual plane/line picks one of them, so one line is one colour
 *       and neighbouring families differ;</li>
 *   <li>{@code PER_REGION}: one material per 4x4x4 region;</li>
 *   <li>{@code SINGLE}: every block is the dimension's ground block (the M37 behaviour, also the
 *       backwards-compatible constructor).</li>
 * </ul>
 *
 * <p>The palette is built by {@link #materials(int, GeneratorSpec, boolean)}: it resolves the
 * dimension's own {@code GeneratorSpec} pool ({@code ground} / {@code safe}) or the
 * {@code ColoredBlocks} 8*16 dyed palette, maps every state through
 * {@code ShapeMaterial.solidFallback} and keeps only occluding, block-entity-free, non-fluid states
 * (the M36.10 lesson: a block entity is a per-block ticker, and a shape of 4,096 such blocks once
 * produced ~1M bells). The pool is deterministically shuffled and trimmed by
 * {@link LinePlaneMaterials#order(int, int)}.
 *
 * <p>{@code linePlane.biomeMaterials} (default true) additionally shifts the palette index by the
 * <b>biome of the block</b> ({@code level.getBiome(pos)}), so the biome table of the dimension
 * becomes visible as colour regions. The shift is cached per biome object (a dozen entries) and the
 * biome key hash is a stable string hash, so it is deterministic across sessions.
 *
 * <h2>M39 arrival pad</h2>
 *
 * <p>The M39 defaults remove the infinite horizontal floor family, so a line/plane dimension no
 * longer guarantees a horizontal landing surface. This class therefore writes a deterministic 3x3
 * pad of the dimension's material in chunk {@code (0,0)} at
 * {@link ArrivalHeight#linePlanePadY(int, int, int)} (the same per-id height the arrival search
 * aims at), with the two blocks above cleared so a player/portal can stand on it. The pad is
 * written after the geometry and only when {@code linePlane.arrivalPad} is true; the
 * {@code SpawnFinder} 3x3 platform remains the last-resort fallback, so a player can never be left
 * in the void even with this switch off.
 *
 * <h2>Safety properties</h2>
 *
 * <ul>
 *   <li><b>bounded writes</b>: at most {@code linePlane.blocksPerChunk} block writes per chunk
 *       (default 4096); the truncation is counted and logged once per dimension
 *       ({@link #truncatedChunks()} is the diagnostic counter) instead of ever writing more;</li>
 *   <li><b>own chunk only</b>: the geometry emits block coordinates strictly inside its chunk, so
 *       nothing spills into a neighbour (no live-chunk generation write, no neighbour light update,
 *       no chunk promotion replay); the arrival pad is centred on chunk-local (8,8) for the same
 *       reason;</li>
 *   <li><b>opaque full blocks only</b>: every material is resolved through
 *       {@code ShapeMaterial.solidFallback} and filtered for {@code canOcclude()} /
 *       {@code hasBlockEntity()} / fluid, so the geometry can never introduce a ticker or a
 *       non-occluding mesh;</li>
 *   <li><b>no entity, no fluid, no ticker</b>: the feature only writes plain block states.</li>
 * </ul>
 */
public final class LinePlaneFeature implements Feature {

    /** Chunks whose geometry exceeded the per-chunk budget, for the diagnostic counter. */
    private static final AtomicLong TRUNCATED_CHUNKS = new AtomicLong();

    /** Dimensions whose truncation has already been logged (one WARN line per dimension). */
    private static final Set<Integer> TRUNCATION_LOGGED = ConcurrentHashMap.newKeySet();

    /** Per-dimension truncation counters (diagnostics only). */
    private static final Map<Integer, AtomicLong> TRUNCATION_COUNTS = new ConcurrentHashMap<>();

    /** Per-dimension block-write counters (diagnostics only). */
    private static final Map<Integer, AtomicLong> BLOCK_COUNTS = new ConcurrentHashMap<>();

    /** Per-dimension chunk counters (diagnostics only). */
    private static final Map<Integer, AtomicLong> CHUNK_COUNTS = new ConcurrentHashMap<>();

    /** Number of colours in one dyed group ({@code ColoredBlocks.GROUPS} entry). */
    private static final int DYED_GROUP_SIZE = 16;

    /** Chunk the deterministic arrival pad is placed in (the arrival spread is a read-only spiral). */
    private static final int PAD_CHUNK_X = 0;

    /** Chunk the deterministic arrival pad is placed in. */
    private static final int PAD_CHUNK_Z = 0;

    /** Chunk-local centre of the arrival pad: inside the chunk, so the pad never crosses a border. */
    private static final int PAD_LOCAL_CENTER = 8;

    /** Half-width of the arrival pad: a 3x3 platform ({@code 2*1+1}). */
    private static final int PAD_RADIUS = 1;

    /** Object key of the arrival pad's material pick (independent of the geometry families). */
    private static final long PAD_OBJECT_KEY = 0x5041445F504C4154L; // "PAD_PLAT"

    /** The dimension id this instance generates (the family derivation's only input). */
    private final int dimensionId;

    /** Single material of {@code single} mode / backwards-compatible constructor, and fallback. */
    private final BlockState material;

    /** Main palette in the deterministic shuffled order; never empty. */
    private final List<BlockState> palette;

    /**
     * Dyed accent palette: 8 groups x 16 colours, or empty when
     * {@code linePlane.dyedChance == 0} or the pool is already {@code dyed}.
     */
    private final List<BlockState> accent;

    /** Material granularity (default {@code perFamily}). */
    private final LinePlaneMaterials.Mode mode;

    /** Whether the biome of the written block shifts the palette (default true). */
    private final boolean biomeMaterials;

    /** Probability that a family/region uses the dyed accent palette. */
    private final double dyedChance;

    /** Whether the deterministic 3x3 arrival pad is written. */
    private final boolean arrivalPad;

    /** Per-biome palette offsets, cached by the biome object (a dozen entries per dimension). */
    private final Map<Biome, int[]> biomeOffsets = new ConcurrentHashMap<>();

    /**
     * The M37 constructor: one material for the whole dimension.
     *
     * <p>Kept for source compatibility with the pre-M39 plan code; it is equivalent to
     * {@code mode = single} with the material as both palette and fallback. The M39 geometry tuning
     * (no horizontal planes/lines, denser plane families) still applies, because the geometry reads
     * {@link LinePlaneTuning} directly.
     *
     * @param dimensionId {@code DimensionSpec#id()} of the dimension being generated
     * @param material    the dimension's occluding, block-entity-free solid block
     */
    public LinePlaneFeature(int dimensionId, BlockState material) {
        this.dimensionId = dimensionId;
        this.material = material;
        this.palette = List.of(material);
        this.accent = List.of();
        this.mode = LinePlaneMaterials.Mode.SINGLE;
        this.biomeMaterials = false;
        this.dyedChance = 0.0D;
        this.arrivalPad = LinePlaneTuning.arrivalPad();
    }

    /** The full constructor; use {@link #materials(int, GeneratorSpec, boolean)} to build the pool. */
    private LinePlaneFeature(int dimensionId, BlockState material, List<BlockState> palette,
                             List<BlockState> accent, LinePlaneMaterials.Mode mode,
                             boolean biomeMaterials, double dyedChance, boolean arrivalPad) {
        this.dimensionId = dimensionId;
        this.material = material;
        this.palette = palette.isEmpty() ? List.of(material) : List.copyOf(palette);
        this.accent = accent == null ? List.of() : List.copyOf(accent);
        this.mode = mode;
        this.biomeMaterials = biomeMaterials;
        this.dyedChance = dyedChance;
        this.arrivalPad = arrivalPad;
    }

    // ---------------------------------------------------------------------------------------
    // Pool construction
    // ---------------------------------------------------------------------------------------

    /**
     * Builds a line/plane feature whose material comes from the dimension's own pool.
     *
     * <p>This is the M39 factory the plan layer should call instead of the single-material
     * constructor:
     *
     * <pre>{@code
     * LinePlaneFeature feature = LinePlaneFeature.materials(spec.id(), generatorSpec,
     *         plan.linePlaneBiomeMaterials());
     * }</pre>
     *
     * <p>What is resolved here (all through the memoised {@link LinePlaneTuning} getters, so a
     * server re-reads nothing per chunk):
     *
     * <ul>
     *   <li>{@code linePlane.materialMode} - {@code perFamily} (default), {@code perRegion} or
     *       {@code single};</li>
     *   <li>{@code linePlane.materialPool} - {@code ground} (default, the dimension's
     *       {@link GeneratorSpec#groundPool()}), {@code safe} or {@code dyed} (ColoredBlocks);</li>
     *   <li>{@code linePlane.paletteSize.min/max} - how many distinct materials are kept;</li>
     *   <li>{@code linePlane.dyedChance} - probability of a dyed accent family/region.</li>
     * </ul>
     *
     * @param dimensionId    the dimension id (drives the deterministic shuffle)
     * @param generatorSpec  the dimension's generator spec (ground block + palette mode)
     * @param biomeMaterials {@code plan.linePlaneBiomeMaterials()} - per-biome colour shifts
     */
    public static LinePlaneFeature materials(int dimensionId, GeneratorSpec generatorSpec,
                                             boolean biomeMaterials) {
        BlockState fallback = solid(BlockMapper.resolve(generatorSpec.groundBlock()));
        if (fallback == null) {
            fallback = Blocks.STONE.defaultBlockState();
        }
        LinePlaneMaterials.Mode mode = LinePlaneTuning.materialMode();
        if (mode == LinePlaneMaterials.Mode.SINGLE) {
            return new LinePlaneFeature(dimensionId, fallback);
        }
        int paletteSize = LinePlaneMaterials.paletteSize(dimensionId,
                LinePlaneTuning.paletteSizeMin(), LinePlaneTuning.paletteSizeMax());
        LinePlaneMaterials.Pool poolKind = LinePlaneTuning.materialPool();
        List<BlockState> candidates = new ArrayList<>();
        if (poolKind == LinePlaneMaterials.Pool.DYED) {
            collectDyed(candidates, ColoredBlocks.GROUPS);
        } else if (poolKind == LinePlaneMaterials.Pool.SAFE) {
            collect(candidates, GeneratorSpec.safePool());
        } else {
            collect(candidates, GeneratorSpec.groundPool());
        }
        List<BlockState> palette = shuffledPalette(dimensionId, candidates, paletteSize);
        if (palette.isEmpty()) {
            // A pool that resolved to nothing (a broken palette resource): keep the dimension solid
            // with its own ground block instead of generating an air-only geometry.
            return new LinePlaneFeature(dimensionId, fallback);
        }
        List<BlockState> accent = poolKind == LinePlaneMaterials.Pool.DYED
                ? List.of()
                : dyedAccentPalette();
        double dyedChance = accent.isEmpty() ? 0.0D : LinePlaneTuning.dyedChance();
        return new LinePlaneFeature(dimensionId, fallback, palette, accent, mode, biomeMaterials,
                dyedChance, LinePlaneTuning.arrivalPad());
    }

    /** The same with the live {@code linePlane.biomeMaterials} switch (plan-layer default true). */
    public static LinePlaneFeature materials(int dimensionId, GeneratorSpec generatorSpec) {
        return materials(dimensionId, generatorSpec, LinePlaneTuning.biomeMaterials());
    }

    /** Resolves a pool name and applies the M36.10 solid fallback; {@code null} = unusable. */
    private static BlockState solid(BlockState state) {
        if (state == null) {
            return null;
        }
        BlockState mapped = ShapeMaterial.solidFallback(state);
        if (mapped.isAir() || !mapped.getFluidState().isEmpty() || !mapped.canOcclude()
                || mapped.hasBlockEntity()) {
            return null;
        }
        return mapped;
    }

    /** Appends every usable state of a {@code GeneratorSpec} pool ({@code null} entries skipped). */
    private static void collect(List<BlockState> into, List<String> poolNames) {
        for (String name : poolNames) {
            BlockState state = solid(BlockMapper.resolve(name));
            if (state != null) {
                into.add(state);
            }
        }
    }

    /** Appends the 8*16 dyed palette of {@code ColoredBlocks.GROUPS}. */
    private static void collectDyed(List<BlockState> into, List<List<Block>> groups) {
        for (List<Block> group : groups) {
            for (Block block : group) {
                BlockState state = solid(block.defaultBlockState());
                if (state != null) {
                    into.add(state);
                }
            }
        }
    }

    /** The dyed accent palette: all 8 groups x 16 colours, for a family/region accent colour. */
    private static List<BlockState> dyedAccentPalette() {
        List<BlockState> into = new ArrayList<>(8 * DYED_GROUP_SIZE);
        for (List<Block> group : ColoredBlocks.GROUPS) {
            if (group.size() != DYED_GROUP_SIZE) {
                return List.of(); // an unexpected data shape disables the accent, never guesses
            }
            for (Block block : group) {
                BlockState state = solid(block.defaultBlockState());
                if (state == null) {
                    return List.of();
                }
                into.add(state);
            }
        }
        return into;
    }

    /**
     * Deterministically shuffles and trims a candidate pool: dedupe by block, order by the
     * per-dimension permutation of {@link LinePlaneMaterials}, keep at most {@code size} entries.
     */
    private static List<BlockState> shuffledPalette(int dimensionId, List<BlockState> candidates,
                                                    int size) {
        List<BlockState> unique = new ArrayList<>(candidates.size());
        Set<Block> seen = ConcurrentHashMap.newKeySet();
        for (BlockState state : candidates) {
            if (seen.add(state.getBlock())) {
                unique.add(state);
            }
        }
        int keep = Math.min(Math.max(1, size), unique.size());
        if (keep == 0) {
            return List.of();
        }
        int[] order = LinePlaneMaterials.order(dimensionId, unique.size());
        List<BlockState> palette = new ArrayList<>(keep);
        for (int i = 0; i < keep; i++) {
            palette.add(unique.get(order[i]));
        }
        return palette;
    }

    // ---------------------------------------------------------------------------------------
    // Feature contract
    // ---------------------------------------------------------------------------------------

    /**
     * A codec is required by the {@code Feature} contract, but this feature is only ever used
     * through a {@code Holder.direct} (runtime-only, never serialised, never registry-keyed), so the
     * unit codec is the correct one and the value is never decoded.
     */
    @Override
    public MapCodec<? extends Feature> codec() {
        return MapCodec.unit(this);
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random,
                         BlockPos origin) {
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LinePlaneGeometry.ChunkStats stats = LinePlaneGeometry.writeChunk(
                this.dimensionId, chunkX, chunkZ, LinePlaneTuning.params(),
                (familyIndex, objectKey, x, y, z) -> {
                    cursor.set(x, y, z);
                    BlockState state = this.materialAt(level, cursor, familyIndex, objectKey);
                    this.setBlock(level, cursor, state);
                });
        CHUNK_COUNTS.computeIfAbsent(this.dimensionId, id -> new AtomicLong()).incrementAndGet();
        if (stats.truncated()) {
            long total = TRUNCATED_CHUNKS.incrementAndGet();
            TRUNCATION_COUNTS.computeIfAbsent(this.dimensionId, id -> new AtomicLong())
                    .incrementAndGet();
            if (TRUNCATION_LOGGED.add(this.dimensionId)) {
                InfinityMod.LOGGER.warn("[lineplane] dimension id={} chunk=({}, {}) reached the "
                                + "per-chunk block budget of {} (geometry truncated; the same "
                                + "truncation is deterministic). Truncated chunks so far: {}",
                        this.dimensionId, chunkX, chunkZ,
                        LinePlaneTuning.params().blocksPerChunk(), total);
            }
        }
        boolean pad = this.placeArrivalPad(level, chunkX, chunkZ);
        return stats.blocks() > 0 || pad;
    }

    // ---------------------------------------------------------------------------------------
    // Material selection
    // ---------------------------------------------------------------------------------------

    /** The material of one written block, per the configured mode/biome/accent rules. */
    private BlockState materialAt(WorldGenLevel level, BlockPos pos, int familyIndex,
                                  long objectKey) {
        if (this.mode == LinePlaneMaterials.Mode.SINGLE) {
            return this.material;
        }
        int[] offsets = this.paletteOffsets(level, pos);
        if (this.mode == LinePlaneMaterials.Mode.PER_REGION) {
            int regionX = LinePlaneMaterials.regionCoordinate(pos.getX());
            int regionY = LinePlaneMaterials.regionCoordinate(pos.getY());
            int regionZ = LinePlaneMaterials.regionCoordinate(pos.getZ());
            long regionState = LinePlaneMaterials.regionState(this.dimensionId, regionX, regionY,
                    regionZ);
            if (!this.accent.isEmpty() && LinePlaneMaterials.usesAccent(regionState,
                    this.dyedChance)) {
                int slot = LinePlaneMaterials.slotForRegion(this.dimensionId, pos.getX(), pos.getY(),
                        pos.getZ(), DYED_GROUP_SIZE, offsets[1]);
                int group = LinePlaneMaterials.dyedGroupIndex(regionState);
                return this.accent.get(group * DYED_GROUP_SIZE + slot);
            }
            return this.palette.get(LinePlaneMaterials.slotForRegion(this.dimensionId,
                    pos.getX(), pos.getY(), pos.getZ(), this.palette.size(), offsets[0]));
        }
        long familyState = LinePlaneMaterials.familySeed(this.dimensionId, familyIndex);
        if (!this.accent.isEmpty() && LinePlaneMaterials.usesAccent(familyState, this.dyedChance)) {
            int slot = LinePlaneMaterials.slotForFamily(this.dimensionId, familyIndex, objectKey,
                    DYED_GROUP_SIZE, offsets[1]);
            int group = LinePlaneMaterials.dyedGroupIndex(familyState);
            return this.accent.get(group * DYED_GROUP_SIZE + slot);
        }
        return this.palette.get(LinePlaneMaterials.slotForFamily(this.dimensionId, familyIndex,
                objectKey, this.palette.size(), offsets[0]));
    }

    /**
     * The per-biome palette offsets of the block's biome: {@code [main, accent]}.
     *
     * <p>{@code [0,0]} when {@code linePlane.biomeMaterials} is off. Otherwise the biome object is
     * looked up once per block (cheap: the chunk's biome storage) and the offset pair is cached per
     * biome in this feature instance, so the biome key hashing/identifier formatting never runs in
     * the per-block path.
     */
    private int[] paletteOffsets(WorldGenLevel level, BlockPos pos) {
        if (!this.biomeMaterials) {
            return ZERO_OFFSETS;
        }
        Biome biome = level.getBiome(pos).value();
        int[] cached = this.biomeOffsets.get(biome);
        if (cached != null) {
            return cached;
        }
        int[] computed = this.computeBiomeOffsets(level.getBiome(pos));
        this.biomeOffsets.putIfAbsent(biome, computed);
        return computed;
    }

    /** {@code [main, accent]} offsets of one biome; the biome's key hash is stable across JVMs. */
    private int[] computeBiomeOffsets(Holder<Biome> holder) {
        java.util.Optional<net.minecraft.resources.ResourceKey<Biome>> key = holder.unwrapKey();
        long biomeHash = 0L;
        if (key.isPresent()) {
            String id = key.get().identifier().toString();
            // String.hashCode is specified by the JVM spec, so this is stable across machines.
            biomeHash = id.hashCode();
        }
        int main = LinePlaneMaterials.biomeOffset(biomeHash, this.palette.size());
        int accentOffset = this.accent.isEmpty() ? 0
                : LinePlaneMaterials.biomeOffset(biomeHash ^ 0x414343454E54L, DYED_GROUP_SIZE);
        return new int[] {main, accentOffset};
    }

    /** No biome shift (the common no-biome-materials case); shared to avoid an allocation per block. */
    private static final int[] ZERO_OFFSETS = {0, 0};

    // ---------------------------------------------------------------------------------------
    // Arrival pad
    // ---------------------------------------------------------------------------------------

    /**
     * Writes the deterministic 3x3 arrival pad of chunk {@code (0,0)}, at the per-id arrival height
     * ({@link ArrivalHeight#linePlanePadY}).
     *
     * <p>Only the chunk's own cells are touched (the pad is centred on chunk-local (8,8)), so this
     * never writes into a neighbour chunk and never trips the "setBlock in a far chunk" guard. The
     * material is the deterministic first palette pick of the pad's object key; the two blocks above
     * are cleared to air so a player/portal can stand on the pad.
     *
     * @return {@code true} when the pad was written (including when it was already solid)
     */
    private boolean placeArrivalPad(WorldGenLevel level, int chunkX, int chunkZ) {
        if (!this.arrivalPad || chunkX != PAD_CHUNK_X || chunkZ != PAD_CHUNK_Z) {
            return false;
        }
        int padY = ArrivalHeight.linePlanePadY(this.dimensionId, level.getMinY(), level.getMaxY());
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState padMaterial = this.mode == LinePlaneMaterials.Mode.SINGLE
                ? this.material
                : this.palette.get(LinePlaneMaterials.slotForFamily(this.dimensionId, 0,
                        PAD_OBJECT_KEY, this.palette.size(), 0));
        int centerX = (PAD_CHUNK_X << 4) + PAD_LOCAL_CENTER;
        int centerZ = (PAD_CHUNK_Z << 4) + PAD_LOCAL_CENTER;
        for (int dx = -PAD_RADIUS; dx <= PAD_RADIUS; dx++) {
            for (int dz = -PAD_RADIUS; dz <= PAD_RADIUS; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;
                cursor.set(x, padY - 1, z);
                this.setBlock(level, cursor, padMaterial);
                cursor.set(x, padY, z);
                this.setBlock(level, cursor, Blocks.AIR.defaultBlockState());
                cursor.set(x, padY + 1, z);
                this.setBlock(level, cursor, Blocks.AIR.defaultBlockState());
            }
        }
        InfinityMod.LOGGER.info("[lineplane] dimension id={} placed the deterministic arrival pad "
                        + "at ({}, {}, {}) (targetY={}, material={})",
                this.dimensionId, centerX, padY, centerZ, padY,
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(padMaterial.getBlock()));
        return true;
    }

    /** The arrival pad y of this dimension for a build box, for diagnostics/tests. */
    public static int arrivalPadY(int dimensionId, int minY, int maxY) {
        return ArrivalHeight.linePlanePadY(dimensionId, minY, maxY);
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /** The dimension id this feature generates for (diagnostics). */
    public int dimensionId() {
        return this.dimensionId;
    }

    /** Number of distinct materials the live palette holds. */
    public int paletteSize() {
        return this.palette.size();
    }

    /** The resolved main palette in the deterministic shuffled order (read-only, diagnostics/tests). */
    public List<BlockState> paletteStates() {
        return this.palette;
    }

    /** The dyed accent palette (8 groups x 16 colours), or an empty list when disabled. */
    public List<BlockState> accentStates() {
        return this.accent;
    }

    /** The material granularity in force. */
    public LinePlaneMaterials.Mode materialMode() {
        return this.mode;
    }

    /** Whether the biome of a block shifts its colour. */
    public boolean biomeMaterials() {
        return this.biomeMaterials;
    }

    /** The fallback/first material, for logs and the air-world {@code default_block}. */
    public BlockState fallbackMaterial() {
        return this.material;
    }

    /** A readable material summary for {@code /infinity info} and the plan log. */
    public String materialSummary() {
        return "mode=" + this.mode.id()
                + " palette=" + this.palette.size()
                + " accent=" + (this.accent.isEmpty() ? "off" : (this.accent.size() / DYED_GROUP_SIZE)
                        + "x" + DYED_GROUP_SIZE)
                + " dyedChance=" + this.dyedChance
                + " biomeMaterials=" + this.biomeMaterials;
    }

    /** {@code minecraft:stone} style id of the fallback material, for logs. */
    public String materialId() {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(this.material.getBlock()).toString();
    }

    /** Blocks written in this dimension since JVM start (diagnostics; ~one chunk's worth per chunk). */
    public static long blocksWritten(int dimensionId) {
        AtomicLong count = BLOCK_COUNTS.get(dimensionId);
        return count == null ? 0L : count.get();
    }

    /** Chunks whose geometry was generated in this dimension since JVM start (diagnostics). */
    public static long chunksGenerated(int dimensionId) {
        AtomicLong count = CHUNK_COUNTS.get(dimensionId);
        return count == null ? 0L : count.get();
    }

    /** Average blocks per generated chunk of this dimension, or 0 before the first chunk. */
    public static double averageBlocksPerChunk(int dimensionId) {
        long chunks = chunksGenerated(dimensionId);
        return chunks == 0L ? 0.0D : blocksWritten(dimensionId) / (double) chunks;
    }

    /**
     * Total number of chunks whose geometry was truncated at the budget since JVM start.
     *
     * <p>Process-wide so the number is visible from a single log line / diagnostic; it is only an
     * observability counter (truncation itself is deterministic and harmless).
     */
    public static long truncatedChunks() {
        return TRUNCATED_CHUNKS.get();
    }

    /** Number of chunks truncated in this dimension (the per-dimension part of the counter). */
    public static int truncatedChunks(int dimensionId) {
        AtomicLong count = TRUNCATION_COUNTS.get(dimensionId);
        return count == null ? 0 : (int) count.get();
    }

    /**
     * Writes one block of the geometry, silently and only inside the region's write zone.
     *
     * <p>{@code WorldGenRegion#setBlock} is the only way a feature of the decoration phase can write,
     * and it has two failure modes this method handles instead of letting them happen:
     *
     * <ul>
     *   <li>a position outside the chunk's 3x3 write zone is <b>rejected</b> and, in 26.3, logged as an
     *       ERROR ("Detected setBlock in a far chunk") with a full stack trace. The line/plane geometry
     *       is computed per chunk from a global family table, so a family that is centred in a
     *       neighbour chunk legitimately produces positions in the write zone; a position outside it
     *       would be a bug. Checking first keeps the log clean, which is the M36.11 fix's whole point
     *       (the live server once wrote 118,047 of those lines in one session).</li>
     *   <li>a position outside the build box is skipped: a plane's parameterisation can cross the
     *       world floor/top, and {@code setBlock} would queue an out-of-bounds POI update.</li>
     * </ul>
     *
     * <p>Deliberately {@code setBlock(pos, state, 2)}: mode 2 is {@code BLOCK_UPDATE_FLAGS_NONE}
     * without neighbour updates, i.e. exactly the "generation write" the rest of the port uses (see
     * {@code worldgenSilentUpdates}). A line/plane world is a solid geometry, so a neighbour update
     * would only schedule gravity/fluid physics inside it.
     */
    private void setBlock(WorldGenLevel level, BlockPos pos, BlockState state) {
        if (pos.getY() < level.getMinY() || pos.getY() >= level.getMaxY()) {
            return;
        }
        if (level instanceof net.minecraft.server.level.WorldGenRegion region
                && !region.ensureCanWrite(pos)) {
            return;
        }
        level.setBlock(pos, state, 2);
        if (!state.isAir()) {
            BLOCK_COUNTS.computeIfAbsent(this.dimensionId, id -> new AtomicLong()).incrementAndGet();
        }
    }
}
