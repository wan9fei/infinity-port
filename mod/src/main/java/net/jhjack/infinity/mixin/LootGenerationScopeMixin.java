package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.loot.LootSwap;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opens the "world generation is decorating this thread" scope for the M40 bonus chest loot rework
 * (items 3/4, owner: loot-dev).
 *
 * <h2>Why this hook exists at all</h2>
 * The bonus-chest decisions need three things from the worldgen context: the {@code ServerLevel}
 * (random-dimension identity test + diagnostic dimension id), the {@link WorldGenLevel} (to resolve
 * {@code getBiome(chestPos)} while the chunk is still generating) and a proof that the
 * {@code setLootTable} call is a <b>generation</b> write rather than a player/disk-load write. None of
 * them can be recovered from the block entity itself: 26.3 builds worldgen block entities inside a
 * {@code ProtoChunk} ({@code WorldGenRegion#setBlock} stores a {@code DUMMY} tag, then
 * {@code WorldGenRegion#getBlockEntity}/{@code ProtoChunk#setBlockEntity} create the entity without
 * calling {@code BlockEntity#setLevel}), so {@code BlockEntity#getLevel()} is {@code null} on the
 * generation path and exactly the same on the disk-load path
 * ({@code SerializableChunkData#postLoadChunk} calls {@code BlockEntity#loadStatic} before
 * {@code LevelChunk#setBlockEntity}). A {@code getLevel() == null} test alone therefore cannot
 * distinguish "chunk being generated" from "chest loaded from the save".
 *
 * <p>Inside vanilla, every structure piece <b>and every biome feature</b> is placed from
 * {@code ChunkGenerator#applyBiomeDecoration} (26.3 {@code ChunkGenerator.java:379-399} structure loop
 * plus the feature loop), so {@code BonusChestFeature#place} - the only writer of
 * {@code BuiltInLootTables.SPAWN_BONUS_CHEST} - runs inside it. Opening a {@link LootSwap}-owned
 * thread-local at HEAD and closing it at RETURN gives the container mixin the real levels and is
 * exactly the generation boundary: a player interaction, a chunk load or a command never run inside
 * it.
 *
 * <p>The class is a separate mixin (and a separate {@code infinity.mixins.json} entry) because a
 * mixin class can target only one class. Both hooks are no-ops while both loot switches are off
 * ({@code loot.chestSwap} and {@code loot.singleItem}, the defaults):
 * {@link LootSwap#enterGeneration} returns before touching the thread-local.
 *
 * <p>Not reentrant by design: {@code applyBiomeDecoration} is not nested for a thread (chunk
 * generation cannot recursively generate another chunk from decoration), and a vanilla-body exception
 * already ends the server session.
 */
@Mixin(ChunkGenerator.class)
public abstract class LootGenerationScopeMixin {

    /** Opens the scope; structures and features are placed from inside this method. */
    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"), require = 1)
    private void infinity$enterLootGeneration(WorldGenLevel level, ChunkAccess chunk,
                                              StructureManager structureManager, CallbackInfo ci) {
        try {
            LootSwap.enterGeneration(level);
        } catch (Throwable t) {
            LootSwap.warnOnce(t);
        }
    }

    /** Closes the scope for every normal return (the vanilla body never returns early). */
    @Inject(method = "applyBiomeDecoration", at = @At("RETURN"), require = 1)
    private void infinity$exitLootGeneration(WorldGenLevel level, ChunkAccess chunk,
                                             StructureManager structureManager, CallbackInfo ci) {
        try {
            LootSwap.exitGeneration(level);
        } catch (Throwable t) {
            LootSwap.warnOnce(t);
        }
    }
}
