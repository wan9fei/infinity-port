package net.jhjack.infinity.world.special.g31;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G31} — {@code /warp spiral} (id {@link SpecialDimensionIds#G31}).
 *
 * <p>A grass floor at y = 50 with the mossy-cobblestone spiral of {@link SpiralPlan} on top
 * ({@link G31SpiralGenerator}).
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 0.0} (the original {@code SpecialDimensionBase(level, type, 0.0F)}
 *       argument), no ceiling, sky light, overworld attributes (original biome: {@code the_void},
 *       whose sky is the overworld sky — the original {@code isNaturalDimension()} returns true);</li>
 *   <li>{@code spawn}: {@code (0, 53, 0)} — on top of the three-high mossy centre of the
 *       {@code k = 0} spiral. The original spawn height is 100, i.e. 47 blocks above the floor, in the
 *       void;</li>
 *   <li>no {@code _generated} biomes: fixed placeholder biome ({@code the_void}), as in G06.</li>
 * </ul>
 *
 * <p>20w14's {@code getTimeOfDay(i, 24000)} (a normal day cycle) needs no code here: 26.3 drives the
 * overworld clock for every dimension unless the type has a fixed time, which is the same behaviour.
 */
public final class G31Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical here. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;
    /** The arrival point: the top of the mossy centre of the {@code k = 0} spiral. */
    public static final BlockPos SPAWN = new BlockPos(0, SpiralPlan.MOSS_STAND_Y, 0);

    private static final G31Dimension INSTANCE = new G31Dimension();

    private G31Dimension() {}

    /**
     * Called by {@link SpecialDimensions#bootstrap()}; registers the instance.
     *
     * <p>The codec is only registered when the game is bootstrapped; see
     * {@code G31SpiralGenerator#isGameBootstrapped()} (the framework bootstrap also runs in the
     * plain-JVM unit tests).
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
        if (!isGameBootstrapped()) {
            return;
        }
        try {
            G31SpiralGenerator.register();
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g31] codec registration failed: {}", t.toString());
        }
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity g31 dimension registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The shared instance (tests / diagnostics). */
    public static G31Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G31;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G31);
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
        // The passed source is intentionally unused: a void world with a fixed placeholder biome.
        return G31SpiralGenerator.withPlaceholderBiome(
                server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public BlockPos spawn() {
        return SPAWN;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
