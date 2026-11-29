package net.jhjack.infinity.mixin;

import java.util.function.BooleanSupplier;
import net.jhjack.infinity.server.FallBurstTracker;
import net.jhjack.infinity.server.LevelTickTimer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Measures the wall-clock cost of every {@code ServerLevel#tick} (M39, task A) and opens/closes the
 * per-level entity counters of {@link FallBurstTracker} (task B).
 *
 * <h2>Why {@code ServerLevel#tick}</h2>
 *
 * <p>26.3's {@code MinecraftServer#tickChildren} iterates every level in {@code MinecraftServer.levels}
 * and calls {@code level.tick(haveTime)} on each, so this is the exact boundary of "what this
 * dimension cost this tick": chunk generation / chunk-source work, block and fluid ticks, entity
 * ticks, block entities and entity management of that level, and nothing of another level. The
 * previous guard measured the server tick as a whole and then guessed which dimension was guilty;
 * {@link LevelTickTimer} replaces the guess with a measurement, and it includes levels whose player
 * list is empty (their forced-chunk chunk generation is a real cost).
 *
 * <h2>Injection points (one mixin, four callbacks)</h2>
 *
 * <ul>
 *   <li>{@code @At("HEAD")} starts the timer and resets the entity counters,</li>
 *   <li>{@code @At("RETURN")} closes them. In Mixin, {@code RETURN} matches <b>every</b> RETURN
 *       opcode of the method, so an early return is measured too; it is paired with an idempotent
 *       "close" so a duplicate callback cannot record twice,</li>
 *   <li>{@code @At("TAIL")} closes them at the last RETURN. It duplicates the {@code RETURN}
 *       callback on the final return; both {@link LevelTickTimer#end} and
 *       {@link FallBurstTracker#onLevelTickEnd} are idempotent per begin, so this is harmless and
 *       makes the measurement robust against a future edit that changes the return layout
 *       (the task explicitly asked for this pairing),</li>
 *   <li><b>exception path</b>: the vanilla body can throw (26.3 then wraps it in a
 *       {@code ReportedException} and the server crashes, so the sample is moot); should some future
 *       path catch it, the next {@link LevelTickTimer#begin} detects the dangling start and records
 *       the elapsed time as an abnormal sample instead of leaking a huge measurement into the next
 *       tick.</li>
 * </ul>
 *
 * <h2>Descriptor</h2>
 *
 * <p>{@code ServerLevel} has exactly one {@code tick} (the 26.3 source signature is
 * {@code public void tick(BooleanSupplier haveTime)} at
 * {@code net/minecraft/server/level/ServerLevel.java:360}), so the descriptor is pinned to
 * {@code (Ljava/util/function/BooleanSupplier;)V}: {@code require = 1} turns a future rename into a
 * loud mixin error instead of a silently missing measurement.
 *
 * <h2>Priority</h2>
 *
 * <p>{@code priority = 1200} (above the default 1000) makes our HEAD counter run before
 * {@code ServerLevelIdleTickMixin}'s {@code tickNonPassenger} cancellation: a no-player dimension's
 * idle entities are then counted (they are present and would cost as soon as a player returns), which
 * is what lets the burst detector handle "a burst in a dimension without players" (the kill is then
 * logged with {@code no players, cleaned only}).
 */
@Mixin(value = ServerLevel.class, priority = 1200)
public abstract class ServerLevelTickTimingMixin {

    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At("HEAD"),
            require = 1)
    private void infinity$tickStart(BooleanSupplier haveTime, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        LevelTickTimer.begin(level);
        FallBurstTracker.beginLevelTick(level);
    }

    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At("RETURN"),
            require = 1)
    private void infinity$tickReturn(BooleanSupplier haveTime, CallbackInfo ci) {
        infinity$tickEnd();
    }

    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At("TAIL"),
            require = 1)
    private void infinity$tickTail(BooleanSupplier haveTime, CallbackInfo ci) {
        infinity$tickEnd();
    }

    private void infinity$tickEnd() {
        ServerLevel level = (ServerLevel) (Object) this;
        // The detector first: a detected burst kills its falling blocks while we are already at the
        // end of this level's tick (entities are no longer ticking here), before the end-of-server-tick
        // guard could even look at the MSPT window.
        FallBurstTracker.onLevelTickEnd(level);
        LevelTickTimer.end(level);
    }
}
