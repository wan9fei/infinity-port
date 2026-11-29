package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.jhjack.infinity.worldgen.feature.BasaltFeatureTrees;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * 26.3's "modern" placed features, added to a random dimension on top of its 20w14 decoration.
 *
 * <h2>Why features and not blocks</h2>
 * The first attempt at making the random dimensions feel modern mixed 26.3 blocks (amethyst,
 * deepslate, …) into 20w14's {@code SAFE_BLOCKS} pool. That changed the <i>palette</i> of every
 * random dimension — the thing this mod is about — and was removed. This class instead adds whole
 * <b>vanilla placed features</b>: the dimension keeps its random blocks and its 32 random features,
 * and additionally grows an amethyst geode, a dripstone cluster, a sulfur pool, … the same way a
 * vanilla cave biome does.
 *
 * <h2>The curated list</h2>
 * Twenty-three placed features are considered, each at the {@link GenerationStep.Decoration} step
 * vanilla 26.3 itself uses for it (read from the merged jar's {@code data/minecraft/worldgen/biome/*.json};
 * see {@code docs/research/26-modern-features.md} §3, {@code 29-nether-decoration.md} §5 and
 * {@code 65-modern-world.md} §4):
 *
 * <table border="1">
 *   <tr><th>id</th><th>step</th><th>vanilla biome it comes from</th></tr>
 *   <tr><td>{@code rooted_sulfur_spring}</td><td>{@code LAKES}</td><td>{@code sulfur_caves}</td></tr>
 *   <tr><td>{@code sulfur_pool}</td><td>{@code LAKES}</td><td>{@code sulfur_caves}</td></tr>
 *   <tr><td>{@code amethyst_geode}</td><td>{@code LOCAL_MODIFICATIONS}</td><td>{@code dripstone_caves} / {@code lush_caves} / {@code deep_dark}</td></tr>
 *   <tr><td>{@code large_dripstone}</td><td>{@code LOCAL_MODIFICATIONS}</td><td>{@code dripstone_caves}</td></tr>
 *   <tr><td>{@code dripstone_cluster}</td><td>{@code UNDERGROUND_DECORATION}</td><td>{@code dripstone_caves}</td></tr>
 *   <tr><td>{@code pointed_dripstone}</td><td>{@code UNDERGROUND_DECORATION}</td><td>{@code dripstone_caves}</td></tr>
 *   <tr><td>{@code sulfur_spike_cluster}</td><td>{@code UNDERGROUND_DECORATION}</td><td>{@code sulfur_caves}</td></tr>
 *   <tr><td>{@code sculk_vein}</td><td>{@code UNDERGROUND_DECORATION}</td><td>{@code deep_dark}</td></tr>
 *   <tr><td>{@code pale_moss_patch}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code pale_garden}</td></tr>
 *   <tr><td>{@code lush_caves_vegetation}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code lush_caves}</td></tr>
 *   <tr><td>{@code crimson_forest_vegetation}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code crimson_forest}</td></tr>
 *   <tr><td>{@code warped_forest_vegetation}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code warped_forest}</td></tr>
 *   <tr><td>{@code basalt_pillar}</td><td>{@code LOCAL_MODIFICATIONS}</td><td>{@code soul_sand_valley}</td></tr>
 *   <tr><td>{@code large_basalt_columns}</td><td>{@code SURFACE_STRUCTURES}</td><td>{@code basalt_deltas}</td></tr>
 *   <tr><th colspan="3">M65: high-version content ({@code docs/research/65-modern-world.md})</th></tr>
 *   <tr><td>{@code cave_vines}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code lush_caves}</td></tr>
 *   <tr><td>{@code spore_blossom}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code lush_caves}</td></tr>
 *   <tr><td>{@code glow_lichen}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code lush_caves} / {@code dripstone_caves} / {@code deep_dark} / every overworld biome</td></tr>
 *   <tr><td>{@code rooted_azalea_tree}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code lush_caves}</td></tr>
 *   <tr><td>{@code trees_cherry}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code cherry_grove}</td></tr>
 *   <tr><td>{@code trees_mangrove}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code mangrove_swamp}</td></tr>
 *   <tr><td>{@code pale_garden_vegetation}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code pale_garden}</td></tr>
 *   <tr><td>{@code flower_pale_garden}</td><td>{@code VEGETAL_DECORATION}</td><td>{@code pale_garden}</td></tr>
 *   <tr><td>{@code ore_copper}</td><td>{@code UNDERGROUND_ORES}</td><td>every overworld biome</td></tr>
 * </table>
 *
 * <p>They were chosen because each carries its <b>own</b> placement modifiers (a height range, an
 * environment scan, a rarity filter, …), so none of them depends on the biome it runs in or on the
 * dimension's noise settings, and each degrades to "places nothing" rather than to "places garbage"
 * when the random terrain does not offer the blocks it replaces. The block-replacement prerequisites
 * are documented in the research notes; in short {@code amethyst_geode} works in any solid rock, the
 * dripstone/sculk family needs a stone-like ground block, the sulfur family needs terracotta /
 * stone / sand or an existing {@code minecraft:sulfur} block, and the M65 surface plants
 * ({@code trees_cherry}/{@code trees_mangrove}/{@code pale_garden_vegetation}/
 * {@code flower_pale_garden}/{@code rooted_azalea_tree}) need a dirt-like surface - they therefore
 * mainly appear in the port's <b>lush</b> dimensions and on the ~2 % of random surfaces that happen
 * to be dirt/grass. {@code cave_vines} and {@code spore_blossom} hang from <i>any</i> solid ceiling,
 * {@code glow_lichen} needs one of the stone blocks 26.3 hard-codes (so it is guaranteed by the
 * dripstone stone band), and {@code ore_copper} needs {@code #minecraft:stone_ore_replaceables}.
 *
 * <h2>How many and which</h2>
 * A random dimension gets <b>2–4 distinct</b> features out of the twenty-three ({@link #pickIds(int)}).
 * The M65 batch raised the old 1–3 to 2–4 so the extra high-version content is actually seen, while
 * still never stacking all of them: each placed feature is a full vanilla decoration step's worth of
 * placement attempts (e.g. {@code pointed_dripstone} is 192–256 attempts per chunk), and stacking
 * twenty-three of those on top of the 32 random features would be a noticeable chunk-generation cost.
 *
 * <h2>Determinism and scope</h2>
 * The choice is a pure function of the dimension's {@code generatorSeed} (SplitMix64, same
 * {@link Seeds#mix64} primitive as the rest of the package): no {@code Math.random()}, no
 * {@code java.util.Random}, no {@code InfinityConfig} entry, no cache. Two dimensions with the same
 * seed always get the same list, in every session and on every machine.
 *
 * <h2>M39: random-block basalt (and coral)</h2>
 *
 * <p>The user clarified on 2026-11-24 that the vanilla basalt/coral decoration of a random dimension
 * is <b>a goal to change, not a bug</b>: the two basalt placed features should usually grow out of
 * random decorative blocks. {@link #resolve(Registry, List)} therefore returns rebuilt copies of
 * {@code basalt_pillar} and {@code large_basalt_columns} (see
 * {@link net.jhjack.infinity.worldgen.feature.BasaltFeatureTrees}) whose block providers are
 * {@link net.jhjack.infinity.worldgen.feature.RandomPaletteProvider}; every other id is unchanged.
 * The rebuild is switchable with {@code decor.basaltRandom} (default {@code true}) and its material
 * mode/chance/pool are the {@code decor.*} keys of
 * {@link net.jhjack.infinity.worldgen.ContentTuning}. The 20w14 coral palette (legacy indices
 * 53/54/55) gets the same treatment in {@code MiscGroup} ({@code decor.coral*}). The vanilla biome
 * patches ({@code soul_sand_valley}, {@code warm_ocean}) keep their vanilla blocks — a mod cannot
 * change a vanilla biome's generation settings.
 *
 * <p>The resolved list is <b>runtime only</b>: it is not part of the level stem codec (this mod never
 * serialises a random dimension's stem) and it is not stored in the save. Rebuilding the level
 * re-resolves the same ids from the same seed.
 */
public final class ModernFeatures {

    /**
     * Salt of the modern-feature coin: ASCII {@code "MODERNL1"}.
     *
     * <p>Deliberately different from {@link RandomWorldPlan#LUSH_SALT} ({@code "LUSH"}) and from the
     * sky-islands salt {@code 0x9E3779B97F4A7C15L}, so the modern list is not correlated with the
     * other two deterministic coins of the same {@code generatorSeed}.
     */
    public static final long MODERN_SALT = 0x4D4F4445524E4C31L;

    /** Minimum number of modern features a dimension gets (M65: raised from 1 to 2). */
    public static final int MIN_PICKS = 2;

    /** Maximum number of modern features a dimension gets (M65: raised from 3 to 4). */
    public static final int MAX_PICKS = 4;

    /**
     * Step used when a resolved holder cannot be matched back to the curated table (a direct/keyless
     * holder, or an id outside the table). {@code UNDERGROUND_DECORATION} is the step most of the
     * list already uses and is the one that is valid in every 26.3 dimension type.
     */
    public static final GenerationStep.Decoration FALLBACK_STEP =
            GenerationStep.Decoration.UNDERGROUND_DECORATION;

    /**
     * The curated table, in canonical order: {@code bare id -> vanilla step}.
     *
     * <p>{@link LinkedHashMap} on purpose: {@link #pickIds(int)} shuffles indices of {@link #IDS},
     * so the order of this map defines the shuffle and must never be reordered casually (a reorder
     * changes which dimension gets which feature, though not the distribution).
     */
    private static final Map<String, GenerationStep.Decoration> CURATED = curatedTable();

    /** The curated ids in canonical order, for tests / logs / {@link #pickIds(int)}. */
    public static final List<String> IDS = List.copyOf(CURATED.keySet());

    /** Missing ids already warned about, so a data pack without 26.3's features logs once per id. */
    private static final Set<String> MISSING_LOGGED = ConcurrentHashMap.newKeySet();

    /**
     * M39: the curated ids whose vanilla feature tree is rebuilt with a random block provider
     * ({@link BasaltFeatureTrees}). Empty when {@code decor.basaltRandom=false}.
     */
    public static final List<String> REBUILT_IDS = BasaltFeatureTrees.IDS;

    /**
     * Identity of every rebuilt {@code PlacedFeature} (its {@code Holder.direct} value) → curated id.
     *
     * <p>The rebuilt trees are direct holders with no registry key, so
     * {@link #stepOf(Holder)} could not recover their decoration step from the key alone; this weak
     * identity map remembers it. Weak keys: once the dimension's generator (and with it the rebuilt
     * feature) is collected, the entry goes away. Only two entries per created dimension are ever
     * added, and reads happen once per biome-settings build.
     */
    private static final Map<PlacedFeature, String> REBUILT_STEPS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Warned-once set of rebuild failures (a data pack could remove/replace the vanilla features). */
    private static final Set<String> REBUILD_FAILED_LOGGED = ConcurrentHashMap.newKeySet();

    /** Salt that separates the basalt palette seed from the modern-pick salt. */
    private static final long REBUILD_SALT = 0x52454255494C445FL;   // "REBUILD_"

    private ModernFeatures() {}

    private static Map<String, GenerationStep.Decoration> curatedTable() {
        Map<String, GenerationStep.Decoration> table = new LinkedHashMap<>();
        // LAKES: the two sulfur-cave features that need a free water column around them, exactly
        // where vanilla sulfur_caves asks for them.
        table.put("rooted_sulfur_spring", GenerationStep.Decoration.LAKES);
        table.put("sulfur_pool", GenerationStep.Decoration.LAKES);
        // LOCAL_MODIFICATIONS: the "big blob" features. Vanilla runs geodes before the ore and
        // underground-decoration passes, so a geode is never cut by an ore vein or a sculk patch.
        table.put("amethyst_geode", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        table.put("large_dripstone", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        // UNDERGROUND_DECORATION: the small speleothems and stone-hugging growths.
        table.put("dripstone_cluster", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        table.put("pointed_dripstone", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        table.put("sulfur_spike_cluster", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        table.put("sculk_vein", GenerationStep.Decoration.UNDERGROUND_DECORATION);
        // VEGETAL_DECORATION: patches that paint a surface, even though the lush-cave one lives
        // underground; vanilla puts both of them in this step.
        table.put("pale_moss_patch", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("lush_caves_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        // The nether pair (M14): the carpet of roots/small fungi vanilla grows on nylium. They are
        // appended after the ten M13 ids so the existing canonical order (and therefore the shuffle
        // identity of the earlier picks) reads unchanged in the source; the Fisher-Yates over 14
        // indices is of course a different permutation, see the M14 note.
        table.put("crimson_forest_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("warped_forest_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        // The two vanilla basalt decorations, at the step each vanilla biome uses:
        // soul_sand_valley runs basalt_pillar in LOCAL_MODIFICATIONS (its JSON index 2) and
        // basalt_deltas runs large_basalt_columns in SURFACE_STRUCTURES (its JSON index 4).
        table.put("basalt_pillar", GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        table.put("large_basalt_columns", GenerationStep.Decoration.SURFACE_STRUCTURES);
        // -----------------------------------------------------------------------------------
        // M65: high-version content (1.17 .. 26.3). Appended after the M13/M14 ids so the earlier
        // canonical order reads unchanged in the source (the 23-index Fisher-Yates is of course a
        // different permutation, and MIN_PICKS/MAX_PICKS changed too - see the M65 note).
        //
        // Cave growths: independent of the biome, hang from any solid ceiling (their placed feature
        // scans for one) and degrade to nothing where the random terrain has no cave.
        table.put("cave_vines", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("spore_blossom", GenerationStep.Decoration.VEGETAL_DECORATION);
        // 26.3 puts glow_lichen in VEGETAL_DECORATION in every overworld biome (deep_dark too), with
        // its own surface_relative_threshold_filter that keeps it underground. It can only attach to
        // the stone-like block list hard-coded in its JSON, which the dripstone stone band guarantees.
        table.put("glow_lichen", GenerationStep.Decoration.VEGETAL_DECORATION);
        // Surface / cave vegetation of the 1.17-1.21 biomes. Trees and flowers need a dirt-like
        // surface; the port's random ground rarely is one, so they mainly show up in lush dimensions.
        table.put("rooted_azalea_tree", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("trees_cherry", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("trees_mangrove", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("pale_garden_vegetation", GenerationStep.Decoration.VEGETAL_DECORATION);
        table.put("flower_pale_garden", GenerationStep.Decoration.VEGETAL_DECORATION);
        // The copper ore needs #minecraft:stone_ore_replaceables; cheap (16 attempts/chunk).
        table.put("ore_copper", GenerationStep.Decoration.UNDERGROUND_ORES);
        return java.util.Collections.unmodifiableMap(table);
    }

    // ---------------------------------------------------------------------------------------
    // The 2-4 draw
    // ---------------------------------------------------------------------------------------

    /**
     * The 2–4 distinct curated ids of one dimension.
     *
     * <p>Purely integer/SplitMix64 arithmetic on {@code generatorSeed}:
     *
     * <pre>
     * state  = Seeds.mix64(generatorSeed ^ MODERN_SALT)
     * count  = 2 + floorMod(state >>> 33, 3)                 // 2, 3 or 4, uniform-ish
     * shuffle the 23 curated indices with SplitMix64(state + golden)   // Fisher-Yates
     * pick the first `count` indices, sort them, map to ids
     * </pre>
     *
     * <p>The result is sorted by canonical table order (not by draw order), so the returned list is
     * stable and a log line reads the same for the same dimension every time. The same seed always
     * yields the same list: this is a pure function, not a cached or config-driven choice.
     *
     * @param generatorSeed {@code DimensionSpec#generatorSeed()}
     * @return 2–4 distinct ids from {@link #IDS}, in canonical table order
     */
    public static List<String> pickIds(int generatorSeed) {
        List<String> all = IDS;
        long state = Seeds.mix64(generatorSeed ^ MODERN_SALT);
        int count = MIN_PICKS + Math.floorMod((int) (state >>> 33), MAX_PICKS - MIN_PICKS + 1);
        count = Math.min(count, all.size());

        int[] order = new int[all.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        // Fisher-Yates over the canonical indices, driven by the same SplitMix64 finaliser.
        for (int i = order.length - 1; i > 0; i--) {
            state = Seeds.mix64(state + 0x9E3779B97F4A7C15L);
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        int[] chosen = Arrays.copyOf(order, count);
        Arrays.sort(chosen);

        List<String> picked = new ArrayList<>(count);
        for (int index : chosen) {
            picked.add(all.get(index));
        }
        return List.copyOf(picked);
    }

    // ---------------------------------------------------------------------------------------
    // Registry resolution
    // ---------------------------------------------------------------------------------------

    /** One resolved modern feature: its step, the server holder and the bare curated id. */
    public record Pick(GenerationStep.Decoration step, Holder<PlacedFeature> feature, String id) {

        public Pick {
            if (step == null || feature == null || id == null || id.isEmpty()) {
                throw new IllegalArgumentException("incomplete modern feature pick: " + id);
            }
        }
    }

    /**
     * Maps curated ids onto the running server's {@code PLACED_FEATURE} registry.
     *
     * <p>An id that is not registered (a data pack removed it, or a future 26.x renamed it) is
     * <b>skipped</b> — never an exception, never a half-built feature. The warning is emitted once
     * per id per JVM ({@link #MISSING_LOGGED}); the caller still gets the remaining picks. Ids
     * outside the curated table are looked up too (the {@code step}/{@code id} pair can then be used
     * by tests), and their step falls back to {@link #FALLBACK_STEP}.
     *
     * <h2>M39: basalt rebuild</h2>
     *
     * <p>When {@code decor.basaltRandom} is on (the default), {@code basalt_pillar} and
     * {@code large_basalt_columns} are returned as <b>rebuilt copies</b> of the vanilla feature tree
     * whose block providers are {@link net.jhjack.infinity.worldgen.feature.RandomPaletteProvider}
     * (see {@link BasaltFeatureTrees}). The placement modifiers are copied from the registry entry,
     * so only the material changes. Every other id returns the registry holder unchanged.
     *
     * <p>The palette seed is derived from the dimension's modern-pick salt (the deterministic id
     * list itself), because this method has no access to {@code DimensionSpec#generatorSeed()}:
     * {@link #resolve(Registry, List, long)} exists for callers that do have it (a two-line wiring
     * change in {@code RandomWorldPlan}) and is documented in
     * {@code docs/research/92-spawn-and-decorative-replacement.md}. Both variants are pure functions:
     * the same dimension always yields the same blocks.
     *
     * @param registry the server's {@code Registries.PLACED_FEATURE}
     * @param ids      the ids from {@link #pickIds(int)}, or any {@code minecraft:} id
     * @return the resolved picks, in the order given, duplicates removed
     */
    public static List<Pick> resolve(Registry<PlacedFeature> registry, @Nullable List<String> ids) {
        return resolve(registry, ids, saltForIds(ids));
    }

    /**
     * {@link #resolve(Registry, List)} with an explicit dimension salt.
     *
     * <p>Intended for a caller that has the dimension's {@code generatorSeed}: the basalt palette
     * then becomes a pure function of the dimension seed instead of of the resolved id list.
     *
     * @param dimensionSalt any stable 64-bit value of the dimension (usually
     *                      {@code DimensionSpec#generatorSeed()} for the port)
     */
    public static List<Pick> resolve(Registry<PlacedFeature> registry, @Nullable List<String> ids,
                                     long dimensionSalt) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<Pick> picks = new ArrayList<>(ids.size());
        Set<String> seen = new LinkedHashSet<>();
        for (String rawId : ids) {
            String id = normalize(rawId);
            if (id.isEmpty() || !seen.add(id)) {
                continue;
            }
            ResourceKey<PlacedFeature> key = keyOf(id);
            Optional<Holder.Reference<PlacedFeature>> holder = key == null
                    ? Optional.empty()
                    : registry.get(key);
            if (holder.isEmpty()) {
                if (MISSING_LOGGED.add(id)) {
                    InfinityMod.LOGGER.warn("[modern] placed feature minecraft:{} is not registered;"
                            + " skipping it for this dimension", id);
                }
                continue;
            }
            if (BasaltFeatureTrees.supports(id) && ContentTuning.basaltRandom()) {
                Holder<PlacedFeature> rebuilt = rebuild(id, holder.get(), dimensionSalt);
                if (rebuilt != null) {
                    picks.add(new Pick(stepOf(id), rebuilt, id));
                    continue;
                }
            }
            picks.add(new Pick(stepOf(id), holder.get(), id));
        }
        return List.copyOf(picks);
    }

    /**
     * The rebuilt holder of one basalt id, or {@code null} when the rebuild failed (never fatal).
     *
     * <p>A failure is a WARN once per id: a data pack could replace the vanilla feature with an
     * incompatible one, and a random dimension must still generate in that case (the vanilla holder
     * is then used as-is).
     */
    private static @Nullable Holder<PlacedFeature> rebuild(String id, Holder<PlacedFeature> vanilla,
                                                           long dimensionSalt) {
        try {
            PlacedFeature rebuilt = BasaltFeatureTrees.rebuild(id,
                    vanilla.value().placement(), Seeds.mix64(dimensionSalt ^ idSalt(id)));
            Holder<PlacedFeature> holder = Holder.direct(rebuilt);
            REBUILT_STEPS.put(rebuilt, id);
            if (InfinityMod.LOGGER.isDebugEnabled()) {
                InfinityMod.LOGGER.debug("[modern] rebuilt minecraft:{} with a random block provider",
                        id);
            }
            return holder;
        } catch (Throwable t) {
            if (REBUILD_FAILED_LOGGED.add(id)) {
                InfinityMod.LOGGER.warn("[modern] could not rebuild minecraft:{} with random blocks;"
                        + " keeping the vanilla feature: {}", id, t.toString());
            }
            return null;
        }
    }

    /** The palette salt of one curated id ({@code Seeds.mix64(FNV1a64(id) ^ REBUILD_SALT)}). */
    public static long idSalt(String id) {
        return Seeds.mix64(fnv1a64(normalize(id)) ^ REBUILD_SALT);
    }

    /**
     * The stable salt of an id list: the fallback dimension seed of the 2-arg {@link #resolve}.
     *
     * <p>{@link #pickIds(int)} is a pure function of the dimension seed, so its output list is a
     * stable per-dimension identity. Folding it into a SplitMix64 seed keeps the basalt palette
     * deterministic per dimension even without the raw seed (dimensions that picked the same modern
     * list share the same palette, which is acceptable and documented).
     */
    public static long saltForIds(@Nullable List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return REBUILD_SALT;
        }
        long hash = 0xCBF29CE484222325L;
        for (String rawId : ids) {
            String id = normalize(rawId);
            hash = Seeds.mix64(hash ^ fnv1a64(id));
        }
        return hash;
    }

    /** FNV-1a 64 of a string: fully specified and stable across JVMs (no {@code String#hashCode}). */
    private static long fnv1a64(String text) {
        long hash = 0xCBF29CE484222325L;
        for (int i = 0; i < text.length(); i++) {
            hash ^= text.charAt(i);
            hash *= 0x100000001B3L;
        }
        return hash;
    }

    /**
     * Strips the {@code minecraft:} namespace so a curated id and a resolved holder id compare
     * equal; any other namespace is kept verbatim.
     */
    public static String normalize(@Nullable String id) {
        if (id == null) {
            return "";
        }
        String trimmed = id.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        int colon = trimmed.indexOf(':');
        if (colon < 0) {
            return trimmed;
        }
        return "minecraft".equals(trimmed.substring(0, colon))
                ? trimmed.substring(colon + 1)
                : trimmed;
    }

    /** The curated step of an id, or {@link #FALLBACK_STEP} when it is not in the table. */
    public static GenerationStep.Decoration stepOf(@Nullable String id) {
        return CURATED.getOrDefault(normalize(id), FALLBACK_STEP);
    }

    /**
     * The curated step of a resolved holder.
     *
     * <p>The list {@code RandomWorldPlan} passes to the generator is just
     * {@code List<Holder<PlacedFeature>>}, so this is how
     * {@link net.jhjack.infinity.worldgen.RandomFeatureFactory} recovers the step of each entry. A
     * registry reference carries its key; a direct holder (tests, or the M39 basalt rebuild) cannot
     * and gets {@link #FALLBACK_STEP} — except for the rebuilt basalt trees, whose id/step is
     * remembered in {@link #REBUILT_STEPS} when {@link #resolve} builds them. All holders this mod
     * produces come from {@link #resolve}, so the fallback never triggers in production.
     */
    public static GenerationStep.Decoration stepOf(@Nullable Holder<PlacedFeature> feature) {
        if (feature == null) {
            return FALLBACK_STEP;
        }
        if (feature.unwrapKey().isEmpty()) {
            String rebuiltId = REBUILT_STEPS.get(feature.value());
            if (rebuiltId != null) {
                return stepOf(rebuiltId);
            }
        }
        return feature.unwrapKey()
                .map(key -> stepOf(key.identifier().toString()))
                .orElse(FALLBACK_STEP);
    }

    /** {@code true} when {@code id} (bare or namespaced) is rebuilt with a random block provider. */
    public static boolean isRebuilt(@Nullable String id) {
        return BasaltFeatureTrees.supports(id == null ? "" : id);
    }

    /** The curated ids whose vanilla tree is rebuilt, for diagnostics and tests. */
    public static List<String> rebuiltIds() {
        return REBUILT_IDS;
    }

    /** {@code true} when {@code id} (with or without namespace) is one of the curated ids. */
    public static boolean isCurated(@Nullable String id) {
        return CURATED.containsKey(normalize(id));
    }

    /** The curated table, for diagnostics and the research note. */
    public static Map<String, GenerationStep.Decoration> curated() {
        return CURATED;
    }

    /**
     * {@code minecraft:amethyst_geode} for the bare curated id {@code amethyst_geode}.
     *
     * <p>{@code tryParse} (not {@code parse}) so a malformed id from a future data pack turns into a
     * skipped entry instead of an exception during level creation.
     */
    private static @Nullable ResourceKey<PlacedFeature> keyOf(String id) {
        Identifier identifier = id.indexOf(':') < 0
                ? Identifier.tryParse("minecraft:" + id)
                : Identifier.tryParse(id);
        return identifier == null ? null : ResourceKey.create(Registries.PLACED_FEATURE, identifier);
    }

    /** The ids only, for the {@code [worldplan] modern=[…]} log line. */
    public static List<String> ids(List<Pick> picks) {
        List<String> ids = new ArrayList<>(picks.size());
        for (Pick pick : picks) {
            ids.add(pick.id());
        }
        return List.copyOf(ids);
    }

    /** {@code [amethyst_geode, sulfur_pool]} — the payload of the worldplan log line. */
    public static String describe(List<Pick> picks) {
        return String.join(", ", ids(picks));
    }

    @Override
    public String toString() {
        return "ModernFeatures" + IDS;
    }
}
