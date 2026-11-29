package net.jhjack.infinity.world.special.g07;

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
 * 20w14inf's {@code G07} — {@code /warp credits} (id {@link SpecialDimensionIds#G07},
 * {@code 1929426645}).
 *
 * <h2>Original</h2>
 * <ul>
 *   <li>a void world ({@code minecraft:the_void}, {@code G07.java:53}) whose generator prints the
 *       contents of the jar's {@code /credits.txt} in {@code minecraft:netherite_block} at
 *       {@code y = 20} ({@link G07Credits}, {@link G07Generator});</li>
 *   <li>{@code ambientLight = 1.0F} ({@code new G07(level, type, 1.0F)}): the text is readable
 *       without light sources, which is why the original's fog override is a no-op;</li>
 *   <li>1.16 world height: {@code minY = 0}, {@code height = 256};</li>
 *   <li>arrival: the original {@code getSpawnHeight()} is 30; the port lands one block above the
 *       first lit pixel of the first line ({@link G07Credits#spawn()}) instead of ten blocks above
 *       the text, so the arrival never costs fall damage.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g07.G07Dimension}.
 */
public final class G07Dimension implements SpecialDimension {

    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the original ambient-light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** 1.16 world bottom. */
    public static final int MIN_Y = G07Generator.MIN_Y;
    /** 1.16 world height ({@code 0..255}). */
    public static final int HEIGHT = G07Generator.GEN_DEPTH;
    /** {@code logicalHeight} of a full-height 1.16 dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;

    private static final G07Dimension INSTANCE = new G07Dimension();

    private G07Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the generator codec and the instance. */
    public static void register() {
        registerGeneratorCodec();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /**
     * Registers the generator's {@code CHUNK_GENERATOR} codec, but only in a JVM that has run the
     * vanilla {@code Bootstrap}.
     *
     * <p>{@code G07Generator} extends {@code ChunkGenerator}, whose static {@code CODEC} touches
     * {@code BuiltInRegistries}; initialising it in a unit-test JVM would fail <i>and</i> leave
     * {@code BuiltInRegistries} permanently errored for the tests that bootstrap it themselves.
     * No test serialises a level stem, so skipping the registration there is safe.
     */
    private static void registerGeneratorCodec() {
        try {
            Bootstrap.checkBootstrapCalled(() -> "g07 chunk generator codec");
        } catch (Throwable t) {
            return; // unit tests: see the javadoc above
        }
        G07Generator.register();
    }

    /** The shared instance (tests / diagnostics). */
    public static G07Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G07;
    }

    @Override
    public String name() {
        return "credits";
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
        // The original hard-codes Biomes.THE_VOID for this dimension (G07.java:53).
        return new G07Generator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public BlockPos spawn() {
        int[] spawn = G07Credits.spawn();
        return new BlockPos(spawn[0], spawn[1], spawn[2]);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        // Biomes.THE_VOID is fixed: no _generated biome stream for this dimension.
        return false;
    }

    @Override
    public String toString() {
        return "G07Dimension[credits, " + id() + "]";
    }
}
