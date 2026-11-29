package net.jhjack.infinity.world.special.g16;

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
 * 20w14inf's {@code G16} — {@code /warp library} (id {@link SpecialDimensionIds#G16}).
 *
 * <p>Borges' "Library of Babel" as a dimension: the {@code library.nbt} book-box structure repeats
 * without spacing in all three axes, so the whole 0..255 column of every chunk is a stack of 16
 * library segments ({@link G16LibraryGenerator} / {@link G16LibraryPlan}).
 *
 * <p>Constants, all from the original {@code G16}:
 *
 * <ul>
 *   <li>{@code SpecialDimensionBase(level, type, 1.0F)} → {@code ambientLight = 1.0};</li>
 *   <li>{@code hasSkyLight = true}, no ceiling, 1.16 bounds ({@code minY = 0}, height 256);</li>
 *   <li>fixed biome {@code the_void} ({@code a(Biomes.THE_VOID)}), so no random
 *       {@code _generated} biome stream;</li>
 *   <li>arrival via {@code SpawnFinder}: the library is solid, so the generic "highest safe floor"
 *       search lands inside the stack (the original {@code getSpawnHeight()} is 30, also inside).</li>
 * </ul>
 *
 * <p>Not expressible in 26.3: the original {@code getTimeOfDay(i, 0.0F)} freezes midnight; the day
 * cycle is data-pack driven in 26.3, so this dimension keeps the overworld cycle.
 */
public final class G16Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** The whole 256-block world is logical. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G16Dimension INSTANCE = new G16Dimension();

    private G16Dimension() {}

    /** Called by {@code SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G16Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G16;
    }

    @Override
    public String name() {
        return "library";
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
        return new G16LibraryGenerator(new FixedBiomeSource(
                server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G16Dimension[library, id=" + id() + ", segments=" + G16LibraryPlan.LAYERS + "]";
    }
}
