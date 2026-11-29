package net.jhjack.infinity.worldgen.loot;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * The resolved loot table pool of the random-dimension <b>bonus chest</b> swap: parse, validate,
 * de-duplicate.
 *
 * <h2>Why a separate class</h2>
 * {@link LootSwap} has to stay a pure decision function (biome key + position + original table in,
 * target table out) so the unit tests can pin the determinism without a {@code ServerLevel}. The
 * config side — comma separated ids, "does this loot table exist in 26.3", "is this a chest table at
 * all", "is it on the exclusion list" — is file/registry work, so it lives here and is handed to the
 * decision function as an immutable {@link Pool}.
 *
 * <h2>Validation</h2>
 * <ol>
 *   <li>an id is parsed with {@link Identifier#tryParse}/{@link Identifier#tryBuild}; a malformed
 *       token is a WARN and is skipped;</li>
 *   <li>only {@code chests/...} tables are accepted. A chest is filled through
 *       {@code LootContextParamSets.CHEST} by {@code RandomizableContainer#unpackLootTable}, so a pool
 *       entry from a different param set (a {@code blocks/}, {@code entities/} or {@code gameplay/}
 *       table) would make the chest fail when a player opens it — it is a WARN and is skipped;</li>
 *   <li>{@code exists} is the 26.3 loot table existence test. The runtime path passes
 *       {@code BuiltInLootTables.all()::contains} (all vanilla 26.3 chest tables are built-in, so a
 *       renamed table is skipped with a WARN, never used); the unit tests pass a fake set;</li>
 *   <li>M40 semantics: {@code loot.chestExclude} ids are removed from the drawing pool (they must
 *       never be used as a replacement) <b>and</b> are kept in {@link Pool#excluded()} so the decision
 *       function can refuse to replace a chest whose <b>original</b> table is excluded. That is how
 *       putting {@code minecraft:chests/spawn_bonus_chest} into the exclude list turns the swap off
 *       at the config level. The M39 built-in exclusion of the bonus chest is gone (it was the reason
 *       the swap never touched bonus chests). Exclusion ids are not existence-validated: an id that
 *       does not exist cannot match a chest anyway.</li>
 * </ol>
 *
 * <p>{@link Pool} is immutable and cache-friendly; {@link #parse} is only called once per JVM
 * (the result is cached by {@link LootSwap#pool()}), never per chest.
 */
public final class LootTablePool {

    private static final System.Logger LOG = System.getLogger("infinity.loot");

    /** The chest param-set prefix every pool entry must use; see the class javadoc. */
    public static final String CHEST_PATH_PREFIX = "chests/";

    private LootTablePool() {}

    /**
     * One resolved pool.
     *
     * @param tables   the usable, de-duplicated loot table ids (order = config order)
     * @param excluded every id the decision function must never use as a replacement and never
     *                 replace as an original (M40: {@code loot.chestExclude}, no built-in entry)
     * @param dropped  pool ids that were skipped because they were malformed/unknown/not a chest
     *                 table (exclusion ids are not validated: a non-existent exclusion can never
     *                 match a chest and is harmless)
     */
    public record Pool(List<ResourceKey<LootTable>> tables,
                       Set<ResourceKey<LootTable>> excluded,
                       List<String> dropped) {

        public Pool {
            tables = List.copyOf(tables == null ? List.of() : tables);
            excluded = Set.copyOf(excluded == null ? Set.of() : excluded);
            dropped = List.copyOf(dropped == null ? List.of() : dropped);
        }

        /** Whether the pool has no usable table (the swap then does nothing). */
        public boolean isEmpty() {
            return this.tables.isEmpty();
        }

        /**
         * Whether {@code key} is on the exclusion list: it must never be picked as a replacement, and
         * a chest whose original table is {@code key} must not be replaced at all (that is how
         * excluding the spawn bonus chest disables the swap).
         */
        public boolean excluded(ResourceKey<LootTable> key) {
            return key != null && this.excluded.contains(key);
        }
    }

    /** An empty pool (used when parsing produced nothing usable). */
    public static Pool empty() {
        return new Pool(List.of(), Set.of(), List.of());
    }

    /** The 26.3 built-in loot table existence test used by the runtime path. */
    public static boolean isBuiltIn(ResourceKey<LootTable> key) {
        return key != null && BuiltInLootTables.all().contains(key);
    }

    /**
     * Parses the two config values against the 26.3 built-in loot tables.
     *
     * @param poolCsv    {@code loot.chestPool}
     * @param excludeCsv {@code loot.chestExclude}
     * @return the resolved pool; never {@code null}, possibly {@link Pool#isEmpty() empty}
     */
    public static Pool parse(String poolCsv, String excludeCsv) {
        return parse(poolCsv, excludeCsv, LootTablePool::isBuiltIn);
    }

    /**
     * The testable parser.
     *
     * @param poolCsv    comma separated pool ids; {@code minecraft:} may be omitted
     * @param excludeCsv comma separated ids that must never be replaced / never used as a target
     * @param exists     the "this loot table exists in this game version" test
     * @return an immutable pool; malformed/unknown ids are reported in {@link Pool#dropped()}
     */
    public static Pool parse(String poolCsv, String excludeCsv,
                             Predicate<ResourceKey<LootTable>> exists) {
        Predicate<ResourceKey<LootTable>> realExists = exists == null ? key -> true : exists;
        List<String> dropped = new ArrayList<>();

        Set<ResourceKey<LootTable>> excluded = new LinkedHashSet<>();
        // M40: no built-in exclusion any more. The exclusion list means "never use as a replacement"
        // and "never replace a chest whose original table is listed" (so listing the spawn bonus
        // chest itself turns the bonus-chest swap off at the config level). Exclusion ids are not
        // existence-validated: an id that does not exist simply can never match a chest.
        for (String token : split(excludeCsv)) {
            addExclusion(excluded, token);
        }

        Set<ResourceKey<LootTable>> tables = new LinkedHashSet<>();
        for (String token : split(poolCsv)) {
            ResourceKey<LootTable> key = parseId(token, true, realExists, dropped, "loot.chestPool");
            if (key == null) {
                continue;
            }
            if (excluded.contains(key)) {
                continue; // excluded ids are simply not part of the drawing pool
            }
            tables.add(key);
        }

        if (tables.isEmpty()) {
            warn("the chest loot pool is empty; no bonus chest will be swapped "
                    + "(dropped " + dropped.size() + " id(s), see the WARNs above)");
        }
        return new Pool(new ArrayList<>(tables), excluded, dropped);
    }

    /**
     * Parses one comma/whitespace separated token into a validated chest loot table key.
     *
     * @param chestOnly when {@code true}, reject ids outside {@code chests/} (the pool case)
     * @return the key, or {@code null} after a WARN when the token is unusable
     */
    public static ResourceKey<LootTable> parseId(String token, boolean chestOnly,
                                                 Predicate<ResourceKey<LootTable>> exists,
                                                 List<String> dropped, String source) {
        String flat = token == null ? "" : token.strip();
        if (flat.isEmpty()) {
            return null;
        }
        Identifier id = flat.indexOf(':') >= 0
                ? Identifier.tryParse(flat)
                : Identifier.tryBuild(Identifier.DEFAULT_NAMESPACE, flat);
        if (id == null) {
            warn(source + " id '" + flat + "' is not a valid resource location; skipping it");
            if (dropped != null) {
                dropped.add(flat);
            }
            return null;
        }
        if (chestOnly && !id.getPath().startsWith(CHEST_PATH_PREFIX)) {
            warn(source + " id '" + id + "' is not a chests/ loot table; a chest cannot be filled "
                    + "with it, skipping it");
            if (dropped != null) {
                dropped.add(id.toString());
            }
            return null;
        }
        ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, id);
        if (exists != null && !exists.test(key)) {
            warn(source + " id '" + id + "' does not exist in this Minecraft version; skipping it");
            if (dropped != null) {
                dropped.add(id.toString());
            }
            return null;
        }
        return key;
    }

    private static void addExclusion(Set<ResourceKey<LootTable>> into, String token) {
        ResourceKey<LootTable> key = parseId(token, false, null, null, "loot.chestExclude");
        if (key != null) {
            into.add(key);
        }
    }

    private static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        for (String token : csv.split(",")) {
            String flat = token.strip();
            if (!flat.isEmpty()) {
                tokens.add(flat);
            }
        }
        return tokens;
    }

    private static void warn(String message) {
        try {
            LOG.log(System.Logger.Level.WARNING, "[infinity] " + message);
        } catch (Throwable ignored) {
            // A unit-test JVM without a logging backend must not fail on a config warning.
        }
    }
}
