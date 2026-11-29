package net.jhjack.infinity.world.special.g27;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G27} — {@code /warp patterns} (id {@link SpecialDimensionIds#G27},
 * {@code 661885389}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>a solid 256-block-high world of black/white concrete: every 7×7 of every 8×8 cell is the
 *       bitmap of a binary counter, and the unwritten 8th row/column of each cell leaves a
 *       one-block air grid ({@link G27Patterns}, {@link G27Generator}; {@code G27.java:71-97});</li>
 *   <li>one fixed biome, {@code minecraft:the_void} ({@code G27.java:30}), with no decoration;</li>
 *   <li>{@code ambientLight = 0.0F} ({@code new G27(level, type, 0.0F)});</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256} — the patterns use all of it;</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 100, which is <i>inside</i> the concrete.
 *       The port arrives in the one-block air shaft at {@code (7, 100, 7)} and lays a 3×3 platform
 *       under it ({@link #SPAWN}), because the shaft has no floor until Y=0 and the world has no
 *       bedrock.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g27.G27Dimension}.
 */
public final class G27Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G27Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}), all of it patterned. */
    public static final int HEIGHT = G27Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /**
     * Arrival: the vertical air shaft at the corner of four cells ({@code x = z = 7}, the unwritten
     * 8th column/row of cell {@code (0,0)}), at the original {@code getSpawnHeight()} of 100.
     */
    public static final BlockPos SPAWN = new BlockPos(7, G27Generator.ORIGINAL_SPAWN_HEIGHT, 7);

    private static final G27Dimension INSTANCE = new G27Dimension();

    private G27Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G27Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g27 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G27Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G27Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G27;
    }

    @Override
    public String name() {
        return "patterns";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/ false, /*hasSkyLight=*/ true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The original hard-codes Biomes.THE_VOID for this dimension (G27.java:30).
        return new G27Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public BlockPos spawn() {
        return SPAWN;
    }

    @Override
    public boolean platformAtSpawn() {
        // The shaft has no floor: without a platform the player would fall 100 blocks into the void.
        return true;
    }

    /** The platform is white concrete, i.e. the same material as the pattern around it. */
    @Override
    public BlockState platformBlock() {
        return Blocks.CONCRETE.white().defaultBlockState();
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G27Dimension[patterns, " + id() + "]";
    }
}
