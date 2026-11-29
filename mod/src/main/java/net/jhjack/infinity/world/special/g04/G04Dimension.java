package net.jhjack.infinity.world.special.g04;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G04} — {@code /warp ant} (id {@link SpecialDimensionIds#G04}).
 *
 * <p>A {@code SpecialDimensionBase} whose terrain is a single layer of white concrete at
 * {@code y = 0} plus one Langton's-ant block and the floating acacia sign {@code PATIENCE} in chunk
 * (0, 0) — see {@link G04AntGenerator}.
 *
 * <h2>What the original fixes</h2>
 * <ul>
 *   <li>a 1.16 void world: {@code minY = 0}, {@code height = 256}, biome {@code the_void};</li>
 *   <li>{@code SpecialDimensionBase(level, type, 1.0F)} — <b>ambient light 1.0</b>, which is why the
 *       otherwise unlit flat plane is fully visible;</li>
 *   <li>no fog ({@code isFoggyAt false}) and an unmodified fog colour
 *       ({@code getBrightnessDependentFogColor} returns its input), so the overworld attributes are
 *       used unchanged;</li>
 *   <li>{@code getTimeOfDay(i, f) = 12000.0F}: 20w14 froze this dimension at noon. 26.3's
 *       {@code DimensionTypeFactory.createSpecial} deliberately keeps {@code hasFixedTime = false}
 *       (the framework defers custom clocks), so the port keeps the normal day cycle here — the
 *       concrete and the ant are at {y=0/y=1}, well below anything the sun affects;</li>
 *   <li>spawn: the original {@code mayRespawn() = false} path pins the arrival point to
 *       {@code (0, getSpawnHeight(), 0) = (0, 31, 0)}, i.e. 31 blocks above the plane (a 30-block
 *       fall). This port spawns on the plane instead ({@link G04Layout#SPAWN_X},
 *       {@link G04Layout#SPAWN_Y}, {@link G04Layout#SPAWN_Z}), which is the position the original's
 *       own {@code NormalDimension} spawn scan would pick — and where the ant starts walking.</li>
 * </ul>
 */
public final class G04Dimension implements SpecialDimension {

    /** 1.16 world bottom. */
    public static final int MIN_Y = G04Layout.MIN_Y;
    /** 1.16 world height. */
    public static final int HEIGHT = G04Layout.GEN_DEPTH;
    /** The whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = G04Layout.GEN_DEPTH;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G04Dimension INSTANCE = new G04Dimension();

    private G04Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G04Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G04;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G04);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = base.attributes();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/false, /*hasSkyLight=*/true, attributes);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The passed source is a plains placeholder: the terrain is a plane at y=0 and the single
        // ant, so no biome or vanilla feature is involved. The generator ignores the source.
        return new G04AntGenerator(biomeSource);
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(G04Layout.SPAWN_X, G04Layout.SPAWN_Y, G04Layout.SPAWN_Z);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    /**
     * 20w14's G04 is a {@code the_void} world.
     *
     * <p>The biome is not cosmetic: the framework's old {@code plains} placeholder gave the ant world
     * slime and night-monster spawns (zombies/endermen) that the original never had — {@code
     * minecraft:the_void} has empty spawn lists for every category.
     */
    @Override
    public ResourceKey<Biome> fixedBiome() {
        return Biomes.THE_VOID;
    }

    @Override
    public String toString() {
        return "G04Dimension[ant, id=" + id() + "]";
    }
}
