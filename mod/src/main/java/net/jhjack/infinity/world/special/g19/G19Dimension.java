package net.jhjack.infinity.world.special.g19;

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
 * 20w14inf's {@code G19} — {@code /warp bridges} (id {@link SpecialDimensionIds#G19}).
 *
 * <p>A void world above which every chunk gets a 128-block stack of end-stone legs, a bridge centre at
 * y = 128 (deck y = 130) and up to four random arms ({@link BridgePlan},
 * {@link G19BridgesGenerator}).
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 1.0} (the original {@code SpecialDimensionBase(level, type, 1.0F)}
 *       argument), no ceiling, sky light, overworld attributes (original biome: {@code the_void});</li>
 *   <li>{@code spawn}: {@code (7, 131, 7)} — standing on the {@code b_center} deck of chunk (0, 0)
 *       (deck blocks at y = 130). The original spawn height is 30, i.e. 100 blocks below the deck, in
 *       the void;</li>
 *   <li>no {@code _generated} biomes: fixed placeholder biome ({@code the_void}), as in G06.</li>
 * </ul>
 */
public final class G19Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical here. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** The arrival point on the deck of the bridge at chunk (0, 0). */
    public static final BlockPos SPAWN =
            new BlockPos(7, BridgePlan.DECK_Y + 1, 7);

    private static final G19Dimension INSTANCE = new G19Dimension();

    private G19Dimension() {}

    /**
     * Called by {@link SpecialDimensions#bootstrap()}; registers the instance.
     *
     * <p>The codec is only registered when the game is bootstrapped; see
     * {@code G19BridgesGenerator#isGameBootstrapped()} (the framework bootstrap also runs in the
     * plain-JVM unit tests).
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
        if (!isGameBootstrapped()) {
            return;
        }
        try {
            G19BridgesGenerator.register();
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g19] codec registration failed: {}", t.toString());
        }
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity g19 dimension registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The shared instance (tests / diagnostics). */
    public static G19Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G19;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G19);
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
        return G19BridgesGenerator.withPlaceholderBiome(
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
