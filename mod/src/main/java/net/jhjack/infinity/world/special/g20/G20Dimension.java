package net.jhjack.infinity.world.special.g20;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G20} — {@code /warp retro} (id {@link SpecialDimensionIds#G20}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G20 extends SpecialDimensionBase {
 *     private static final Vec3 PURPLISH = new Vec3(207/255f, 104/255f, 255/255f);
 *     G20(Level level, DimensionType type)      { super(level, type, 1.0F); }   // ambient light 1.0
 *     ChunkGenerator createRandomLevelGenerator() { return new G20.Generator(this.g, a(Biomes.JUNGLE), ...); }
 *     float getTimeOfDay(long i, float f)        { return 0.75F; }
 *     Vec3  getBrightnessDependentFogColor(..)   { return PURPLISH; }
 *     boolean isFoggyAt(int i, int j)            { return true; }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: {@link G20RetroGenerator} — black concrete with a lime section grid, 64–104
 *       blocks tall (see {@link G20RetroTerrain}). This is the "black background + lime grid" the
 *       wiki describes; <b>no client mixin is needed</b> because the grid is real terrain, exactly as
 *       in the original.</li>
 *   <li><b>Look</b>: {@link EnvironmentAttributes#FOG_COLOR} carries the original {@code PURPLISH}
 *       vector and the fog distances are the "foggy" pair of {@link DimensionTypeFactory}
 *       ({@code isFoggyAt == true}). {@code ambientLight = 1.0} comes from the original's
 *       {@code SpecialDimensionBase(level, type, 1.0F)}.</li>
 *   <li><b>Sky</b>: left at the vanilla value. The original does not set a sky colour either — the
 *       "all black" backdrop is the concrete, and the dimension keeps a normal day cycle
 *       ({@code getTimeOfDay = 0.75F} is a 20w14-only clock override 26.3 cannot express without a
 *       custom timeline, see {@link DimensionTypeFactory#createSpecial}).</li>
 *   <li><b>Biome</b>: the original uses a fixed {@code minecraft:jungle}; the generator's biome
 *       source is therefore a {@link FixedBiomeSource} of that biome and
 *       {@link #usesGeneratedBiomes()} is {@code false} (nothing of the id's random biome set is
 *       used).</li>
 *   <li><b>Spawn</b>: {@code getSpawnHeight() = 100} of the original. The port places the arrival at
 *       the top of the grid column at the origin (computed from the deterministic noise), which is
 *       where 1.16's "spawn at y=100 and fall onto the surface" would have ended up.</li>
 * </ul>
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g20.G20Dimension}.
 */
public final class G20Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G20RetroTerrain.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G20RetroTerrain.GEN_DEPTH;
    /** {@code logicalHeight}; the whole 256-block world is logical for a void-ish dimension. */
    public static final int LOGICAL_HEIGHT = G20RetroTerrain.GEN_DEPTH;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;

    /** {@code G20.PURPLISH}: {@code (207, 104, 255)} as an RGB integer. */
    public static final int FOG_COLOR = 0xCF68FF;

    private static final G20Dimension INSTANCE = new G20Dimension();

    private G20Dimension() {}

    /**
     * Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}.
     *
     * <p>Registers <b>only the instance</b>: the chunk-generator codec is registered lazily from
     * {@link #createGenerator}, because referring to {@code G20RetroGenerator} here would load
     * {@code ChunkGenerator} (and therefore {@code BuiltInRegistries}) during the framework bootstrap,
     * which runs before Minecraft is bootstrapped in the unit tests.
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G20Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G20;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G20);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                .set(EnvironmentAttributes.FOG_COLOR, ARGB.vector3fFromRGB24(FOG_COLOR))
                // isFoggyAt(i, j) == true: the original fogs the whole dimension.
                .set(EnvironmentAttributes.FOG_START_DISTANCE, DimensionTypeFactory.FOG_START_SHORT)
                .set(EnvironmentAttributes.FOG_END_DISTANCE, DimensionTypeFactory.FOG_END_SHORT)
                .build();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, false, true, attributes);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // Deferred codec registration: the server is fully bootstrapped by now (see register()).
        G20RetroGenerator.register();
        // The original passes a(Biomes.JUNGLE): a fixed jungle, not the id's random biome set.
        Registry<Biome> biomes = server.registryAccess().lookupOrThrow(Registries.BIOME);
        return new G20RetroGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.JUNGLE)));
    }

    /**
     * The top of the grid column at the origin plus one.
     *
     * <p>The original's {@code getSpawnHeight()} is 100; the noise column at {@code (0, 0)} is the
     * deterministic 64–104 slab, so arriving on its top is the same place 1.16's heightmap-based spawn
     * would have produced. No platform is needed: the column itself is the floor.
     */
    @Override
    public BlockPos spawn() {
        return new BlockPos(0, spawnTop() + 1, 0);
    }

    /**
     * {@code topSolidY(0, 0)} of the shared, level-free height field.
     *
     * <p>Computed lazily: {@link G20HeightField} builds its noise stack on first use, which must not
     * happen during {@code SpecialDimensions.bootstrap()} (the block/noise classes are only ready once
     * the game has bootstrapped them).
     */
    static int spawnTop() {
        return SpawnTop.VALUE;
    }

    /** Lazy holder so the noise stack is built on first use rather than at bootstrap. */
    private static final class SpawnTop {
        private static final int VALUE = G20HeightField.topSolidY(0, 0);

        private SpawnTop() {}
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
