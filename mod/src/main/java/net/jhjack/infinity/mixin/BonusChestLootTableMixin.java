package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.loot.LootSwap;
import net.jhjack.infinity.worldgen.loot.SingleItemLootTable;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Serves the <b>dynamically built single-item bonus chest loot table</b> (M42-A) to 26.3's loot
 * resolution, so the one item of a single-item bonus chest is rolled when the chest is first opened
 * instead of being written into the chest during world generation.
 *
 * <h2>Why a second mixin</h2>
 * M40 pre-filled slot 0 with an {@code ItemStack} and cleared the loot table, which made that item
 * visible to spectators (26.3 {@code RandomizableContainerBlockEntity#canOpen} only blocks spectators
 * while a table is attached, {@code RandomizableContainerBlockEntity.java:81-82}). M42-A instead
 * attaches {@link SingleItemLootTable#TABLE} ({@code infinity:chests/bonus_single_item}) at generation
 * time, but that table must not be a fixed datapack file: its entries are the user-configurable
 * {@code loot.singleItemPool} (1513 ids by default), and handing it out as a static resource would
 * ignore the config (and would need a ~100 KB JSON). So the table is built in memory from the pool
 * (see {@link SingleItemLootTable}) and this mixin answers the one method that consumes the key.
 *
 * <h2>Injection point</h2>
 * 26.3 {@code RandomizableContainer#unpackLootTable} resolves the chest's table with
 * {@code level.getServer().reloadableRegistries().getLootTable(key)}
 * ({@code RandomizableContainer.java:79}); that is
 * {@code ReloadableServerRegistries$Holder#getLootTable} ({@code ReloadableServerRegistries.java:80-82}),
 * which otherwise returns {@code LootTable.EMPTY} for unknown ids. Injecting at its head lets every
 * vanilla path behave as if the key were a normal loot table - {@code fill}, the {@code
 * CriteriaTriggers.GENERATE_LOOT} trigger, {@code /loot } commands - with the single-item table as the
 * content. Every other loot table id is untouched (one reference comparison, then the vanilla body).
 *
 * <p>The <b>spectator behaviour</b> comes for free and is the whole point of the task: while the key is
 * attached to the chest, {@code canOpen} is false for spectators, so a right-click over the still
 * un-generated chest shows {@code container.spectatorCantOpen} ("Unable to open. Loot not generated
 * yet.") from {@code ServerPlayer#openMenu} ({@code ServerPlayer.java:1427}); only the first real
 * open clears the key and rolls the item.
 *
 * <h2>Robustness</h2>
 * The table is built lazily once per JVM (the item registry is static, so a cache survives
 * {@code /reload}) and never throws; a decode failure is a WARN-once, and the vanilla body then
 * resolves the key to {@code LootTable.EMPTY} (an empty chest on first open - never a crash, never a
 * pre-generated item). The class is a no-op unless the {@code infinity:chests/bonus_single_item} key is
 * requested, and that key is only written by {@code RandomizableContainerLootSwapMixin} while
 * {@code loot.singleItem=true}.
 */
@Mixin(ReloadableServerRegistries.Holder.class)
public abstract class BonusChestLootTableMixin {

    /** 26.3 descriptor of the only loot-table resolver; pinned from the 26.3 source. */
    private static final String GET_LOOT_TABLE =
            "getLootTable(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/storage/loot/LootTable;";

    /**
     * Returns the dynamic single-item table for its fixed key, or leaves the vanilla resolution alone.
     * Never throws: worldgen/chest opening must not crash because of a loot table build.
     */
    @Inject(method = GET_LOOT_TABLE, at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$singleItemBonusChestTable(ResourceKey<LootTable> id,
                                                    CallbackInfoReturnable<LootTable> cir) {
        try {
            if (id == null || !SingleItemLootTable.TABLE.equals(id)) {
                return;
            }
            HolderLookup.Provider registries =
                    ((ReloadableServerRegistries.Holder) (Object) this).lookup();
            LootTable table = SingleItemLootTable.current(registries);
            if (table != null) {
                cir.setReturnValue(table);
            }
        } catch (Throwable t) {
            LootSwap.warnOnce(t);
        }
    }
}
