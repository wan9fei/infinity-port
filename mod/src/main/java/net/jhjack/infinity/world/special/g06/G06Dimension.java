package net.jhjack.infinity.world.special.g06;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.G06ShapesGenerator;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G06} — {@code /warp shapes} (id {@link SpecialDimensionIds#G06_SHAPES}).
 *
 * <p>G06 is the one dimension of the G-series whose <b>terrain generator</b> is not the generic one:
 * a void world in which one coloured {@code ShapeFeature} is placed per chunk
 * ({@link G06ShapesGenerator}). Everything else about it is a constant:
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 1.0} (the original {@code SpecialDimensionBase(level, type, 1.0F)}
 *       argument), no ceiling, sky light, fixed fog colours from {@code G06.ShapesBiome}
 *       ({@code fogColor #C0D8FF}, {@code waterFogColor #D56342});</li>
 *   <li>{@code spawn}: {@code (0, 30, 0)} with a 3×3 stone platform, because the original
 *       {@code getSpawnHeight()} is 30 and the world is empty;</li>
 *   <li>no {@code _generated} biomes: the generator uses the {@code minecraft:plains} placeholder
 *       ({@code TODO(M4a)} in {@link G06ShapesGenerator}), so
 *       {@link #usesGeneratedBiomes()} returns {@code false} to keep the random-biome stream clean.</li>
 * </ul>
 *
 * <p>Registered by {@link SpecialDimensions#bootstrap()} via the fixed class name
 * {@code net.jhjack.infinity.world.special.g06.G06Dimension}.
 */
public final class G06Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** {@code G06.ShapesBiome} {@code fogColor 12638463}. */
    public static final int FOG_COLOR = 0xC0D8FF;
    /** {@code G06.ShapesBiome} {@code waterFogColor 1876255554}. */
    public static final int WATER_FOG_COLOR = 0xD56342;

    private static final G06Dimension INSTANCE = new G06Dimension();

    private G06Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G06Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G06_SHAPES;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.G06_NAME;
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                .set(EnvironmentAttributes.FOG_COLOR, ARGB.vector3fFromRGB24(FOG_COLOR))
                .set(EnvironmentAttributes.WATER_FOG_COLOR, ARGB.vector3fFromRGB24(WATER_FOG_COLOR))
                .build();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, false, true, attributes);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The passed source is intentionally unused: the void world uses a fixed placeholder biome
        // until M4a registers infinity:shapes (see G06ShapesGenerator#withPlaceholderBiome).
        return G06ShapesGenerator.withPlaceholderBiome(
                server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(0, G06ShapesGenerator.SPAWN_HEIGHT, 0);
    }

    @Override
    public boolean platformAtSpawn() {
        return true;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
