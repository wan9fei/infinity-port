package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The candidate pools a randomly-shaped ore vein can draw its replacement blocks from.
 *
 * <h2>Why three pools instead of "the 16 vanilla ores"</h2>
 * The 2026-11-24 report is explicit: a vein must be <b>replaced by other random blocks</b>, and getting
 * the ore itself again out of the pool is a legal result but not the expected one. The old pass wrote
 * one of sixteen <i>real</i> ores per vein ({@link OrePalette#POOL}), which is why the player saw "real
 * ores that never got randomised". This class therefore offers the three pools the user asked for:
 *
 * <ul>
 *   <li>{@link Kind#GROUND} (default) — the dimension's own {@code GeneratorSpec} ground pool
 *       ({@value GeneratorSpec#GROUND_POOL_116_SIZE} entries with the 1.16 palette,
 *       {@value GeneratorSpec#GROUND_POOL_263_SIZE} with the 26.3 "all blocks" palette). It is the
 *       pool the dimension's terrain itself is built from, so it contains the stone-like blocks,
 *       decorative blocks <b>and nine ore blocks</b> ({@code coal_ore}, {@code diamond_ore},
 *       {@code gold_ore}, {@code iron_ore}, {@code lapis_ore}, {@code redstone_ore},
 *       {@code emerald_ore} and the two nether ores). A vein therefore looks like the dimension's rock
 *       mined out and refilled with a random material of that dimension, and the user's example
 *       ("a diamond ore replaced by a random pool block that happens to also be diamond ore") is
 *       reachable exactly the way they described it.</li>
 *   <li>{@link Kind#SAFE} — the {@code SAFE_BLOCKS} pool ({@value GeneratorSpec#SAFE_POOL_116_SIZE} /
 *       {@value GeneratorSpec#SAFE_POOL_263_SIZE} entries). This is 20w14's decorative random-block
 *       palette (it contains {@code air} at index 0, so a vein drawn from it can carve a hole); it is
 *       the "20w14 random decoration" flavour, not the default.</li>
 *   <li>{@link Kind#ORE} — the sixteen real ores of {@link OrePalette#POOL}. The pre-change
 *       behaviour, reachable through {@code ore.pool=ore} and used as the fallback of the
 *       {@code ore.replacement.chance} knob (a vein block that is <i>not</i> replaced is a real
 *       ore).</li>
 * </ul>
 *
 * <h2>How the pool is found without the world plan</h2>
 * The feature only receives a {@code WorldGenLevel}; it has no access to the
 * {@code RandomWorldPlan}. The pure chain is enough, though:
 * {@code level.getLevel().dimension() -> DimensionIds.of() -> DimensionSpec.from() ->
 * GeneratorSpec.from() -> groundPool()/safePool() -> BlockMapper.resolve()} — exactly the same
 * derivation the terrain uses, so the ore pool is the block list of that dimension's own ground {and}
 * is a pure function of the dimension id. This is wrapped in
 * {@link #forDimension(int, Kind)} (unit-testable, no level) and {@link #forLevel(WorldGenLevel,
 * Kind)} (the only method that touches a level type).
 *
 * <h2>Hot path</h2>
 * Everything is cached: the {@code String -> BlockState} mapping of each pool and the derived
 * {@code DimensionSpec}/{@code GeneratorSpec} chain are built <b>once</b> per
 * (pool kind, palette mode, dimension id) and only a {@link ConcurrentHashMap#get} remains on the
 * per-placement path. No config file is read and no list is built per block or per vein. The palette
 * mode is part of the cache key because {@code GeneratorSpec}'s own pools are mode dependent; a
 * hand-switched palette therefore rebuilds instead of silently serving the wrong list.
 */
public final class OrePool {

    private OrePool() {}

    /** The three selectable pools; {@code ore.pool} accepts these names (case insensitive). */
    public enum Kind {

        /** The dimension's {@code GROUND_BLOCKS} pool, i.e. its own terrain materials. Default. */
        GROUND("ground"),

        /** 20w14's {@code SAFE_BLOCKS} decorative pool (contains {@code air}). */
        SAFE("safe"),

        /** The sixteen real vanilla ores of {@link OrePalette#POOL}. */
        ORE("ore");

        /** Codec used by {@link VanillaShapeOreFeature}'s registered feature type. */
        public static final Codec<Kind> CODEC = Codec.STRING.xmap(Kind::of, Kind::id);

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /** The config spelling: {@code ground}, {@code safe} or {@code ore}. */
        public String id() {
            return this.id;
        }

        /** @throws IllegalArgumentException for an unknown name (the caller falls back to the default) */
        public static Kind of(String name) {
            if (name != null) {
                String flat = name.strip().toLowerCase(java.util.Locale.ROOT);
                for (Kind kind : values()) {
                    if (kind.id.equals(flat)) {
                        return kind;
                    }
                }
            }
            throw new IllegalArgumentException("unknown ore pool '" + name
                    + "'; expected ground, safe or ore");
        }

        /** Like {@link #of} but returns the supplied default instead of throwing. */
        public static Kind ofOrDefault(String name, Kind defaultValue) {
            try {
                return of(name);
            } catch (IllegalArgumentException e) {
                return defaultValue;
            }
        }
    }

    /** How many blocks of one vein share the same replacement state; {@code ore.scope}. */
    public enum Scope {

        /** One random draw per written block: the vein is a mix of material, like 20w14. Default. */
        PER_BLOCK("per_block"),

        /** One random draw per vein: the whole vein is a single colour, like a vanilla ore. */
        PER_VEIN("per_vein");

        /** Codec used by {@link VanillaShapeOreFeature}'s registered feature type. */
        public static final Codec<Scope> CODEC = Codec.STRING.xmap(Scope::of, Scope::id);

        private final String id;

        Scope(String id) {
            this.id = id;
        }

        /** The config spelling: {@code per_block} or {@code per_vein}. */
        public String id() {
            return this.id;
        }

        /** @throws IllegalArgumentException for an unknown name */
        public static Scope of(String name) {
            if (name != null) {
                String flat = name.strip().toLowerCase(java.util.Locale.ROOT);
                for (Scope scope : values()) {
                    if (scope.id.equals(flat)) {
                        return scope;
                    }
                }
            }
            throw new IllegalArgumentException("unknown ore scope '" + name
                    + "'; expected per_block or per_vein");
        }

        /** Like {@link #of} but returns the supplied default instead of throwing. */
        public static Scope ofOrDefault(String name, Scope defaultValue) {
            try {
                return of(name);
            } catch (IllegalArgumentException e) {
                return defaultValue;
            }
        }
    }

    /** Kind tagged with the palette mode it was built for, so a mode switch cannot serve a stale list. */
    private record CacheKey(Kind kind, int paletteModeOrdinal, int dimensionId) {}

    /** Resolved pools. Build is expensive (up to 1200 registry lookups), lookup is a map read. */
    private static final Map<CacheKey, List<BlockState>> POOLS = new ConcurrentHashMap<>();

    /**
     * The pool for one dimension id, e.g. {@code poolForDimension(42, Kind.GROUND)}.
     *
     * <p>Pure function of the id and the active palette mode: the chain
     * {@code DimensionSpec.from(id)} -> {@code GeneratorSpec.from(spec)} -> {@code groundPool()} is
     * exactly what the terrain generator does, so the returned states are the blocks that dimension is
     * actually built from. {@link Kind#ORE} is constant and needs no derivation.
     *
     * @throws IllegalArgumentException for a negative id? No: any int is a valid 20w14 id.
     */
    public static List<BlockState> forDimension(int dimensionId, Kind kind) {
        if (kind == Kind.ORE) {
            return OrePalette.POOL;
        }
        CacheKey key = new CacheKey(kind, paletteModeOrdinal(kind), dimensionId);
        return POOLS.computeIfAbsent(key, ignored -> buildForDimension(dimensionId, kind));
    }

    /**
     * The boundary between the game types and the pure pool derivation: resolves the dimension id of
     * the level being generated and returns {@link #forDimension}.
     *
     * <p>A level that is not one of the {@code infinity:dim_<id>} dimensions (which cannot happen for
     * this pass, it only runs in generated random-dimension biomes) still gets a usable pool: the
     * global palette of the requested kind, so the feature never becomes a no-op.
     *
     * <p>Called once per placed feature attempt (at most a few dozen times per chunk); the actual
     * resolution is cached, so this is a map lookup after the first vein of the dimension.
     */
    public static List<BlockState> forLevel(WorldGenLevel level, Kind kind) {
        if (kind == Kind.ORE || level == null) {
            return OrePalette.POOL;
        }
        Integer dimensionId = DimensionIds.of(level.getLevel().dimension());
        if (dimensionId == null) {
            return global(kind);
        }
        return forDimension(dimensionId, kind);
    }

    /**
     * The palette of one kind, without a dimension: the same lists are used by every random dimension
     * (a {@code GeneratorSpec} draws its ground block <b>from</b> the palette, it does not own a
     * per-dimension copy), but this method is what the non-infinity fallback and the tests use.
     */
    public static List<BlockState> global(Kind kind) {
        if (kind == Kind.ORE) {
            return OrePalette.POOL;
        }
        CacheKey key = new CacheKey(kind, paletteModeOrdinal(kind), 0);
        return POOLS.computeIfAbsent(key, ignored -> buildGlobal(kind));
    }

    /**
     * Maps a pool of 1.16 block names (as stored by {@link GeneratorSpec}) onto 26.3 block states.
     *
     * <p>Exposed for the unit test that pins "the ore pool of a dimension is exactly the dimension's
     * {@code GeneratorSpec} pool"; production code goes through {@link #forDimension}.
     * The order is preserved (the palette is index based) and unresolvable names fall back to
     * {@code minecraft:stone} exactly like {@link BlockMapper#resolve(String)} does.
     */
    public static List<BlockState> statesOf(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        List<BlockState> states = new java.util.ArrayList<>(names.size());
        for (String name : names) {
            states.add(BlockMapper.resolve(name));
        }
        return List.copyOf(states);
    }

    /**
     * One dyed block: a random family of {@link ColoredBlocks#GROUPS} (8 families: wools, carpets,
     * stained glass, panes, terracotta, glazed terracotta, concrete, concrete powder) and a random
     * colour inside it (16). Consumes exactly two {@code nextInt} draws.
     */
    public static BlockState dyed(RandomSource random) {
        List<Block> family = ColoredBlocks.GROUPS.get(random.nextInt(ColoredBlocks.GROUPS.size()));
        return family.get(random.nextInt(family.size())).defaultBlockState();
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private static List<BlockState> buildForDimension(int dimensionId, Kind kind) {
        DimensionSpec spec = DimensionSpec.from(dimensionId);
        GeneratorSpec generator = GeneratorSpec.from(spec);
        List<String> names = kind == Kind.GROUND ? generator.groundPool() : generator.safePool();
        return statesOf(names);
    }

    private static List<BlockState> buildGlobal(Kind kind) {
        List<String> names = kind == Kind.GROUND ? GeneratorSpec.groundPool()
                : GeneratorSpec.safePool();
        return statesOf(names);
    }

    /**
     * The ordinal of the palette mode that governs {@code kind}. Read per call (a system property
     * lookup, no file read) because it is part of the cache key; the expensive part is the cached
     * pool list, not this.
     */
    private static int paletteModeOrdinal(Kind kind) {
        return (kind == Kind.GROUND ? GeneratorSpec.paletteMode() : GeneratorSpec.safePaletteMode())
                .ordinal();
    }
}
