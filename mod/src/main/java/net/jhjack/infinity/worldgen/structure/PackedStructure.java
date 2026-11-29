package net.jhjack.infinity.worldgen.structure;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.level.levelgen.structure.structures.EndCityStructure;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import net.minecraft.world.level.levelgen.structure.structures.WoodlandMansionPieces;
import net.minecraft.world.level.levelgen.structure.structures.WoodlandMansionStructure;
import org.jspecify.annotations.Nullable;

/**
 * M40 "packed void" sample structure: one delegate structure repeated vertically over the whole
 * build height of a void dimension (owner: packed-dev; M42-D adds the per-structure parameters and
 * the heavy-block-entity stripping of the decorative upper copies).
 *
 * <h2>What it does</h2>
 *
 * <p>{@link #findGenerationPoint(GenerationContext)} delegates once to the wrapped vanilla structure
 * (the <b>copy 0</b>, generated with the original context, i.e. byte-identical to vanilla), then
 * produces {@code copies-1} further copies (by default cloned from one NBT snapshot of copy 0, see
 * {@link PackedTesting.CopyMode}), moves each copy vertically so its bottom lands on
 * {@code bottom + k*stride}, and adds every copy's pieces to the same {@link StructurePiecesBuilder}.
 *
 * <p>Every copy is a <b>real</b> {@link StructurePiece}: {@code /locate}, {@code spawn_overrides},
 * {@code structureHasPieceAt} and the chunk NBT keep vanilla semantics.
 *
 * <h2>M42-D: heavy block entities of the decorative upper copies</h2>
 *
 * <p>The structurally identical copies of a trial-chambers stack carry structurally identical
 * {@code trial_spawner}/{@code vault} block entities. Every loaded chunk column of the footprint then
 * ticks dozens of them, which is what made the fourth play-test's trial-chambers packed dimensions
 * trip the performance guard within ~10 s of entering (MSPT 100-260 ms). {@link #afterPlace} therefore
 * replaces the heavy ticking block entities above {@link PackedTesting#stripFloorY} with a decorative
 * block: copy 0 (the playable floor of the column) is never touched, the vertical stack, shape and
 * loot are otherwise unchanged. The switch is {@code packed.stripHeavy} (default on) with a
 * per-structure override.
 *
 * <h2>M42-D: per-structure parameters</h2>
 *
 * <p>The M40 constructor baked the knobs into the registered instance. They are read from
 * {@link PackedTuning#paramsFor} at generation time now, so a {@code /infinity packedtest tune} value
 * applies to a test dimension that is removed and re-created in the same session (the runtime
 * A/B measurement relies on it) and a config change always applies to newly generated chunks.
 *
 * <h2>Fail-closed dimension gate</h2>
 *
 * <p>{@code GenerationContext} has no level/dimension key, so the gate is
 * {@link RandomNoiseChunkGenerator#packedDimensionId()} vs this structure's own
 * {@link #dimensionId}. A packed test dimension gets a synthetic id from
 * {@link PackedTesting#syntheticDimensionId}, so the same gate covers it without touching the
 * persisted dimension table.
 *
 * <h2>Terrain adaptation is forced to {@code NONE}</h2>
 *
 * <p>A packed dimension is air; {@code encapsulate}/{@code beard_box}/{@code bury} would make the
 * {@code Beardifier} "grow" stone around the structure and inflate the start's bounding box by 12
 * blocks.
 *
 * <h2>Piece budget</h2>
 *
 * <p>{@code packed.maxPieces} is a hard budget on the <b>total</b> pieces of the start; it is the only
 * defence against a multi-hundred-KB chunk NBT and must never be dropped.
 *
 * <h2>Failure policy</h2>
 *
 * <p>The whole generation is wrapped in {@code catch (Throwable)} returning
 * {@link Optional#empty()}: a broken packed collision is a missing structure (vanilla
 * {@code INVALID_START}), never a failed chunk generation. Logs are bounded.
 */
public final class PackedStructure extends Structure {

    /** The per-copy seed salt (ASCII {@code "PCKCPLY"}); independent of every other RNG in the port. */
    public static final long COPY_SALT = 0x5043_4B43_504C_59L;

    /** Salt of the retry stream of one copy (ASCII {@code "PCKATTR"}). */
    public static final long COPY_ATTEMPT_SALT = 0x5043_4B41_5454_524CL;

    /** How many seeds one A1 copy may try before it is skipped. */
    public static final int COPY_ATTEMPTS = 3;

    /** Global "first N starts per JVM log their measured geometry" bound (diagnostics). */
    private static final int START_LOG_LIMIT = 8;

    public static final MapCodec<PackedStructure> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    // The wrapped vanilla structure (or the port's own structure). The wrapper is
                    // registered directly into the dynamic registry (never decoded from data), so
                    // the codec only keeps a registry dump able to describe it.
                    Structure.CODEC.fieldOf("delegate").forGetter(PackedStructure::delegate),
                    Biome.LIST_CODEC.fieldOf("biomes").forGetter(PackedStructure::biomes),
                    Codec.INT.fieldOf("dimension_id").forGetter(PackedStructure::dimensionId),
                    Codec.STRING.optionalFieldOf("structure_id", "")
                            .forGetter(PackedStructure::structureId),
                    Codec.INT.optionalFieldOf("copies", 0).forGetter(PackedStructure::copies),
                    Codec.INT.optionalFieldOf("max_copies", 10)
                            .forGetter(PackedStructure::maxCopies),
                    Codec.INT.optionalFieldOf("overlap", 8).forGetter(PackedStructure::overlap),
                    Codec.INT.optionalFieldOf("height_margin", 8)
                            .forGetter(PackedStructure::heightMargin),
                    Codec.INT.optionalFieldOf("max_pieces", 1024)
                            .forGetter(PackedStructure::maxPieces),
                    Codec.INT.optionalFieldOf("salt", 0x5041434B).forGetter(PackedStructure::salt)
            ).apply(instance, PackedStructure::new));

    /** The type registered into {@code BuiltInRegistries.STRUCTURE_TYPE} by {@code InfinityMod}. */
    public static final StructureType<PackedStructure> TYPE = () -> CODEC;

    /** The first eight starts per JVM log their measured geometry (diagnostics, bounded). */
    private static final AtomicInteger START_LOGS = new AtomicInteger();

    /** Per-dimension "already logged a failure" guards (bounded by the number of packed dimensions). */
    private static final Map<Integer, Boolean> FAILURE_LOGGED = new ConcurrentHashMap<>();

    /** M42-D per-dimension counters (starts/pieces/copies/stripped block entities/max span). */
    private static final Map<Integer, Counters> COUNTERS = new ConcurrentHashMap<>();

    private final Holder<Structure> delegate;
    private final HolderSet<Biome> biomeSet;
    /** The dimension id this instance belongs to (baked into the registered key at build time). */
    private final int dimensionId;
    /** The delegate id (needed for the per-structure tuning keys); {@code ""} for a decoded dump. */
    private final String structureId;
    /** M40 baked knobs, kept as the fallback for a structure decoded without a {@code structure_id}. */
    private final int copies;
    private final int maxCopies;
    private final int overlap;
    private final int heightMargin;
    private final int maxPieces;
    private final int salt;

    /**
     * The largest copy span measured in this dimension ({@code 0} before the first start).
     *
     * <p>Only used to place the {@link #afterPlace} strip floor safely above copy 0: copy 0's top is
     * at most {@code (minY+margin) + span - 1}, and this value is at least the span of every start
     * that has ever been generated in this dimension.
     */
    private volatile int observedMaxSpan;

    /**
     * The M42-D constructor (the one {@link PackedStructures#ensure} uses).
     *
     * @param delegate     the wrapped structure
     * @param biomeSet     the dimension's {@code possibleBiomes()} (the only valid biome gate)
     * @param dimensionId  the {@code DimensionSpec#id()} (or the synthetic test-dimension id)
     * @param structureId  the delegate's registry id ({@code minecraft:trial_chambers})
     * @param copies       fallback {@code packed.copies} (0 = auto)
     * @param maxCopies    fallback {@code packed.maxCopies}
     * @param overlap      fallback {@code packed.overlap}
     * @param heightMargin fallback {@code packed.heightMargin}
     * @param maxPieces    fallback {@code packed.maxPieces}
     * @param salt         placement salt (diagnostics/codec symmetry)
     */
    public PackedStructure(Holder<Structure> delegate, HolderSet<Biome> biomeSet, int dimensionId,
                           String structureId, int copies, int maxCopies, int overlap,
                           int heightMargin, int maxPieces, int salt) {
        super(settingsOf(delegate, biomeSet));
        this.delegate = delegate;
        this.biomeSet = biomeSet;
        this.dimensionId = dimensionId;
        this.structureId = structureId == null ? "" : structureId;
        this.copies = copies;
        this.maxCopies = maxCopies;
        this.overlap = overlap;
        this.heightMargin = heightMargin;
        this.maxPieces = maxPieces;
        this.salt = salt;
    }

    /** Backwards-compatible constructor (no per-structure key): a decoded registry dump. */
    public PackedStructure(Holder<Structure> delegate, HolderSet<Biome> biomeSet, int dimensionId,
                           int copies, int maxCopies, int overlap, int heightMargin, int maxPieces,
                           int salt) {
        this(delegate, biomeSet, dimensionId, "", copies, maxCopies, overlap, heightMargin,
                maxPieces, salt);
    }

    /**
     * The delegate's step/spawn overrides with the biome gate replaced by ours, piece-granularity
     * spawn overrides promoted to {@link StructureSpawnOverride.BoundingBoxType#STRUCTURE} (O(1)
     * instead of O(pieces) per spawn attempt), and terrain adaptation forced to
     * {@link TerrainAdjustment#NONE} (see the class javadoc).
     */
    private static StructureSettings settingsOf(Holder<Structure> delegate, HolderSet<Biome> biomes) {
        Structure wrapped = delegate.value();
        return new StructureSettings(biomes, packedSpawnOverrides(wrapped.spawnOverrides()),
                wrapped.step(), TerrainAdjustment.NONE);
    }

    /**
     * Promotes {@code BoundingBoxType.PIECE} spawn overrides to {@code BoundingBoxType.STRUCTURE}.
     *
     * <p>In a packed dimension every start holds 1,000-3,000 vertically stacked pieces. Keeping
     * {@code PIECE} forces {@code ChunkGenerator#getMobsAt} to call
     * {@code StructureManager#structureHasPieceAt} (a linear scan over every piece of every
     * overlapping start) on every natural mob spawn attempt (~50 ms/tick in {@code trial_chambers}
     * and {@code fortress}). Promoting to {@code STRUCTURE} turns the check into a single O(1)
     * start bounding-box test while preserving the structure's spawn-table semantics.
     */
    static Map<MobCategory, StructureSpawnOverride> packedSpawnOverrides(
            Map<MobCategory, StructureSpawnOverride> delegateOverrides) {
        if (delegateOverrides == null || delegateOverrides.isEmpty()) {
            return Map.of();
        }
        EnumMap<MobCategory, StructureSpawnOverride> out = new EnumMap<>(MobCategory.class);
        for (Map.Entry<MobCategory, StructureSpawnOverride> entry : delegateOverrides.entrySet()) {
            StructureSpawnOverride override = entry.getValue();
            if (override == null) {
                continue;
            }
            StructureSpawnOverride.BoundingBoxType box =
                    override.boundingBox() == StructureSpawnOverride.BoundingBoxType.PIECE
                            ? StructureSpawnOverride.BoundingBoxType.STRUCTURE
                            : override.boundingBox();
            out.put(entry.getKey(), new StructureSpawnOverride(box, override.spawns()));
        }
        return Map.copyOf(out);
    }

    // ---------------------------------------------------------------------------------------
    // Generation
    // ---------------------------------------------------------------------------------------

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        // 1) fail-closed dimension gate (must stay the very first statement).
        if (!PackedTuning.enabled()) {
            return Optional.empty();
        }
        if (!(ctx.chunkGenerator() instanceof RandomNoiseChunkGenerator generator)
                || !PackedMath.isPackedTarget(generator.packedDimensionId(), this.dimensionId)) {
            return Optional.empty();
        }

        try {
            PackedTesting.Params params = params();
            // 2) copy 0: the delegate with the untouched context (or void-safe adapter for
            // heightmap/ocean-gated structures like end_city/mansion/monument).
            Optional<GenerationStub> baseStub = generateDelegate(ctx);
            if (baseStub.isEmpty()) {
                return Optional.empty();
            }
            StructurePiecesBuilder base = baseStub.get().getPiecesBuilder();
            if (base.isEmpty()) {
                return Optional.empty();
            }
            int span = base.getBoundingBox().getYSpan();

            // 3) the usable height window and the copy/piece budgets.
            int minY = ctx.heightAccessor().getMinY();
            int maxY = ctx.heightAccessor().getMaxY();
            int bottom = minY + params.heightMargin();
            int top = maxY - params.heightMargin();
            if (span <= 0 || top < bottom) {
                return Optional.empty();
            }
            int firstDy = bottom - base.getBoundingBox().minY();
            int desired = PackedMath.resolveCopies(span, top - bottom, params.overlap(),
                    params.copies(), params.maxCopies());
            int piecesPerCopy = base.build().pieces().size();
            int copies = PackedMath.applyPieceBudget(desired, piecesPerCopy, params.maxPieces());
            if (copies <= 0) {
                return Optional.empty();
            }
            // The budget may have cut `copies` below what the overlap stride needs to reach the top;
            // coverageStride then stretches the stack (the column is always filled, see PackedMath).
            int stride = PackedMath.coverageStride(span, top - bottom, params.overlap(), copies);
            if (span > this.observedMaxSpan) {
                this.observedMaxSpan = span;
            }

            // 4) collect the pieces of every copy.
            StructurePiecesBuilder out = new StructurePiecesBuilder();
            int builtPieces = 0;
            int actualCopies = 0;
            StructurePieceSerializationContext serialization = null;
            ListTag snapshot = null;
            if (params.copyMode() == PackedTesting.CopyMode.CLONE) {
                try {
                    serialization = new StructurePieceSerializationContext(null, ctx.registryAccess(),
                            ctx.structureTemplateManager());
                    Tag saved = base.build().save(serialization);
                    if (saved instanceof ListTag children && !children.isEmpty()) {
                        snapshot = children;
                    }
                } catch (Throwable t) {
                    snapshot = null;
                    serialization = null;
                }
            }
            for (int k = 0; k < copies; k++) {
                int copyBottom = PackedMath.copyBottom(bottom, stride, k);
                if (copyBottom > top) {
                    // This copy would start above the window: it cannot contribute a single block
                    // inside the world (the last copy is the one the auto count overshoots).
                    break;
                }
                StructurePiecesBuilder source = null;
                if (k == 0) {
                    source = base;
                } else if (params.copyMode() == PackedTesting.CopyMode.CLONE) {
                    if (snapshot != null && serialization != null) {
                        source = cloneCopy(snapshot, serialization);
                    }
                } else {
                    // A1: each copy is a fresh delegate generation (different layout per copy).
                    for (int attempt = 0; attempt < COPY_ATTEMPTS && source == null; attempt++) {
                        StructurePiecesBuilder candidate = generateCopy(ctx, k, attempt);
                        if (candidate != null && !candidate.isEmpty()) {
                            source = candidate;
                        }
                    }
                }
                if (source == null || source.isEmpty()) {
                    // A1 fallback (a piece type whose save/load round trip failed) / CLONE fallback
                    // (the snapshot could not be written): regenerate it with a per-copy seed. A jigsaw
                    // layout can legitimately produce nothing for one seed, hence COPY_ATTEMPTS.
                    source = null;
                    for (int attempt = 0; attempt < COPY_ATTEMPTS && source == null; attempt++) {
                        StructurePiecesBuilder candidate = generateCopy(ctx, k, attempt);
                        if (candidate != null && !candidate.isEmpty()) {
                            source = candidate;
                        }
                    }
                }
                if (source == null || source.isEmpty()) {
                    continue;
                }
                List<StructurePiece> pieces = source.build().pieces();
                int sourcePieces = pieces.size();
                if (k > 0 && builtPieces + sourcePieces > params.maxPieces()) {
                    // Hard budget re-check: the per-copy estimate of copy 0 is not exact (jigsaw
                    // layouts differ), so the real total must be enforced on the actual pieces.
                    break;
                }
                int dy = copyBottom - source.getBoundingBox().minY();
                for (StructurePiece piece : pieces) {
                    piece.move(0, dy, 0);
                    out.addPiece(piece);
                }
                builtPieces += sourcePieces;
                actualCopies++;
            }
            if (out.isEmpty()) {
                return Optional.empty();
            }
            int outPieces = out.build().pieces().size();

            // 5) defence: a runaway stack (a delegate whose span is bigger than the whole world) is
            // rejected instead of written; it can never produce blocks, only NBT. The stretch of the
            // last copy can overshoot the window by less than `copies` blocks, hence the allowance.
            if (out.getBoundingBox().getYSpan() > (top - bottom) + span + copies) {
                return Optional.empty();
            }
            recordStart(this.dimensionId, outPieces, actualCopies, span);
            if (START_LOGS.incrementAndGet() <= START_LOG_LIMIT) {
                InfinityMod.LOGGER.info("[packed] dim_{} chunk={} structure={} pieces={} copies={}"
                                + "/{} span={} stride={} bbox=[{}..{}] {}",
                        this.dimensionId, ctx.chunkPos(), delegateName(), outPieces, actualCopies,
                        copies, span, stride, out.getBoundingBox().minY(), out.getBoundingBox().maxY(),
                        params.describe());
            }
            BlockPos position = baseStub.get().position().offset(0, firstDy, 0);
            return Optional.of(new GenerationStub(position, Either.right(out)));
        } catch (Throwable t) {
            if (FAILURE_LOGGED.putIfAbsent(this.dimensionId, Boolean.TRUE) == null) {
                InfinityMod.LOGGER.warn("[packed] dim_{} generation failed at chunk {}; this chunk"
                        + " gets no packed structure (the dimension keeps generating)", this.dimensionId,
                        ctx.chunkPos(), t);
            }
            return Optional.empty();
        }
    }

    /**
     * M42-D: makes the upper copies decorative by replacing their heavy ticking block entities.
     *
     * <p>Vanilla calls this once per start per placed chunk after all pieces of the start were placed
     * ({@code StructureStart#placeInChunk}). The strip floor comes from
     * {@link PackedTesting#stripFloorY}: {@code minY+heightMargin+observedMaxSpan}, which is strictly
     * above copy 0's top for every start of this dimension, so the playable floor of the column
     * (spawners, vaults, loot) is preserved while the identical towers above become decoration.
     *
     * <p>{@code WorldGenRegion#setBlock} itself removes the old block entity when the new state has
     * none, so a single {@code setBlock} both changes the block and drops the ticker. Wrapped in
     * {@code try/catch}: a stripping failure must never fail chunk generation.
     */
    @Override
    public void afterPlace(WorldGenLevel level, StructureManager structureManager,
                           net.minecraft.world.level.chunk.ChunkGenerator generator,
                           RandomSource random, BoundingBox chunkBB, ChunkPos chunkPos,
                           PiecesContainer pieces) {
        PackedTesting.Params params;
        try {
            params = params();
        } catch (Throwable t) {
            return;
        }
        if (!params.stripHeavy() || this.observedMaxSpan <= 0) {
            return;
        }
        int floor = PackedTesting.stripFloorY(level.getMinY(), params.heightMargin(),
                this.observedMaxSpan);
        if (floor >= level.getMaxY()) {
            return;
        }
        try {
            ChunkAccess chunk = level.getChunk(chunkPos.x(), chunkPos.z());
            if (chunk == null) {
                return;
            }
            int stripped = 0;
            int heavySeen = 0;
            for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                if (pos.getY() < floor) {
                    continue;
                }
                BlockEntity blockEntity = level.getBlockEntity(pos);
                if (blockEntity == null) {
                    continue;
                }
                String type = blockEntity.typeHolder().getRegisteredName();
                String replacement = PackedTesting.decorativeReplacement(type);
                if (replacement == null) {
                    continue;
                }
                heavySeen++;
                Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(replacement));
                if (block == null) {
                    continue;
                }
                // setBlock also removes the block entity / ticker (see the method javadoc).
                if (level.setBlock(pos, block.defaultBlockState(), 2)) {
                    stripped++;
                }
            }
            if (heavySeen > 0) {
                recordStripped(this.dimensionId, stripped, heavySeen);
            }
        } catch (Throwable t) {
            if (FAILURE_LOGGED.putIfAbsent(this.dimensionId, Boolean.TRUE) == null) {
                InfinityMod.LOGGER.warn("[packed] dim_{} heavy-block-entity stripping failed at"
                        + " chunk {}; the copy stays live (chunk generation continues)",
                        this.dimensionId, chunkPos, t);
            }
        }
    }

    /**
     * The effective parameters of this structure: the per-structure config when the instance was
     * built by {@link PackedStructures} (it always stores the delegate id); the baked M40 fields are
     * only a fallback for a decoded registry dump.
     */
    public PackedTesting.Params params() {
        if (!this.structureId.isEmpty()) {
            return PackedTuning.paramsFor(this.structureId);
        }
        return new PackedTesting.Params(this.copies, Math.max(1, this.maxCopies), this.overlap,
                this.heightMargin, this.maxPieces, PackedTuning.spacing(),
                PackedTuning.separation(), PackedTuning.stripHeavy(), PackedTesting.CopyMode.CLONE);
    }

    /**
     * Creates fresh piece instances from the copy-0 NBT snapshot (the design's fallback A2).
     *
     * @return the cloned pieces, or {@code null} when nothing could be loaded (the caller then
     *         falls back to a full per-copy regeneration)
     */
    private static @Nullable StructurePiecesBuilder cloneCopy(ListTag snapshot,
                                                               StructurePieceSerializationContext context) {
        PiecesContainer loaded = PiecesContainer.load(snapshot, context);
        if (loaded.isEmpty()) {
            return null;
        }
        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        for (StructurePiece piece : loaded.pieces()) {
            builder.addPiece(piece);
        }
        return builder;
    }

    /**
     * Generates copy {@code k >= 1} with its own deterministic random stream (A1 and the fallback).
     */
    private @Nullable StructurePiecesBuilder generateCopy(GenerationContext ctx, int k, int attempt) {
        long copySeed = copySeed(ctx.seed(), k, attempt);
        GenerationContext subContext = new GenerationContext(ctx.registryAccess(),
                ctx.chunkGenerator(), ctx.biomeSource(), ctx.climateSampler(), ctx.randomState(),
                ctx.structureTemplateManager(), copySeed, ctx.chunkPos(), ctx.heightAccessor(),
                ctx.validBiome());
        return generateDelegate(subContext)
                .map(GenerationStub::getPiecesBuilder)
                .orElse(null);
    }

    /**
     * Runs the delegate's generation point, using void-safe adapters for vanilla structures whose
     * own {@code findGenerationPoint} rejects void worlds due to a heightmap {@code y < 60} check
     * ({@code end_city}, {@code mansion}) or ocean-surrounding biome-tag check ({@code monument}).
     */
    private Optional<GenerationStub> generateDelegate(GenerationContext ctx) {
        Structure wrapped = this.delegate.value();
        if (wrapped instanceof EndCityStructure) {
            ChunkPos chunkPos = ctx.chunkPos();
            BlockPos startPos = new BlockPos(chunkPos.getBlockX(7), 64, chunkPos.getBlockZ(7));
            Rotation rotation = Rotation.getRandom(ctx.random());
            return Optional.of(new GenerationStub(startPos, builder -> {
                List<StructurePiece> pieces = new ArrayList<>();
                EndCityPieces.startHouseTower(ctx.structureTemplateManager(), startPos, rotation,
                        pieces, ctx.random());
                pieces.forEach(builder::addPiece);
            })).filter(ctx::isValidBiome);
        }
        if (wrapped instanceof WoodlandMansionStructure) {
            ChunkPos chunkPos = ctx.chunkPos();
            BlockPos startPos = new BlockPos(chunkPos.getBlockX(7), 64, chunkPos.getBlockZ(7));
            Rotation rotation = Rotation.getRandom(ctx.random());
            return Optional.of(new GenerationStub(startPos, builder -> {
                List<WoodlandMansionPieces.WoodlandMansionPiece> wmPieces = new ArrayList<>();
                WoodlandMansionPieces.generateMansion(ctx.structureTemplateManager(), startPos,
                        rotation, wmPieces, ctx.random());
                wmPieces.forEach(builder::addPiece);
            })).filter(ctx::isValidBiome);
        }
        if (wrapped instanceof OceanMonumentStructure) {
            ChunkPos chunkPos = ctx.chunkPos();
            BlockPos startPos = new BlockPos(chunkPos.getBlockX(9), 64, chunkPos.getBlockZ(9));
            return Optional.of(new GenerationStub(startPos, builder -> {
                Direction orientation = Direction.Plane.HORIZONTAL.getRandomDirection(ctx.random());
                builder.addPiece(new OceanMonumentPieces.MonumentBuilding(ctx.random(),
                        chunkPos.getMinBlockX() - 29, chunkPos.getMinBlockZ() - 29, orientation));
            })).filter(ctx::isValidBiome);
        }
        return wrapped.findValidGenerationPoint(ctx);
    }

    // ---------------------------------------------------------------------------------------
    // M42-D counters (runtime measurement of the test dimensions and /infinity packedtest stats)
    // ---------------------------------------------------------------------------------------

    private static final class Counters {
        private final AtomicInteger starts = new AtomicInteger();
        private final AtomicInteger maxSpan = new AtomicInteger();
        private final AtomicLong pieces = new AtomicLong();
        private final AtomicLong copies = new AtomicLong();
        private final AtomicLong stripped = new AtomicLong();
        private final AtomicLong heavySeen = new AtomicLong();
    }

    private static Counters counters(int dimensionId) {
        return COUNTERS.computeIfAbsent(dimensionId, ignored -> new Counters());
    }

    private static void recordStart(int dimensionId, int pieces, int copies, int span) {
        Counters c = counters(dimensionId);
        c.starts.incrementAndGet();
        c.pieces.addAndGet(Math.max(0, pieces));
        c.copies.addAndGet(Math.max(0, copies));
        c.maxSpan.accumulateAndGet(span, Math::max);
    }

    private static void recordStripped(int dimensionId, int stripped, int heavySeen) {
        Counters c = counters(dimensionId);
        c.stripped.addAndGet(Math.max(0, stripped));
        c.heavySeen.addAndGet(Math.max(0, heavySeen));
    }

    /** A snapshot of the M42-D counters of one dimension. */
    public record Summary(int starts, long pieces, long copies, long strippedBlockEntities,
                          long heavyTickingBlockEntities, int maxSpan) {

        public static final Summary EMPTY = new Summary(0, 0L, 0L, 0L, 0L, 0);

        /** One compact line for the {@code /infinity packedtest stats} output. */
        public String describe() {
            return "starts=" + this.starts
                    + " pieces=" + this.pieces
                    + " copies=" + this.copies
                    + " strippedBE=" + this.strippedBlockEntities
                    + "/" + this.heavyTickingBlockEntities
                    + " maxSpan=" + this.maxSpan
                    + (this.starts > 0
                            ? " avgPieces=" + (this.pieces / this.starts)
                                    + " avgCopies=" + (this.copies / this.starts)
                            : "");
        }
    }

    /** The counters of {@code dimensionId}; empty before the first start. */
    public static Summary summary(int dimensionId) {
        Counters c = COUNTERS.get(dimensionId);
        if (c == null) {
            return Summary.EMPTY;
        }
        return new Summary(c.starts.get(), c.pieces.get(), c.copies.get(), c.stripped.get(),
                c.heavySeen.get(), c.maxSpan.get());
    }

    /** Drops the counters of one dimension (called when a packed test dimension is removed). */
    public static void resetCounters(int dimensionId) {
        COUNTERS.remove(dimensionId);
    }

    /** Drops every counter (server stop). */
    public static void clearCounters() {
        COUNTERS.clear();
    }

    // ---------------------------------------------------------------------------------------
    // Structure contract / accessors
    // ---------------------------------------------------------------------------------------

    @Override
    public StructureType<?> type() {
        return TYPE;
    }

    public Holder<Structure> delegate() {
        return this.delegate;
    }

    @Override
    public HolderSet<Biome> biomes() {
        return this.biomeSet;
    }

    public int dimensionId() {
        return this.dimensionId;
    }

    /** The delegate's registry id ({@code minecraft:trial_chambers}), or {@code ""}. */
    public String structureId() {
        return this.structureId;
    }

    public int copies() {
        return this.copies;
    }

    public int maxCopies() {
        return this.maxCopies;
    }

    public int overlap() {
        return this.overlap;
    }

    public int heightMargin() {
        return this.heightMargin;
    }

    public int maxPieces() {
        return this.maxPieces;
    }

    public int salt() {
        return this.salt;
    }

    /** The delegate's registry id for logs, or its class name when it has no key. */
    public String delegateName() {
        return this.delegate.unwrapKey()
                .map(key -> key.identifier().toString())
                .orElseGet(() -> this.delegate.value().getClass().getSimpleName());
    }

    /** The per-copy seed of copy {@code index}/{@code attempt}; exposed so the tests can pin the stream. */
    public static long copySeed(long levelSeed, int index, int attempt) {
        long seed = levelSeed ^ (COPY_SALT * (long) (index + 1));
        if (attempt > 0) {
            seed ^= COPY_ATTEMPT_SALT * (long) attempt;
        }
        return seed;
    }

    @Override
    public String toString() {
        return "PackedStructure[" + delegateName() + " @ dim_" + this.dimensionId + " x"
                + (this.copies <= 0 ? "auto" : this.copies) + "<= " + this.maxCopies + "]";
    }
}
