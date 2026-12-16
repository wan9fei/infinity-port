package net.jhjack.infinity.worldgen.random;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.op.FindTopSurfaceFunction;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jspecify.annotations.Nullable;

/**
 * Builds the 26.3 {@link NoiseGeneratorSettings} of a noodle dimension in pure code.
 *
 * <h2>Why code and not a data pack JSON</h2>
 * The 26.3 noodle pack ({@code noodle-26.3-classic.zip}) is a plain {@code noise_settings} JSON, so
 * "put the same JSON in {@code data/infinity/worldgen/noise_settings/noodle.json} and look it up in
 * the runtime registry" is the obvious integration. It was prototyped and dropped for three
 * concrete reasons:
 *
 * <ol>
 *   <li><b>Build height and upper bound must be clamped for every load.</b> The pack is 512 blocks
 *       high with {@code find_top_surface.upper_bound = 448}; this port needs {@code -64/384} and
 *       {@code upper_bound = 320}. Deriving the graph in code makes those values a compile-time
 *       constant; a JSON file could be edited (or a data pack could override the same key) and drift
 *       away from the dimension type shape.</li>
 *   <li><b>No hidden dependency on mod data-pack loading.</b> Fabric mods do load their
 *       {@code data/} directory as a data pack (the {@code /function infinity:review/*} functions
 *       prove it), but the worldgen dynamic registries are a separate load step and a broken/edited
 *       entry would make <i>level creation</i> fail at run time. Pure code always succeeds and needs
 *       no registry entry at all.</li>
 *   <li><b>Clamp semantics are explicit.</b> {@code NoiseSettings#guardY} only rejects
 *       {@code height % 16 != 0} and a box above {@code MAX_Y + 1}; it does not care that the
 *       dimension type is 384 high. Passing the numbers directly removes the class of bug where two
 *       numbers (dimension type and noise box) disagree.</li>
 * </ol>
 *
 * <p>The graph itself is the data pack's, node for node (the 26.3 JSON is the source of truth and
 * the pack was validated block-by-block on a real 26.3 server):
 *
 * <pre>
 * razor = range_choice( add(square(noise(ore_vein_a, 1, 1)), square(noise(ore_vein_b, 1, 1)),
 *                       0.0, 0.02 → constant(1), constant(0))
 * chunk_surface_level = interpolated(
 *     find_top_surface(razor, upper=320, lower=-64, cell_height=8), xz=16, y=1)
 * router = (overworld temperature, vegetation, continents, erosion, depth, ridges,
 *           chunk_surface_level, razor)
 * settings = NoiseGeneratorSettings(NoiseSettings(-64, 384), stone, water, router,
 *     material_rule = minecraft:overworld, spawn_target = overworld's,
 *     sea_level = -55, aquifers = empty, legacy_random_source = false, debug = empty)
 * </pre>
 *
 * <p>Everything that is a <i>reference</i> in the pack is taken from the live registry here as well:
 * the six climate functions and the {@code minecraft:overworld} material rule come from the
 * server's own {@code minecraft:overworld} preset (so data packs that change the overworld preset
 * are honoured), and the two ore-vein noises come from {@code Registries.NOISE}. Only the noodle
 * razor and the surface sampler are new nodes.
 *
 * <h2>What stays data pack semantics and what was deliberately changed</h2>
 * <ul>
 *   <li>kept: {@code default_block = stone}, {@code default_fluid = water}, {@code sea_level = -55},
 *       no aquifers, the overworld's climate router and spawn targets;</li>
 *   <li>changed for this port: {@code noise = (-64, 384)} instead of {@code (-64, 512)} and
 *       {@code find_top_surface.upper_bound = 320} instead of {@code 448} (the random dimension
 *       type is the overworld shape, see {@code NoodleDimensions.MIN_Y/HEIGHT}).</li>
 *   <li><b>M40 (user item 2)</b>: the material rule is now a parameter. The no-argument
 *       {@link #settings(RegistryAccess)} still uses the pack's {@code minecraft:overworld} rule
 *       (the historical look, and the A/B path of {@code noodle.randomSurface=false}); a random
 *       noodle dimension passes its own per-biome {@code RandomSurfaceRules} rule instead, so the
 *       surface block is drawn per biome from 20w14's {@code SAFE_BLOCKS} pool rather than always
 *       being {@code grass_block} over {@code dirt}/{@code stone}. See
 *       {@code docs/research/98-m40-noodle-surface.md}.</li>
 * </ul>
 */
public final class NoodleNoise {

    private NoodleNoise() {}

    /**
     * The noodle {@link NoiseGeneratorSettings} for a live server, with the pack's fixed
     * {@code minecraft:overworld} material rule.
     *
     * <p>This is the historical (pre-M40) look and the {@code noodle.randomSurface=false} A/B path.
     * A random noodle dimension (the M40 default) uses {@link #settings(RegistryAccess, Holder)}
     * with its per-biome random rule instead.
     *
     * @param registries {@code server.registryAccess()} with the worldgen registries loaded
     */
    public static NoiseGeneratorSettings settings(RegistryAccess registries) {
        return settings(registries, null);
    }

    /**
     * The noodle {@link NoiseGeneratorSettings} with an explicit material rule (M40).
     *
     * <p>The returned object owns the density graph (direct objects, no registry entries); the
     * caller wraps it in a {@code Holder.direct(…)} exactly like {@code RandomWorldPlan} does for
     * every other random dimension.
     *
     * @param registries    {@code server.registryAccess()} with the worldgen registries loaded
     * @param materialRule  the per-biome random rule of this noodle dimension, or {@code null} to
     *                      keep the pack's {@code minecraft:overworld} rule (the pre-M40 look, used
     *                      by old persisted plans and by {@code noodle.randomSurface=false})
     */
    public static NoiseGeneratorSettings settings(RegistryAccess registries,
                                                  @Nullable Holder<MaterialRule> materialRule) {
        return settings(registries, Blocks.STONE.defaultBlockState(), materialRule);
    }

    /**
     * The noodle {@link NoiseGeneratorSettings} with an explicit default body block and material
     * rule.
     *
     * @param registries    {@code server.registryAccess()} with the worldgen registries loaded
     * @param defaultBlock  the body block used where no surface rule applies (falls back to stone
     *                      when {@code null})
     * @param materialRule  the per-biome random rule of this noodle dimension, or {@code null} to
     *                      keep the pack's {@code minecraft:overworld} rule
     */
    public static NoiseGeneratorSettings settings(RegistryAccess registries,
                                                  @Nullable BlockState defaultBlock,
                                                  @Nullable Holder<MaterialRule> materialRule) {
        NoiseGeneratorSettings overworld = overworld(registries);
        DensityFunction razor = razor(registries);
        NoiseRouter router = new NoiseRouter(
                overworld.noiseRouter().temperature(),
                overworld.noiseRouter().vegetation(),
                overworld.noiseRouter().continents(),
                overworld.noiseRouter().erosion(),
                overworld.noiseRouter().depth(),
                overworld.noiseRouter().ridges(),
                chunkSurfaceLevel(razor),
                razor);
        BlockState resolvedDefault = defaultBlock != null
                ? defaultBlock
                : Blocks.STONE.defaultBlockState();
        return new NoiseGeneratorSettings(
                new NoiseSettings(NoodleDimensions.MIN_Y, NoodleDimensions.HEIGHT),
                resolvedDefault,
                Blocks.WATER.defaultBlockState(),
                router,
                // The pack's "material_rule": "minecraft:overworld". M40: a random noodle dimension
                // replaces it with the same per-biome rule every other random dimension uses; the
                // no-argument overload (and a plan recorded before M40) keeps the pack's rule, which
                // is the overworld-style grass/dirt/stone surface the pack shipped.
                materialRule != null ? materialRule : overworld.materialRule(),
                // The pack ships the overworld's two spawn targets verbatim.
                overworld.spawnTarget(),
                NoodleDimensions.SEA_LEVEL,
                false,                                  // disable_mob_generation
                Optional.empty(),                       // no aquifers (the pack disabled them)
                false,                                  // legacy_random_source
                NoiseGeneratorSettings.DebugFunctions.EMPTY);
    }

    /**
     * The live {@code minecraft:overworld} material rule (the vanilla biome rule a random noodle
     * surface keeps for its vanilla-keyed biomes, and the pre-M40 default rule).
     */
    public static Holder<MaterialRule> overworldMaterialRule(RegistryAccess registries) {
        return overworld(registries).materialRule();
    }

    /** The live {@code minecraft:overworld} preset (material rule, climate functions, spawn targets). */
    private static NoiseGeneratorSettings overworld(RegistryAccess registries) {
        return registries.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
    }

    /**
     * The noodle razor: {@code range_choice(square(veinA) + square(veinB), 0 .. 0.02 → 1, else 0)}.
     *
     * <p>{@code ore_vein_a}/{@code ore_vein_b} are the vanilla 26.3 noise parameter entries the
     * data pack references; sampled at scale 1/1 exactly like the pack (the vanilla ore-vein graph
     * samples them at 4/4). The result is 1 inside the noodles and 0 outside, which the disabled
     * aquifer turns into stone and air (below {@code sea_level} the global fluid rule yields
     * water/lava, exactly as the pack did).
     */
    private static DensityFunction razor(RegistryAccess registries) {
        Registry<NormalNoise> noises = registries.lookupOrThrow(Registries.NOISE);
        DensityFunction veinA = DensityFunctions.noise(noises.getOrThrow(Noises.ORE_VEIN_A), 1.0D, 1.0D);
        DensityFunction veinB = DensityFunctions.noise(noises.getOrThrow(Noises.ORE_VEIN_B), 1.0D, 1.0D);
        DensityFunction input = DensityFunctions.add(
                DensityFunctions.square(veinA), DensityFunctions.square(veinB));
        return DensityFunctions.rangeChoice(input,
                0.0F, 0.02F,
                DensityFunctions.constant(1.0F),
                DensityFunctions.zero());
    }

    /**
     * The pack's {@code chunk_surface_level}: the top noodle ribbon of a column, sampled in 8-block
     * steps and interpolated over 16-block columns with no vertical interpolation.
     *
     * <p>The {@code upper_bound} is the 26.3 JSON's {@code 448.0} clamped to this port's world top
     * ({@code NoodleDimensions.MAX_Y} = 320). {@code FindTopSurfaceFunction} takes the bound as a
     * density function (the JSON number decodes to {@code constant(448.0)}), so this is still the
     * same node.
     */
    private static DensityFunction chunkSurfaceLevel(DensityFunction razor) {
        DensityFunction topSurface = new FindTopSurfaceFunction(
                razor,
                DensityFunctions.constant(NoodleDimensions.SURFACE_UPPER_BOUND),
                NoodleDimensions.MIN_Y,
                NoodleDimensions.SURFACE_CELL_HEIGHT);
        return DensityFunctions.interpolated(topSurface,
                NoodleDimensions.SURFACE_CELL_XZ, NoodleDimensions.SURFACE_CELL_Y);
    }
}
