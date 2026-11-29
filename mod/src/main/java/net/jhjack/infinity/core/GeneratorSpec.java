package net.jhjack.infinity.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The per-dimension {@code ChunkGeneratorSettings} of 20w14inf: sea level, biome/river size and the
 * two randomly picked default blocks.
 *
 * <p>This is a transliteration of the <b>second</b> RNG stream, the one consumed by the generator
 * settings constructors once {@code DimensionGenerator.createGeneratorProvider} has drawn the
 * generator seed and the generator type from the dimension spec stream:
 *
 * <pre>
 * // DimensionGenerator.GeneratedDimension#createGeneratorProvider (20w14inf, deobfuscated)
 * int i = random.nextInt();                 // -&gt; DimensionSpec#generatorSeed
 * switch (random.nextInt(3)) {              // -&gt; DimensionSpec#generatorType
 *   case 0 -&gt; new OverworldGeneratorSettings(new WorldgenRandom(i));
 *   case 1 -&gt; new NetherGeneratorSettings(new WorldgenRandom(i));
 *   default -&gt; new TheEndGeneratorSettings(new WorldgenRandom(i));
 * }
 * </pre>
 *
 * <p>The settings constructors then consume {@code new Random(generatorSeed)} in exactly this
 * order (the order is load bearing):
 *
 * <pre>
 * OverworldGeneratorSettings: seaLevel = nextInt(128);
 *                             biomeSize = nextInt(8) + 1;
 *                             riverSize = nextInt(8) + 1;
 * all three   : ground = GROUND_BLOCKS.get(nextInt(GROUND_BLOCKS.size()));
 *               liquid = nextInt(5) != 2 ? (nextBoolean() ? WATER : LAVA)
 *                                        : GROUND_BLOCKS.get(nextInt(size));
 * </pre>
 *
 * <p>The nether (caves) and end (floating) settings have no sea level and use the vanilla defaults
 * 63 / 4 / 4; those are recorded for completeness only.
 *
 * <p>Like {@link DimensionSpec} this class imports no Minecraft types: it is pure JVM code so the
 * 209 golden vectors in {@code docs/research/09-generator-vectors.jsonl} can be replayed in a unit
 * test. The 1.16 ground pool is a classpath resource, copied verbatim (order preserved) from
 * {@code docs/research/10-block-pools-116.jsonl}.
 *
 * <p><b>Palette modes (M21).</b> {@code -Dinfinity.palette=all} replaces both 1.16 pools with the
 * generated 26.3 lists ({@link PaletteMode#ALL}), so every block can become terrain material or a
 * decorative material; {@code -Dinfinity.palette.safe=all} does the same for {@link #safePool()}
 * only, and the two switches are independent. The default {@value #PALETTE_116} keeps the shipped
 * 1.16 resources, so every existing dimension is byte-identical. See
 * {@code docs/research/50-all-block-palette.md}.
 *
 * <p><b>History.</b> The first revision of the golden file was generated with the spec stream seed
 * ({@link DimensionSpec#genSeed()}) instead of {@link DimensionSpec#generatorSeed()}; every value in
 * it was then wrong. It has been regenerated from the original jar with the correct seed, and this
 * class reproduces the corrected file 209/209.
 *
 * @param seaLevel      {@code seaLevel} of the overworld-like settings (0..127), default 63 otherwise
 * @param biomeSize     {@code biomeSize} (1..8), default 4 otherwise
 * @param riverSize     {@code riverSize} (1..8), default 4 otherwise
 * @param groundBlock   1.16 {@code minecraft:} path of {@code defaultBlock}, e.g. {@code warped_hyphae}
 * @param liquidBlock   1.16 {@code minecraft:} path of {@code defaultFluid}; may be a <i>solid</i>
 *                      block because {@code randomLiquidBlock} has a 1/5 solid branch
 * @param liquidIsFluid true when {@link #liquidBlock} is {@code water} or {@code lava}
 */
public record GeneratorSpec(
        int seaLevel,
        int biomeSize,
        int riverSize,
        String groundBlock,
        String liquidBlock,
        boolean liquidIsFluid) {

    /** {@code OverworldGeneratorSettings()} no-arg default. */
    public static final int DEFAULT_SEA_LEVEL = 63;
    /** {@code OverworldGeneratorSettings()} no-arg default. */
    public static final int DEFAULT_BIOME_SIZE = 4;
    /** {@code OverworldGeneratorSettings()} no-arg default. */
    public static final int DEFAULT_RIVER_SIZE = 4;

    /** 1.16 fluid names that can be produced by {@code ChunkGeneratorSettings#randomLiquidBlock}. */
    public static final String WATER = "water";
    public static final String LAVA = "lava";

    /** Classpath location of the 1.16 {@code GROUND_BLOCKS} pool (order is significant). */
    public static final String GROUND_POOL_RESOURCE = "/data/infinity/generator/block_pool_116.json";

    /**
     * Classpath location of the 1.16 {@code OverworldGeneratorSettings.SAFE_BLOCKS} pool.
     *
     * <p>436 entries, {@code air} first. It is what {@code BlockStateProvider#random} draws shape
     * materials and random-feature block states from, so the order matters exactly as much as the
     * ground pool's does.
     */
    public static final String SAFE_POOL_RESOURCE = "/data/infinity/generator/block_pool_safe_116.json";

    // ---------------------------------------------------------------------------------------
    // Palette modes
    // ---------------------------------------------------------------------------------------

    /**
     * Config key (and system property suffix) that selects the ground/liquid palette.
     *
     * <p>{@code infinity.palette=116} (the default) keeps the 1.16 {@code GROUND_BLOCKS} list;
     * {@code infinity.palette=all} replaces it with every 26.3 block that can be terrain material
     * ({@link #GROUND_POOL_ALL_RESOURCE}, generated by {@code tools/DumpBlockPools263.java}). See
     * {@code docs/research/50-all-block-palette.md}.
     */
    public static final String PALETTE_KEY = "palette";

    /** Full system property name of {@link #PALETTE_KEY}. */
    public static final String PALETTE_PROPERTY = "infinity.palette";

    /**
     * Config key (and system property suffix) that selects the {@code SAFE_BLOCKS} palette.
     *
     * <p>Independent of {@link #PALETTE_KEY}: the ground palette can stay 1.16 while the decorative
     * palette is the 26.3 one, and vice versa. The config-file spelling contains a dot
     * ({@code palette.safe}) because the documented switch is {@code -Dinfinity.palette.safe=all}.
     */
    public static final String SAFE_PALETTE_KEY = "palette.safe";

    /** Full system property name of {@link #SAFE_PALETTE_KEY}. */
    public static final String SAFE_PALETTE_PROPERTY = "infinity.palette.safe";

    /** The documented value that keeps the 1.16 pools (default). */
    public static final String PALETTE_116 = "116";

    /** The documented value that selects the every-26.3-block pools. */
    public static final String PALETTE_ALL = "all";

    /** Classpath location of the every-26.3-block terrain palette (408 entries, registry order). */
    public static final String GROUND_POOL_ALL_RESOURCE =
            "/data/infinity/generator/block_pool_263_ground.json";

    /** Classpath location of the every-26.3-block safe palette (1200 entries, {@code air} first). */
    public static final String SAFE_POOL_ALL_RESOURCE =
            "/data/infinity/generator/block_pool_263_safe.json";

    /** Size of {@link #GROUND_POOL_RESOURCE}; asserted by the tests so a truncation cannot pass. */
    public static final int GROUND_POOL_116_SIZE = 252;

    /** Size of {@link #SAFE_POOL_RESOURCE}. */
    public static final int SAFE_POOL_116_SIZE = 436;

    /** Size of {@link #GROUND_POOL_ALL_RESOURCE} (26.3 registry, {@code DumpBlockPools263}). */
    public static final int GROUND_POOL_263_SIZE = 408;

    /** Size of {@link #SAFE_POOL_ALL_RESOURCE} (26.3 registry, {@code DumpBlockPools263}). */
    public static final int SAFE_POOL_263_SIZE = 1200;

    /**
     * The two selectable palettes.
     *
     * <p>Each mode names the classpath resources it loads; the {@link #V116} resources are the golden
     * 1.16 lists copied verbatim from {@code docs/research/10-block-pools-116.jsonl}, the {@link #ALL}
     * resources are the generated 26.3 lists.
     */
    public enum PaletteMode {

        /** The 1.16 {@code GROUND_BLOCKS} / {@code SAFE_BLOCKS} lists (default, bit-faithful). */
        V116(PALETTE_116, GROUND_POOL_RESOURCE, SAFE_POOL_RESOURCE),

        /** Every 26.3 block that passed the terrain-material filter (disables bit-faithfulness). */
        ALL(PALETTE_ALL, GROUND_POOL_ALL_RESOURCE, SAFE_POOL_ALL_RESOURCE);

        private final String id;
        private final String groundResource;
        private final String safeResource;

        PaletteMode(String id, String groundResource, String safeResource) {
            this.id = id;
            this.groundResource = groundResource;
            this.safeResource = safeResource;
        }

        /** The documented configuration value ({@code 116} or {@code all}). */
        public String id() {
            return id;
        }

        /** Classpath location of this mode's ground/liquid palette. */
        public String groundResource() {
            return groundResource;
        }

        /** Classpath location of this mode's {@code SAFE_BLOCKS} palette. */
        public String safeResource() {
            return safeResource;
        }

        /** {@link #V116} or {@link #ALL}; {@code null} when {@code raw} is not a documented value. */
        public static PaletteMode of(String raw) {
            if (raw == null) {
                return null;
            }
            String value = raw.strip();
            if (PALETTE_116.equals(value)) {
                return V116;
            }
            if (PALETTE_ALL.equalsIgnoreCase(value)) {
                return ALL;
            }
            return null;
        }
    }

    /**
     * Bridge to the loader-side configuration ({@code InfinityConfig}), installed once at mod init.
     *
     * <p>This class is deliberately free of Minecraft <b>and</b> Fabric types so the golden vectors and
     * the pool tests run on a plain JVM. The loader still owns the {@code config/infinity.properties}
     * file, so it pushes the resolved values in through this interface; when nothing is installed (unit
     * tests, {@code tools/} programs) only the system property is consulted.
     */
    public interface PaletteSource {

        /**
         * The configured raw value of {@link #PALETTE_KEY} or {@link #SAFE_PALETTE_KEY}.
         *
         * @param key {@link #PALETTE_KEY} or {@link #SAFE_PALETTE_KEY}
         * @return the value, or {@code null} when it is not configured
         */
        String value(String key);
    }

    private static final System.Logger LOG = System.getLogger("infinity.palette");

    /**
     * The installed loader bridge; {@code volatile} because the server thread may resolve a pool while
     * the client thread is still initialising.
     */
    private static volatile PaletteSource paletteSource;

    /** Pool caches, one entry per mode. {@link ConcurrentHashMap} makes the lazy load thread safe. */
    private static final Map<PaletteMode, List<String>> GROUND_POOLS = new ConcurrentHashMap<>();
    private static final Map<PaletteMode, List<String>> SAFE_POOLS = new ConcurrentHashMap<>();

    /** Invalid values already warned about, so a bad config file logs one line, not one per chunk. */
    private static final Set<String> WARNED_VALUES = ConcurrentHashMap.newKeySet();

    public GeneratorSpec {
        Objects.requireNonNull(groundBlock, "groundBlock");
        Objects.requireNonNull(liquidBlock, "liquidBlock");
    }

    /**
     * Derives the generator settings of {@code spec}.
     *
     * <p>Never mutates {@code spec} and never touches the spec stream: the derivation starts from a
     * fresh {@link Random} seeded with {@link #generatorSettingsSeed(DimensionSpec)}.
     */
    public static GeneratorSpec from(DimensionSpec spec) {
        Objects.requireNonNull(spec, "spec");
        return derive(generatorSettingsSeed(spec), spec.generatorType());
    }

    /**
     * The seed handed to the generator-settings constructors by
     * {@code DimensionGenerator.GeneratedDimension#createGeneratorProvider}: the
     * {@code random.nextInt()} drawn immediately before the {@code nextInt(3)} that selects the
     * generator type, i.e. the first of the last two draws of the spec stream.
     *
     * <p>Isolated in one method on purpose: this is the single place to change if the seed source is
     * ever revisited (it is <b>not</b> {@link DimensionSpec#genSeed()}, which seeds the spec stream
     * itself — using it reproduces 0 of the 209 golden vectors).
     */
    public static int generatorSettingsSeed(DimensionSpec spec) {
        return spec.generatorSeed();
    }

    /**
     * Replays the settings constructors for an explicit seed and generator type.
     *
     * @param settingsSeed the {@code generatorSeed} of the dimension
     * @param generatorType 0 = surface, 1 = caves, 2 = floating (see {@code DimensionSpec})
     */
    public static GeneratorSpec derive(int settingsSeed, int generatorType) {
        Random random = new Random(settingsSeed);

        int seaLevel = DEFAULT_SEA_LEVEL;
        int biomeSize = DEFAULT_BIOME_SIZE;
        int riverSize = DEFAULT_RIVER_SIZE;
        if (generatorType == DimensionSpec.GENERATOR_SURFACE) {
            // OverworldGeneratorSettings(Random): only the surface generator draws these three.
            seaLevel = random.nextInt(128);
            biomeSize = random.nextInt(8) + 1;
            riverSize = random.nextInt(8) + 1;
        }

        List<String> pool = groundPool();
        String ground = pool.get(random.nextInt(pool.size()));
        String liquid;
        if (random.nextInt(5) != 2) {
            liquid = random.nextBoolean() ? WATER : LAVA;
        } else {
            // 1/5 of all dimensions get a random solid block as their "liquid".
            liquid = pool.get(random.nextInt(pool.size()));
        }
        return new GeneratorSpec(seaLevel, biomeSize, riverSize, ground, liquid, isFluid(liquid));
    }

    /** {@code liquid} is a real fluid only for {@code water}/{@code lava}; the 1/5 branch is solid. */
    public static boolean isFluid(String blockName) {
        return WATER.equals(blockName) || LAVA.equals(blockName);
    }

    /** {@code "fluid"} or {@code "solid"}, for logs and {@code /infinity info}. */
    public String liquidKind() {
        return liquidIsFluid ? "fluid" : "solid";
    }

    // ---------------------------------------------------------------------------------------
    // The block pools
    // ---------------------------------------------------------------------------------------

    /** The ground/liquid pool of the selected {@linkplain PaletteMode palette mode}, in its original
     * registry order.
     *
     * <p>The order is part of the contract: the RNG picks an <i>index</i>, so reordering the list
     * changes the block of every dimension. With the default {@link PaletteMode#V116} this is the
     * 1.16 {@code OverworldGeneratorSettings.GROUND_BLOCKS} list (252 entries) loaded from
     * {@value #GROUND_POOL_RESOURCE}; with {@link PaletteMode#ALL} it is the generated 26.3 list
     * (408 entries, full-collision cubes only) loaded from {@value #GROUND_POOL_ALL_RESOURCE}.
     * Either list is loaded once and is immutable.
     */
    public static List<String> groundPool() {
        return GROUND_POOLS.computeIfAbsent(paletteMode(),
                mode -> Collections.unmodifiableList(loadPool(mode.groundResource())));
    }

    /**
     * The {@code SAFE_BLOCKS} pool of the selected {@linkplain PaletteMode#ALL safe palette mode}, in
     * registry order.
     *
     * <p>{@code BlockStateProvider#random} and the random {@code ConfiguredFeature}s pick an
     * <i>index</i> into this list, so the order is part of the contract just like the ground pool.
     * {@link PaletteMode#V116} is the 1.16 list (436 entries, {@code air} at index 0);
     * {@link PaletteMode#ALL} is the 26.3 list (1200 entries, {@code air} at index 0).
     */
    public static List<String> safePool() {
        return SAFE_POOLS.computeIfAbsent(safePaletteMode(),
                mode -> Collections.unmodifiableList(loadPool(mode.safeResource())));
    }

    /** The palette mode of {@link #groundPool()}, resolved from the configuration. */
    public static PaletteMode paletteMode() {
        return resolveMode(PALETTE_PROPERTY, PALETTE_KEY);
    }

    /** The palette mode of {@link #safePool()}, resolved from the configuration. */
    public static PaletteMode safePaletteMode() {
        return resolveMode(SAFE_PALETTE_PROPERTY, SAFE_PALETTE_KEY);
    }

    /**
     * Installs the loader-side configuration bridge.
     *
     * <p>Called once by {@code InfinityConfig}; passing {@code null} restores the system-property-only
     * behaviour of a plain JVM (used by the tests).
     */
    public static void paletteSource(PaletteSource source) {
        paletteSource = source;
    }

    /**
     * Resolves one selector: system property first, then the installed {@link PaletteSource} (which is
     * itself the same two-step lookup, so the property wins anyway), then {@link PaletteMode#V116}.
     *
     * <p>An unrecognised value is <b>not</b> allowed to change behaviour silently: it falls back to
     * {@code 116} and logs one WARN per distinct value through {@link System.Logger} (this class has no
     * Minecraft/Fabric logger to call).
     */
    private static PaletteMode resolveMode(String property, String key) {
        String raw = System.getProperty(property);
        String origin = "system property " + property;
        if (raw == null || raw.isBlank()) {
            PaletteSource installed = paletteSource;
            if (installed != null) {
                origin = "config/infinity.properties key " + key;
                try {
                    raw = installed.value(key);
                } catch (Throwable t) {
                    // A half-initialised loader must not break worldgen: fall back to the default,
                    // once per key, and keep going.
                    raw = null;
                    if (WARNED_VALUES.add("source:" + key)) {
                        LOG.log(System.Logger.Level.WARNING, "[infinity] the configuration bridge could "
                                + "not provide " + key + " (" + t + "); using " + PALETTE_116 + ".");
                    }
                }
            }
        }
        PaletteMode mode = PaletteMode.of(raw);
        if (mode != null) {
            return mode;
        }
        if (raw != null && !raw.isBlank() && WARNED_VALUES.add(property + '=' + raw)) {
            LOG.log(System.Logger.Level.WARNING, "[infinity] " + origin + " gave " + key + "='" + raw
                    + "'; expected '" + PALETTE_116 + "' or '" + PALETTE_ALL + "'. Using "
                    + PALETTE_116 + ".");
        }
        return PaletteMode.V116;
    }

    private static List<String> loadPool(String resource) {
        try (InputStream in = GeneratorSpec.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException(
                        "the block pool resource '" + resource + "' is missing from the jar");
            }
            String json = stripBom(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return parseBlocks(json, resource);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the block pool resource '" + resource + "'", e);
        }
    }

    /**
     * Extracts the {@code blocks} string array of a {@code {"blocks":[...]}} document.
     *
     * <p>Deliberately a hand written scanner instead of a JSON library: the resource is generated by
     * us, holds nothing but a flat array of identifiers, and the production jar must stay free of
     * dependencies. Anything unexpected fails loudly with an offset.
     */
    static List<String> parseBlocks(String json, String source) {
        int open = json.indexOf('[');
        int close = json.lastIndexOf(']');
        if (open < 0 || close < open) {
            throw new IllegalArgumentException(
                    "block pool '" + source + "' has no JSON array: " + preview(json));
        }
        List<String> blocks = new ArrayList<>();
        int index = open + 1;
        while (index < close) {
            char c = json.charAt(index);
            if (c == ',' || Character.isWhitespace(c)) {
                index++;
                continue;
            }
            if (c != '"') {
                throw new IllegalArgumentException("block pool '" + source
                        + "': expected a quoted name at offset " + index + " but found '" + c + "'");
            }
            int end = json.indexOf('"', index + 1);
            if (end < 0 || end > close) {
                throw new IllegalArgumentException("block pool '" + source
                        + "': unterminated string at offset " + index);
            }
            String name = json.substring(index + 1, end).strip();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("block pool '" + source
                        + "': empty block name at offset " + index);
            }
            if (!isBlockName(name)) {
                throw new IllegalArgumentException("block pool '" + source + "': '" + name
                        + "' is not a block identifier (offset " + index + ")");
            }
            blocks.add(name);
            index = end + 1;
        }
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException("block pool '" + source + "' is empty");
        }
        return blocks;
    }

    /** Accepts {@code path} and {@code namespace:path} identifiers; nothing else. */
    private static boolean isBlockName(String name) {
        boolean namespace = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 'a' && c <= 'z') {
                continue;
            }
            if ((c >= '0' && c <= '9') || c == '_' || c == '/' || c == '.' || c == '-') {
                continue;
            }
            if (c == ':' && !namespace) {
                namespace = true;
                continue;
            }
            return false;
        }
        return true;
    }

    private static String stripBom(String text) {
        return !text.isEmpty() && text.charAt(0) == '\uFEFF' ? text.substring(1) : text;
    }

    private static String preview(String text) {
        String flat = text.strip();
        return flat.length() <= 60 ? flat : flat.substring(0, 60) + "...";
    }
}
