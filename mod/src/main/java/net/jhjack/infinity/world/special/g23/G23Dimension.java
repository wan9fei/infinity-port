package net.jhjack.infinity.world.special.g23;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G23} — {@code /warp skygrid} (id {@link SpecialDimensionIds#G23}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G23 extends SpecialDimensionBase {
 *     G23(Level level, DimensionType type)      { super(level, type, 0.0F); }   // ambient light 0
 *     ChunkGenerator createRandomLevelGenerator() { return new G23.Generator(this.g, b(this.g.getSeed()), ...); }
 *     float getTimeOfDay(long i, float f)        { return NormalDimension.getTimeOfDayI(i, 24000.0); }
 *     Vec3  getBrightnessDependentFogColor(..)   { return vec3.multiply(f*0.94F+0.06F, .., f*0.91F+0.09F); }
 *     boolean isFoggyAt(int i, int j)            { return false; }
 * }
 * </pre>
 * {@code b(seed)} is 20w14's "normal biome distribution", i.e. the same biome source a
 * {@code NormalDimension} gets — not a fixed biome.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: {@link G23SkyGridGenerator} — one random block every four blocks, in a void
 *       world of 256 blocks (see {@link G23SkyGridPlan}).</li>
 *   <li><b>Biomes</b>: the id's normal distribution, so {@link #usesGeneratedBiomes()} keeps the
 *       default {@code true} and the generator receives the dimension's biome source. The biome is
 *       only used for colours/mob rules; the grid ignores it and the generator never runs the biome's
 *       features.</li>
 *   <li><b>Look</b>: exactly the item above — {@code getTimeOfDay} is the vanilla day cycle, the fog
 *       formula is the vanilla daylight formula and {@code isFoggyAt} is {@code false}, so the
 *       overworld attribute map is kept verbatim. {@code ambientLight = 0.0} comes from the original's
 *       {@code SpecialDimensionBase(level, type, 0.0F)}.</li>
 *   <li><b>Spawn</b>: the framework's {@code SpawnFinder} (the original's {@code getSpawnHeight()} is
 *       only a hint). A SkyGrid has no surface, so the spawn search finds the highest grid block of
 *       chunk {@code (0, 0)} and puts the player on it.</li>
 * </ul>
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g23.G23Dimension}.
 */
public final class G23Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G23SkyGridPlan.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G23SkyGridPlan.GEN_DEPTH;
    /** {@code logicalHeight}. */
    public static final int LOGICAL_HEIGHT = G23SkyGridPlan.GEN_DEPTH;
    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;

    private static final G23Dimension INSTANCE = new G23Dimension();

    private G23Dimension() {}

    /**
     * Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}.
     *
     * <p>Only the instance is registered here; the chunk-generator codec is registered lazily from
     * {@link #createGenerator} so that the framework bootstrap never loads {@code ChunkGenerator}
     * (which needs {@code BuiltInRegistries}, i.e. a bootstrapped Minecraft).
     */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G23Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G23;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G23);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                .build();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, false, true, attributes);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // Deferred codec registration: the server is fully bootstrapped by now (see register()).
        G23SkyGridGenerator.register();
        // The original keeps the id's normal biome distribution (b(seed)); the framework binds and
        // passes it, so it is used as-is.
        return new G23SkyGridGenerator(biomeSource);
    }
}
