package net.jhjack.infinity.world.special.g40;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.HolesPass;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G40} — {@code /warp holes} (id {@link SpecialDimensionIds#G40_HOLES}).
 *
 * <p>The original is a {@code NormalDimension}: the ordinary overworld generator plus an
 * {@code applyBiomeDecoration} override that calls {@code super} and then punches 0–3 air shapes per
 * chunk ({@link HolesPass}). In 26.3:
 *
 * <ul>
 *   <li>{@link #createGenerator} → {@link SpecialDimensionSettings#overworldGenerator}: the
 *       <b>real</b> vanilla overworld generator (multi-noise biomes + {@code minecraft:overworld}
 *       noise settings). The old {@code InfinityChunkGenerator} with {@code holes = true} produced
 *       stone/water ground plus random shapes and was the reason {@code holes} looked like a random
 *       ground/void world instead of the overworld with holes;</li>
 *   <li>{@link #usesGeneratedBiomes()} is {@code false}: the overworld generator carries its own
 *       vanilla biome source, so the id's random {@code _generated} biomes and wrapper structures
 *       are not registered at all;</li>
 *   <li>{@link #createType} → {@link SpecialDimensionSettings#normalType}
 *       ({@code NormalDimension} defaults: ambient light 0, no fixed time, no ceiling, sky light);</li>
 *   <li>{@link #decorate} is the port of the original's {@code applyBiomeDecoration} override. The
 *       {@code ChunkGeneratorDecorationMixin} tail hook runs after vanilla decoration — exactly the
 *       original's {@code super.applyBiomeDecoration(...); hole loop} order — and carves the current
 *       chunk with {@link HolesPass#carve}. Nothing of the hole pass lives in the generator any
 *       more;</li>
 *   <li>default spawn ({@code SpawnFinder}).</li>
 * </ul>
 *
 * <h2>Hole determinism</h2>
 * 1.16's {@code WorldgenRandom.setBaseChunkSeed(chunkX, chunkZ)} uses the chunk coordinates only, so
 * every G40 world of the original had the same holes. {@link #HOLE_SEED} is therefore {@code 0}: the
 * original behaviour, no world salt. {@link HolesPass#carve} draws its own {@code RandomSource} per
 * call and keeps all state local, so the pass is re-entrant and safe on the chunk-generation worker
 * threads.
 *
 * <h2>Known deviations</h2>
 * {@link HolesPass} never carves the bottom-most layer (the original could punch a hole below the
 * world and drop the player into the void); see {@code OVERWORLD-A-REPORT.md}.
 */
public final class G40Dimension implements SpecialDimension {

    /**
     * Salt for {@link HolesPass#carve}: {@code 0} keeps 1.16's "chunk coordinates only" behaviour.
     */
    public static final long HOLE_SEED = 0L;

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G40Dimension INSTANCE = new G40Dimension();

    private G40Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static G40Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G40_HOLES;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.G40_NAME;
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The real overworld generator; `biomeSource` is the framework's fixed-biome placeholder and
        // is deliberately unused (see usesGeneratedBiomes()).
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    /**
     * The original's {@code applyBiomeDecoration} override: vanilla decoration has already run (the
     * mixin injects at TAIL), now punch this chunk's 0–3 holes.
     */
    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        HolesPass.carve(level, chunk, HOLE_SEED);
    }

    /**
     * Diagnostic flag only: the hole pass runs from {@link #decorate}, not from the generator.
     *
     * <p>Kept {@code true} so {@code DimensionManager}'s {@code [create] special level ...} log line
     * still advertises the dimension's gimmick; nothing in the generator path reads it.
     */
    @Override
    public boolean holes() {
        return true;
    }
}
