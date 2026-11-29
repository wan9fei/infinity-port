package net.jhjack.infinity.world.special.g17;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G17} — {@code /warp perfection} (id {@link SpecialDimensionIds#G17}).
 *
 * <p>An infinite grid of identical 9×9 cobblestone rooms: cobblestone to {@code y = 63}, the
 * {@code 9x9.nbt} room repeated every 10 blocks at {@code y = 64} (glass ceiling at {@code y = 68}).
 * The layout constants are in {@link G17RoomPlan}, the generator in
 * {@link G17PerfectionGenerator}. (Direwolf20's "perfection" is the joke: every room is the same.)
 *
 * <p>Constants, from the original {@code G17}:
 *
 * <ul>
 *   <li>{@code SpecialDimensionBase(level, type, 0.0F)} → {@code ambientLight = 0.0} (normal
 *       overworld-style brightness; G15/G16/G18/G22 pass 1.0);</li>
 *   <li>{@code hasSkyLight = true}, no ceiling, 1.16 bounds ({@code minY = 0}, height 256);</li>
 *   <li>{@code isNaturalDimension()} is {@code true} and the biome source is the ordinary one
 *       ({@code b(getSeed())} = {@code normalBiomes}): this dimension keeps the generic
 *       {@code _generated} biome stream ({@link #usesGeneratedBiomes()} stays {@code true}), which is
 *       the closest 26.3 equivalent of "a real biome source" — the research notes' "ocean" is a wiki
 *       observation, not a constant in the original.</li>
 * </ul>
 *
 * <p>Not expressible in 26.3: the original keeps the normal day cycle
 * ({@code NormalDimension.getTimeOfDay(i, 24000)}), which is what 26.3 already does — no change.
 */
public final class G17Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** The whole 256-block world is logical. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 0.0F)}. */
    public static final float AMBIENT_LIGHT = 0.0F;

    private static final G17Dimension INSTANCE = new G17Dimension();

    private G17Dimension() {}

    /** Called by {@code SpecialDimensions#bootstrap()}; registers the single instance. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G17Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G17;
    }

    @Override
    public String name() {
        return "perfection";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, false, true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The original uses the ordinary biome source (normalBiomes(seed)), so the generic
        // _generated biome stream of this id is the 26.3 equivalent; keep it.
        return new G17PerfectionGenerator(biomeSource);
    }

    @Override
    public String toString() {
        return "G17Dimension[perfection, id=" + id() + ", spacing=" + G17RoomPlan.SPACING + "]";
    }
}
