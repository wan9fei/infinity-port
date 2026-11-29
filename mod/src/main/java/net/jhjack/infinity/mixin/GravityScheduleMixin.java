package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.GravityTickGuard;
import net.jhjack.infinity.server.PostProcessGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops a gravity-block tick that the chunk-promotion replay of
 * {@code LevelChunk#postProcessGeneration} schedules on the live level (M36.8).
 *
 * <h2>Why the call site redirect is not enough</h2>
 *
 * <p>{@code LevelChunkPostProcessMixin} already redirects
 * {@code Block.updateFromNeighbourShapes} inside {@code postProcessGeneration} back to the original
 * state, which removes the vanilla source of this tick ({@code FallingBlock#updateShape} schedules on
 * any shape update). That redirect is {@code require = 0} on purpose (a foreign mod may own the same
 * invocation), and a mod that rewrites chunk promotion can also move the shape replay elsewhere.
 * This mixin hooks the <b>schedule container</b> instead of an invocation: whatever path the shape
 * replay takes, a falling tick that is scheduled while {@link PostProcessGuard} says "we are replaying
 * the promotion post-process for this level" is dropped. With the thread-local already in place for
 * the fluid fix (M27.1) this is the compatible, redirect-independent backstop.
 *
 * <h2>Cost</h2>
 *
 * <p>{@code LevelTicks#schedule} is on the hot path (every scheduled block/fluid tick in the level).
 * The handler's first statement is {@code PostProcessGuard.level()}, a thread-local read; outside
 * chunk promotion it is null and the method returns. Only while post-processing is active does it
 * evaluate the gravity decision, i.e. a handful of times per promoted chunk.
 *
 * <h2>Signature</h2>
 *
 * <p>{@code LevelTicks} has exactly one {@code schedule(ScheduledTick)} method (the generic erasure
 * is {@code (Lnet/minecraft/world/ticks/ScheduledTick;)V}); the descriptor is pinned so a future
 * overload cannot make the injection ambiguous.
 */
@Mixin(LevelTicks.class)
public abstract class GravityScheduleMixin {

    @Inject(
            method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void infinity$dropPostProcessGravityTick(ScheduledTick<?> tick, CallbackInfo ci) {
        ServerLevel level = PostProcessGuard.level();
        if (level == null || tick == null) {
            return;
        }
        if (!GravityTickGuard.allowsPostProcessSchedule(level, tick.type(), tick.pos())) {
            ci.cancel();
        }
    }
}
