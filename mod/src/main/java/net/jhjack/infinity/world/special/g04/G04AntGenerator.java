package net.jhjack.infinity.world.special.g04;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G04} ({@code /warp ant}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G04}): a void world whose only
 * terrain is a single layer of white concrete at {@code y = 0}, plus one Langton's-ant block and one
 * floating acacia sign in chunk (0, 0).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * fillFromNoise(..) {
 *     for (x, z in 0..15) chunk.setBlockState((x, 0, z), WHITE_CONCRETE)
 *     if (chunkPos.x == 0 &amp;&amp; chunkPos.z == 0) {
 *         chunk.setBlockState((0, 1, 0), ANT)
 *         chunk.getBlockTicks().scheduleTick((0, 1, 0), ANT, 100)
 *         chunk.setBlockState((0, 3, 0), ACACIA_WALL_SIGN)
 *         signBlockEntity.setMessage(1, "PATIENCE")
 *     }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li>the concrete plane is written from {@link #buildTerrain} (26.3's replacement for
 *       {@code fillFromNoise} + {@code buildSurfaceAndBedrock});</li>
 *   <li>the ant and the sign are written from {@link #applyBiomeDecoration}, which is the only
 *       hook that gets a {@link WorldGenLevel}; that is what lets the first ant step be scheduled
 *       through {@code level.scheduleTick} (a {@code ChunkAccess} alone only exposes the tick
 *       container, and the original's {@code scheduleTick} on the chunk is expressed here as the
 *       same tick, same block, same delay);</li>
 *   <li>the sign block entity is built from its NBT through {@link BlockEntity#loadStatic} and stored
 *       with {@link ChunkAccess#setBlockEntity}, because a world-generation block entity has no level
 *       yet ({@code SignBlockEntity#setText} would dereference {@code this.level}; see
 *       {@link #applyBiomeDecoration});</li>
 *   <li>{@code super.applyBiomeDecoration} is deliberately not called: the dimension's 1.16 biome is
 *       {@code the_void}, while 26.3 gets a {@code minecraft:plains} placeholder biome whose
 *       features would decorate a world that is supposed to be empty.</li>
 * </ul>
 *
 * <p>The generator is deterministic and state-free: a chunk always contains exactly the blocks
 * above, no matter in which order chunks are generated. Its codec is <b>not</b> registered in
 * {@code BuiltInRegistries.CHUNK_GENERATOR} because {@code InfinityMod} (which owns the generator
 * registration list) is outside the batch's writable files; runtime-created level stems are never
 * encoded, so the codec only exists to satisfy {@link ChunkGenerator}.
 */
public final class G04AntGenerator extends ChunkGenerator {

    /** Codec shape mirroring the other special generators; never registered, see the class note. */
    public static final MapCodec<G04AntGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, G04AntGenerator::new));

    /** Registry id of the {@code minecraft:sign} block-entity type, used by {@link #signNbt()}. */
    public static final String SIGN_ENTITY_ID = "minecraft:sign";

    /** Log budget: the ant/sign are placed once per world, so a single line is enough. */
    private static final java.util.concurrent.atomic.AtomicInteger DECORATED =
            new java.util.concurrent.atomic.AtomicInteger();

    public G04AntGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * The white concrete plane: one layer at {@link G04Layout#SURFACE_Y}, nothing else.
     *
     * <p>A fresh {@code ProtoChunk} is air, so the 240 other layers of the 1.16 world height are
     * simply left empty.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        BlockState concrete = surfaceBlock();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ChunkPos chunkPos = chunk.getPos();
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                chunk.setBlockState(cursor.set(baseX + x, G04Layout.SURFACE_Y, baseZ + z), concrete, 0);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * Places the ant and the "PATIENCE" sign in chunk (0, 0).
     *
     * <p>The first ant step is scheduled with the original 100-tick delay. Every later step is
     * scheduled by {@code AntBlock#onPlace} when the ant moves itself with
     * {@code setBlock(..., 3)}, so the single explicit tick is enough to start the walk.
     *
     * <p>The sign is filled through {@link BlockEntity#loadStatic} with the same NBT layout the chunk
     * saves, <b>not</b> through {@code SignBlockEntity#setText}: during world generation the block
     * entity is not attached to a level yet, and {@code setText} calls {@code markUpdated}, which
     * dereferences {@code this.level} and throws ({@code ReportedException: Exception generating new
     * chunk}, observed in the first G04 acceptance run). Loading the NBT is exactly what
     * {@code StructureTemplate#placeInWorld} does for its own block entities, and it is level-free.
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G04Layout.isDecoratedChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }

        BlockPos antPos = new BlockPos(G04Layout.ANT_X, G04Layout.ANT_Y, G04Layout.ANT_Z);
        BlockState ant = ModBlocks.ANT.defaultBlockState();
        level.setBlock(antPos, ant, 3);
        level.scheduleTick(antPos, ModBlocks.ANT, G04Layout.ANT_FIRST_DELAY_TICKS);

        BlockPos signPos = new BlockPos(G04Layout.SIGN_X, G04Layout.SIGN_Y, G04Layout.SIGN_Z);
        BlockState signState = Blocks.ACACIA_WALL_SIGN.defaultBlockState();
        level.setBlock(signPos, signState, 3);
        BlockEntity sign = BlockEntity.loadStatic(signPos, signState, signNbt(), level.registryAccess());
        if (sign != null) {
            chunk.setBlockEntity(sign);
        } else {
            InfinityMod.LOGGER.warn("[g04] sign at {} could not be built from its NBT; text lost", signPos);
        }

        if (DECORATED.incrementAndGet() <= 4) {
            InfinityMod.LOGGER.info(
                    "[g04] decorated chunk (0,0): ant at {} (first tick +{}), sign at {} line {} = '{}'",
                    antPos, G04Layout.ANT_FIRST_DELAY_TICKS, signPos, G04Layout.SIGN_LINE,
                    G04Layout.SIGN_TEXT);
        }
    }

    /**
     * The sign's full block-entity NBT ({@code minecraft:sign}, front/back text, not waxed).
     *
     * <p>The text is encoded with {@link SignText#CODEC}, so the field names are the ones 26.3 itself
     * writes and reads; nothing about the component format is duplicated here.
     */
    public static CompoundTag signNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", SIGN_ENTITY_ID);
        tag.put("front_text", encodeText(signText()));
        tag.put("back_text", encodeText(SignText.EMPTY));
        tag.putBoolean("is_waxed", false);
        return tag;
    }

    private static Tag encodeText(SignText text) {
        DataResult<Tag> encoded = SignText.CODEC.encodeStart(NbtOps.INSTANCE, text);
        return encoded.getOrThrow(message ->
                new IllegalStateException("[g04] could not encode sign text: " + message));
    }

    /** {@code "PATIENCE"} on the original line 1 (the second line), black ink, no glow. */
    public static SignText signText() {
        String[] lines = G04Layout.signLines();
        List<Component> components = new ArrayList<>(lines.length);
        for (String line : lines) {
            components.add(line.isEmpty() ? Component.empty() : Component.literal(line));
        }
        return new SignText(components, components, DyeColor.BLACK, false);
    }

    /** The 1.16 {@code Blocks.WHITE_CONCRETE} (26.3 keeps concrete in a {@code ColorCollection}). */
    public static BlockState surfaceBlock() {
        return Blocks.CONCRETE.pick(DyeColor.WHITE).defaultBlockState();
    }

    /** The original {@code getSpawnHeight()}. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G04Layout.SPAWN_HEIGHT;
    }

    /** The original returns 0: the plane is the only measured height. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G04Layout.MIN_Y;
    }

    /** 26.3's {@code EmptyBlockGetter}: an empty column, exactly like the original. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G04Layout.MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public int getGenDepth() {
        return G04Layout.GEN_DEPTH;
    }

    @Override
    public int getMinY() {
        return G04Layout.MIN_Y;
    }

    /** Void world: the 1.16 {@code NoneGeneratorSettings} sea level is 0. */
    @Override
    public int getSeaLevel() {
        return G04Layout.MIN_Y;
    }

    /** No structures in the original; flat state with an empty structure stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G04 ant (white concrete at y=" + G04Layout.SURFACE_Y
                + ", ant at " + G04Layout.ANT_X + "," + G04Layout.ANT_Y + "," + G04Layout.ANT_Z
                + ", sign '" + G04Layout.SIGN_TEXT + "')");
    }

    @Override
    public String toString() {
        return "G04AntGenerator[white concrete y=" + G04Layout.SURFACE_Y + ", minY="
                + G04Layout.MIN_Y + ", depth=" + G04Layout.GEN_DEPTH + "]";
    }
}
