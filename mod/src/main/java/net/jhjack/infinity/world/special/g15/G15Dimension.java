package net.jhjack.infinity.world.special.g15;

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
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G15} — {@code /warp missing} (id {@link SpecialDimensionIds#G15}).
 *
 * <p>An empty world containing one quartz shrine: beacons, a chest with two {@code footprint}s, a
 * netherite staircase, the "This is not a sign" birch sign and two {@code NoAI} iron golems (all
 * inside {@code desire.nbt}, see {@link G15MissingGenerator} / {@link G15ShrinePlan}).
 *
 * <p>Constants, all from the original {@code G15}:
 *
 * <ul>
 *   <li>{@code SpecialDimensionBase(level, type, 1.0F)} → {@code ambientLight = 1.0} (the original's
 *       brightness ramp parameter, so nothing is ever dark);</li>
 *   <li>{@code hasSkyLight = true}, no ceiling, 1.16 world bounds ({@code minY = 0}, height 256) —
 *       the same {@code DimensionType} shape G06 uses for its void world;</li>
 *   <li>fixed biome {@code the_void} ({@code a(Biomes.THE_VOID)}), so the dimension skips the random
 *       {@code _generated} biome stream;</li>
 *   <li>arrival at {@code (0, 65, 0)} on the shrine's quartz floor, with a smooth-quartz 3×3 platform
 *       under it so the player never falls into the void (the original {@code getSpawnHeight()} is 30,
 *       which would).</li>
 * </ul>
 *
 * <p>Not expressible in 26.3: the original {@code getTimeOfDay(i, 12000.0F)} freezes noon. 26.3's
 * day cycle is driven by a {@code WorldClock}/timeline data pack, so the dimension keeps the
 * overworld cycle.
 */
public final class G15Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** The whole 256-block void world is logical. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G15Dimension INSTANCE = new G15Dimension();

    private G15Dimension() {}

    /** Called by {@code SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G15Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G15;
    }

    @Override
    public String name() {
        return "missing";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, false, true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource ignored) {
        // The original uses a(Biomes.THE_VOID): a fixed void biome, no random biome generation.
        return new G15MissingGenerator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public BlockPos spawn() {
        return G15ShrinePlan.spawn();
    }

    @Override
    public boolean platformAtSpawn() {
        // The shrine floor is smooth quartz; the platform only matters when the shrine has not been
        // generated yet (the spawn is in chunk (0,0), the shrine is placed by chunk (-1,-1)).
        return true;
    }

    @Override
    public BlockState platformBlock() {
        return Blocks.SMOOTH_QUARTZ.defaultBlockState();
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        BlockPos spawn = spawn();
        return "G15Dimension[missing, id=" + id() + ", spawn=(" + spawn.getX() + ","
                + spawn.getY() + "," + spawn.getZ() + ")]";
    }
}
