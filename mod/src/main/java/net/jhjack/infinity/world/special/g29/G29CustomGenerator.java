package net.jhjack.infinity.world.special.g29;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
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
 * The chunk generator of 20w14inf's {@code G29} ({@code /warp custom}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G29}): every chunk is a 16×16×16 cube
 * of black/yellow "hazard stripe" concrete, and the origin chunk carries two floating oak signs
 * announcing the custom-worlds feature that landed in 20w21a.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G29.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void fillFromNoise(LevelAccessor level, ChunkAccess chunk) {
 *         for i(x) 0..15, j(y) 0..15, k(z) 0..15
 *             chunk.setBlockState(pos.set(i, j, k), (i + j + k &amp; 2) == 0 ? black : yellow, false);
 *         if (chunk.getPos().x == 0 &amp;&amp; chunk.getPos().z == 0) {
 *             sign(0, 17, 0) "IOU" / "1x Custom Worlds";
 *             sign(0, 18, 0) "UNDER" / "CONSTRUCTION";
 *         }
 *     }
 *     void applyBiomeDecoration(..) { }        // no super: the void biome places nothing
 *     int  getSpawnHeight() { return 30; }
 *     int  getBaseHeight(..) { return 0; }
 *     BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * }
 * </pre>
 *
 * <p>The stripes live in {@code fillFromNoise}, which 26.3 folded into
 * {@link ChunkGenerator#buildTerrain}, so that is where the port writes them. The pattern is
 * {@code (x + y + z) & 2 == 0 -> black} on <b>local</b> coordinates - see
 * {@link G29CustomLayout#isBlack(int, int, int)} - and both signs are stamped into the same pass
 * (again with {@code setBlockState(..., 0)} / {@code chunk.setBlockEntity(...)}, i.e. without block
 * updates, which is what lets them float at {@code y = 17/18} above a terrain that ends at 15).
 *
 * <p>Flat, empty structure state like {@code G06ShapesGenerator}: no structures in the original, and
 * {@code minecraft:the_void} has none.
 */
public final class G29CustomGenerator extends ChunkGenerator {

    public static final MapCodec<G29CustomGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G29CustomGenerator::new));

    /** 1.16 {@code setBlockState(pos, state, false)}: write without neighbour updates. */
    private static final int PLACE_FLAGS = 0;

    private G29CustomGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** The generator of this dimension: a void world with the {@code the_void} biome. */
    public static G29CustomGenerator theVoid(HolderGetter<Biome> biomes) {
        return new G29CustomGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)));
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** {@code fillFromNoise}: the 16³ stripe cube, plus the two signs in the origin chunk. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        int written = placeStripes(chunk);
        ChunkPos chunkPos = chunk.getPos();
        if (STRIPES_LOGGED.incrementAndGet() <= 8) {
            InfinityMod.LOGGER.info("[g29] chunk {}: {} stripe block(s){}", chunkPos, written,
                    G29CustomLayout.isSignChunk(chunkPos.x(), chunkPos.z()) ? " + 2 signs" : "");
        } else {
            InfinityMod.LOGGER.debug("[g29] chunk {}: {} stripe block(s)", chunkPos, written);
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The original's {@code applyBiomeDecoration} only wrote the two floating signs. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (G29CustomLayout.isSignChunk(chunkPos.x(), chunkPos.z())) {
            placeSigns(level, chunk);
        }
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G29CustomLayout.SPAWN_HEIGHT;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G29CustomLayout.MIN_Y;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G29CustomLayout.MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G29 custom (16³ stripes, IOU 1x Custom Worlds)");
    }

    @Override
    public int getGenDepth() {
        return G29CustomLayout.HEIGHT;
    }

    @Override
    public int getMinY() {
        return G29CustomLayout.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return G29CustomLayout.SEA_LEVEL;
    }

    /** No structures: the original declares none and {@code the_void} has none. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // The blocks
    // ---------------------------------------------------------------------------------------

    /**
     * The 16³ hazard-stripe cube of one chunk.
     *
     * @return the number of blocks written ({@code 16 * 16 * 16 = 4096})
     */
    public static int placeStripes(ChunkAccess chunk) {
        // 26.3 flattened the sixteen colour constants into ColorCollection; DyeColor order.
        BlockState black = Blocks.CONCRETE.black().defaultBlockState();
        BlockState yellow = Blocks.CONCRETE.yellow().defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX();
        int z0 = chunk.getPos().getMinBlockZ();
        int written = 0;
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < G29CustomLayout.STRIPE_HEIGHT; y++) {
                for (int z = 0; z < 16; z++) {
                    BlockState state = G29CustomLayout.isBlack(x, y, z) ? black : yellow;
                    chunk.setBlockState(pos.set(x0 + x, G29CustomLayout.STRIPE_MIN_Y + y, z0 + z),
                            state, PLACE_FLAGS);
                    written++;
                }
            }
        }
        return written;
    }

    /**
     * The two floating oak signs of the origin chunk - "IOU / 1x Custom Worlds" at {@code (0,17,0)}
     * below "UNDER / CONSTRUCTION" at {@code (0,18,0)}.
     */
    public static void placeSigns(WorldGenLevel level, ChunkAccess chunk) {
        BlockState signState = Blocks.OAK_SIGN.defaultBlockState();
        writeSign(level, chunk, G29CustomLayout.iouSignPos(), signState,
                G29CustomLayout.SIGN_IOU_LINE_1, G29CustomLayout.SIGN_IOU_LINE_2);
        writeSign(level, chunk, G29CustomLayout.underSignPos(), signState,
                G29CustomLayout.SIGN_UNDER_LINE_1, G29CustomLayout.SIGN_UNDER_LINE_2);
    }

    private static void writeSign(WorldGenLevel level, ChunkAccess chunk, BlockPos pos,
                                  BlockState signState, String line1, String line2) {
        level.setBlock(pos, signState, PLACE_FLAGS);
        // SignBlockEntity#setText dereferences this.level and NPEs during chunk generation; build the
        // block entity from NBT (same pattern as G04/G28).
        BlockEntity sign = BlockEntity.loadStatic(pos, signState, signNbt(line1, line2),
                level.registryAccess());
        if (sign != null) {
            chunk.setBlockEntity(sign);
        } else {
            InfinityMod.LOGGER.warn("[g29] sign at {} could not be built from NBT; text lost", pos);
        }
    }

    /** A plain oak sign with two front lines, encoded through {@link SignText#CODEC}. */
    public static CompoundTag signNbt(String line1, String line2) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:sign");
        tag.put("front_text", encodeText(line1, line2));
        tag.put("back_text", encodeText("", ""));
        tag.putBoolean("is_waxed", false);
        return tag;
    }

    private static Tag encodeText(String line1, String line2) {
        List<Component> components = new java.util.ArrayList<>(4);
        components.add(Component.literal(line1));
        components.add(Component.literal(line2));
        components.add(Component.empty());
        components.add(Component.empty());
        SignText text = new SignText(components, components, net.minecraft.world.item.DyeColor.BLACK, false);
        DataResult<Tag> encoded = SignText.CODEC.encodeStart(NbtOps.INSTANCE, text);
        return encoded.getOrThrow(message ->
                new IllegalStateException("[g29] could not encode sign text: " + message));
    }

    /** Bounded INFO diagnostics (the first chunks of a session). */
    private static final java.util.concurrent.atomic.AtomicInteger STRIPES_LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public String toString() {
        return "G29CustomGenerator[void, stripes=" + G29CustomLayout.STRIPE_HEIGHT + ", minY="
                + G29CustomLayout.MIN_Y + ", depth=" + G29CustomLayout.HEIGHT + "]";
    }
}
