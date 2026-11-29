package net.jhjack.infinity.mixin;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.IdleFreezeStats;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the block-entity tick of a random dimension that has no players (M36.10).
 *
 * <h2>Why</h2>
 *
 * <p>{@code Level#tickBlockEntities} walks every {@code TickingBlockEntity} of every loaded chunk.
 * A dense shape of a block-entity block (bell, beehive, jukebox, enchanting table, ...) leaves
 * thousands of tickers per chunk; the live server on 2026-11-22 had <b>996,781 bells</b>, 158,932
 * beehives, 33,166 jukeboxes and 32,768 enchanting tables in loaded chunks, and the walk alone kept
 * MSPT near 50 even with every player back in the overworld. A random dimension with no players has
 * nobody to see or hear those block entities, and a re-entry resumes normal ticking immediately.
 *
 * <p>This does not unload chunks: {@code ServerChunkCache#tick} (and therefore the unload queue)
 * still runs. It only suppresses the per-tick walk. Config:
 * {@link InfinityConfig#idleRandomDimensionFreeze()}.
 */
@Mixin(Level.class)
public abstract class LevelBlockEntityTickMixin {

    /** Dimensions already reported, so the skip is logged once per session instead of every tick. */
    private static final Set<ResourceKey<Level>> REPORTED = ConcurrentHashMap.newKeySet();

    @Inject(method = "tickBlockEntities", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipIdleRandomBlockEntities(CallbackInfo ci) {
        IdleFreezeStats.onCall();
        if (!InfinityConfig.idleRandomDimensionFreeze()) {
            return;
        }
        if (!((Object) this instanceof ServerLevel level)) {
            return;
        }
        if (!RandomDimensions.isRandomDimension(level) || !level.players().isEmpty()) {
            return;
        }
        if (REPORTED.add(level.dimension())) {
            InfinityMod.LOGGER.info("[perf] idle random dimension {}: block-entity ticks frozen "
                    + "(no players); chunk unloading still runs", level.dimension().identifier());
        }
        IdleFreezeStats.onSkip();
        ci.cancel();
    }
}
