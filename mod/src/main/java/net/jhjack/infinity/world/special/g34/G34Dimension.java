package net.jhjack.infinity.world.special.g34;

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
 * 20w14inf's {@code G34} - {@code /warp message} (id {@link SpecialDimensionIds#G34}).
 *
 * <p>The dimension is a 1.16-shaped void world ({@code minY = 0}, {@code height = 256}) that spells
 * {@code " We apologise for the inconvenience."} in fire along its {@code z = 0} chunk row - the
 * <em>Hitchhiker's Guide to the Galaxy</em> apology. See {@link G34MessageGenerator} for the text and
 * {@link G34FireFont} for the glyphs.
 *
 * <p>Constants from the original {@code G34 extends SpecialDimensionBase}:
 * <ul>
 *   <li>ambient light {@code 1.0F} (the {@code SpecialDimensionBase(level, type, 1.0F)} argument);</li>
 *   <li>{@code getTimeOfDay = 0.0F} - 26.3 needs a custom clock for that, so the dimension keeps the
 *       overworld day cycle (same accepted deviation as G06, see {@code DimensionTypeFactory});</li>
 *   <li>{@code isFoggyAt = false}, {@code getBrightnessDependentFogColor = identity}: the overworld
 *       attributes are already right.</li>
 * </ul>
 *
 * <p><b>Arrival point.</b> The original {@code getSpawnHeight()} is 30 and the world is empty, so a
 * player entering it falls forever (20w14 was a creative-mode joke). The port keeps the original
 * height as the spawn hint but places a 3x3 stone platform at {@code y = 93} in front of the text,
 * so the message is verifiable (and survivable) without flight. That is the only block in the
 * dimension that the original does not have.
 */
public final class G34Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G34MessageGenerator.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G34MessageGenerator.GEN_DEPTH;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    /** Feet y of the arrival platform: in the middle of the 86..101 text band. */
    public static final int SPAWN_Y = 94;
    /** x of the arrival point: in front of the "W" of the message. */
    public static final int SPAWN_X = 8;
    /** z of the arrival point: 16 blocks in front of the fire plane (z = 0..1). */
    public static final int SPAWN_Z = 16;

    private static final G34Dimension INSTANCE = new G34Dimension();

    private G34Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G34Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G34;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G34);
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
        return G34MessageGenerator.theVoid(server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(SPAWN_X, SPAWN_Y, SPAWN_Z);
    }

    @Override
    public boolean platformAtSpawn() {
        return true;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
