package net.jhjack.infinity.world.special.g28;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G28} - {@code /warp nothing} (id {@link SpecialDimensionIds#G28}).
 *
 * <p>A 1.16-shaped void world ({@code minY = 0}, {@code height = 256}, {@code the_void} biome,
 * ambient light {@code 1.5F}) whose whole content is one grass block and one acacia sign at chunk
 * {@code (31415, 92653)} - see {@link G28NothingLayout} for why those coordinates are pi.
 *
 * <p>Constants from the original {@code G28 extends SpecialDimensionBase}:
 * <ul>
 *   <li>ambient light {@code 1.5F}: the {@code SpecialDimensionBase(level, type, 1.5F)} argument, i.e.
 *       <b>brighter than the overworld</b> (a "nothing" world that is lit perfectly);</li>
 *   <li>{@code getTimeOfDay = 0.0F}: 26.3 would need a custom clock, so the dimension keeps the
 *       overworld day cycle (same accepted deviation as G06);</li>
 *   <li>{@code getSpawnHeight() = 0}; {@code isFoggyAt = false} and the fog colour is the identity, so
 *       the overworld attributes are already right.</li>
 * </ul>
 *
 * <p><b>Arrival point.</b> The original spawns somewhere in the void and lets the player fall - the
 * "nothing" joke. The port pins the arrival to the easter egg ({@code 502640, 100, 1482448}), i.e. on
 * the only grass block of the dimension, so the content is actually reachable and the dimension is
 * survivable. No platform is placed: the grass block is the floor.
 */
public final class G28Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G28NothingLayout.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G28NothingLayout.HEIGHT;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = G28NothingLayout.LOGICAL_HEIGHT;
    /** {@code SpecialDimensionBase(level, type, 1.5F)}. */
    public static final float AMBIENT_LIGHT = G28NothingLayout.AMBIENT_LIGHT;

    private static final G28Dimension INSTANCE = new G28Dimension();

    private G28Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G28Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G28;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G28);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/false, /*hasSkyLight=*/true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The passed source is the placeholder FixedBiomeSource(plains) of the framework
        // (usesGeneratedBiomes() is false); the original uses minecraft:the_void.
        return G28NothingGenerator.theVoid(server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public BlockPos spawn() {
        return G28NothingLayout.spawn();
    }

    @Override
    public boolean platformAtSpawn() {
        // The grass block at y = 99 is the floor; a platform would add a second lie.
        return false;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
