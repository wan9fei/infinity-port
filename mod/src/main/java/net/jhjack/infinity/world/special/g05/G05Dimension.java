package net.jhjack.infinity.world.special.g05;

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
 * 20w14inf's {@code G05} — {@code /warp sponge} (id {@link SpecialDimensionIds#G05}).
 *
 * <p>The Menger sponge dimension: {@link G05SpongeGenerator} fills the {@code +X/+Z} quadrant of a
 * 256-high void world with {@code minecraft:sponge} following {@link MengerSponge}'s predicate.
 *
 * <ul>
 *   <li>{@code DimensionType}: 1.16 world height ({@code minY = 0}, {@code height = 256}),
 *       {@code ambientLight = 1.0} (the original {@code SpecialDimensionBase(level, type, 1.0F)}
 *       argument), no ceiling, sky light, overworld attributes (the original biome is
 *       {@code minecraft:the_void}, whose effects are the defaults);</li>
 *   <li>{@code spawn}: {@code (0, 3, 3)} — an air pocket of the sponge (solid at {@code (0, 2, 3)}),
 *       because every cavity of a Menger sponge is one block wide and the void outside the quadrant
 *       has no floor at all. The original spawn height is 30, which is <i>inside</i> the sponge;</li>
 *   <li>no {@code _generated} biomes: fixed placeholder biome ({@code the_void}), as in G06.</li>
 * </ul>
 */
public final class G05Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}; the whole 256-block world is logical here. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** The arrival point: a 1×2 air pocket at the sponge corner, solid below. */
    public static final BlockPos SPAWN = new BlockPos(0, 3, 3);

    private static final G05Dimension INSTANCE = new G05Dimension();

    private G05Dimension() {}

    /**
     * Called by {@link SpecialDimensions#bootstrap()}; registers the instance.
     *
     * <p>The codec is only registered when the game is bootstrapped; see
     * {@code G05SpongeGenerator#isGameBootstrapped()} (the framework bootstrap also runs in the
     * plain-JVM unit tests).
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
        if (!isGameBootstrapped()) {
            return;
        }
        try {
            G05SpongeGenerator.register();
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g05] codec registration failed: {}", t.toString());
        }
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity g05 dimension registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The shared instance (tests / diagnostics). */
    public static G05Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G05;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G05);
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
        return G05SpongeGenerator.withPlaceholderBiome(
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
