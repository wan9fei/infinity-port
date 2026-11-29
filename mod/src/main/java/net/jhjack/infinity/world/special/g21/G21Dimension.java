package net.jhjack.infinity.world.special.g21;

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
 * 20w14inf's {@code G21} — {@code /warp terminal} (id {@link SpecialDimensionIds#G21}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G21 extends SpecialDimensionBase {
 *     G21(Level level, DimensionType type)       { super(level, type, 1.0F); }   // ambient light 1.0
 *     boolean isNaturalDimension()               { return false; }
 *     ChunkGenerator createRandomLevelGenerator() { return new G21.Generator(this.g, a(Biomes.THE_VOID), ...); }
 *     float getTimeOfDay(long i, float f)        { return 0.5F; }
 *     Vec3  getBrightnessDependentFogColor(..)   { return Vec3.ZERO; }           // pitch black fog
 *     boolean isFoggyAt(int i, int j)            { return true; }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: {@link G21TerminalGenerator} — sixteen layers of black concrete with the
 *       shipped {@code command.com} structure on top at {@code (0, 15, 0)}. The {@code C:\} prompt and
 *       the blinking {@code _} are in the structure; the blink is a vanilla <b>animated texture</b>
 *       ({@code assets/infinity/textures/block/cursor.png.mcmeta}), so no client mixin is needed.</li>
 *   <li><b>Look</b>: fog colour black ({@code Vec3.ZERO}), the "foggy" fog distances
 *       ({@code isFoggyAt == true}) and {@code ambientLight = 1.0}. The sky is left at the vanilla
 *       value: a {@code minecraft:the_void} biome already has a dark sky, and 26.3 layers biome
 *       attributes above dimension attributes.</li>
 *   <li><b>Biome</b>: fixed {@code minecraft:the_void}, hence
 *       {@link #usesGeneratedBiomes()} {@code == false}.</li>
 *   <li><b>Spawn</b>: the original's {@code getSpawnHeight() = 30}; 1.16 let the player fall onto the
 *       slab, so the port arrives at {@code y = 16} (the first air block above the black concrete).</li>
 * </ul>
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g21.G21Dimension}.
 */
public final class G21Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;

    /** {@code Vec3.ZERO}: the original fogs the dimension solid black. */
    public static final int FOG_COLOR = 0x000000;

    private static final G21Dimension INSTANCE = new G21Dimension();

    private G21Dimension() {}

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
    public static G21Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G21;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G21);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                .set(EnvironmentAttributes.FOG_COLOR, ARGB.vector3fFromRGB24(FOG_COLOR))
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
        G21TerminalGenerator.register();
        // The original passes a(Biomes.THE_VOID): a fixed void biome, not the id's random set.
        Registry<Biome> biomes = server.registryAccess().lookupOrThrow(Registries.BIOME);
        return new G21TerminalGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(0, G21TerminalPlan.SPAWN_Y, 0);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
