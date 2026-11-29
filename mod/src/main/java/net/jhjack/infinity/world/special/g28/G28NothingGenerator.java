package net.jhjack.infinity.world.special.g28;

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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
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
 * The chunk generator of 20w14inf's {@code G28} ({@code /warp nothing}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G28}): an empty world with one grass
 * block and one sign, at chunk {@code (31415, 92653)} - see {@link G28NothingLayout}.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G28.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void buildSurfaceAndBedrock(..) { }                  // void
 *     void fillFromNoise(..) { }                            // void
 *     void applyCarvers(..) { }
 *     int  getSpawnHeight() { return 0; }
 *     void applyBiomeDecoration(WorldGenRegion region) {
 *         if (region.getCenterX() == 31415 &amp;&amp; region.getCenterZ() == 92653) { grass + sign + text }
 *     }
 *     void applyBiomeDecoration(..) { }                     // no super: the void biome places nothing
 *     int  getBaseHeight(..) { return 0; }
 *     BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * The easter egg is stamped in {@link #applyBiomeDecoration} with
 * {@code chunk.setBlockState(pos, state, 0)} (no neighbour updates) and
 * {@code chunk.setBlockEntity(sign)}, exactly like the original's
 * {@code chunkaccess.setBlockState(..., false)} + {@code chunkaccess.setBlockEntity(...)}. The chunk
 * being decorated is the generation region's centre chunk, so testing the passed chunk's position is
 * the 26.3 equivalent of the original's {@code region.getCenterX()/getCenterZ()} test.
 *
 * <p>The sign text goes through 26.3's {@link SignText}/{@link SignTextSlot#FRONT} API; 1.16's
 * {@code setMessage(1|2, ...)} are lines 0 and 1 of the front text. {@code defaultBlockState()} keeps
 * the original's {@code ROTATION = 0} (the sign faces south) and {@code WATERLOGGED = false}.
 *
 * <p>Flat, empty structure state like {@code G06ShapesGenerator}: the original declares no structures
 * and {@code minecraft:the_void} has none.
 */
public final class G28NothingGenerator extends ChunkGenerator {

    public static final MapCodec<G28NothingGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G28NothingGenerator::new));

    /** 1.16 {@code setBlockState(pos, state, false)}: write without neighbour updates. */
    private static final int PLACE_FLAGS = 0;

    private G28NothingGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** The generator of this dimension: a void world with the {@code the_void} biome. */
    public static G28NothingGenerator theVoid(HolderGetter<Biome> biomes) {
        return new G28NothingGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)));
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Void: the original's {@code fillFromNoise} and {@code buildSurfaceAndBedrock} are empty. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }

    /** The original's only non-empty generator method: the grass block, the sign and its text. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G28NothingLayout.isEasterEggChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        int written = placeEasterEgg(level, chunk);
        InfinityMod.LOGGER.info("[g28] easter egg at chunk {}: {} block(s) + sign \"{}\" / \"{}\"",
                chunkPos, written, G28NothingLayout.SIGN_LINE_1, G28NothingLayout.SIGN_LINE_2);
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G28NothingLayout.SPAWN_HEIGHT;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G28NothingLayout.MIN_Y;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G28NothingLayout.MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G28 nothing (void; the block is at " + G28NothingLayout.BLOCK_X + ", "
                + G28NothingLayout.SIGN_Y + ", " + G28NothingLayout.BLOCK_Z + ")");
    }

    @Override
    public int getGenDepth() {
        return G28NothingLayout.HEIGHT;
    }

    @Override
    public int getMinY() {
        return G28NothingLayout.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return G28NothingLayout.SEA_LEVEL;
    }

    /** No structures: the original declares none and {@code the_void} has none. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // The easter egg
    // ---------------------------------------------------------------------------------------

    /**
     * Writes the grass block, the acacia sign and the sign text into {@code chunk}.
     *
     * <p>Public and static so the report and any future test can reason about it without a level; the
     * chunk must be the easter-egg chunk (the caller checks the position).
     *
     * @return the number of blocks written (2: grass + sign)
     */
    public static int placeEasterEgg(WorldGenLevel level, ChunkAccess chunk) {
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState signState = Blocks.ACACIA_SIGN.defaultBlockState();

        BlockPos grassPos = G28NothingLayout.grassPos();
        BlockPos signPos = G28NothingLayout.signPos();
        level.setBlock(grassPos, grass, PLACE_FLAGS);
        level.setBlock(signPos, signState, PLACE_FLAGS);

        // SignBlockEntity#setText dereferences this.level and NPEs during world generation; build the
        // block entity from its NBT exactly like G04 (see the note in that generator).
        BlockEntity sign = BlockEntity.loadStatic(signPos, signState, signNbt(), level.registryAccess());
        if (sign != null) {
            chunk.setBlockEntity(sign);
        } else {
            InfinityMod.LOGGER.warn("[g28] sign at {} could not be built from NBT; text lost", signPos);
        }
        return 2;
    }

    /** The acacia sign's full block-entity NBT (front/back text, not waxed). */
    public static CompoundTag signNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:sign");
        tag.put("front_text", encodeText(signText()));
        tag.put("back_text", encodeText(SignText.EMPTY));
        tag.putBoolean("is_waxed", false);
        return tag;
    }

    private static Tag encodeText(SignText text) {
        DataResult<Tag> encoded = SignText.CODEC.encodeStart(NbtOps.INSTANCE, text);
        return encoded.getOrThrow(message ->
                new IllegalStateException("[g28] could not encode sign text: " + message));
    }

    /** Lines 0-3 as the original {@code setMessage(1, ...)} produced. */
    public static SignText signText() {
        List<Component> components = new java.util.ArrayList<>(4);
        components.add(Component.literal(G28NothingLayout.SIGN_LINE_1));
        components.add(Component.literal(G28NothingLayout.SIGN_LINE_2));
        components.add(Component.empty());
        components.add(Component.empty());
        return new SignText(components, components, DyeColor.BLACK, false);
    }

    @Override
    public String toString() {
        return "G28NothingGenerator[void, easterEgg=" + G28NothingLayout.CHUNK_X + ","
                + G28NothingLayout.CHUNK_Z + ", minY=" + G28NothingLayout.MIN_Y + "]";
    }
}
