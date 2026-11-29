package net.jhjack.infinity.mixin;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.PostProcessGuard;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Diagnostic only: logs where a live-level fluid tick came from.
 *
 * <p>Enabled with {@code -Dinfinity.debug.fluidSchedules=true}. Both containers a live
 * {@code LevelChunk} uses are covered: {@link LevelTicks} (the dimension-wide queue) and
 * {@link LevelChunkTicks} (the per-chunk container a proto chunk's ticks are copied into, and the
 * container {@code LevelChunk#getFluidTicks()} schedules into). The log line carries the first
 * meaningful stack frames, which is how the M27 fluid investigation separated a
 * {@code SpringFeature} schedule from a {@code LiquidBlock#onPlace} one from a chunk-promotion
 * replay. Off by default: one memoised boolean read per scheduled tick, and no logging.
 */
@Mixin({LevelTicks.class, LevelChunkTicks.class})
public abstract class FluidTickDebugMixin {

    private static final boolean DEBUG = Boolean.getBoolean("infinity.debug.fluidSchedules");
    private static final AtomicInteger LOGGED = new AtomicInteger();
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    @Inject(method = "schedule", at = @At("HEAD"))
    private void infinity$logFluidSchedule(ScheduledTick<?> tick, CallbackInfo ci) {
        if (!DEBUG || LOGGED.get() > 120) {
            return;
        }
        if (!(tick.type() instanceof Fluid)) {
            return;
        }
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder site = new StringBuilder();
        int frames = 0;
        for (int i = 1; i < stack.length && frames < 24; i++) {
            StackTraceElement frame = stack[i];
            String name = frame.getClassName();
            if (name.startsWith("net.jhjack.infinity.mixin.FluidTickDebugMixin")
                    || name.startsWith("java.lang.Thread")
                    || name.startsWith("java.lang.Throwable")) {
                continue;
            }
            site.append(name).append('#').append(frame.getMethodName())
                    .append(':').append(frame.getLineNumber()).append(" <- ");
            frames++;
        }
        String key = tick.pos() + "|" + site;
        if (!SEEN.add(key)) {
            return;
        }
        if (LOGGED.incrementAndGet() <= 120) {
            InfinityMod.LOGGER.info("[fluid-schedule] {} at {} from {}", tick.type(), tick.pos(), site);
        }
    }

    /**
     * Drops a fluid tick scheduled while a random dimension's chunk promotion is post-processing.
     *
     * <p>This is the C2ME path: C2ME's {@code fluid_postprocessing.MixinWorldChunk} replaces the
     * {@code FluidState#tick} call with {@code ServerLevel#scheduleTick(pos, fluid, 1)}. C2ME's
     * redirect runs inside {@link PostProcessGuard}'s scope, so the resulting fluid schedule lands
     * here. Dropping it keeps the water source static, exactly like the vanilla path handled by
     * {@link FluidStateMixin}. Without C2ME the same filter is a cheap no-op for cave springs and
     * player-caused ticks because the scope is not active.
     */
    @Inject(method = "schedule", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipPostProcessFluidSchedule(ScheduledTick<?> tick, CallbackInfo ci) {
        if (!(tick.type() instanceof Fluid)) {
            return;
        }
        ServerLevel level = PostProcessGuard.level();
        if (level != null && InfinityConfig.worldgenSilentFluidTicks()
                && RandomDimensions.isRandomDimension(level)) {
            if (DEBUG && LOGGED.incrementAndGet() <= 120) {
                InfinityMod.LOGGER.info("[gen-fluid] skipped post-process fluid schedule {} at {} in {}",
                        tick.type(), tick.pos(), level.dimension().identifier());
            }
            ci.cancel();
        }
    }
}
