package net.jhjack.infinity.worldgen.spawn;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import org.jspecify.annotations.Nullable;

/**
 * The M41-B4 <b>dimension-context spawn supplement</b> (owner: spawnfix-b).
 *
 * <h2>The problem it fixes</h2>
 *
 * <p>Every {@code _generated} biome gets a 20w14 spawn table: an id-seeded draw of 0–31 entity
 * indices from the 1.16 registry, of which at most 63 are live 26.3 mobs
 * ({@code RandomSpawnerFactory}). That draw knows nothing about the <b>dimension</b>, so a random
 * dimension whose sea is water can be a real ocean world with no fish entry at all, and a nether-style
 * dimension with a lava sea usually has no strider. The M41 census (206 dimensions, 60 s window each)
 * measured the symptom: cod 1/206 dimensions, salmon 3/206, tropical_fish 4/206, pufferfish 1/206,
 * strider 9/206, glow_squid 19/206, turtle 0/206 (see {@code docs/research/113-m41b-dimension-spawns.md}).
 *
 * <h2>What it does</h2>
 *
 * <p>{@link net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator#getMobsAt} is the one
 * place where 26.3 asks "which mobs may spawn <i>here</i>" ({@code NaturalSpawner} calls it for every
 * natural spawn attempt, per category and position). Each such generator carries the
 * {@link DimensionSpawnContext} of its own dimension (installed by
 * {@code RandomWorldPlan#create}) and this class appends the context-matching entries:
 *
 * <table>
 *   <caption>supplemented entries</caption>
 *   <tr><th>dimension context</th><th>category</th><th>appended entries</th></tr>
 *   <tr><td>water body ({@code IN_WATER} placeable)</td><td>WATER_AMBIENT</td>
 *       <td>cod, salmon, tropical_fish, pufferfish</td></tr>
 *   <tr><td>water body</td><td>MONSTER</td><td>drowned (its own
 *       {@code SpawnPlacements#checkDrownedSpawnRules} keeps it IN_WATER + dark)</td></tr>
 *   <tr><td>lava sea ({@code IN_LAVA} placeable)</td><td>CREATURE</td>
 *       <td>strider (its own placement keeps it on a lava surface)</td></tr>
 * </table>
 *
 * <p>Everything else returns the biome's own table unchanged. The vanilla {@code SpawnPlacements}
 * entries of all five mob types already exist in 26.3 (nothing has to be registered, and this class
 * never touches {@code SpawnPlacements}), so the appended entries can only ever materialise on a
 * real water/lava block: a dimension without the matching fluid never sees a spawn, which is why the
 * no-fluid case is skipped at the table instead of "adding dead entries".
 *
 * <h2>Deduplication</h2>
 *
 * <p>A biome's own table is checked by entity id before anything is appended: a {@code _generated}
 * biome whose 20w14 draw already contains e.g. cod keeps exactly one cod entry, and a vanilla-keyed
 * biome (an ocean, a lush cave, a dimension's {@code extraBiomes}) keeps its own vanilla fish without
 * a duplicate. This is why the supplement is safe for "legacy" dimensions whose biomes are ordinary
 * vanilla biomes.
 *
 * <h2>Determinism</h2>
 *
 * <p>The appended set is a pure function of {@code (dimension id, dimension context, category,
 * config)}. The weight of every appended entry is base weight + a 0–2 hash of
 * {@code (dimension id, entity id)} ({@link #weightSeed}), so two dimensions with the same context
 * still differ, and the same dimension always produces the same table on client/server and across
 * restarts. No RNG stream of the 20w14 biome/decoration/spawner draws is consumed.
 */
public final class DimensionSpawnFactory {

    private DimensionSpawnFactory() {}

    /** Domain-separation tag of the per-dimension weight hash. */
    public static final String WEIGHT_TAG = "DIMSPAWN";

    /** The weight of one appended entry: base + {@code floorMod(weightSeed, 3)} (0–2). */
    public static final int WEIGHT_VARIATION = 3;

    /**
     * One spawn entry this class wants to append: an entity id plus the vanilla-ish weight and
     * group size. Registry-free on purpose (the pure unit tests use it without
     * {@code Bootstrap.bootStrap()}).
     *
     * @param entityId          26.3 entity id
     * @param weight            spawn weight ({@code 1..20})
     * @param minCount          inclusive minimum group size (always {@code >= 1})
     * @param maxCountInclusive inclusive maximum group size
     */
    public record PlannedSpawn(String entityId, int weight, int minCount, int maxCountInclusive) {

        public PlannedSpawn {
            Objects.requireNonNull(entityId, "entityId");
            if (weight < 1 || weight > 20) {
                throw new IllegalArgumentException("weight outside 1..20: " + weight);
            }
            if (minCount < 1 || maxCountInclusive < minCount) {
                throw new IllegalArgumentException(
                        "bad group size " + minCount + ".." + maxCountInclusive);
            }
        }
    }

    /** A declared candidate: base weight and base group size before the per-id variation. */
    private record Candidate(String entityId, int weight, int minCount, int maxCountInclusive) {}

    /** {@code WATER_AMBIENT}: the four vanilla fish; IN_WATER placement, no light requirement. */
    static final List<Candidate> WATER_FISH = List.of(
            new Candidate("minecraft:cod", 8, 2, 4),
            new Candidate("minecraft:salmon", 6, 1, 3),
            new Candidate("minecraft:tropical_fish", 7, 1, 2),
            new Candidate("minecraft:pufferfish", 4, 1, 2));

    /** {@code MONSTER}: only drowned; its own predicate needs water + darkness (kept by vanilla). */
    static final List<Candidate> WATER_MONSTERS = List.of(
            new Candidate("minecraft:drowned", 6, 1, 2));

    /** {@code CREATURE}: strider; its own predicate needs a lava surface (kept by vanilla). */
    static final List<Candidate> LAVA_CREATURES = List.of(
            new Candidate("minecraft:strider", 8, 1, 2));

    /** FNV-1a 64 of {@link #WEIGHT_TAG}; the same stable hash RandomSpawnerFactory uses. */
    private static final long WEIGHT_TAG_SALT = fnv1a64(WEIGHT_TAG);
    /** SplitMix64's golden gamma (the decoration streams' constant). */
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    // ---------------------------------------------------------------------------------------
    // Context
    // ---------------------------------------------------------------------------------------

    /**
     * The runtime context of one random dimension, derived from the <b>built</b> noise settings so
     * a persisted plan (weighted kind, void/flat/packed, lush water, amplified) is honoured.
     *
     * @param dimensionId   the 20w14 dimension id
     * @param generatorType the plan's generator family (clamped into {@code 0..2})
     * @param settings      the {@code NoiseGeneratorSettings} of the dimension
     */
    public static DimensionSpawnContext context(int dimensionId, int generatorType,
                                                NoiseGeneratorSettings settings) {
        Objects.requireNonNull(settings, "settings");
        int clampedType = Math.max(0, Math.min(2, generatorType));
        return DimensionSpawnContext.of(dimensionId, clampedType, fluidOf(settings.defaultFluid()),
                settings.seaLevel(), settings.noiseSettings().minY());
    }

    /**
     * The {@link DimensionSpawnContext.Fluid} of one terrain fluid state.
     *
     * <p>26.3's fluid picker fills with {@code NoiseGeneratorSettings#defaultFluid}, which the port
     * sets to the dimension's 20w14 liquid (water/lava), to air for void/flat/packed/lush-less
     * solid-liquid dimensions, or to water for a lush dimension. Anything that is neither water nor
     * lava is {@link DimensionSpawnContext.Fluid#NONE} — a solid "sea" cannot host a fish or a
     * strider, so the supplement is skipped explainably.
     *
     * @param state the settings' default fluid state, may be {@code null}
     */
    public static DimensionSpawnContext.Fluid fluidOf(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return DimensionSpawnContext.Fluid.NONE;
        }
        if (state.is(Blocks.WATER) || state.getFluidState().is(FluidTags.WATER)) {
            return DimensionSpawnContext.Fluid.WATER;
        }
        if (state.is(Blocks.LAVA) || state.getFluidState().is(FluidTags.LAVA)) {
            return DimensionSpawnContext.Fluid.LAVA;
        }
        // The 1/5 "random solid liquid" branch (or the mapped-away air): no fluid at all.
        return DimensionSpawnContext.Fluid.NONE;
    }

    // ---------------------------------------------------------------------------------------
    // The planned entries — pure, registry-free
    // ---------------------------------------------------------------------------------------

    /**
     * Whether this category can ever get an appended entry in {@code context}: the cheap
     * predicate the hot {@code getMobsAt} path checks <b>before</b> it touches the cache or builds
     * any list.
     */
    public static boolean supplements(MobCategory category, DimensionSpawnContext context) {
        Objects.requireNonNull(category, "category");
        if (context == null || !DimensionSpawnTuning.enabled()) {
            return false;
        }
        if (context.hasWaterBody()) {
            if (category == MobCategory.WATER_AMBIENT) {
                return DimensionSpawnTuning.waterFish();
            }
            if (category == MobCategory.MONSTER) {
                return DimensionSpawnTuning.drowned();
            }
        }
        return category == MobCategory.CREATURE && context.hasLavaSea()
                && DimensionSpawnTuning.strider();
    }

    /**
     * The entries this class wants to append for {@code category} in {@code context}, before the
     * registry check and before the duplicate filter (see {@link #filterDuplicates}).
     *
     * <p>Pure apart from the config switches ({@link DimensionSpawnTuning}); the weight of each
     * entry is {@code baseWeight + floorMod(weightSeed(dimensionId, entityId), 3)}.
     *
     * @return an empty list unless this category is one the dimension context actually supports
     */
    public static List<PlannedSpawn> plannedEntries(MobCategory category,
                                                    DimensionSpawnContext context) {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(context, "context");
        return plannedEntries(category, context.dimensionId(), context.hasWaterBody(),
                context.hasLavaSea());
    }

    /**
     * {@link #plannedEntries(MobCategory, DimensionSpawnContext)} with explicit context flags, so a
     * test can pin the water/lava decisions without building a full {@link DimensionSpawnContext}.
     *
     * <p>Config switches are still read: a disabled {@link DimensionSpawnTuning#enabled()} makes
     * every call return an empty list (the pre-M41-B4 tables).
     *
     * @param dimensionId 20w14 dimension id, only used for the deterministic weight hash
     * @param waterBody   whether the dimension has a water body (fish + drowned)
     * @param lavaSea     whether the dimension's sea is lava (strider)
     */
    public static List<PlannedSpawn> plannedEntries(MobCategory category, int dimensionId,
                                                    boolean waterBody, boolean lavaSea) {
        if (!DimensionSpawnTuning.enabled()) {
            return List.of();
        }
        List<Candidate> candidates;
        if (category == MobCategory.WATER_AMBIENT && waterBody) {
            candidates = DimensionSpawnTuning.waterFish() ? WATER_FISH : List.of();
        } else if (category == MobCategory.MONSTER && waterBody) {
            candidates = DimensionSpawnTuning.drowned() ? WATER_MONSTERS : List.of();
        } else if (category == MobCategory.CREATURE && lavaSea) {
            candidates = DimensionSpawnTuning.strider() ? LAVA_CREATURES : List.of();
        } else {
            return List.of();
        }
        List<PlannedSpawn> planned = new ArrayList<>(candidates.size());
        for (Candidate candidate : candidates) {
            int weight = candidate.weight()
                    + (int) Math.floorMod(weightSeed(dimensionId, candidate.entityId()),
                            (long) WEIGHT_VARIATION);
            planned.add(new PlannedSpawn(candidate.entityId(), weight, candidate.minCount(),
                    candidate.maxCountInclusive()));
        }
        return List.copyOf(planned);
    }

    /**
     * The deterministic per-(dimension, entity) weight offset seed:
     * {@code Seeds.mix64(FNV1a64("DIMSPAWN") + 0x9E3779B97F4A7C15 × (dimensionId + 1) +
     * FNV1a64(entityId) × 0xC2B2AE3D27D4EB4F)}.
     *
     * <p>Pure, stable across JVMs (no {@code String#hashCode}), and free of the 20w14 biome draws.
     */
    public static long weightSeed(int dimensionId, String entityId) {
        Objects.requireNonNull(entityId, "entityId");
        return Seeds.mix64(WEIGHT_TAG_SALT
                + GOLDEN * (dimensionId + 1L)
                + fnv1a64(entityId) * 0xC2B2AE3D27D4EB4FL);
    }

    /**
     * {@link #plannedEntries(MobCategory, int, boolean, boolean)} minus entries whose entity id is
     * already present in the biome's own table.
     *
     * <p>Pure and registry-free: {@code presentIds} is a set of 26.3 entity ids (see
     * {@link #presentIds}). Duplicates are dropped <b>by id</b>, so a vanilla ocean biome keeps its
     * vanilla cod weight and a 20w14 biome that already drew cod is not given a second cod entry.
     *
     * @param presentIds entity ids already in the table; never returned
     */
    public static List<PlannedSpawn> filterDuplicates(List<PlannedSpawn> planned,
                                                      Set<String> presentIds) {
        Objects.requireNonNull(planned, "planned");
        Objects.requireNonNull(presentIds, "presentIds");
        List<PlannedSpawn> missing = new ArrayList<>(planned.size());
        for (PlannedSpawn spawn : planned) {
            if (!presentIds.contains(spawn.entityId())) {
                missing.add(spawn);
            }
        }
        return List.copyOf(missing);
    }

    /** The entity ids of a biome table's {@code category} list, in table order. */
    public static Set<String> presentIds(WeightedList<MobSpawnSettings.SpawnerData> table) {
        Set<String> ids = new LinkedHashSet<>();
        if (table == null) {
            return ids;
        }
        for (Weighted<MobSpawnSettings.SpawnerData> entry : table.unwrap()) {
            ids.add(EntityType.getKey(entry.value().type()).toString());
        }
        return ids;
    }

    // ---------------------------------------------------------------------------------------
    // The runtime augmentation
    // ---------------------------------------------------------------------------------------

    /**
     * {@code base} plus the planned entries of this dimension context, for one category.
     *
     * <p>Returns {@code base} itself (same object) whenever nothing is to be appended, so the hot
     * {@code getMobsAt} path does not allocate for the 60–70 % of dimensions that have no water/lava
     * or for every category the supplement does not touch.
     *
     * <p>Registry-backed: entity ids are resolved against {@code BuiltInRegistries.ENTITY_TYPE} and
     * unknown/missing ids are skipped (never fatal). Before {@code Bootstrap.bootStrap()} nothing
     * resolves, so the result is {@code base} again — the server always bootstraps first.
     */
    public static WeightedList<MobSpawnSettings.SpawnerData> augment(
            WeightedList<MobSpawnSettings.SpawnerData> base, MobCategory category,
            DimensionSpawnContext context) {
        Objects.requireNonNull(base, "base");
        List<PlannedSpawn> planned = plannedEntries(category, context);
        if (planned.isEmpty()) {
            return base;
        }
        List<PlannedSpawn> missing = filterDuplicates(planned, presentIds(base));
        if (missing.isEmpty()) {
            return base;
        }
        WeightedList.Builder<MobSpawnSettings.SpawnerData> builder = WeightedList.builder();
        builder.addAll(base);
        boolean added = false;
        for (PlannedSpawn spawn : missing) {
            EntityType<?> type = registeredEntity(spawn.entityId());
            if (type == null || type.getCategory() == MobCategory.MISC) {
                continue;   // defensive; never feed MISC to SpawnerData (it rewrites to a pig)
            }
            builder.add(new MobSpawnSettings.SpawnerData(type,
                    UniformInt.of(spawn.minCount(), spawn.maxCountInclusive())), spawn.weight());
            added = true;
        }
        return added ? builder.build() : base;
    }

    /**
     * Resolves a 26.3 entity id, or {@code null} when this registry does not have it.
     *
     * <p>{@code BuiltInRegistries.ENTITY_TYPE} is a {@code DefaultedRegistry} whose default is
     * {@code minecraft:pig}: {@code getValue} answers <i>pig</i> for an unknown id, so the existence
     * check must be {@code containsKey}. A malformed id is treated like a missing one.
     */
    private static @Nullable EntityType<?> registeredEntity(String entityId) {
        try {
            Identifier key = Identifier.parse(entityId);
            if (!BuiltInRegistries.ENTITY_TYPE.containsKey(key)) {
                return null;
            }
            return BuiltInRegistries.ENTITY_TYPE.getValue(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** FNV-1a 64 of a tag string: stable, fully specified, and free of {@code String#hashCode}. */
    static long fnv1a64(String tag) {
        long hash = 0xCBF29CE484222325L;
        for (int i = 0; i < tag.length(); i++) {
            hash ^= tag.charAt(i);
            hash *= 0x100000001B3L;
        }
        return hash;
    }
}
