package net.jhjack.infinity.world.special.g12;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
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
 * 20w14inf's {@code G12} — {@code /warp brand} (id {@link SpecialDimensionIds#G12},
 * {@code 344885676}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>a giant 8×8 creeper face of randomly coloured block pillars, Y 1..31
 *       ({@link G12Face}, {@link G12Generator}; {@code G12.java:148-176});</li>
 *   <li>one fixed biome, {@code minecraft:jungle} ({@code G12.java:101}), with no decoration;</li>
 *   <li>{@code ambientLight = 1.0F} ({@code new G12(level, type, 1.0F)});</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256};</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 100; the port lets {@code SpawnFinder}
 *       pick the top of the tallest of the four cells of chunk (0,0), because the cell heights come
 *       from a noise field and would otherwise drop the player 70 blocks.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g12.G12Dimension}.
 */
public final class G12Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G12Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}). */
    public static final int HEIGHT = G12Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;

    private static final G12Dimension INSTANCE = new G12Dimension();

    private G12Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G12Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g12 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G12Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G12Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G12;
    }

    @Override
    public String name() {
        return "brand";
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
        // The original hard-codes Biomes.JUNGLE for this dimension (G12.java:101).
        return new G12Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.JUNGLE)));
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G12Dimension[brand, " + id() + "]";
    }
}
