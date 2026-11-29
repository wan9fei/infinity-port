package net.jhjack.infinity.worldgen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * M42-B: removes the hard-coded deep lava sea from the random dimensions.
 *
 * <h2>The 26.3 behaviour this replaces</h2>
 *
 * <p>{@code NoiseBasedChunkGenerator} builds its global fluid picker once per generator
 * ({@code world/level/levelgen/NoiseBasedChunkGenerator.java:76},
 * {@code this.globalFluidPicker = Suppliers.memoize(() -> createFluidPicker(settings.value()))};
 * {@code createFluidPicker} at lines 79-91):
 *
 * <pre>
 * Aquifer.FluidStatus lavaStatus = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
 * int seaLevel = settings.seaLevel();
 * Aquifer.FluidStatus seaStatus  = new Aquifer.FluidStatus(seaLevel, settings.defaultFluid());
 * ...
 * return (x, y, z) -&gt; SharedConstants.DEBUG_DISABLE_FLUID_GENERATION ? emptyStatus
 *        : y &lt; Math.min(-54, seaLevel) ? lavaStatus : seaStatus;
 * </pre>
 *
 * <p>{@code Aquifer.FluidStatus#at(blockY)} returns {@code blockY < fluidLevel ? fluidType : AIR}
 * ({@code world/level/levelgen/Aquifer.java:81-85}), so <b>every noise dimension</b> (the vanilla
 * overworld included) has lava for {@code y < min(-54, seaLevel)}. For a random 20w14 dimension whose
 * {@code defaultFluid} is water (a lush dimension, or a non-lush dimension that drew water) and whose
 * sea level is above {@code -54}, the picker lets water fill down to {@code y = -54} <b>directly on top
 * of a full lava layer at {@code y = -55}</b>. That is a dimension-wide water-over-lava plane: the
 * {@code neLiquidBlock#shouldSpreadLiquid} / {@code FlowingFluid#spreadTo} obsidian conversion then
 * cascades through {@code CollectingNeighborUpdater} and synchronously loads chunks
 * ({@code ServerLevel#updateNeighborsAt} -&gt; {@code Level#getBlockState} -&gt; {@code getChunk}),
 * which is the single-tick 120 s watchdog from the fourth playtest
 * ({@code run/m42/remote/crash-2026-11-26_00.53.32-server.txt}, skipped positions
 * {@code y=-55} in {@code run/m42/remote/latest.log}).
 *
 * <h2>The replacement</h2>
 *
 * <p>For a <b>registered</b> random-dimension {@link NoiseGeneratorSettings} whose default fluid is
 * not lava the picker simply returns {@code seaStatus} for every {@code (x, y, z)}: the dimension's
 * default fluid fills to the world bottom (20w14 semantics; {@code defaultFluid} may be a fluid, a
 * solid block or air - it is still never lava), and no hard-coded lava sea exists. This is exactly
 * equivalent to the vanilla expression above for {@code defaultFluid != lava}:
 * <ul>
 *   <li>for {@code y < min(-54, seaLevel)} the vanilla branch returns {@code lavaStatus}, and our
 *       branch returns {@code seaStatus}; {@code at(y)} of {@code seaStatus} is the default fluid
 *       because {@code y < seaLevel} holds for every such {@code y};</li>
 *   <li>for {@code y >= min(-54, seaLevel)} the vanilla branch already returns {@code seaStatus}.</li>
 * </ul>
 * The per-block hot path is therefore one boolean read plus one field read - cheaper than the
 * {@code Math.min} + comparison it replaces. The decision is taken <b>once</b> per generator, when
 * {@code createFluidPicker} first runs (the picker itself is memoized in the vanilla generator), so
 * no map lookup, config parse or block-state comparison happens per block.
 *
 * <p>A <b>lava</b> default fluid ({@code settings.defaultFluid().is(Blocks.LAVA)}) keeps the vanilla
 * picker untouched: a lava-liquid dimension keeps its lava sea, and a lava sea can never produce the
 * water-over-lava plane this class removes. An <b>unregistered</b> settings - every vanilla
 * {@code NoiseGeneratorSettings} preset (overworld, nether, end, floating islands, ...) used by the
 * hand-coded G dimensions, the relay team levels and {@code TestDimensions} - is never wrapped, so
 * those levels keep 26.3 behaviour bit for bit.
 *
 * <h2>Registration and the debug switch</h2>
 *
 * <p>Registration is by <b>object identity</b> ({@link IdentityHashMap}): {@link #register} is called
 * by {@code RandomWorldPlan} on the exact {@link NoiseGeneratorSettings} object it just built for a
 * random {@code infinity:dim_<id>} dimension, and the mixin asks about the same object instance later.
 * An identity map (not {@code equals}) is the point: two settings with equal record content are still
 * different dimensions/presets and must be decided separately.
 *
 * <p>The config key {@code worldgen.deepLavaSea} (default {@code false}, i.e. the fix is <b>on</b>)
 * restores the 26.3 deep lava sea for an A/B run of the crash; it is debug only. The resolution order
 * is the same as {@code InfinityConfig}: system property
 * {@code -Dinfinity.worldgen.deepLavaSea} first, then
 * {@code <game-dir>/config/infinity.properties}, then the default. This key lives here instead of
 * {@code InfinityConfig} because M42-B's write scope only covers the worldgen/mixin/test files; it
 * can be moved into {@code InfinityConfig} later without changing any caller.
 *
 * <h2>What this does <i>not</i> cover</h2>
 *
 * <p>The noise-based aquifers of a terrain-shaped random dimension ({@code preset=overworld}/
 * {@code amplified}) can still generate their own deep lava lakes ({@code Aquifer#computeFluidType},
 * lines 556-571) - exactly the ones the vanilla overworld generates. Those are guarded by the
 * vanilla aquifer barrier rule ({@code Aquifer#calculatePressure} returns its maximum barrier for a
 * water/lava status pair) and no longer receive the forced water tick of
 * {@code Aquifer#computeSubstance} line 302 (that branch only fires when the <b>global</b> picker is
 * lava, which no longer happens in a registered dimension), so they are the same bounded,
 * vanilla-stable contact class - not the dimension-wide plane this class targets.
 */
public final class DeepLavaSeas {

    /** Config key (see the class javadoc); default {@code false} = the fix is active. */
    public static final String KEY = "worldgen.deepLavaSea";

    /** Full system property name: {@code -Dinfinity.worldgen.deepLavaSea=true} restores 26.3. */
    public static final String PROPERTY = "infinity." + KEY;

    /**
     * The hard-coded lava level of {@code NoiseBasedChunkGenerator#createFluidPicker}
     * ({@code new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState())}): one block below it is
     * the first lava layer.
     */
    public static final int VANILLA_LAVA_LEVEL = -54;

    /** Name used for the one config log line and for warnings. */
    private static final Logger LOGGER = LoggerFactory.getLogger("infinity");

    /**
     * The exact {@link NoiseGeneratorSettings} objects of the random dimensions, by identity.
     *
     * <p>Synchronised because the dimension is built on the server thread while the picker can be
     * created on a chunk-generation worker thread; the map is consulted once per generator, never
     * per block. Entries are one small object reference per built dimension (a session visits dozens
     * to hundreds), so the map is not bounded.
     */
    private static final Map<NoiseGeneratorSettings, Boolean> REGISTERED =
            Collections.synchronizedMap(new IdentityHashMap<>());

    /** Memoised {@code worldgen.deepLavaSea}; {@code null} = not resolved yet. */
    private static @Nullable Boolean deepLavaSea;

    private DeepLavaSeas() {}

    // ---------------------------------------------------------------------------------------
    // Registration
    // ---------------------------------------------------------------------------------------

    /** Marks one random-dimension settings object as "no hard-coded deep lava sea". */
    public static void register(NoiseGeneratorSettings settings) {
        REGISTERED.put(Objects.requireNonNull(settings, "settings"), Boolean.TRUE);
    }

    /**
     * Registers the settings of one random dimension unless the debug switch
     * {@code worldgen.deepLavaSea} asks for the 26.3 behaviour.
     *
     * <p>This is the only call {@code RandomWorldPlan} makes; it resolves the config once per JVM
     * (memoised), i.e. on the first dimension build, never on a hot path.
     */
    public static void registerRandomDimension(NoiseGeneratorSettings settings) {
        if (!deepLavaSeaEnabled()) {
            register(settings);
        }
    }

    /** Whether this settings object was registered for the deep-lava-sea replacement. */
    public static boolean isRegistered(@Nullable NoiseGeneratorSettings settings) {
        return settings != null && REGISTERED.containsKey(settings);
    }

    // ---------------------------------------------------------------------------------------
    // The picker decision
    // ---------------------------------------------------------------------------------------

    /**
     * Wraps the vanilla picker of one generator, or returns {@code vanilla} unchanged.
     *
     * <p>Called from {@code NoiseFluidPickerMixin} at the return of
     * {@code NoiseBasedChunkGenerator#createFluidPicker}, i.e. once per generator instance.
     *
     * @param settings the settings object the generator was built from (never {@code null})
     * @param vanilla  the picker 26.3 built; returned as-is unless this class replaces it
     * @return the picker the generator must use
     */
    public static Aquifer.FluidPicker wrap(NoiseGeneratorSettings settings,
                                           Aquifer.FluidPicker vanilla) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(vanilla, "vanilla");
        if (!isRegistered(settings)) {
            return vanilla;
        }
        BlockState fluid = settings.defaultFluid();
        if (fluid.is(Blocks.LAVA)) {
            // A lava-liquid dimension: keep 26.3's picker exactly (lava sea stays lava).
            return vanilla;
        }
        // Both statuses are immutable record instances; the returned lambda does not allocate.
        Aquifer.FluidStatus seaStatus = new Aquifer.FluidStatus(settings.seaLevel(), fluid);
        Aquifer.FluidStatus emptyStatus = new Aquifer.FluidStatus(
                DimensionType.MIN_Y * 2, Blocks.AIR.defaultBlockState());
        return (x, y, z) -> SharedConstants.DEBUG_DISABLE_FLUID_GENERATION
                ? emptyStatus
                : seaStatus;
    }

    // ---------------------------------------------------------------------------------------
    // The debug switch
    // ---------------------------------------------------------------------------------------

    /** Whether the 26.3 deep lava sea is kept ({@code worldgen.deepLavaSea}, default {@code false}). */
    public static boolean deepLavaSeaEnabled() {
        Boolean cached = deepLavaSea;
        if (cached != null) {
            return cached;
        }
        boolean resolved = resolveDeepLavaSea();
        deepLavaSea = resolved;
        LOGGER.info("[infinity] {}={} (system property {} / config/infinity.properties)",
                KEY, resolved, PROPERTY);
        return resolved;
    }

    /** Drops the memoised config value; the unit-test hook for the switch. */
    static void clearConfigCacheForTests() {
        deepLavaSea = null;
    }

    private static boolean resolveDeepLavaSea() {
        Boolean fromProperty = parseBoolean(System.getProperty(PROPERTY));
        if (fromProperty != null) {
            return fromProperty;
        }
        Boolean fromFile = parseBoolean(readConfigProperty());
        return fromFile != null ? fromFile : false;
    }

    /**
     * Reads {@code worldgen.deepLavaSea} from {@code config/infinity.properties}, or {@code null}
     * when the file/key is absent or the JVM is a plain unit-test JVM without a Fabric loader
     * (exactly like {@code InfinityConfig}'s fallback).
     */
    private static @Nullable String readConfigProperty() {
        try {
            Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                    .resolve("infinity.properties");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            Properties properties = new Properties();
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return properties.getProperty(KEY);
        } catch (Throwable t) {
            // Deliberately broad: no Fabric loader in a unit test, unreadable config, ...
            return null;
        }
    }

    /** {@code InfinityConfig}'s boolean syntax: trimmed, case-insensitive {@code true}/{@code false}. */
    static @Nullable Boolean parseBoolean(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if ("true".equalsIgnoreCase(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return Boolean.FALSE;
        }
        LOGGER.warn("[config] ignoring non-boolean {}='{}'", KEY, raw);
        return null;
    }
}
