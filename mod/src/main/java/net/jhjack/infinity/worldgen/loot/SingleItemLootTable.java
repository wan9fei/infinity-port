package net.jhjack.infinity.worldgen.loot;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jspecify.annotations.Nullable;

/**
 * The <b>dynamically built loot table</b> behind a single-item bonus chest (M42-A rework of the M40
 * single-item feature).
 *
 * <h2>Why a LootTable instead of a pre-filled ItemStack</h2>
 * M40 wrote the single item straight into slot 0 during chunk generation and cleared the loot table
 * ({@code lootTable = null}). That meant a spectator could right-click the chest and see the item:
 * without a table 26.3's {@code RandomizableContainerBlockEntity#canOpen} returns {@code true} for
 * spectators ({@code lootTable == null || !player.isSpectator()}).
 *
 * <p>M42-A flips that: the worldgen mixin only writes a <b>loot table key</b> plus a deterministic
 * seed onto the generated chest and leaves its {@code Items} list empty. 26.3 rolls the single item
 * when the chest is first opened ({@code RandomizableContainer#unpackLootTable} resolves the table,
 * clears the key and calls {@code LootTable#fill(..., seed)}), so:
 * <ul>
 *   <li>a spectator right-click sees the vanilla overlay message
 *       {@code container.spectatorCantOpen} ("Unable to open. Loot not generated yet.") because
 *       {@code canOpen} is false while a table is still attached;</li>
 *   <li>the loot does not exist before the first open (the chest NBT has no {@code Items});</li>
 *   <li>the rolled item is still deterministic per (biome, chest position) because the seed is a
 *       pure function of those two values and this table's entry order is fixed.</li>
 * </ul>
 *
 * <h2>How the dynamic table reaches vanilla</h2>
 * The table key ({@value #TABLE_ID}) is not a datapack resource. {@code BonusChestLootTableMixin}
 * injects at the head of {@code ReloadableServerRegistries$Holder#getLootTable} (26.3
 * {@code ReloadableServerRegistries.java:80-82}), the one method {@code unpackLootTable} uses
 * ({@code RandomizableContainer.java:79}), and returns the table built here for that fixed key only.
 * Every other id resolves through the normal reloadable registry.
 *
 * <p>The table is built once per JVM (first open of a single-item chest) from
 * {@link LootSwap#itemPool()}, so a user-configured {@code loot.singleItemPool} works exactly like
 * the bundled default: the item ids become the table's item entries. Decoding uses
 * {@link LootTable#DIRECT_CODEC} with {@link RegistryOps}, i.e. the same codec the datapack loader
 * uses; the wrapping is {@code {"type":"minecraft:chest","pools":[{"rolls":1,"entries":[...]}]}}.
 *
 * <h2>Shape of the table</h2>
 * One pool, {@value #ROLLS} roll, {@value #WEIGHT} weight per entry and exactly one item per entry
 * ({@link #json(List)} emits {@code weight} explicitly; the stack count is the default 1 of
 * {@code new ItemStack(item)} in {@code LootItem#createItemStack}). There is no {@code functions}
 * modifier, no condition and no nested table. The bundled default puts the 1513
 * survival-obtainable ids into one pool, so an open rolls a uniform 1-in-1513 pick.
 *
 * <p><b>Never throws</b>: a decode failure (e.g. a user pool entry the item codec rejects) is a
 * WARN-once and the chest keeps its un-resolvable key (vanilla resolves it to {@code LootTable.EMPTY},
 * so the chest opens empty - spectator safety is unaffected). Unit tests cover the pure JSON
 * representation; the one-time codec decode can only be verified on a running server (see
 * {@code docs/research/114-m42a-loot-chest-loottable.md}).
 */
public final class SingleItemLootTable {

    /** The worldgen-time key written onto every single-item bonus chest. */
    public static final ResourceKey<LootTable> TABLE = ResourceKey.create(Registries.LOOT_TABLE,
            Identifier.parse("infinity:chests/bonus_single_item"));

    /** {@link #TABLE}'s canonical id, for diagnostics/reports (never duplicated as a literal). */
    public static final String TABLE_ID = TABLE.identifier().toString();

    /** The 26.3 chest param set id of the JSON {@code type} field ({@code LootContextParamSets#CHEST}). */
    public static final String PARAM_SET_ID = "minecraft:chest";

    /** Exactly one entry is rolled per open: {@code rolls = 1}, so the chest holds exactly one item. */
    public static final int ROLLS = 1;

    /** Every entry has weight 1, so the roll is uniform over the pool. */
    public static final int WEIGHT = 1;

    private static final System.Logger LOG = System.getLogger("infinity.loot");
    private static final AtomicBoolean DECODE_FAILURE_LOGGED = new AtomicBoolean();

    /** The built table; valid for one pool text (the item registry is static, so it never goes stale). */
    private static volatile LootTable cachedTable;
    private static volatile String cachedText;

    private SingleItemLootTable() {}

    /**
     * The canonical JSON string of the table for {@code items}, one {@code type=item} entry each in
     * pool order. Pure: only {@link Identifier#toString()} and the constants above are used, so the
     * shape (1513 entries, weight 1, rolls 1, no functions -> stack count 1) is unit-testable without
     * the vanilla bootstrap. The entry order is significant: it is part of the deterministic roll.
     */
    public static String json(List<Identifier> items) {
        StringBuilder json = new StringBuilder(items.size() * 64 + 64);
        json.append("{\"type\":\"").append(PARAM_SET_ID).append("\",\"pools\":[{\"rolls\":")
                .append(ROLLS).append(",\"entries\":[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"type\":\"minecraft:item\",\"name\":\"")
                    .append(items.get(i))
                    .append("\",\"weight\":")
                    .append(WEIGHT)
                    .append('}');
        }
        json.append("]}]}");
        return json.toString();
    }

    /**
     * The resolved dynamic table of {@link #TABLE}, built from the configured single-item pool on
     * first use and cached until the pool text changes.
     *
     * @param registries the reloadable registry lookup of the {@code Holder} that is resolving the
     *                   key (used as the {@link RegistryOps} context of the item/param-set codecs)
     * @return the table, or {@code null} when the configured pool is empty / the decode failed
     *         (the caller then lets vanilla resolve the key; a decode failure is WARN-logged once)
     */
    public static @Nullable LootTable current(HolderLookup.Provider registries) {
        if (registries == null) {
            return null;
        }
        String poolText = LootTuning.singleItemPoolText();
        LootTable cached = cachedTable;
        if (cached != null && poolText.equals(cachedText)) {
            return cached;
        }
        SingleItemPool.Pool pool = LootSwap.itemPool();
        if (pool.isEmpty()) {
            warn("the single-item pool is empty; the bonus chest loot table cannot be built");
            return null;
        }
        try {
            String json = json(pool.items());
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            DataResult<LootTable> decoded =
                    LootTable.DIRECT_CODEC.parse(ops, JsonParser.parseString(json));
            LootTable table = decoded.result().orElse(null);
            if (table == null) {
                if (DECODE_FAILURE_LOGGED.compareAndSet(false, true)) {
                    warn("could not decode the single-item bonus chest loot table ("
                            + json.length() + " chars, " + pool.size() + " entries): "
                            + decoded.error().map(Object::toString).orElse("unknown error"));
                }
                return null;
            }
            cachedTable = table;
            cachedText = poolText;
            return table;
        } catch (Throwable t) {
            if (DECODE_FAILURE_LOGGED.compareAndSet(false, true)) {
                LOG.log(System.Logger.Level.WARNING,
                        "[infinity] could not build the single-item bonus chest loot table", t);
            }
            return null;
        }
    }

    /** Drops the cached table ({@link LootSwap#resetCache()} for tests; config text changes too). */
    static void resetCache() {
        cachedTable = null;
        cachedText = null;
        DECODE_FAILURE_LOGGED.set(false);
    }

    private static void warn(String message) {
        try {
            LOG.log(System.Logger.Level.WARNING, "[infinity] " + message);
        } catch (Throwable ignored) {
            // A unit-test JVM without a logging backend must not fail on a warn.
        }
    }
}
