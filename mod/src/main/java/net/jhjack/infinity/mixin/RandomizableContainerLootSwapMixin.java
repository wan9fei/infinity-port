package net.jhjack.infinity.mixin;

import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.loot.LootSwap;
import net.jhjack.infinity.worldgen.loot.LootTablePool;
import net.jhjack.infinity.worldgen.loot.SingleItemLootTable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rewrites the loot of <b>world-generation-placed bonus chests</b> in random dimensions (M40 item
 * 3/4, M42-A rework), and leaves every other chest alone.
 *
 * <h2>Which chests (M40 item 3 - the user's bug report)</h2>
 * 26.3 funnels every container loot table through exactly one setter:
 * {@link RandomizableContainerBlockEntity#setLootTable(ResourceKey)} (descriptor
 * {@code setLootTable(Lnet/minecraft/resources/ResourceKey;)V}, verified against the 26.3 source;
 * the two-argument form is a {@code RandomizableContainer} interface default and calls this setter).
 * This injection therefore sees structure template chests, structure-code chests
 * ({@code setBlockEntityLootTable}) and feature chests alike - but it only acts when the original
 * table is exactly {@link LootSwap#BONUS_CHEST_TABLE} ({@code minecraft:chests/spawn_bonus_chest}),
 * which in 26.3 is only ever written by {@code BonusChestFeature} (20w14 feature palette index 64
 * {@code bonus_chest}). The M39 implementation swapped structure chests instead; that is impossible
 * now: every other {@code setLootTable} call returns after one comparison.
 *
 * <h2>How "generated during worldgen" is detected</h2>
 * <b>Not</b> through {@code BlockEntity#getLevel()}: on the worldgen path the block entity lives in a
 * {@code ProtoChunk}, so its {@code level} field is <b>null</b> (only {@code LevelChunk} and the live
 * level paths call {@code BlockEntity#setLevel}); a chunk loaded from disk has the same null level at
 * the same moment. Instead this mixin asks {@link LootSwap#generationScope()}, the thread-local that
 * {@code LootGenerationScopeMixin} opens at HEAD of {@code ChunkGenerator#applyBiomeDecoration}
 * (structures and biome features are placed from inside that method). The scope carries the live
 * {@code WorldGenLevel} (needed for {@code getBiome(pos)}) and the {@code ServerLevel} (dimension
 * identity test). A player-placed chest, a chunk loaded from disk, a {@code /setblock} or a structure
 * loaded outside worldgen has no scope, so it is never touched.
 *
 * <h2>Per-biome decisions (M40 item 3: 逐维度 -> 逐群系)</h2>
 * The chest position's biome identifier ({@code getBiome(pos).unwrapKey().identifier()} - e.g.
 * {@code minecraft:plains} or {@code _generated:<old id>}) is the plan key: each biome draws its own
 * 1-2 loot tables and its own replacement probability, and the same biome always resolves to the same
 * plan and the same single-item share (stable SplitMix64 of the identifier, see {@link LootSwap}).
 * The loot seed is deterministic per (biome identifier, position), so a chest's contents are stable
 * across re-evaluations of the chunk and across restarts.
 *
 * <h2>Single-item loot chests (M40 item 4, M42-A rework, default off)</h2>
 * When {@code loot.singleItem=true} and the chest's biome is one of the "single-item biomes"
 * ({@code loot.singleItemBiomeShare} permille), this mixin attaches the <b>dynamic loot table</b>
 * {@link SingleItemLootTable#TABLE} ({@code infinity:chests/bonus_single_item}, one weight-1 entry for
 * every item of {@code loot.singleItemPool}) and the deterministic seed, and deliberately does
 * <b>not</b> write anything into the chest. 26.3 rolls the one item when the chest is first opened
 * ({@code RandomizableContainer#unpackLootTable} -> the reloadable loot table registry -> {@code
 * LootTable#fill(..., seed)}), which gives the user-visible behaviour requested in M42-A:
 * <ul>
 *   <li>a spectator right-click on a not-yet-opened chest sees the vanilla overlay message
 *       {@code container.spectatorCantOpen} ("Unable to open. Loot not generated yet."), because a
 *       table is attached and {@code RandomizableContainerBlockEntity#canOpen} is then false for
 *       spectators (26.3 {@code RandomizableContainerBlockEntity.java:81-82});</li>
 *   <li>the chest NBT has no {@code Items} before the first open ({@code ChestBlockEntity#loadAdditional}
 *       resets the item list and {@code tryLoadLootTable} then skips {@code loadAllItems});</li>
 *   <li>the roll is deterministic: the mixin's per-(biome, position) seed is locked here and the table
 *       entry order is fixed, so the same chest always yields the same item.</li>
 * </ul>
 * {@code BonusChestLootTableMixin} (a separate mixin on {@code ReloadableServerRegistries$Holder})
 * resolves that key to the table built by {@link SingleItemLootTable}; a decode failure is a
 * WARN-once and vanilla then resolves the key to {@code LootTable.EMPTY} (an empty chest, never a
 * crash and never a visible pre-generated item).
 *
 * <h2>Default off</h2>
 * With both {@code loot.chestSwap} and {@code loot.singleItem} false (the defaults) the injection
 * returns on its first check, before any pool parse, plan computation or field write: zero behaviour
 * change. The {@code setLootTableSeed} hook re-applies the chosen seed only for a chest this mixin
 * just rewrote ({@code tryLoadLootTable} and {@code setLootTable(key, seed)} both call the seed setter
 * right after the table setter).
 */
@Mixin(RandomizableContainerBlockEntity.class)
public abstract class RandomizableContainerLootSwapMixin {

    /** The one-argument setter of 26.3; descriptor pinned from the 26.3 source. */
    private static final String SET_LOOT_TABLE = "setLootTable(Lnet/minecraft/resources/ResourceKey;)V";

    /** The seed setter; both wiring paths call it right after {@code setLootTable}. */
    private static final String SET_LOOT_TABLE_SEED = "setLootTableSeed(J)V";

    /** The loot table field; written directly to avoid re-entering {@code setLootTable}. */
    @Shadow
    protected ResourceKey<LootTable> lootTable;

    /** The loot seed field; re-written with the deterministic seed in {@link #SET_LOOT_TABLE_SEED}. */
    @Shadow
    protected long lootTableSeed;

    /** Whether this mixin set the table above (the caller then overwrites the seed right after). */
    @Unique
    private boolean infinity$lootSeedLocked;

    /** The deterministic seed chosen together with the rewritten table. */
    @Unique
    private long infinity$lootLockedSeed;

    /**
     * Intercepts the table assignment. Runs at TAIL, i.e. after the vanilla body stored the table; the
     * field is then overwritten only when the chest is a generated bonus chest and a decision was made.
     *
     * <p>Never throws: a failure inside worldgen would abort chunk generation, so every exception is
     * swallowed and logged once ({@link LootSwap#warnOnce}).
     */
    @Inject(method = SET_LOOT_TABLE, at = @At("TAIL"), require = 1)
    private void infinity$rewriteBonusChestLoot(ResourceKey<LootTable> lootTable, CallbackInfo ci) {
        try {
            this.infinity$lootSeedLocked = false;
            this.infinity$lootLockedSeed = 0L;
            // Default-off gate: no pool, no plan, no dimension/biome lookup, no field write.
            if (!LootSwap.featureEnabled() || lootTable == null) {
                return;
            }
            // M40 item 3: bonus chest only. This is the whole "structure chests must stay vanilla"
            // guarantee - one reference comparison.
            if (!LootSwap.BONUS_CHEST_TABLE.equals(lootTable)) {
                return;
            }
            LootSwap.GenerationScope scope = LootSwap.generationScope();
            if (scope == null) {
                return; // not worldgen: player chest, disk load, command edit, ...
            }
            RandomizableContainerBlockEntity self =
                    (RandomizableContainerBlockEntity) (Object) this;
            BlockPos pos = self.getBlockPos();
            LootSwap.noteBonusChest();
            String biomeKey = LootSwap.biomePlanKey(scope.worldgen().getBiome(pos));
            if (biomeKey == null) {
                return; // unkeyed biome holder: cannot be per-biome deterministic -> keep vanilla
            }

            // M40 item 4 first: a single-item biome wins over the table swap. M42-A: only the table
            // key + deterministic seed are attached; the one item is rolled by 26.3 on first open, so
            // the chest stays a "loot not generated yet" chest for spectators. The item pool is only
            // parsed once a single-item biome is actually hit (the share test is a cached boolean).
            if (LootSwap.singleItemEnabled() && LootSwap.singleItemBiome(biomeKey)) {
                int poolSize = LootSwap.itemPool().size();
                LootSwap.SingleItemDecision decision =
                        LootSwap.singleItemDecision(biomeKey, pos.asLong(), poolSize);
                if (decision != null) {
                    this.lootTable = decision.table();
                    this.lootTableSeed = decision.seed();
                    this.infinity$lootSeedLocked = true;
                    this.infinity$lootLockedSeed = decision.seed();
                    // Diagnostic counter: only count chests that really got the table + seed (M40
                    // audit L4 semantics, adapted: a fallback to the table swap must not inflate it).
                    LootSwap.noteSingleItem();
                    return;
                }
                // Empty/unusable item pool: fall through to the normal table swap (if enabled).
            }

            if (!LootSwap.swapEnabled()) {
                return;
            }
            LootTablePool.Pool pool = LootSwap.pool();
            if (pool.isEmpty()) {
                return;
            }
            int dimId = DimensionManager.idFromKey(scope.server().dimension());
            LootSwap.Decision decision = LootSwap.outcome(dimId, biomeKey, pos.asLong(), lootTable,
                    pool);
            if (decision == null) {
                return;
            }
            this.lootTable = decision.table();
            this.lootTableSeed = decision.seed();
            this.infinity$lootSeedLocked = true;
            this.infinity$lootLockedSeed = decision.seed();
        } catch (Throwable t) {
            LootSwap.warnOnce(t);
        }
    }

    /**
     * Re-applies the chosen seed after the caller overwrote it.
     *
     * <p>{@code tryLoadLootTable} and {@code setLootTable(key, seed)} both call
     * {@code setLootTableSeed} immediately after the table setter; without this hook the deterministic
     * seed picked above would be lost and the chest content would follow the structure random instead
     * of (biome, position). Applies to both the item-3 table swap and the M42-A single-item loot
     * table (which also needs its deterministic seed for the on-open roll).
     */
    @Inject(method = SET_LOOT_TABLE_SEED, at = @At("TAIL"), require = 1)
    private void infinity$lockBonusChestSeed(long lootTableSeed, CallbackInfo ci) {
        try {
            if (this.infinity$lootSeedLocked) {
                this.lootTableSeed = this.infinity$lootLockedSeed;
            }
        } catch (Throwable t) {
            LootSwap.warnOnce(t);
        }
    }
}
