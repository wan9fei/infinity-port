package net.jhjack.infinity.world.special.g39;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G39} — {@code /warp zones} (id {@link SpecialDimensionIds#G39}).
 *
 * <p>A {@code NormalDimension}: ordinary overworld terrain with invisible {@code infinity:zone}
 * regions scattered over the surface ({@link G39ZonesPass}). The zone block itself (Poison IV +
 * Blindness II, invisible, no collision) is the M6c {@code infinity:zone} block; this class only
 * places it.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — the zone volumes follow genuine
 *       overworld surfaces.</li>
 *   <li><b>Pass</b>: {@link G39ZonesPass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration}.</li>
 *   <li><b>Noise seed</b>: the 20w14 generator seeds its {@code PerlinSimplexNoise} with
 *       {@code level.getSeed()}. 26.3's {@code ServerLevel#getSeed()} returns the <b>world generation
 *       seed</b> ({@code server.getWorldGenSettings().options().seed()}; the per-dimension
 *       {@code spec.generatorSeed()} only seeds the level's biome manager), so the field is built once
 *       from that seed in {@link #createGenerator}; {@link #decorate} also accepts the level's own seed
 *       as a lazy fallback if the generator was built elsewhere.</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false}; vanilla multi-noise biomes.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType}.</li>
 *   <li><b>Spawn</b>: the generic {@code SpawnFinder} arrival. Zones do not collide, so the player
 *       lands on the terrain below them — possibly inside one, which is the dimension working as
 *       intended.</li>
 * </ul>
 */
public final class G39Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light (the overworld's). */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G39Dimension INSTANCE = new G39Dimension();

    /**
     * The six-octave field of the current level. Immutable once built; written once by
     * {@link #createGenerator} (or lazily by {@link #decorate} from the level seed) and only read
     * afterwards, so chunk-generation threads share an immutable object.
     */
    private volatile G39ZoneField zoneField;

    private G39Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static G39Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G39;
    }

    @Override
    public String name() {
        return "zones";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The field is seeded with the level seed, i.e. the world generation seed (see the class
        // comment); ServerLevel#getSeed() returns exactly this value.
        this.zoneField = new G39ZoneField(server.getWorldGenSettings().options().seed());
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G39ZoneField field = zoneField;
        if (field == null) {
            // Defensive: the level's own seed is the same value createGenerator used.
            field = new G39ZoneField(level.getSeed());
            zoneField = field;
        }
        G39ZonesPass.apply(level, chunk, field);
    }

    /** The noise field of the current level (tests / diagnostics). */
    G39ZoneField field() {
        return zoneField;
    }
}
