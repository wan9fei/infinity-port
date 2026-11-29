package net.jhjack.infinity.world.special.g18;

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
 * 20w14inf's {@code G18} — {@code /warp content} (id {@link SpecialDimensionIds#G18}).
 *
 * <p>The "content" Skyblock joke: an empty world, one small island every 512 blocks, and a chest with
 * a lava bucket, a beacon, a pufferfish bucket, a pumpkin, sugar cane, a melon slice and a book box
 * (all inside {@code content.nbt}; see {@link G18IslandPlan} / {@link G18ContentGenerator}).
 *
 * <p>Constants, from the original {@code G18}:
 *
 * <ul>
 *   <li>{@code SpecialDimensionBase(level, type, 1.0F)} → {@code ambientLight = 1.0};</li>
 *   <li>{@code hasSkyLight = true}, no ceiling, 1.16 bounds ({@code minY = 0}, height 256);</li>
 *   <li>fixed biome {@code plains} ({@code a(Biomes.PLAINS)}), no random {@code _generated}
 *       biomes;</li>
 *   <li>arrival at {@code (9, 75, 11)} — the top of the island's tree — with a 3×3 oak-leaf platform
 *       under it, so the fixed spawn is safe even before the island chunk is decorated.</li>
 * </ul>
 *
 * <p>Not expressible in 26.3: the original {@code getTimeOfDay(i, 12000.0)} (a slower noon-anchored
 * cycle) and {@code mayRespawn() = true}; 26.3's day cycle is data-pack driven and respawn is global.
 */
public final class G18Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** The whole 256-block world is logical. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G18Dimension INSTANCE = new G18Dimension();

    private G18Dimension() {}

    /** Called by {@code SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G18Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G18;
    }

    @Override
    public String name() {
        return "content";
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
        return new G18ContentGenerator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS)));
    }

    @Override
    public BlockPos spawn() {
        return G18IslandPlan.spawn();
    }

    @Override
    public boolean platformAtSpawn() {
        // The spawn stands on the island's canopy; the platform only matters when the island chunk
        // has not been generated yet, and oak leaves are exactly what is there anyway.
        return true;
    }

    @Override
    public BlockState platformBlock() {
        return Blocks.OAK_LEAVES.defaultBlockState();
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        BlockPos spawn = spawn();
        return "G18Dimension[content, id=" + id() + ", spawn=(" + spawn.getX() + ","
                + spawn.getY() + "," + spawn.getZ() + ")]";
    }
}
