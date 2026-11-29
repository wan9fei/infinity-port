package net.jhjack.infinity.world.special.g32;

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
 * 20w14inf's {@code G32} — {@code /warp tunnels} (id {@link SpecialDimensionIds#G32}).
 *
 * <p>A sea-lantern solid whose 16³ sections are connected by 4 × 4 × 10 tunnels and 6³ chambers
 * ({@link TunnelMask}, {@link G32TunnelsGenerator}).
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 0.0} (the original {@code SpecialDimensionBase(level, type, 0.0F)}
 *       argument), no ceiling, sky light, overworld attributes (original biome: {@code the_end});</li>
 *   <li>{@code spawn}: {@code (8, 101, 8)} — the middle of the chamber of section 6 in chunk (0, 0),
 *       which the original's RNG opens (E/W/S connections drawn). Section 14 of the same chunk draws
 *       no connection and stays solid, so the spawn is pinned to a section that is provably open
 *       ({@code TunnelMaskTest});</li>
 *   <li>no {@code _generated} biomes: fixed placeholder biome ({@code the_end}), as in G06.</li>
 * </ul>
 *
 * <p>20w14's {@code getTimeOfDay = 12000} needs a custom 26.3 world clock and is deferred, exactly
 * like G06's fast day cycle (see {@code DimensionTypeFactory.createSpecial}).
 */
public final class G32Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical here. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;
    /** The arrival point: first chamber layer of section 6, chunk (0, 0). */
    public static final BlockPos SPAWN = new BlockPos(8, TunnelMask.SPAWN_Y, 8);

    private static final G32Dimension INSTANCE = new G32Dimension();

    private G32Dimension() {}

    /**
     * Called by {@link SpecialDimensions#bootstrap()}; registers the instance.
     *
     * <p>The codec is only registered when the game is bootstrapped; see
     * {@code G32TunnelsGenerator#isGameBootstrapped()} (the framework bootstrap also runs in the
     * plain-JVM unit tests).
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
        if (!isGameBootstrapped()) {
            return;
        }
        try {
            G32TunnelsGenerator.register();
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g32] codec registration failed: {}", t.toString());
        }
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity g32 dimension registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The shared instance (tests / diagnostics). */
    public static G32Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G32;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G32);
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
        return G32TunnelsGenerator.withPlaceholderBiome(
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
