package net.jhjack.infinity.world.special.g02;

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
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G02} — {@code /warp basic} (id {@link SpecialDimensionIds#G02},
 * {@code 236157810}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>a blue concrete floor (Y 0..15) with four 8×8 light-blue diagonal slashes per chunk
 *       (Y 16..31), chosen per chunk by {@code new Random(chunkX << 16 + chunkZ)}
 *       ({@link G02Maze}, {@code G02.java:207-239});</li>
 *   <li>one fixed biome, {@code minecraft:jungle} ({@code G02.java:166}), with no decoration;</li>
 *   <li>{@code ambientLight = 1.0F} ({@code new G02(level, type, 1.0F)}): the maze is fully lit;</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256};</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 100 (68 blocks above the maze); the port
 *       arrives on the floor at {@code (0, 16, 4)}, a corridor cell that is air for <i>both</i>
 *       diagonal patterns — see {@link #SPAWN}.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g02.G02Dimension}.
 */
public final class G02Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G02Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}). */
    public static final int HEIGHT = G02Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /**
     * Arrival: standing on the blue floor at {@code y = 16}, in a corridor.
     *
     * <p>{@code x = 0, z = 4} is inside the chunk's first 8×8 cell, at {@code (k, l) = (0, 4)}:
     * {@code |l - k| = 4} and {@code |l + k - 7| = 3} are both outside the diagonal band, so the cell
     * is air whether the chunk rolled {@code LEFT} or {@code RIGHT}.
     */
    public static final BlockPos SPAWN = new BlockPos(0, G02Maze.WALL_MIN_Y, 4);

    private static final G02Dimension INSTANCE = new G02Dimension();

    private G02Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G02Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g02 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G02Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G02Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G02;
    }

    @Override
    public String name() {
        return "basic";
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
        // The original hard-codes Biomes.JUNGLE for this dimension (G02.java:166).
        return new G02Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.JUNGLE)));
    }

    @Override
    public BlockPos spawn() {
        return SPAWN;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G02Dimension[basic, " + id() + "]";
    }
}
