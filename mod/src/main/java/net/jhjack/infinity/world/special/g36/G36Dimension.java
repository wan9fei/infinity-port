package net.jhjack.infinity.world.special.g36;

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
 * 20w14inf's {@code G36} — {@code /warp origin} (id {@link SpecialDimensionIds#G36},
 * {@code 107712651}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>a void world with a single diamond block at {@code (0,0,0)} and three four-block stained-glass
 *       axes ({@code +X} red, {@code +Y} lime, {@code +Z} blue): the F3 coordinate cross
 *       ({@link G36Axes}, {@link G36Generator}; {@code G36.java:71-86});</li>
 *   <li>one fixed biome, {@code minecraft:plains} ({@code G36.java:35}), with no decoration;</li>
 *   <li>{@code ambientLight = 0.0F} ({@code new G36(level, type, 0.0F)});</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256};</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 100, i.e. 96 blocks above the cross and in
 *       the void — the player would fall out of the world. The port arrives on top of the {@code +Y}
 *       axis at {@code (0, 5, 0)}, one block above the lime glass at {@code (0, 4, 0)}.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g36.G36Dimension}.
 */
public final class G36Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G36Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}). */
    public static final int HEIGHT = G36Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /** Arrival: standing on the top lime glass of the {@code +Y} axis. */
    public static final BlockPos SPAWN = new BlockPos(0, G36Axes.AXIS_LENGTH + 1, 0);

    private static final G36Dimension INSTANCE = new G36Dimension();

    private G36Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G36Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g36 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G36Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G36Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G36;
    }

    @Override
    public String name() {
        return "origin";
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
        // The original hard-codes Biomes.PLAINS for this dimension (G36.java:35).
        return new G36Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS)));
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
        return "G36Dimension[origin, " + id() + "]";
    }
}
