package net.jhjack.infinity.worldgen.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Shared helpers of the {@code worldgen.loot} unit tests: loot table keys, pools, item pools and id
 * sets.
 *
 * <p>Deliberately no {@code Bootstrap.bootStrap()}: the decision functions of {@link LootSwap} and
 * the pool/JSON parsers of {@link SingleItemPool}/{@link SingleItemLootTable} are pure functions over
 * {@link Identifier}/{@link ResourceKey} strings and {@link Identifier#parse} works in a plain JUnit
 * JVM, so the loot tests stay fast. The only two touches of vanilla data are {@code BuiltInLootTables}
 * (a plain {@code HashSet} of keys that loads without the vanilla bootstrap) and the bundled
 * single-item resource (a classpath text file).
 */
final class LootTestSupport {

    private LootTestSupport() {}

    /** {@code minecraft:chests/<name>} (or a full id when a namespace is given). */
    static ResourceKey<LootTable> key(String id) {
        return ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.parse(id.indexOf(':') >= 0 ? id : "minecraft:" + id));
    }

    /** An arbitrary non-bonus (structure) chest table. */
    static ResourceKey<LootTable> structureChest() {
        return key("minecraft:chests/village/village_toolsmith");
    }

    /** The only original table the M40 swap may touch. */
    static ResourceKey<LootTable> spawnBonusChest() {
        return key("minecraft:chests/spawn_bonus_chest");
    }

    /** {@code ResourceKey} list from ids. */
    static List<ResourceKey<LootTable>> keys(String... ids) {
        List<ResourceKey<LootTable>> keys = new ArrayList<>(ids.length);
        for (String id : ids) {
            keys.add(key(id));
        }
        return List.copyOf(keys);
    }

    /** A loot table pool with no config exclusions (M40: the bonus chest is not excluded by default). */
    static LootTablePool.Pool pool(String... ids) {
        return new LootTablePool.Pool(keys(ids), Set.of(), List.of());
    }

    /** A loot table pool with an explicit exclusion list. */
    @SafeVarargs
    static LootTablePool.Pool poolExcluding(List<ResourceKey<LootTable>> tables,
                                            ResourceKey<LootTable>... excluded) {
        return new LootTablePool.Pool(tables, Set.of(excluded), List.of());
    }

    /** A CSV of loot table ids. */
    static String csv(String... ids) {
        return String.join(",", ids);
    }

    /** The bundled default single-item pool, parsed without registry validation. */
    static SingleItemPool.Pool bundledItemPool() {
        return SingleItemPool.parse(SingleItemPool.DEFAULT_SENTINEL, id -> true);
    }
}
