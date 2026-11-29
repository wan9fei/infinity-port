package net.jhjack.infinity.world.special.g01;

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
 * 20w14inf's {@code G01} — {@code /warp checkerboard} (id {@link SpecialDimensionIds#G01},
 * {@code 741472677}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>{@code 8} layers of {@code 16³} dyed blocks, Y 0..127, family
 *       {@code clearSign(chunkX) ^ layer ^ clearSign(chunkZ) mod 8}, colour {@code (x ^ y ^ z) mod 16}
 *       ({@link G01Checkerboard}, {@code G01.java:74-92});</li>
 *   <li>one fixed biome, {@code minecraft:desert} ({@code G01.java:33}), with no decoration and no
 *       carvers;</li>
 *   <li>{@code ambientLight = 0.0F} ({@code new G01(level, type, 0.0F)}), sky light on, no
 *       ceiling;</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256};</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 100, which in 26.3 lands <i>inside</i> the
 *       solid pattern; the port arrives one block above the pattern top at {@code (0, 128, 0)}.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g01.G01Dimension}.
 */
public final class G01Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G01Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}). */
    public static final int HEIGHT = G01Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /** Arrival point: just above the 0..127 pattern (see the class comment). */
    public static final BlockPos SPAWN = new BlockPos(0, G01Checkerboard.PATTERN_HEIGHT, 0);

    private static final G01Dimension INSTANCE = new G01Dimension();

    private G01Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G01Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g01 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G01Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G01Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G01;
    }

    @Override
    public String name() {
        return "checkerboard";
    }

    /**
     * The 1.16 {@code DimensionType} of a {@code standard} custom dimension: full height, sky light,
     * no ceiling, ambient light 0, overworld attributes (fog, clouds, …) verbatim — the biome supplies
     * the rest, exactly as in 20w14.
     */
    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/ false, /*hasSkyLight=*/ true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The passed source is the placeholder of DimensionManager; G01 uses its one fixed biome.
        return new G01Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.DESERT)));
    }

    @Override
    public BlockPos spawn() {
        return SPAWN;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        // The original hard-codes Biomes.DESERT (G01.java:33): no _generated biome stream.
        return false;
    }

    @Override
    public String toString() {
        return "G01Dimension[checkerboard, " + id() + "]";
    }
}
