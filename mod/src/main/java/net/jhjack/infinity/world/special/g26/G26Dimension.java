package net.jhjack.infinity.world.special.g26;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G26} — {@code /warp notes} (id {@link SpecialDimensionIds#G26}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G26 extends SpecialDimensionBase {
 *     G26(Level level, DimensionType type)       { super(level, type, 1.0F); }   // ambient light 1.0
 *     ChunkGenerator createRandomLevelGenerator() { return new G26.Generator(this.g, a(Biomes.THE_VOID), ...); }
 *     float getTimeOfDay(long i, float f)        { return 12000.0F; }             // permanent sunset
 *     Vec3  getBrightnessDependentFogColor(..)   { return vec3; }                // vanilla fog
 *     boolean isFoggyAt(int i, int j)            { return false; }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: {@link G26NotesGenerator} — one layer of note blocks at {@code y = 0}, tone and
 *       instrument from two noise fields, nothing below it ("下方无方块").</li>
 *   <li><b>The music</b>: {@link G26NoteTicker}, registered from {@link #register()} on
 *       {@code ServerTickEvents.END_WORLD_TICK}, plays random note blocks around non-spectator players
 *       and walks the tune across the layer exactly like 20w14's patched {@code NoteBlock} did. It
 *       stops when only spectators are left in the dimension. See {@link G26NotePlan} for the original
 *       {@code randomTick}/{@code tick} body and the 1/10, 4/5, 1..6 numbers.</li>
 *   <li><b>Look</b>: vanilla fog and sky, {@code ambientLight = 1.0}. The original's
 *       {@code getTimeOfDay = 12000} would be a fixed sunset; 26.3 needs a custom timeline for that
 *       (see {@link DimensionTypeFactory#createSpecial}, which keeps {@code hasFixedTime = false} for
 *       every G-series dimension).</li>
 *   <li><b>Biome</b>: fixed {@code minecraft:the_void}, hence {@link #usesGeneratedBiomes()} is
 *       {@code false}.</li>
 *   <li><b>Spawn</b>: the original's {@code getSpawnHeight() = 30}; the port arrives at {@code y = 1},
 *       standing on the note layer.</li>
 * </ul>
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g26.G26Dimension}.
 */
public final class G26Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G26Dimension INSTANCE = new G26Dimension();

    private G26Dimension() {}

    /**
     * Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}.
     *
     * <p>Registers the instance and the performance clock (both are plain objects / a Fabric event, no
     * {@code ChunkGenerator} involved). The chunk-generator codec is registered lazily from
     * {@link #createGenerator}, so the framework bootstrap stays free of {@code BuiltInRegistries}.
     */
    public static void register() {
        G26NoteTicker.register();
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G26Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G26;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G26);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        // The original overrides none of the fog colours (getBrightnessDependentFogColor returns the
        // vanilla vector) and is not foggy, so the overworld attribute map is kept verbatim.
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
        G26NotesGenerator.register();
        // The original passes a(Biomes.THE_VOID) and seeds its noise stacks from the level seed; the
        // port uses the id's generator seed, so the layer is deterministic and world-seed independent.
        Registry<Biome> biomes = server.registryAccess().lookupOrThrow(Registries.BIOME);
        return new G26NotesGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)),
                spec.generatorSeed());
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(0, G26NotePlan.SPAWN_Y, 0);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
