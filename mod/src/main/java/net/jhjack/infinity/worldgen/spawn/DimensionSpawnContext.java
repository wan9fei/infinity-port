package net.jhjack.infinity.worldgen.spawn;

import java.util.Locale;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;

/**
 * The <b>dimension context</b> of one random {@code infinity:dim_<id>} for the M41-B4 spawn
 * supplement: which generator family the dimension has, what its sea is made of and where the
 * world bottom / sea level are.
 *
 * <h2>Why this is a pure class</h2>
 *
 * <p>The context is derived only from the {@link DimensionSpec}/{@link GeneratorSpec} number
 * streams (no Minecraft registry, no world object), so the whole decision is unit-testable on a
 * bare JVM and, more importantly, <b>deterministic per dimension id</b>: the same id always yields
 * the same context on client and server, across sessions and restarts.
 *
 * <h2>Two ways to obtain a context</h2>
 *
 * <ul>
 *   <li>{@link #forId(int)} — the pre-plan approximation: the spec's own generator type and liquid
 *       draw (the legacy {@code InfinityChunkGenerator} values). It is what the M41-B4 diagnosis
 *       and the unit tests replay.</li>
 *   <li>{@code DimensionSpawnFactory#context(int, int, NoiseGeneratorSettings)} — the runtime
 *       value, taken from the <b>actually built</b> {@code NoiseGeneratorSettings} (default fluid,
 *       sea level, noise min Y) and the persisted plan's generator type. The plan can override the
 *       spec (weighted kinds, void/flat/packed, lush water, amplified), so the runtime context is
 *       the authority; {@link RandomWorldPlan} installs it on the generator.</li>
 * </ul>
 *
 * <h2>The fluid rule</h2>
 *
 * <p>26.3's {@code NoiseBasedChunkGenerator} fluid picker fills {@code y < seaLevel} with the
 * settings' {@code defaultFluid} (and {@code y < min(-54, seaLevel)} with lava regardless), and a
 * fluid layer only exists when {@code seaLevel > minY}. On top of that, a layer shallower than
 * {@link DimensionSpawnTuning#minSeaDepth()} is not a "water body" in the gameplay sense: the noodle
 * (sea level -55, noise bottom -64) and line/plane (sea level -64) presets only have a technical
 * 9/0-layer bottom sea that no player body and no fish band can use. That is the "no water, skip
 * explainably" rule of the M41-B4 brief.
 *
 * @param dimensionId  the 20w14 dimension id ({@code infinity:dim_<dimensionId>})
 * @param generatorType the <b>plan</b> generator family (0 surface / 1 caves / 2 floating)
 * @param fluid        what the terrain's default fluid is
 * @param seaLevel     the noise settings sea level ({@code FluidStatus} level)
 * @param minY         the noise settings {@code min_y}
 */
public record DimensionSpawnContext(
        int dimensionId,
        int generatorType,
        Fluid fluid,
        int seaLevel,
        int minY) {

    /** The three possible terrain fluid outcomes of a random dimension. */
    public enum Fluid {
        /** The sea is water: fish/drowned are physically placeable ({@code IN_WATER}). */
        WATER,
        /** The sea is lava: striders are physically placeable ({@code IN_LAVA}). */
        LAVA,
        /** Air, a solid "liquid" (the 1/5 20w14 branch) or a void/flat/packed/pumpless preset. */
        NONE
    }

    /** {@code sea_level} of the vanilla nether ({@code minecraft:nether}) noise settings. */
    public static final int NETHER_SEA_LEVEL = 32;
    /** {@code min_y} of the overworld-shaped dimension type used by surface/caves plans. */
    public static final int OVERWORLD_MIN_Y = -64;

    public DimensionSpawnContext {
        if (fluid == null) {
            throw new IllegalArgumentException("fluid must not be null");
        }
        if (generatorType < 0 || generatorType > 2) {
            throw new IllegalArgumentException("generatorType outside 0..2: " + generatorType);
        }
        if (seaLevel < minY) {
            // A sea below the world bottom cannot hold fluid; normalise instead of carrying a
            // negative "depth" through the decisions.
            seaLevel = minY;
        }
    }

    /** The context of a random dimension, from already-resolved values (runtime path). */
    public static DimensionSpawnContext of(int dimensionId, int generatorType, Fluid fluid,
                                           int seaLevel, int minY) {
        return new DimensionSpawnContext(dimensionId, generatorType, fluid, seaLevel, minY);
    }

    /**
     * The spec-derived context of {@code dimensionId}: generator type and sea liquid from the same
     * number streams the legacy {@code InfinityChunkGenerator} used.
     *
     * <p>This deliberately ignores the persisted plan, so it does <b>not</b> know about a weighted
     * kind, void/flat/packed, a lush water override or an amplified preset. Use it for the
     * diagnosis, for tests and for {@code -Dinfinity.generator.legacy=true}; the live server uses
     * the settings-derived context installed by {@link RandomWorldPlan}.
     *
     * <p>Pure: no registry, no config file, no RNG besides the two seeded {@link java.util.Random}
     * streams. Same id → same value on every JVM.
     */
    public static DimensionSpawnContext forId(int dimensionId) {
        DimensionSpec spec = DimensionSpec.from(dimensionId);
        GeneratorSpec generatorSpec = GeneratorSpec.from(spec);
        int generatorType = spec.generatorType();
        Fluid fluid;
        if (generatorType == DimensionSpec.GENERATOR_FLOATING) {
            // 20w14's TheEndGeneratorSettings never fills a fluid (the End preset's sea level is 0
            // and the active floating presets use -64/0, i.e. no layer above the world bottom), so
            // the liquid draw is irrelevant for a floating dimension.
            fluid = Fluid.NONE;
        } else if (!generatorSpec.liquidIsFluid()) {
            fluid = Fluid.NONE;
        } else {
            fluid = GeneratorSpec.WATER.equals(generatorSpec.liquidBlock()) ? Fluid.WATER : Fluid.LAVA;
        }
        int seaLevel = switch (generatorType) {
            case DimensionSpec.GENERATOR_CAVES -> NETHER_SEA_LEVEL;
            case DimensionSpec.GENERATOR_FLOATING -> 0;
            // The surface generator draws seaLevel = nextInt(128); RandomWorldPlan#clampSeaLevel
            // keeps it in 0..127 for the noise settings, so the pure derivation does the same.
            default -> Math.max(0, Math.min(127, generatorSpec.seaLevel()));
        };
        int minY = generatorType == DimensionSpec.GENERATOR_FLOATING ? 0 : OVERWORLD_MIN_Y;
        return new DimensionSpawnContext(dimensionId, generatorType, fluid, seaLevel, minY);
    }

    /** {@code seaLevel - minY}: the number of layers the default fluid can fill. */
    public int sceneDepth() {
        return seaLevel - minY;
    }

    /**
     * Whether this dimension has a <b>water body</b>: the terrain fluid is water and the sea is deep
     * enough to matter ({@link DimensionSpawnTuning#minSeaDepth()}).
     */
    public boolean hasWaterBody() {
        return fluid == Fluid.WATER && sceneDepth() >= DimensionSpawnTuning.minSeaDepth();
    }

    /** Whether this dimension has a <b>lava sea</b> (strider surface), by the same depth rule. */
    public boolean hasLavaSea() {
        return fluid == Fluid.LAVA && sceneDepth() >= DimensionSpawnTuning.minSeaDepth();
    }

    /** Caves family = 20w14's {@code NetherGeneratorSettings}, i.e. "nether-style terrain". */
    public boolean netherStyle() {
        return generatorType == DimensionSpec.GENERATOR_CAVES;
    }

    /** One diagnostic line: id, family, fluid, sea/min Y, and the two decisions. */
    public String describe() {
        return String.format(Locale.ROOT,
                "dim=%d gen=%d netherStyle=%s fluid=%s sea=%d minY=%d depth=%d waterBody=%s lavaSea=%s",
                dimensionId, generatorType, netherStyle(), fluid, seaLevel, minY, sceneDepth(),
                hasWaterBody(), hasLavaSea());
    }

    @Override
    public String toString() {
        return describe();
    }
}
