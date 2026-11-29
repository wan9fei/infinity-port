package net.jhjack.infinity.world.special.g03;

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
 * 20w14inf's {@code G03} — {@code /warp fleet} (id {@link SpecialDimensionIds#G03}).
 *
 * <p>A void world with a lattice of end ships: three ships per even/even chunk at y = 50, 100 and 150
 * ({@link ShipGrid}), each chest holding a {@code fleet_orders} book ({@link FleetOrders}). Terrain,
 * the {@code between} biome and the ship feature all come from {@code G03.java}.
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 1.5} (the original {@code SpecialDimensionBase(level, type, 1.5F)}
 *       argument), no ceiling, sky light, overworld attributes (20w14's {@code Between} biome uses the
 *       default fog/water colours, which are the overworld's);</li>
 *   <li>{@code generator}: {@link G03FleetGenerator}, a void generator that places the ships;</li>
 *   <li>{@code spawn}: {@code (14, 58, 15)} — the main deck of the y=50 ship above chunk (0,0)
 *       (template-local {@code (5, 8, 6)}), so the player starts <i>on</i> the first ship instead of
 *       in the void. The original had no usable spawn ({@code getSpawnHeight() == 0} in a void
 *       world) and let the player fall;</li>
 *   <li>no {@code _generated} biomes: the generator uses a fixed placeholder biome, so the random
 *       biome stream stays clean (same arrangement as G06).</li>
 * </ul>
 *
 * <h2>Side effect of {@link #register()}</h2>
 * Besides registering the dimension, {@code register()} registers the chunk-generator codec and the
 * {@code infinity:ship} structure/piece types ({@link ShipStructures}). Mod init is the only point
 * where {@code BuiltInRegistries} are still writable, and both are guarded: a unit-test bootstrap
 * without the game registries still gets the dimension registered.
 */
public final class G03Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.5F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.5F;
    /** The arrival point on the deck of the origin ship (see the class comment). */
    public static final BlockPos SPAWN = new BlockPos(14, 58, 15);

    private static final G03Dimension INSTANCE = new G03Dimension();

    private G03Dimension() {}

    /**
     * Called by {@link SpecialDimensions#bootstrap()}; registers the instance.
     *
     * <p>The codec / structure-type registration only happens when the game is bootstrapped: the
     * framework bootstrap also runs in the plain-JVM unit tests, and loading {@code ChunkGenerator}
     * (the generator's superclass) or {@code BuiltInRegistries} there throws and leaves those classes
     * in an error state for the rest of the JVM.
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
        if (!isGameBootstrapped()) {
            return;
        }
        try {
            G03FleetGenerator.register();
            // Loaded only after the probe: ShipStructures' static fields pull in Structure/PieceType.
            ShipStructures.registerTypes();
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g03] codec/type registration failed: {}", t.toString());
        }
    }

    /**
     * True when the game bootstrapped its registries.
     *
     * <p>{@code Bootstrap.bootStrap()} sets its flag in its first instruction, before creating any
     * registry, so this is exactly "the game (or at least its registry bootstrap) has started" — and
     * it never touches {@code BuiltInRegistries}, which is what would poison a unit-test JVM.
     */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity g03 dimension registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The shared instance (tests / diagnostics). */
    public static G03Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G03;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G03);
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
        return G03FleetGenerator.withPlaceholderBiome(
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
