package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.FallBurstTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts {@code FallingBlockEntity} / {@code ItemEntity} ticks per level tick for the M39 burst
 * detector and the O(1) dropped-item count (task B/C).
 *
 * <h2>Why this is the right measurement</h2>
 *
 * <p>{@code ServerLevel#tickNonPassenger(Entity)} is the <b>single point</b> where a live entity of a
 * level is ticked: {@code ServerLevel#tick} walks the entity-tick list and calls it through
 * {@code guardEntityTick}, and {@code tickPassenger} recursion covers riders. Counting at its HEAD
 * therefore counts exactly "entity ticks per level tick", which is the cost signal (an entity in a
 * chunk that is not entity-ticking does not tick and does not cost; a frozen idle dimension ticks
 * nothing). The alternative — {@code level.getEntities(...)} — is an O(n) scan on every tick and would
 * itself be a lag source (the M37 JFR profile put 65 % of the server thread in the item collision scan
 * alone).
 *
 * <h2>Cost</h2>
 *
 * <p>The handler's first statement is an {@code instanceof} dispatch in {@link
 * FallBurstTracker#countEntity}: mob/player ticks — the overwhelming majority — return immediately.
 * For a falling block or an item it is one map lookup on the interned dimension key and one
 * {@code int} increment; no allocation, no string, no config read per entity.
 *
 * <h2>Idle dimensions</h2>
 *
 * <p>{@code priority = 1200} makes this HEAD callback run <b>before</b>
 * {@code ServerLevelIdleTickMixin}'s {@code tickNonPassenger} cancellation (default priority 1000),
 * so a no-player dimension's in-range entities are still counted. They are not charged for anything
 * (the idle cancellation stops the actual tick), but a burst that started while players were present
 * stays visible for one more tick and the kill is logged with {@code no players, cleaned only}, which
 * is what the task asks for.
 *
 * <h2>Descriptor</h2>
 *
 * <p>26.3 has exactly one {@code tickNonPassenger} on {@code ServerLevel} (the source signature is
 * {@code public void tickNonPassenger(final Entity entity)} at
 * {@code net/minecraft/server/level/ServerLevel.java:831}); the descriptor is pinned with
 * {@code require = 1} so a future rename breaks the build loudly instead of silently disabling the
 * detector.
 */
@Mixin(value = ServerLevel.class, priority = 1200)
public abstract class EntityTickCountMixin {

    @Inject(
            method = "tickNonPassenger(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            require = 1)
    private void infinity$countEntityTick(Entity entity, CallbackInfo ci) {
        FallBurstTracker.countEntity((ServerLevel) (Object) this, entity);
    }
}
