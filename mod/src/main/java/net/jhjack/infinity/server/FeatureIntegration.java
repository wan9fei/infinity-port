package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.feature.ChorusPlacement;
import net.jhjack.infinity.worldgen.feature.OrePalette;
import net.jhjack.infinity.worldgen.feature.OreTuning;
import net.jhjack.infinity.worldgen.feature.RandomOreFeature;
import net.jhjack.infinity.worldgen.feature.VanillaShapeOreFeature;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * The M37 "random dimension content" integration: host-agnostic ore veins, random fossil overlays and
 * chorus plants on end-stone surfaces.
 *
 * <h2>Why this class is in {@code server} and why it exists at all</h2>
 * The three new passes are not 20w14 palette entries: they are <b>additional</b> placed features that
 * every {@code _generated:<id>} biome gets on top of its 32 random 20w14 features, gated by the
 * {@code InfinityConfig} switches {@code randomDimensionOres}, {@code fossilFloating},
 * {@code fossilRandomOres} and {@code chorusOnEndStone}. The generator assembles a generated biome's
 * settings through the static
 * {@link net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator#settingsFor(Holder,
 * BiomeGenerationSettings, List)}; that method keeps its old value (exactly the 32 random 20w14
 * features) because a lot of tests pin it. The production generator therefore calls this class
 * instead — one line in {@code RandomNoiseChunkGenerator#cachedSettingsGetter}:
 *
 * <pre>
 * biome -&gt; FeatureIntegration.settingsFor(biome, lushDecoration, modern)
 * </pre>
 *
 * <p>{@link #settingsFor(int, BiomeGenerationSettings, BiomeGenerationSettings, List)} is the stable
 * entry point (the "oldBiomeId + vanilla settings + lush decoration + modern list" signature is
 * documented in {@code docs/research/75-random-ores-fossils-chorus.md} §6); the {@code Holder}
 * overload is the convenience form the generator lambda uses and just resolves the generated-biome
 * predicate first.
 *
 * <h2>Where the passes go</h2>
 * <ul>
 *   <li><b>ore veins</b> at {@link GenerationStep.Decoration#UNDERGROUND_ORES}, where vanilla runs its
 *       own ores, so the pass is cut by the same later decoration steps as vanilla ore;</li>
 *   <li><b>chorus plants</b> at {@link GenerationStep.Decoration#VEGETAL_DECORATION}, where vanilla
 *       runs {@code minecraft:chorus_plant} in {@code minecraft:the_end}.</li>
 * </ul>
 * Both lists end with {@code BiomeFilter} (see {@link ChorusPlacement}/{@code OrePalette#orePlacement})
 * and every biome gets its own private {@link PlacedFeature} instances — 26.3's {@code FeatureSorter}
 * keys features by instance identity, so sharing an instance between two biomes could build a
 * cross-biome edge and abort chunk generation ("Feature order cycle found", see
 * {@code docs/research/67-feature-order-cycles.md}).
 *
 * <h2>Fossils</h2>
 * The fossil changes are not a placed feature: {@code TerrainGroupA} (feature index 33) now builds a
 * {@link net.jhjack.infinity.worldgen.feature.PortFossilFeature} with the floating/random-ore flags,
 * so the 20w14 decorator draw still controls position and count. No wiring is needed for that part.
 */
public final class FeatureIntegration {

    /**
     * The step of the random-ore pass: {@link GenerationStep.Decoration#UNDERGROUND_ORES}, where
     * vanilla runs its own ores.
     *
     * <h2>Why the veins are deliberately <i>not</i> protected from the 20w14 features</h2>
     * 20w14's decoration draws a <b>random step</b> per feature out of its eight values
     * ({@code RandomFeatureFactory.STEP_MAP}), and two of its palette entries are "random block"
     * pseudo-ores: index 47 ({@code OreFeature} with {@code AlwaysTrueTest}) and index 66
     * ({@code ScatteredOreFeature} with {@code AlwaysTrueTest}). Both replace <b>any</b> block
     * with a block drawn from the safe palette.
     *
     * <p>When one of them is drawn into {@code UNDERGROUND_DECORATION}, {@code VEGETAL_DECORATION}
     * or {@code TOP_LAYER_MODIFICATION} it therefore runs <i>after</i> this pass and scatters part
     * of the veins into other random blocks again. That is <b>intended</b>: it is exactly 20w14's
     * character, the user confirmed the resulting "real ores, some of which get replaced by other
     * random blocks" behaviour on 2026-11-23, and moving this pass to a later step would silence
     * one of the original's two ore behaviours. The host rule of
     * {@code worldgen/feature/RandomOreFeature} also means the random block that lands on a vein is
     * an ordinary placed block, not a hole.
     */
    public static final GenerationStep.Decoration ORE_STEP =
            GenerationStep.Decoration.UNDERGROUND_ORES;

    /** The step of the chorus pass, for diagnostics/tests. */
    public static final GenerationStep.Decoration CHORUS_STEP =
            GenerationStep.Decoration.VEGETAL_DECORATION;

    /** Logged once per JVM so the effective switches are visible in every-level startup log. */
    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private FeatureIntegration() {}

    // ---------------------------------------------------------------------------------------
    // The extras of one generated biome
    // ---------------------------------------------------------------------------------------

    /**
     * The configured extra placed features, with fresh instances on every call.
     *
     * <p>Fresh instances are required: the same {@link PlacedFeature} object in two biomes of one
     * dimension is a {@code FeatureSorter} node shared by both, and a different relative order then
     * aborts chunk generation. The caller adds a private copy anyway
     * ({@code RandomFeatureFactory#addExtraFeatures}), so the pair of safeguards is intentional.
     */
    public static List<RandomFeatureFactory.Extra> extras() {
        boolean ores = InfinityConfig.randomDimensionOres();
        boolean chorus = InfinityConfig.chorusOnEndStone();
        OreTuning.VeinModel model = OreTuning.veinModel();
        if (LOGGED.compareAndSet(false, true)) {
            InfinityMod.LOGGER.info("[feature-integration] random-dimension ore veins {} "
                            + "(model={}, host-agnostic, random block per pool), chorus on end stone {}",
                    ores ? "enabled" : "disabled", model.id(), chorus ? "enabled" : "disabled");
        }
        return extras(ores, chorus);
    }

    /**
     * The extra placed features for the explicit switches (used by {@link #extras()} and by tests, so
     * a unit test never depends on the config file).
     *
     * <p>The ore pass is the vanilla-shaped {@link VanillaShapeOreFeature} unless
     * {@code ore.veinModel=legacy}, which restores the pre-change squashed sphere
     * ({@link RandomOreFeature}). Both are freshly instantiated on every call: 26.3's
     * {@code FeatureSorter} keys placed features by instance identity, so two biomes must never share
     * a {@link PlacedFeature} (and the model/config is resolved per call, which keeps a refreshed
     * config observable at the next level construction instead of being frozen at class load).
     *
     * @param ores   {@code randomDimensionOres}
     * @param chorus {@code chorusOnEndStone}
     * @return at most two unique, freshly built extras
     */
    public static List<RandomFeatureFactory.Extra> extras(boolean ores, boolean chorus) {
        List<RandomFeatureFactory.Extra> extras = new ArrayList<>(2);
        if (ores) {
            extras.add(new RandomFeatureFactory.Extra(ORE_STEP,
                    new PlacedFeature(Holder.direct(oreFeature()),
                            OrePalette.orePlacement())));
        }
        if (chorus) {
            extras.add(new RandomFeatureFactory.Extra(CHORUS_STEP,
                    new PlacedFeature(Holder.direct(new net.minecraft.world.level.levelgen.feature
                            .ChorusPlantFeature()), ChorusPlacement.chorusPlacement())));
        }
        return List.copyOf(extras);
    }

    /**
     * The ore feature the configured {@code ore.veinModel} selects:
     * {@link VanillaShapeOreFeature} (vanilla {@code OreFeature} geometry, random pool replacement)
     * by default, {@link RandomOreFeature} for the documented {@code legacy} fallback.
     */
    public static Feature oreFeature() {
        return OreTuning.veinModel() == OreTuning.VeinModel.LEGACY
                ? RandomOreFeature.STANDARD
                : VanillaShapeOreFeature.fromTuning();
    }

    // ---------------------------------------------------------------------------------------
    // The production settings entry points
    // ---------------------------------------------------------------------------------------

    /**
     * The settings of one generated biome including the M37 extras.
     *
     * <p>Stable wiring signature (see the class javadoc): the chunk generator replaces its
     * {@code RandomFeatureFactory.settingsFor(oldBiomeId, vanilla, lushDecoration, modern)} call with
     * this one. Behaviour is the old call plus the configured extras at their steps; the 32 random
     * 20w14 features are untouched and stay last in their own steps.
     *
     * @param oldBiomeId     {@code DimensionSpec#biomeIds} entry, i.e. a 1.16 biome id
     * @param vanilla        the settings the resolved 26.3 biome already carries
     * @param lushDecoration {@code minecraft:plains}' settings for a lush dimension, else {@code null}
     * @param modern         the resolved 26.3 placed features ({@code ModernFeatures}), may be null
     */
    public static BiomeGenerationSettings settingsFor(int oldBiomeId,
                                                      BiomeGenerationSettings vanilla,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      List<Holder<PlacedFeature>> modern) {
        BiomeGenerationSettings merged = RandomFeatureFactory.settingsFor(oldBiomeId, vanilla,
                lushDecoration, modern, InfinityConfig.featurePoolAll(), extras());
        if (TRACE.compareAndSet(false, true)) {
            int features = 0;
            for (var step : merged.features()) {
                features += step.size();
            }
            InfinityMod.LOGGER.info("[feature-integration] first generated biome {}: {} placed "
                            + "feature(s) across {} step(s); steps used by the M37 passes: {}={} {}={}",
                    oldBiomeId, features, merged.features().size(),
                    ORE_STEP, merged.features().get(ORE_STEP.ordinal()).size(),
                    CHORUS_STEP, merged.features().get(CHORUS_STEP.ordinal()).size());
        }
        return merged;
    }

    /** Logged once per JVM by the trace line above. */
    private static final AtomicBoolean TRACE = new AtomicBoolean();

    /**
     * The merge with the two content switches made explicit, so a unit test can pin them without
     * touching the memoised configuration.
     *
     * <p>This is the <b>same</b> call the production path makes; it only skips
     * {@link InfinityConfig} so a test never depends on the config file. If this method's feature
     * counts are right, the live behaviour is right.
     *
     * @param ores   {@code randomDimensionOres}
     * @param chorus {@code chorusOnEndStone}
     */
    public static BiomeGenerationSettings withExtras(int oldBiomeId,
                                                     BiomeGenerationSettings vanilla,
                                                     @Nullable BiomeGenerationSettings lushDecoration,
                                                     List<Holder<PlacedFeature>> modern,
                                                     boolean ores, boolean chorus) {
        return RandomFeatureFactory.settingsFor(oldBiomeId, vanilla, lushDecoration,
                modern == null ? List.of() : modern, InfinityConfig.featurePoolAll(),
                extras(ores, chorus));
    }

    /** {@link #withExtras} with the two documented defaults ({@code true}/{@code true}). */
    public static BiomeGenerationSettings withExtras(int oldBiomeId,
                                                     BiomeGenerationSettings vanilla,
                                                     @Nullable BiomeGenerationSettings lushDecoration,
                                                     List<Holder<PlacedFeature>> modern) {
        return withExtras(oldBiomeId, vanilla, lushDecoration, modern, true, true);
    }

    /**
     * The same entry point for a biome holder: a {@code _generated:<id>} biome gets the old 20w14
     * decoration plus the configured extras, every other biome keeps its own settings object
     * untouched. This is the exact predicate
     * {@code RandomNoiseChunkGenerator.settingsFor(Holder, BiomeGenerationSettings, List)} uses
     * ({@link RandomBiomeRegistry#isGenerated} / {@link RandomBiomeRegistry#parseOldId}); it exists so
     * the generator's lambda needs only one call.
     */
    public static BiomeGenerationSettings settingsFor(Holder<Biome> biome,
                                                      @Nullable BiomeGenerationSettings lushDecoration,
                                                      @Nullable List<Holder<PlacedFeature>> modern) {
        BiomeGenerationSettings vanilla = biome.value().getGenerationSettings();
        Optional<Identifier> key = biome.unwrapKey().map(holderKey -> holderKey.identifier());
        if (key.isEmpty() || !RandomBiomeRegistry.isGenerated(key.get())) {
            return vanilla;
        }
        int oldId = RandomBiomeRegistry.parseOldId(key.get());
        if (oldId == RandomBiomeRegistry.UNKNOWN_OLD_ID) {
            return vanilla;
        }
        return settingsFor(oldId, vanilla, lushDecoration, modern == null ? List.of() : modern);
    }
}
