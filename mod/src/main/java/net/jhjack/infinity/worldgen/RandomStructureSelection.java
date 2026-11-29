package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.jhjack.infinity.worldgen.random.PlanTuning;
import net.jhjack.infinity.worldgen.random.Seeds;

/**
 * Which 1.16 structure <i>types</i> a generated biome gets — an exact replay of 20w14's
 * {@code GeneratedBiome} RNG.
 *
 * <h2>Original</h2>
 * {@code GeneratedBiome(Random)} seeds one {@link Random} with the biome id and then, <b>in this
 * order</b>:
 *
 * <pre>
 * Biome.random(random)                                            // climate + effects (see RandomBiomeFactory)
 * Util.randomObjectStream(random, 4,  Registry.CARVER)            // 0..3 carvers
 * Util.randomObjectStream(random, 32, Registry.ENTITY_TYPE)       // 0..31 spawners
 * Util.randomObjectStream(random, 5,  Registry.STRUCTURE_FEATURE) // 0..4 structures   &lt;-- this class
 * 32 x (random decoration step, random feature + config, random decorator + config)
 * </pre>
 *
 * <p>{@code Util.randomObjectStream(random, n, registry)} is
 * {@code IntStream.range(0, random.nextInt(n)).mapToObj(k -> registry.getRandom(random)).distinct()},
 * i.e. the <i>number</i> of draws is itself random (0..n-1) and — the part that is easy to get wrong —
 * the stream is <b>interleaved</b>: {@code distinct()} pulls one element at a time, so each index draw
 * is immediately followed by that element's own draws before the next index is drawn. Replaying the
 * structure draw therefore requires replaying the carver and spawner draws too, which is what this
 * class does.
 *
 * <p>The spawner values are no longer thrown away: {@link #replaySpawners(Random)} returns them for
 * {@link RandomSpawnerFactory}, which turns them into the generated biome's 26.3 mob table. Sharing
 * the replay (instead of duplicating the call order in the spawner factory) is what keeps the
 * structure draw at the same RNG position.
 *
 * <h2>What "structure type" means here</h2>
 * The index into 20w14's {@code Registry.STRUCTURE_FEATURE}, whose registration order is fixed by
 * {@code StructureFeatureIO} (see {@link #OLD_NAMES}). {@link #modernId(int)} maps it onto a 26.3
 * structure id, or {@code null} when 26.3 has no counterpart (only {@code ship} is in that state).
 *
 * <h2>Why the configs are only partly exposed</h2>
 * The original also draws a random config per structure (probability, village start pool, …). 26.3
 * structures carry their config in the data pack, so the port cannot reuse those draws for content;
 * they are nevertheless <b>replayed</b> in {@link #replayConfig(Random, int, float[])} because they
 * move the RNG forward and would otherwise change the <i>later</i> structure indices.
 *
 * <p>Two of the values are not just RNG noise: 1.16 mineshafts and buried treasure use a per-biome
 * probability instead of a spacing, and reproducing their original density in 26.3's
 * {@code StructurePlacement} needs that exact probability. {@link #probabilities(int)} replays the
 * same stream and exposes those two values; everything else is still replayed only to stay aligned.
 *
 * <h2>M39: config consumption without touching the stream</h2>
 *
 * <p>The M39 tuning keys of this area ({@code structure.count.*}, {@code structure.all.count.*},
 * {@code structure.modern.count.*}, {@code structure.weight.*}) are consumed <b>strictly after the
 * draws</b>: the replay above — its {@code nextInt}/{@code nextFloat} bounds, its order and its call
 * count — is frozen by the golden vectors of {@code RandomStructureSelectionTest} and by the M39
 * wiring test, and no config value may move it. Concretely:
 *
 * <ul>
 *   <li>{@link #draw(int)} and {@link #probabilities(int)} stay the raw replay;
 *   <li>{@link #legacyStructures(int)} applies {@code structure.count.min/max}: it truncates the
 *       drawn list, and when the configured minimum asks for more types it extends it from a
 *       <b>separate</b> SplitMix64 stream ({@link #extensionIndices}) rather than the replay
 *       {@link Random} (which cannot draw more without changing its own sequence);
 *   <li>{@link #allStructures(int)} / {@link #modernOnly(int)} apply their ranges by taking
 *       more/less entries of the <i>already computed</i> Fisher-Yates permutation, so their stream
 *       is untouched as well;
 *   <li>{@link #applyConfiguredWeights} reweights the already drawn ids per slot with a separate
 *       SplitMix64 roll and has an explicit identity fast path when every weight is 1.
 * </ul>
 *
 * <p><b>Default config = pre-M39, bit for bit.</b> Every range default equals the old constant
 * ({@code 0..4}, {@code 0..6}, {@code 0..2}) and every weight default is 1, so the identity paths
 * above are taken and the produced lists are the old ones. The wiring test pins this with frozen
 * SHA-256 digests of 200 positive + 200 negative biome ids per pool and with the exact RNG call
 * traces of the replay.
 */
public final class RandomStructureSelection {

    /** {@code Registry.CARVER} size in 1.16 (cave, nether_cave, canyon, underwater_canyon, underwater_cave). */
    public static final int CARVER_COUNT = 5;
    /** {@code Registry.ENTITY_TYPE} size in 1.16 (106 registered types). */
    public static final int ENTITY_TYPE_COUNT = 106;
    /** {@code Registry.STRUCTURE_FEATURE} size in 1.16 — the bound of the structure index draw. */
    public static final int STRUCTURE_COUNT = 17;
    /** {@code GenerationStep.Decoration} values in 1.16. */
    public static final int DECORATION_STEP_COUNT = 8;
    /** {@code randomObjectStream(random, 32, …)} draws {@code nextInt(32)} times, so at most 31 types. */
    public static final int MAX_SPAWNERS = 31;
    /** {@code randomObjectStream(random, 5, …)} draws {@code nextInt(5)} times, so at most 4 types. */
    public static final int MAX_STRUCTURES = 4;

    /**
     * The 1.16 structure features in {@code Registry.STRUCTURE_FEATURE} registration order
     * ({@code StructureFeatureIO.java:19-35}), i.e. the index space of the draw.
     */
    public static final List<String> OLD_NAMES = List.of(
            "mineshaft",          // 0
            "pillager_outpost",   // 1
            "fortress",           // 2  (Feature.NETHER_BRIDGE)
            "stronghold",         // 3
            "jungle_temple",      // 4
            "ocean_ruin",         // 5
            "desert_pyramid",     // 6
            "igloo",              // 7
            "swamp_hut",          // 8
            "monument",           // 9  (ocean monument)
            "endcity",            // 10
            "mansion",            // 11 (woodland mansion)
            "buried_treasure",    // 12
            "shipwreck",          // 13
            "village",            // 14
            "nether_fossil",      // 15
            "ship");              // 16 (G03.ShipFeature — 20w14 only)

    /**
     * 26.3 counterpart per index, {@code null} = no vanilla equivalent.
     *
     * <p>Names are the 26.3 {@code data/minecraft/worldgen/structure/*} ids. Deviations from a
     * literal 1:1 mapping, documented on purpose:
     * <ul>
     *   <li>{@code ocean_ruin} → {@code ocean_ruin_cold}; 26.3 split the type in two and only one can
     *       be used without doubling the draws;</li>
     *   <li>{@code village} → {@code village_plains}; 26.3 has five village variants and the port has
     *       no biome variant information at this point;</li>
     *   <li>{@code ship} → {@code null}: 26.3 has no ship structure (it was the 20w14 April-Fools-only
     *       "end ship at y=50/100/150"), so {@link #modernId(int)} reports "no vanilla counterpart".
     *       The <i>port</i> does have one — {@code infinity:ship} — which {@link #modernOrPortId(int)}
     *       returns and {@code GeneratedStructureRegistry} registers.</li>
     * </ul>
     */
    private static final List<String> MODERN_IDS = List.of(
            "mineshaft",
            "pillager_outpost",
            "fortress",
            "stronghold",
            "jungle_pyramid",
            "ocean_ruin_cold",
            "desert_pyramid",
            "igloo",
            "swamp_hut",
            "monument",
            "end_city",
            "mansion",
            "buried_treasure",
            "shipwreck",
            "village_plains",
            "nether_fossil",
            "");   // ship: no counterpart

    // ---------------------------------------------------------------------------------------
    // M65: the modern-only supplement (26.3 structures the 1.16 registry never had)
    // ---------------------------------------------------------------------------------------

    /**
     * Maximum number of <b>modern-only</b> structures a generated biome gets (0..2).
     *
     * <p>The supplement is additive: {@link #draw(int)} still produces exactly the 20w14 list, in the
     * original order, and {@link #modernOnly(int)} is drawn from its own independent stream, so this
     * batch cannot move the 1.16 draw by so much as one {@code nextInt}.
     */
    public static final int MAX_MODERN_STRUCTURES = 2;

    /**
     * Salt of the modern-only stream: ASCII {@code "MODERNSTRUCT"}, folded to the first eight bytes
     * {@code "MODERNST"} = {@code 0x4D4F4445524E5354}.
     *
     * <p>Deliberately its own salt: the supplement must be uncorrelated with the 1.16 replay (which
     * is seeded by the raw biome id) and with every other SplitMix64 coin of the port
     * ({@code MODERNL1} of {@code ModernFeatures}, {@code LUSH}, the sky-islands coin). The stream is
     * {@code Seeds.mix64(salt ^ (oldId+1)*K1 + (slot+1)*K2)}, i.e. the documented
     * {@code Seeds.mix64("MODERNSTRUCT", oldId, slot)} call with the constant folded in
     * ({@link Seeds} only takes a {@code long}).
     */
    public static final long MODERN_STRUCTURE_SALT = 0x4D4F4445524E5354L;

    /** Golden-ratio increment of the SplitMix64 permutation, same primitive as the other coins. */
    private static final long MODERN_GOLDEN = 0x9E3779B97F4A7C15L;

    /**
     * The six modern-only candidates, in canonical (log) order.
     *
     * <p>All of them are 26.3 structures the 1.16 registry did not have and every one already belongs
     * to a vanilla {@code structure_set}, so {@code GeneratedStructureRegistry} can copy that set's
     * placement (spacing / separation / salt) instead of inventing one. {@code ruined_portal} and
     * {@code abandoned_camp} are <i>families</i>; {@link #modernOnly(int)} resolves them to one concrete
     * vanilla structure id (see {@link #RUINED_PORTAL_VARIANTS} and
     * {@link #ABANDONED_CAMP_VARIANTS}).
     */
    public static final List<String> MODERN_CANDIDATES = List.of(
            "bastion_remnant",     // nether_complexes set
            "ruined_portal",       // ruined_portals set (seven looks, including the nether one)
            "ancient_city",        // ancient_cities set
            "trail_ruins",         // trail_ruins set
            "trial_chambers",      // trial_chambers set
            "abandoned_camp",      // abandoned_camp set (six of its eighteen looks)
            // Variants of the 1.16 structure types that the old 16-type draw could not express:
            // the port's draw maps each type to exactly one concrete 26.3 key, so these would
            // otherwise never enter a random dimension. They belong to the same vanilla sets as
            // their base type, so the placement can be copied unchanged.
            "mineshaft_mesa",      // mineshafts set
            "shipwreck_beached",   // shipwrecks set
            "ocean_ruin_warm",     // ocean_ruins set
            "village_desert",      // villages set
            "village_savanna",     // villages set
            "village_snowy",       // villages set
            "village_taiga",       // villages set
            "ruined_portal_nether"); // ruined_portals set (nether look; the terrain need not be nether)

    /**
     * The {@code ruined_portal} looks, in the order the variant index is drawn.
     *
     * <p>26.3 has seven: the generic {@code ruined_portal} plus desert / jungle / swamp / mountain /
     * ocean / nether. All seven are kept: a random dimension is not the nether, but a ruined portal
     * is a ruined structure (not a working portal), so the nether look is still a legitimate random
     * find. Keeping all seven also makes every 26.3 ruined-portal structure id reachable.
     */
    public static final List<String> RUINED_PORTAL_VARIANTS = List.of(
            "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle", "ruined_portal_swamp",
            "ruined_portal_mountain", "ruined_portal_ocean", "ruined_portal_nether");

    /**
     * All eighteen {@code abandoned_camp} looks, grouped by the 20w14 temperature band they fit.
     *
     * <p>26.3 ships eighteen biome-specific camp templates. The port keeps all of them reachable:
     * the generated biome's own temperature picks one of the three groups below and a second
     * deterministic draw picks one look inside that group. This avoids a snowy camp in a desert
     * while still making every 26.3 structure key reachable across random dimensions.
     */
    private static final List<String> ABANDONED_CAMP_COLD = List.of(
            "abandoned_camp_snowy_taiga", "abandoned_camp_taiga",
            "abandoned_camp_old_growth_pine_taiga", "abandoned_camp_old_growth_spruce_taiga",
            "abandoned_camp_pale_garden");
    private static final List<String> ABANDONED_CAMP_TEMPERATE = List.of(
            "abandoned_camp_birch_forest", "abandoned_camp_forest", "abandoned_camp_flower_forest",
            "abandoned_camp_meadow", "abandoned_camp_old_growth_birch_forest",
            "abandoned_camp_dappled_forest", "abandoned_camp_windswept_forest",
            "abandoned_camp_swamp", "abandoned_camp_cherry_grove");
    private static final List<String> ABANDONED_CAMP_WARM = List.of(
            "abandoned_camp_savanna", "abandoned_camp_bamboo_jungle",
            "abandoned_camp_sparse_jungle", "abandoned_camp_wooded_badlands");

    /** All eighteen looks in canonical cold -> temperate -> warm order (diagnostics / tests). */
    public static final List<String> ABANDONED_CAMP_VARIANTS;
    static {
        List<String> all = new ArrayList<>(ABANDONED_CAMP_COLD);
        all.addAll(ABANDONED_CAMP_TEMPERATE);
        all.addAll(ABANDONED_CAMP_WARM);
        ABANDONED_CAMP_VARIANTS = List.copyOf(all);
    }

    /**
     * Exclusive upper bounds of the five interior temperature bands; the sixth band is everything
     * above. 20w14's biome temperature is {@code nextFloat() * 3}, i.e. {@code [0, 3)}, so the bands
     * are {@code <0.5}, {@code <1.0}, {@code <1.5}, {@code <2.2}, {@code <2.7}, {@code else}.
     */
    private static final float[] CAMP_TEMPERATURE_BOUNDS = {0.5F, 1.0F, 1.5F, 2.2F, 2.7F};

    /** The 1.16 index of {@code ship} — the one type 26.3 has no vanilla counterpart for.
     *
     * <p>20w14's structure registry (index 16) is <i>not</i> a vanilla structure: it is
     * {@code G03.ShipFeature}, which starts three end ships at y = 50/100/150 in every even/even
     * chunk. The port supplies it as the runtime structure {@code infinity:ship} (see
     * {@code world/special/g03/ShipStructures}), so the index maps to that id instead of being
     * dropped.
     */
    public static final int SHIP_INDEX = 16;

    /** The port-supplied 26.3 id of {@link #SHIP_INDEX}. */
    public static final String SHIP_MODERN_ID = "infinity:ship";

    /** Maximum number of structures a biome draws in the unified "all" pool (M36.3). */
    public static final int MAX_ALL_STRUCTURES = 6;

    /** Salt of the unified all-structure stream (ASCII "ALLSTRUC"). */
    private static final long ALL_STRUCTURE_SALT = 0x414C4C5354525543L;

    /**
     * The unified pool of the default {@code structurePool=all} mode: the sixteen 1.16 types, the
     * port's {@code infinity:ship}, and every M36 modern family. Each family resolves to a concrete
     * 26.3 key (ruined_portal / abandoned_camp get one of their looks), so the whole 52-key
     * {@code BuiltinStructures} set is reachable.
     *
     * <p>Package visible so the M39 wiring test can assert the pool cap without duplicating the list.
     */
    static final List<String> ALL_CANDIDATES;
    static {
        List<String> all = new ArrayList<>(List.of(
                "mineshaft", "pillager_outpost", "fortress", "stronghold", "jungle_pyramid",
                "ocean_ruin_cold", "desert_pyramid", "igloo", "swamp_hut", "monument", "end_city",
                "mansion", "buried_treasure", "shipwreck", "village_plains", "nether_fossil",
                SHIP_MODERN_ID));
        all.addAll(MODERN_CANDIDATES);
        ALL_CANDIDATES = List.copyOf(all);
    }

    private RandomStructureSelection() {}

    // ---------------------------------------------------------------------------------------
    // M39: configuration consumption (structure.count.* / structure.weight.*)
    // ---------------------------------------------------------------------------------------
    //
    // The pre-M39 draw constants above stay the *stream*: the replay Random of `draw(int)` is
    // consumed exactly as 20w14 consumed it (golden vectors and probability captures pin it), so
    // every configured knob below acts strictly *after* the draws, on the resulting list:
    //
    //  - structure.count.min/max       -> clamp / extend the number of ids (legacy pool)
    //  - structure.all.count.min/max   -> same for the unified `structurePool=all` pool
    //  - structure.modern.count.min/max-> same for the modern-only pool
    //  - structure.weight.*            -> deterministic post-draw reweighting of every id
    //
    // The defaults are the old constants, and each helper has an explicit identity fast path, so
    // the default config reproduces the pre-M39 lists bit for bit (unit test
    // `StructureSelectionTuningTest` pins the frozen SHA-256 of 200 ids per pool).

    /** SplitMix64 golden increment, same primitive the other M39 coins use. */
    private static final long STRUCTURE_GOLDEN = 0x9E3779B97F4A7C15L;

    /**
     * Salt of the deterministic <b>legacy count-extension</b> stream.
     *
     * <p>Only read when {@code structure.count.min} asks for more types than the 20w14 replay drew
     * (the replay itself cannot draw more without changing its {@code nextInt} calls). A separate
     * SplitMix64 stream picks the missing 1.16 indices, so the replay random is not touched and the
     * default ({@code min=0}) never reaches this code.
     */
    private static final long STRUCTURE_EXTENSION_SALT = 0x5354_4558_544CL; // "STEXT L" folded

    /**
     * Salt of the deterministic <b>structure-weight</b> stream (M39 {@code structure.weight.*}).
     *
     * <p>The intended call is {@code Seeds.mix64(dimensionId ^ oldBiomeId ^ idSalt)}. The port's
     * structure selection is per <i>biome</i> by design — the client recomputes it from the biome id,
     * {@code GeneratedStructureRegistry} caches the wrappers per biome id, and two dimensions that
     * share a biome id must see the same list — so no dimension id enters the stream; the salt
     * domain is {@code oldId} plus the slot index instead. Everything is integer arithmetic and
     * therefore identical on both sides of a connection.
     */
    private static final long STRUCTURE_WEIGHT_SALT = 0x5354_5257_524DL; // "STRWRM"

    /**
     * The families {@code PlanTuning.structureWeights()} names, in that map's order
     * ({@code STRUCTURE_WEIGHTS} in {@code PlanTuning}).
     */
    private static final List<String> WEIGHT_FAMILIES = List.of(
            "mineshaft", "pillagerOutpost", "fortress", "stronghold", "ship", "ruinedPortal",
            "ancientCity", "trialChambers", "netherFossil");

    /** The concrete 26.3 id a weighted pick of each family maps onto (all of them have a placement). */
    private static final List<String> WEIGHT_FAMILY_IDS = List.of(
            "mineshaft", "pillager_outpost", "fortress", "stronghold", SHIP_MODERN_ID, "ruined_portal",
            "ancient_city", "trial_chambers", "nether_fossil");

    /**
     * The weight family of a concrete drawn structure id, or {@code null} when the id has no
     * {@code structure.weight.*} key (the other 26.3 structures keep their pre-M39 share and can
     * only be replaced while weights are active).
     *
     * <p>Variants belong to their base family ({@code mineshaft_mesa} -> mineshaft, every
     * {@code ruined_portal_*} look -> ruinedPortal), so a weighted pick of the family keeps the
     * concrete variant that happened to be drawn.
     */
    static String weightFamily(String modernId) {
        if (modernId == null) {
            return null;
        }
        String path = modernId;
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        if (path.equals("mineshaft") || path.equals("mineshaft_mesa")) {
            return "mineshaft";
        }
        if (path.startsWith("ruined_portal")) {
            return "ruinedPortal";
        }
        return switch (path) {
            case "pillager_outpost" -> "pillagerOutpost";
            case "fortress" -> "fortress";
            case "stronghold" -> "stronghold";
            case "ship" -> "ship";
            case "ancient_city" -> "ancientCity";
            case "trial_chambers" -> "trialChambers";
            case "nether_fossil" -> "netherFossil";
            default -> null;
        };
    }

    /** The configured weight of one family; the map is in {@link #WEIGHT_FAMILIES} order. */
    private static int weightOf(Map<String, Integer> weights, String family) {
        Integer weight = weights.get(family);
        return weight == null ? 1 : weight;
    }

    /** The total configured weight of the nine families, or {@code 0} when every weight is 0. */
    private static int totalWeight(Map<String, Integer> weights) {
        int total = 0;
        for (String family : WEIGHT_FAMILIES) {
            total += weightOf(weights, family);
        }
        return total;
    }

    /**
     * The per-slot {@code u} of the weight remap: {@code mix64(salt ^ (oldId+1)*K1 ^ (slot+1)*K2)}.
     *
     * <p>Package visible for the wiring test, which pins "same seed -> same result" and the
     * distribution of the reweighting. The slot is the position inside the already drawn list, so
     * two pools with the same list length use the same per-slot stream.
     */
    static long structureWeightSeed(int oldId, int slot) {
        long z = STRUCTURE_WEIGHT_SALT
                ^ (0xD1B54A32D192ED03L * (oldId + 1L))
                ^ (0xC2B2AE3D27D4EB4FL * (slot + 1L));
        return Seeds.mix64(z);
    }

    /**
     * The deterministic [0,1) roll of one weight slot ({@code u} of the M39 remap).
     *
     * <p>{@code (mix64(...) >>> 11) * 2^-53} is the same 53-bit unit-interval conversion the other
     * M39 coins use; it never returns 1.0, so an inverse-CDF bucket is always inside the table.
     */
    static double structureWeightRoll(int oldId, int slot) {
        return ((structureWeightSeed(oldId, slot) >>> 11) * 0x1.0p-53);
    }

    /**
     * M39 {@code structure.weight.*}: reweights every already-drawn id of one biome.
     *
     * <p>Per slot (position in the drawn list) a separate SplitMix64 roll {@code u} selects one of
     * the nine weighted families by inverse CDF over their configured weights. When the selected
     * family is the drawn id's own family the id is kept (this preserves the variant, e.g. a drawn
     * {@code mineshaft_mesa}); otherwise the id is replaced by that family's canonical 26.3 id.
     * Ids with no key are always replaced (they have an implicit default share of 1 in the same
     * table, but no key to tune). The result is de-duplicated in first-occurrence order, so the
     * remap can only shrink a list, never grow/duplicate it.
     *
     * <p><b>Default = identity by an explicit fast path</b>: when no {@code structure.weight.*} key
     * differs from 1, {@link PlanTuning#structureWeightsActive()} is false and the drawn list is
     * returned unchanged — the pre-M39 content is reproduced bit for bit without reading a single
     * weight, and an all-zero table is identity too (there is nothing to weight by).
     */
    static List<String> applyConfiguredWeights(List<String> ids, int oldId) {
        if (ids.isEmpty()) {
            return ids;
        }
        if (!PlanTuning.structureWeightsActive()) {
            return ids;
        }
        Map<String, Integer> weights = PlanTuning.structureWeights();
        int total = totalWeight(weights);
        if (total <= 0) {
            return ids;
        }
        Set<String> seen = new LinkedHashSet<>(ids.size());
        List<String> remapped = new ArrayList<>(ids.size());
        for (int slot = 0; slot < ids.size(); slot++) {
            String drawn = ids.get(slot);
            double roll = structureWeightRoll(oldId, slot) * total;
            int bucket = Math.min((int) roll, total - 1);
            String family = null;
            int cumulative = 0;
            for (String candidate : WEIGHT_FAMILIES) {
                cumulative += weightOf(weights, candidate);
                if (bucket < cumulative) {
                    family = candidate;
                    break;
                }
            }
            String effective = drawn;
            if (family != null && !family.equals(weightFamily(drawn))) {
                effective = WEIGHT_FAMILY_IDS.get(WEIGHT_FAMILIES.indexOf(family));
            }
            if (seen.add(effective)) {
                remapped.add(effective);
            }
        }
        return List.copyOf(remapped);
    }

    /**
     * The configured count range for one pool, clamped into the pool size and the drawn count.
     *
     * <p>The pair itself is repaired by {@link net.jhjack.infinity.config.TuningSupport} (min &gt;
     * max warns and swaps); here the only additional repairs are "never below 0", "never above the
     * pool", and "never above {@code drawn} when the pool cannot be extended" — which is exactly the
     * old behaviour for the default ranges ({@code 0..4}, {@code 0..6}, {@code 0..2}).
     */
    private static int configuredCount(int drawnCount, int[] range, int poolSize) {
        int min = Math.max(0, Math.min(range[0], poolSize));
        int max = Math.max(0, Math.min(range[1], poolSize));
        if (min > max) {
            min = max;
        }
        return Math.max(min, Math.min(max, drawnCount));
    }

    /**
     * The missing 1.16 indices an over-minimum legacy count has to add, in a deterministic order.
     *
     * <p>Runs on a separate SplitMix64 stream (never on the replay {@link Random}): a Fisher-Yates
     * permutation of the not-drawn indices, first {@code need} entries. The default
     * {@code structure.count.min=0} never calls this.
     */
    private static List<Integer> extensionIndices(int oldId, List<Integer> drawn, int need) {
        if (need <= 0) {
            return List.of();
        }
        List<Integer> missing = new ArrayList<>(STRUCTURE_COUNT);
        Set<Integer> drawnSet = new LinkedHashSet<>(drawn);
        for (int index = 0; index < STRUCTURE_COUNT; index++) {
            if (!drawnSet.contains(index)) {
                missing.add(index);
            }
        }
        int take = Math.min(need, missing.size());
        if (take <= 0) {
            return List.of();
        }
        int[] order = new int[missing.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        long state = Seeds.mix64(STRUCTURE_EXTENSION_SALT ^ (0xD1B54A32D192ED03L * (oldId + 1L)));
        for (int i = order.length - 1; i > 0; i--) {
            state = Seeds.mix64(state + STRUCTURE_GOLDEN);
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        List<Integer> extras = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            extras.add(missing.get(order[i]));
        }
        return extras;
    }

    /** The 1.16 name of a drawn index, for logs. */
    public static String oldName(int index) {
        return index >= 0 && index < OLD_NAMES.size() ? OLD_NAMES.get(index) : "unknown(" + index + ")";
    }

    /** The 26.3 structure id string of a drawn index, or {@code null} when there is no counterpart. */
    public static String modernId(int index) {
        if (index < 0 || index >= MODERN_IDS.size()) {
            return null;
        }
        String id = MODERN_IDS.get(index);
        return id.isEmpty() ? null : id;
    }

    /**
     * {@link #modernId(int)} plus the port-supplied {@code infinity:ship} for {@link #SHIP_INDEX}.
     *
     * <p>Kept separate from {@link #modernId(int)} on purpose: the latter stays "what 26.3 ships",
     * while this one is "what the <i>port</i> can generate", which is what
     * {@code GeneratedStructureRegistry} registers. Ids returned here may carry a namespace
     * ({@code infinity:ship}) or be bare vanilla paths ({@code mineshaft}).
     */
    public static String modernOrPortId(int index) {
        return index == SHIP_INDEX ? SHIP_MODERN_ID : modernId(index);
    }

    /**
     * The two per-biome probabilities the original draws for frequency-based structures.
     *
     * <p>Both are {@code float} in 20w14 ({@code MineshaftConfiguration#probability},
     * {@code BuriedTreasureConfiguration#probability}) and {@code 0} means "this biome did not draw
     * that type". A drawn probability is never 0 in practice ({@code nextFloat()} returns 0 with
     * probability 2<sup>-24</sup>), so the sentinel is unambiguous.
     *
     * @param mineshaftProbability       {@code nextFloat() / 2} of the mineshaft config
     * @param buriedTreasureProbability  {@code nextFloat() / 20} of the buried treasure config
     */
    public record Probabilities(float mineshaftProbability, float buriedTreasureProbability) {

        /** Neither mineshaft nor buried treasure was drawn. */
        public static final Probabilities NONE = new Probabilities(0.0F, 0.0F);
    }

    /**
     * The per-biome probabilities of the two frequency-based 1.16 structures.
     *
     * <p>Replays exactly the same stream as {@link #draw(int)} — biome prefix, carvers, spawners, and
     * the interleaved structure index/config draws — recording the values at the points where the
     * original's {@code MineshaftConfiguration.random} and {@code BuriedTreasureConfiguration.random}
     * produced them. This is the value 26.3's {@code StructurePlacement} must use; the 26.3 data pack
     * probabilities (0.004 and 0.01) are the <i>vanilla biome</i> defaults, not 20w14's random ones.
     *
     * <p>Deterministic: depends on {@code oldId} only.
     */
    public static Probabilities probabilities(int oldId) {
        float[] capture = new float[2];
        drawInto(oldId, capture);
        return new Probabilities(capture[0], capture[1]);
    }

    /**
     * {@code MineshaftConfiguration.random}'s {@code nextFloat() / 2} for {@code oldId}, i.e. the
     * original per-chunk mineshaft probability (mean 0.25), or {@code 0} when the biome did not draw a
     * mineshaft.
     */
    public static float mineshaftProbability(int oldId) {
        return probabilities(oldId).mineshaftProbability();
    }

    /**
     * {@code BuriedTreasureConfiguration.random}'s {@code nextFloat() / 20} for {@code oldId}, i.e. the
     * original per-chunk buried treasure probability (mean 0.025), or {@code 0} when the biome did not
     * draw buried treasure.
     */
    public static float buriedTreasureProbability(int oldId) {
        return probabilities(oldId).buriedTreasureProbability();
    }

    /**
     * The distinct structure indices of one biome id, in draw order — the <b>raw</b> 20w14 replay.
     *
     * <p>Deterministic: {@code draw(id)} always returns the same list, on both sides and across
     * sessions, because it replays the original {@link Random} stream exactly. The M39
     * {@code structure.count.*} keys are deliberately <b>not</b> applied here: this method is the
     * pristine replay (golden-pinned, also the source of the {@link #probabilities(int)} capture).
     * The configured legacy list — what {@code GeneratedStructureRegistry} registers — is
     * {@link #legacyStructures(int)}.
     *
     * @return 0..{@value #MAX_STRUCTURES} distinct indices; empty is a legitimate original outcome
     */
    public static List<Integer> draw(int oldId) {
        return drawInto(oldId, null);
    }

    /**
     * The single replay shared by {@link #draw(int)} and {@link #probabilities(int)}.
     *
     * @param capture optional two-element array; when non-null, {@code [0]} receives the mineshaft
     *                probability and {@code [1]} the buried treasure probability at the moment their
     *                configs are drawn. Draws nothing itself, so it cannot move the stream.
     */
    private static List<Integer> drawInto(int oldId, float[] capture) {
        return drawWith(new Random(oldId), oldId, capture);
    }

    /**
     * {@link #drawInto(int, float[])} with an externally supplied (id-seeded) {@link Random}.
     *
     * <p>Package visible so the M39 wiring test can pass a recording {@link Random} and pin the
     * <b>exact call sequence</b> of the replay (which the config consumption must never disturb).
     * Production callers always use {@link #drawInto(int, float[])}; the contract is that this
     * method consumes exactly the documented 20w14 draws and nothing else.
     *
     * @param random   a {@code new Random(oldId)} (or a recording subclass for the unit test)
     * @param oldId    the 1.16 biome id (used only for diagnostics / future salts)
     * @param capture   optional two-element probability capture, see
     *                 {@link #drawInto(int, float[])}
     */
    static List<Integer> drawWith(Random random, int oldId, float[] capture) {
        // 1) Biome.random + BiomeSpecialEffects.random — the same draws the biome object used.
        RandomBiomeFactory.drawPrefix(random);
        // 2) carvers, then spawners: their per-element draws move the stream to the structure draw.
        replayCarvers(random);
        replaySpawners(random);
        // 3) the structure draw itself.
        int count = random.nextInt(MAX_STRUCTURES + 1);
        Set<Integer> distinct = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            int index = random.nextInt(STRUCTURE_COUNT);
            if (distinct.add(index)) {
                replayConfig(random, index, capture);
            }
        }
        return List.copyOf(distinct);
    }

    /**
     * One first-occurrence spawner draw of the original stream.
     *
     * <p>The four values are exactly what 20w14 fed into
     * {@code new Biome.SpawnerData(entityType, weight, minCount, maxCount)}:
     * {@code entityTypeIndex} is the 1.16 {@code Registry.ENTITY_TYPE} index (0..105),
     * {@code minCount} = {@code nextInt(4)}, {@code maxCountInclusive} = {@code minCount +
     * nextInt(4)} and {@code weight} = {@code nextInt(20) + 1}. The 1.16 index is kept rather than
     * resolved here so the replay stays free of registry access; {@link RandomSpawnerFactory} owns
     * the 1.16 → 26.3 mapping.
     *
     * @param entityTypeIndex    1.16 entity-type registry index
     * @param minCount           inclusive minimum group size
     * @param maxCountInclusive  inclusive maximum group size
     * @param weight             spawn weight, 1..20
     */
    record SpawnerDraw(int entityTypeIndex, int minCount, int maxCountInclusive, int weight) {}

    /**
     * {@code Util.randomObjectStream(random, 4, Registry.CARVER)}:
     * {@code nextInt(4)} count, then per element {@code nextInt(5)}; for each first occurrence
     * {@code nextInt(2)} (the {@code GenerationStep.Carving}) and {@code nextFloat()} (the carver's
     * probability).
     *
     * <p>Package visible because {@link RandomSpawnerFactory} has to start its spawner replay at the
     * same point, and duplicating the call order is exactly how the two drift apart.
     */
    static void replayCarvers(Random random) {
        int count = random.nextInt(4);
        Set<Integer> seen = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            int carver = random.nextInt(CARVER_COUNT);
            if (seen.add(carver)) {
                random.nextInt(2);      // GenerationStep.Carving: AIR / LIQUID
                random.nextFloat();     // ProbabilityCarverBase#randomConfig: f / 2
            }
        }
    }

    /**
     * {@code Util.randomObjectStream(random, 32, Registry.ENTITY_TYPE)}: {@code nextInt(32)} count,
     * then per element {@code nextInt(106)}; for each first occurrence
     * {@code nextInt(4)} (minCount), {@code nextInt(4)} (maxCount delta), {@code nextInt(20)}
     * (weight). The spawner draws happen <i>before</i> the {@code SpawnerData} constructor's weight
     * draw in the original.
     *
     * <p>The per-element values are returned for {@link RandomSpawnerFactory}, which turns them into
     * a 26.3 {@code MobSpawnSettings}. The draws themselves are unchanged, so the structure stream
     * that follows this replay is untouched.
     *
     * @return one entry per first occurrence, in draw order; never contains a repeated index
     */
    static List<SpawnerDraw> replaySpawners(Random random) {
        int count = random.nextInt(MAX_SPAWNERS + 1);
        Set<Integer> seen = new LinkedHashSet<>();
        List<SpawnerDraw> draws = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int entity = random.nextInt(ENTITY_TYPE_COUNT);
            if (seen.add(entity)) {
                int min = random.nextInt(4);            // j = minCount
                int max = min + random.nextInt(4);      // k = maxCount delta
                int weight = random.nextInt(20) + 1;    // weight = n + 1
                draws.add(new SpawnerDraw(entity, min, max, weight));
            }
        }
        return draws;
    }

    /**
     * The per-structure draws that follow an index draw in the original:
     * {@code addFeatureStart(randomEnum(Decoration), structure.random2(random))}.
     *
     * <p>Decoration first ({@code nextInt(8)}), then the structure's own random config. Only five of
     * the 17 structures have a non-trivial config factory; the other twelve use
     * {@code NoneFeatureConfiguration::random}, which draws nothing.
     *
     * <p>The two probability-based configs are recorded into {@code capture} when asked for; the
     * recording happens between the original's draws and changes neither their order nor their count.
     */
    private static void replayConfig(Random random, int index, float[] capture) {
        random.nextInt(DECORATION_STEP_COUNT);   // GenerationStep.Decoration
        switch (index) {
            case 0 -> {                          // MineshaftConfiguration.random
                float f = random.nextFloat();    // probability = f / 2
                if (capture != null) {
                    capture[0] = f / 2.0F;
                }
                random.nextInt(2);               // MineshaftFeature.Type
            }
            case 5 -> {                          // OceanRuinConfiguration.random
                random.nextInt(2);               // OceanRuinFeature.Type
                random.nextFloat();              // largeProbability = f / 5
                random.nextFloat();              // clusterProbability = f / 10
            }
            case 12 -> {                         // BuriedTreasureConfiguration.random
                float f = random.nextFloat();    // probability = f / 20
                if (capture != null) {
                    capture[1] = f / 20.0F;
                }
            }
            case 13 -> random.nextBoolean();     // ShipwreckConfiguration.random: isBeached
            case 14 -> {                         // VillageConfiguration.random
                random.nextInt(5);               // start pool (plains/desert/savanna/snowy/taiga)
                random.nextInt(10);              // size
            }
            default -> {                         // NoneFeatureConfiguration.random: 0 draws
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // M65: modern-only draw
    // ---------------------------------------------------------------------------------------

    /**
     * The {@code slot}-th value of the modern-only stream of one biome id.
     *
     * <p>The documented call is {@code Seeds.mix64("MODERNSTRUCT", oldId, slot)}; {@link Seeds} only
     * takes a {@code long}, so the ASCII salt is folded to {@link #MODERN_STRUCTURE_SALT} here. The
     * two affine terms are the usual SplitMix64 spreading constants, so adjacent ids and slots do not
     * share a stream. Everything is integer arithmetic: stable across sessions, machines and both
     * sides of a connection.
     *
     * @param oldId the 1.16 biome id
     * @param slot  the stream slot (0 = the count/permutation, 100+ = the ruined-portal variant)
     */
    public static long modernStructureSeed(int oldId, int slot) {
        long z = MODERN_STRUCTURE_SALT
                ^ (0xD1B54A32D192ED03L * (oldId + 1L))
                ^ (0xC2B2AE3D27D4EB4FL * (slot + 1L));
        return Seeds.mix64(z);
    }

    /**
     * The configured {@code structure.modern.count.min/max} <b>modern-only</b> structure ids of one
     * biome (default {@code 0..2}, i.e. exactly the pre-M39 {@link #MAX_MODERN_STRUCTURES}).
     *
     * <p>Independent of {@link #draw(int)}: the count and the Fisher-Yates permutation of
     * {@link #MODERN_CANDIDATES} are driven exclusively by {@link #modernStructureSeed(int, int)}, so
     * the 1.16 structure list (and every index / probability it produces) is untouched. The result is
     * sorted by {@link #MODERN_CANDIDATES} order, so the list reads the same on every call.
     *
     * <p>{@code ruined_portal} resolves to one of the six overworld looks and {@code abandoned_camp}
     * to one of six temperature bands; both are deterministic functions of the biome id. A candidate
     * can only appear once (the draw is without replacement).
     *
     * <p><b>M39 wiring (post-draw only).</b> The stream is always replayed as before (same
     * {@code floorMod(state >>> 33, MAX_MODERN_STRUCTURES + 1)} count, same permutation); the
     * configured range then clamps the number of permutation entries taken. A larger configured max
     * takes further entries of the <i>already computed</i> permutation, a smaller one truncates, and
     * a configured min above the drawn count extends the same way — so no {@code nextInt} and no
     * stream state changes. The pool (14 candidates) caps the result. {@code structure.weight.*} is
     * applied afterwards (see {@link #applyConfiguredWeights}).
     *
     * @param oldId the 1.16 biome id
     * @return 0..{@value #MAX_MODERN_STRUCTURES} (or the configured range) distinct concrete 26.3
     *         structure ids, in canonical candidate order
     */
    public static List<String> modernOnly(int oldId) {
        long state = modernStructureSeed(oldId, 0);
        int drawn = Math.floorMod((int) (state >>> 33), MAX_MODERN_STRUCTURES + 1);
        int count = configuredCount(drawn, PlanTuning.structureModernCountRange(),
                MODERN_CANDIDATES.size());

        int[] order = new int[MODERN_CANDIDATES.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = order.length - 1; i > 0; i--) {
            state = Seeds.mix64(state + MODERN_GOLDEN);
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        int[] chosen = Arrays.copyOf(order, count);
        Arrays.sort(chosen);

        // A candidate family can resolve to a concrete id another candidate already produced
        // (ruined_portal may roll the nether look while ruined_portal_nether is also drawn), so the
        // resolved list must be de-duplicated. The draw itself stays without replacement.
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>(count);
        for (int index : chosen) {
            ids.add(resolveModernCandidate(MODERN_CANDIDATES.get(index), oldId, index));
        }
        return applyConfiguredWeights(List.copyOf(ids), oldId);
    }

    /**
     * The configured {@code structure.all.count.min/max} distinct structure ids of one generated
     * biome in the unified {@code structurePool=all} mode (M36.3; default {@code 0..6}, i.e. exactly
     * the pre-M39 {@link #MAX_ALL_STRUCTURES}).
     *
     * <p>One independent SplitMix64 stream per biome id: the count is 0..6 and a Fisher-Yates
     * permutation over {@link #ALL_CANDIDATES} chooses the entries without replacement. The old
     * 0..4 1.16 draw is <b>not</b> replayed here: the user asked for one pool of 26.3 structures
     * instead of a legacy prefix plus a modern suffix. The legacy prefix is still available through
     * {@link #legacyStructures(int)} for {@code structurePool=legacy} and for the golden tests.
     *
     * <p><b>M39 wiring (post-draw only).</b> The stream above is replayed unchanged; the configured
     * count range only decides how many entries of the already computed 31-entry permutation are
     * taken (truncation below the drawn count, extension above it), so the default {@code 0..6}
     * reproduces the old list bit for bit. {@code structure.weight.*} is applied afterwards.
     *
     * @param oldId the 1.16 biome id (the seed of the random biome content)
     * @return 0..6 (or the configured range, capped at the 31-entry pool) distinct concrete 26.3
     *         structure ids (families resolved to one look)
     */
    public static List<String> allStructures(int oldId) {
        long state = allStructureSeed(oldId, 0);
        int drawn = Math.floorMod((int) (state >>> 33), MAX_ALL_STRUCTURES + 1);
        int count = configuredCount(drawn, PlanTuning.structureAllCountRange(),
                ALL_CANDIDATES.size());

        int[] order = new int[ALL_CANDIDATES.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = order.length - 1; i > 0; i--) {
            state = Seeds.mix64(state + MODERN_GOLDEN);
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        int[] chosen = Arrays.copyOf(order, count);
        Arrays.sort(chosen);

        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>(count);
        for (int index : chosen) {
            ids.add(resolveModernCandidate(ALL_CANDIDATES.get(index), oldId, index));
        }
        return applyConfiguredWeights(List.copyOf(ids), oldId);
    }

    /** The structures of one biome for the configured pool: all 26.3 structures or 20w14-only. */
    public static List<String> structuresFor(int oldId, boolean allStructures) {
        return allStructures ? allStructures(oldId) : legacyStructures(oldId);
    }

    /**
     * The configured {@code structure.count.min/max} 20w14 structure list of one biome: the 1.16
     * types the replay drew (with {@code ship} mapped to the port's id), default {@code 0..4} and
     * therefore exactly the pre-M39 list. This is what {@code structurePool=legacy} selects and what
     * {@code GeneratedStructureRegistry} registers.
     *
     * <p>{@link #draw(int)} stays the raw, golden-pinned replay (and the {@code probabilities}
     * captures are recorded inside it); the configured range is applied here, strictly after the
     * draws:
     *
     * <ul>
     *   <li>drawn list longer than {@code structure.count.max} -> truncated (first N in draw order);</li>
     *   <li>drawn list shorter than {@code structure.count.min} -> extended with missing 1.16 indices
     *       from the separate deterministic {@link #extensionIndices} stream (never the replay
     *       {@link Random}); the 17-entry registry caps the result;</li>
     *   <li>default {@code 0..4} -> neither branch runs, bit-identical to pre-M39.</li>
     * </ul>
     *
     * <p>{@code structure.weight.*} is applied afterwards (see {@link #applyConfiguredWeights}).
     */
    public static List<String> legacyStructures(int oldId) {
        List<Integer> drawn = draw(oldId);
        int count = configuredCount(drawn.size(), PlanTuning.structureCountRange(), STRUCTURE_COUNT);
        List<Integer> indices;
        if (count < drawn.size()) {
            indices = drawn.subList(0, count);
        } else if (count > drawn.size()) {
            indices = new ArrayList<>(drawn);
            indices.addAll(extensionIndices(oldId, drawn, count - drawn.size()));
        } else {
            indices = drawn;
        }
        List<String> ids = new ArrayList<>(indices.size());
        for (int index : indices) {
            String modern = modernOrPortId(index);
            if (modern != null) {
                ids.add(modern);
            }
        }
        return applyConfiguredWeights(List.copyOf(ids), oldId);
    }

    /** The independent SplitMix64 stream of {@link #allStructures(int)}. */
    private static long allStructureSeed(int oldId, int slot) {
        long z = ALL_STRUCTURE_SALT
                ^ (0xD1B54A32D192ED03L * (oldId + 1L))
                ^ (0xC2B2AE3D27D4EB4FL * (slot + 1L));
        return Seeds.mix64(z);
    }

    /** One canonical candidate → the concrete 26.3 structure id a biome gets. */
    private static String resolveModernCandidate(String candidate, int oldId, int candidateIndex) {
        return switch (candidate) {
            case "ruined_portal" -> {
                long draw = modernStructureSeed(oldId, 100 + candidateIndex);
                int variant = Math.floorMod((int) (draw >>> 32), RUINED_PORTAL_VARIANTS.size());
                yield RUINED_PORTAL_VARIANTS.get(variant);
            }
            case "abandoned_camp" -> {
                List<String> band = switch (campTemperatureBand(oldId)) {
                    case 0, 1 -> ABANDONED_CAMP_COLD;
                    case 2, 3 -> ABANDONED_CAMP_TEMPERATE;
                    default -> ABANDONED_CAMP_WARM;
                };
                long draw = modernStructureSeed(oldId, 300 + candidateIndex);
                yield band.get(Math.floorMod((int) (draw >>> 32), band.size()));
            }
            default -> candidate;
        };
    }

    /**
     * The 0..5 temperature band of a generated biome, used to pick the {@code abandoned_camp} look.
     *
     * <p>Pure and <b>config-free</b>: it replays the very biome prefix {@link #drawInto(int, float[])}
     * replays and reads the 20w14 temperature ({@code nextFloat() * 3}, band bounds
     * {@link #CAMP_TEMPERATURE_BOUNDS}). It deliberately does not go through
     * {@code RandomBiomeFactory.spec(int)}, because that one resolves the ambient-sound palette from
     * the configuration; only the surface block names of the returned spec depend on it, but the
     * structure draw must not read any config at all.
     */
    public static int campTemperatureBand(int oldId) {
        float temperature = RandomBiomeFactory.drawPrefix(new Random(oldId)).temperature();
        for (int band = 0; band < CAMP_TEMPERATURE_BOUNDS.length; band++) {
            if (temperature < CAMP_TEMPERATURE_BOUNDS[band]) {
                return band;
            }
        }
        return CAMP_TEMPERATURE_BOUNDS.length;
    }
}
