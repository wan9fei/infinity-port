package net.jhjack.infinity.world.special.g22;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G22} — {@code /warp isolation} (id {@link SpecialDimensionIds#G22}).
 *
 * <p>Bob's house on a flat dirt plain: villager Bob, three named wolves, a hidden chest with
 * {@code Stabby McStabface}, a basement of 10 infinite book boxes and 3 empty trapped chests, and the
 * only obtainable {@code infinity:fine_item} in the item frame above the bed — all inside
 * {@code house_of_bob.nbt} ({@link G22HousePlan} / {@link G22IsolationGenerator}).
 *
 * <p>Constants, from the original {@code G22}:
 *
 * <ul>
 *   <li>{@code SpecialDimensionBase(level, type, 1.0F)} → {@code ambientLight = 1.0};</li>
 *   <li>{@code hasSkyLight = true}, no ceiling, 1.16 bounds ({@code minY = 0}, height 256);</li>
 *   <li>fixed biome {@code the_void} ({@code a(Biomes.THE_VOID)}), no random {@code _generated}
 *       biomes;</li>
 *   <li>no fixed spawn: the original inherits {@code SpecialDimensionBase}'s normal spawn search and
 *       26.3's {@code SpawnFinder} finds the house roof / the dirt plain the same way.</li>
 * </ul>
 *
 * <p>Not expressible in 26.3: the normal day cycle ({@code NormalDimension.getTimeOfDay}) is what
 * 26.3 already does; {@code mayRespawn()} is global in 26.3.
 */
public final class G22Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** The whole 256-block world is logical. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G22Dimension INSTANCE = new G22Dimension();

    private G22Dimension() {}

    /** Called by {@code SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G22Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G22;
    }

    @Override
    public String name() {
        return "isolation";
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
        return new G22IsolationGenerator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G22Dimension[isolation, id=" + id() + ", house=" + G22HousePlan.houseOrigin() + "]";
    }
}
