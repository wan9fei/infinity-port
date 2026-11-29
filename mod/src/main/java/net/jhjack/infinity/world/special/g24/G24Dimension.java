package net.jhjack.infinity.world.special.g24;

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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G24} — {@code /warp gallery} (id {@link SpecialDimensionIds#G24}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G24 extends SpecialDimensionBase {
 *     G24(Level level, DimensionType type)      { super(level, type, 0.0F); }   // ambient light 0
 *     ChunkGenerator createRandomLevelGenerator() { return new G24.Generator(this.g, a(Biomes.THE_VOID), ...); }
 *     float getTimeOfDay(long i, float f)        { return 0.5F; }                // half-bright sky
 *     Vec3  getBrightnessDependentFogColor(..)   { return vec3; }               // vanilla fog
 *     boolean isFoggyAt(int i, int j)            { return false; }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: {@link G24GalleryGenerator} — the quartz walkway annulus at {@code y = 128}
 *       and the mirrored "block DNA" spiral through its middle, all inside chunk {@code (0, 0)}
 *       ("中线 Y=128")；geometry in {@link G24DnaSpiral}.</li>
 *   <li><b>Look</b>: vanilla fog/sky with {@code ambientLight = 0.0}. The original's
 *       {@code getTimeOfDay = 0.5F} (the wiki's "main-world night light") is a 20w14 clock override
 *       26.3 cannot express without a custom timeline; the port keeps the normal day cycle, which is
 *       the same limitation listed for G20/G21/G26.</li>
 *   <li><b>Biome</b>: fixed {@code minecraft:the_void} ({@code a(Biomes.THE_VOID)}), hence
 *       {@link #usesGeneratedBiomes()} is {@code false}.</li>
 *   <li><b>Spawn</b>: on the walkway at {@code (8, 129, 14)} with a 3×3 smooth-quartz platform under
 *       it — the annulus lives at {@code 6 <= r <= 9} around {@code (8, 128, 8)}, so the arrival is a
 *       real quartz block of the walkway instead of the void inside the ring.</li>
 * </ul>
 *
 * <p><b>Note blocks:</b> the original made note blocks play without a supporting block by patching
 * vanilla {@code NoteBlock}; this port does not patch vanilla note blocks, so a spiral note block only
 * plays when powered or clicked. The self-playing layer of G26 {@code notes} is ported separately
 * ({@code G26NoteTicker}). See {@link G24GalleryGenerator} for the detail.
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g24.G24Dimension}.
 */
public final class G24Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 0.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 0.0F;

    /** The arrival column: on the walkway ring, inside chunk {@code (0, 0)}. */
    public static final int SPAWN_X = 8;
    public static final int SPAWN_Z = 14;

    private static final G24Dimension INSTANCE = new G24Dimension();

    private G24Dimension() {}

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
    public static G24Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G24;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G24);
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
        G24GalleryGenerator.register();
        // The original passes a(Biomes.THE_VOID).
        Registry<Biome> biomes = server.registryAccess().lookupOrThrow(Registries.BIOME);
        return new G24GalleryGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)));
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(SPAWN_X, G24DnaSpiral.SPAWN_Y, SPAWN_Z);
    }

    /** The walkway is one block thin: a 3×3 quartz platform makes the arrival safe and matches it. */
    @Override
    public boolean platformAtSpawn() {
        return true;
    }

    @Override
    public BlockState platformBlock() {
        return Blocks.SMOOTH_QUARTZ.defaultBlockState();
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
