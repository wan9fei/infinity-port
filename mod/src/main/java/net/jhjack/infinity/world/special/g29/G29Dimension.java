package net.jhjack.infinity.world.special.g29;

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
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G29} - {@code /warp custom} (id {@link SpecialDimensionIds#G29}).
 *
 * <p>A 1.16-shaped void world ({@code minY = 0}, {@code height = 256}, {@code the_void} biome) whose
 * every chunk is a 16×16×16 hazard-stripe cube of black/yellow concrete, with two floating oak signs
 * in the origin chunk: {@code "IOU" / "1x Custom Worlds"} at {@code (0,17,0)} and
 * {@code "UNDER" / "CONSTRUCTION"} at {@code (0,18,0)}. See {@link G29CustomLayout} and
 * {@link G29CustomGenerator}.
 *
 * <p>Constants from the original {@code G29 extends SpecialDimensionBase}:
 * <ul>
 *   <li>ambient light {@code 1.0F};</li>
 *   <li>{@code getTimeOfDay = 0.5F} and {@code isNaturalDimension() = true} - the only
 *       {@code SpecialDimensionBase} subclass of the five F1 dimensions that overrides "natural".
 *       26.3 expresses neither a fixed time of day nor the 1.16 {@code natural} flag without a custom
 *       clock/timeline, so the overworld day cycle applies (documented deviation);</li>
 *   <li>{@code getSpawnHeight() = 30}; the terrain surface is at {@code y = 15}, so the port arrives on
 *       the concrete at {@code y = 16} instead of dropping 14 blocks (fall damage).</li>
 * </ul>
 */
public final class G29Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G29CustomLayout.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G29CustomLayout.HEIGHT;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = G29CustomLayout.LOGICAL_HEIGHT;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = G29CustomLayout.AMBIENT_LIGHT;

    private static final G29Dimension INSTANCE = new G29Dimension();

    private G29Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G29Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G29;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G29);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/false, /*hasSkyLight=*/true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The passed source is the placeholder FixedBiomeSource(plains) of the framework
        // (usesGeneratedBiomes() is false); the original uses minecraft:the_void.
        return G29CustomGenerator.theVoid(server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public BlockPos spawn() {
        // The original's spawn height is 30 (14 blocks above the terrain): landing there would hurt.
        return G29CustomLayout.spawn();
    }

    @Override
    public boolean platformAtSpawn() {
        // The concrete cube is the floor.
        return false;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
