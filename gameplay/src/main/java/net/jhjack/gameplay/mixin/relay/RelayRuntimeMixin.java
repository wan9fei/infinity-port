package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.game.RelayRuntime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.jhjack.gameplay.relay.RelayDimensionManager;
import net.jhjack.gameplay.relay.RelayTimerAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 接管 {@link RelayRuntime} 的非正常切换（skip / back / remove）与底层 tick 计时读取：
 *
 * <ol>
 *   <li>暴露 {@link RelayTimerAccess}，让 {@code RelayDimensionManager} 能读取精确的
 *       {@code remainingTicks} / {@code turnTotalTicks}（用于 2→1 缩编继承与两队同步校验）；</li>
 *   <li>拦截 {@link #skipTurn()}、{@link #switchToPreviousRunner(String)}、
 *       {@link #removeFromQueue(String)}：在 gameplay 接管模式下标记「本次换人不换维」，
 *       并在 {@code prevRemaining > 0} 时保留回合剩余时间（不重置成满额 5 分钟）。</li>
 * </ol>
 */
@Mixin(value = RelayRuntime.class, remap = false)
public abstract class RelayRuntimeMixin implements RelayTimerAccess {

    @Shadow
    private int teamIndex;

    @Shadow
    private RelayRuntime.Phase phase;

    @Shadow
    private List<UUID> order;

    @Shadow
    private int remainingTicks;

    @Shadow
    private int turnTotalTicks;

    @Shadow
    private int bonusPool;

    @Shadow
    public abstract UUID currentRunnerId();

    @Unique
    private static final ThreadLocal<Deque<Snapshot>> GAMEPLAY$CALL_STACK =
            ThreadLocal.withInitial(ArrayDeque::new);

    @Unique
    private record Snapshot(
            int teamIndex,
            RelayRuntime.Phase phase,
            int remainingTicks,
            int turnTotalTicks,
            int bonusPool,
            int orderSize,
            UUID runnerId) {}

    @Override
    public int gameplay$getRemainingTicks() {
        return remainingTicks;
    }

    @Override
    public int gameplay$getTurnTotalTicks() {
        return turnTotalTicks;
    }

    @Override
    public void gameplay$setRemainingTicks(int ticks) {
        this.remainingTicks = Math.max(0, ticks);
    }

    @Unique
    private void gameplay$pushSnapshot() {
        GAMEPLAY$CALL_STACK.get().push(new Snapshot(
                teamIndex, phase, remainingTicks, turnTotalTicks, bonusPool, order.size(), currentRunnerId()));
    }

    @Unique
    private Snapshot gameplay$popSnapshot() {
        Deque<Snapshot> stack = GAMEPLAY$CALL_STACK.get();
        return stack.isEmpty() ? null : stack.pop();
    }

    @Unique
    private void gameplay$restoreTimerIfNeeded(Snapshot snap) {
        if (snap.phase() == RelayRuntime.Phase.RUNNING
                && snap.remainingTicks() > 0
                && !order.isEmpty()) {
            this.remainingTicks = snap.remainingTicks();
            this.turnTotalTicks = snap.turnTotalTicks();
            this.bonusPool = snap.bonusPool();
        }
    }

    @Inject(method = "skipTurn", at = @At("HEAD"))
    private void gameplay$beforeSkipTurn(CallbackInfo ci) {
        gameplay$pushSnapshot();
    }

    @Inject(method = "skipTurn", at = @At("RETURN"))
    private void gameplay$afterSkipTurn(CallbackInfo ci) {
        Snapshot snap = gameplay$popSnapshot();
        if (snap == null || !RelayDimensionManager.isManagingRelayActive()) {
            return;
        }
        if (snap.phase() != RelayRuntime.Phase.IDLE && snap.phase() != RelayRuntime.Phase.FINISHED) {
            RelayDimensionManager.get().abnormalSwitchTracker().markAbnormalSwitch(snap.teamIndex());
            if (phase == RelayRuntime.Phase.RUNNING) {
                gameplay$restoreTimerIfNeeded(snap);
            }
        }
    }

    @Inject(method = "switchToPreviousRunner", at = @At("HEAD"))
    private void gameplay$beforeSwitchPrevious(String reason, CallbackInfoReturnable<Boolean> cir) {
        gameplay$pushSnapshot();
    }

    @Inject(method = "switchToPreviousRunner", at = @At("RETURN"))
    private void gameplay$afterSwitchPrevious(String reason, CallbackInfoReturnable<Boolean> cir) {
        Snapshot snap = gameplay$popSnapshot();
        if (snap == null || !cir.getReturnValueZ() || !RelayDimensionManager.isManagingRelayActive()) {
            return;
        }
        RelayDimensionManager.get().abnormalSwitchTracker().markAbnormalSwitch(snap.teamIndex());
        if (phase == RelayRuntime.Phase.RUNNING) {
            gameplay$restoreTimerIfNeeded(snap);
        }
    }

    @Inject(method = "removeFromQueue", at = @At("HEAD"))
    private void gameplay$beforeRemoveFromQueue(String name, CallbackInfoReturnable<Boolean> cir) {
        gameplay$pushSnapshot();
    }

    @Inject(method = "removeFromQueue", at = @At("RETURN"))
    private void gameplay$afterRemoveFromQueue(String name, CallbackInfoReturnable<Boolean> cir) {
        Snapshot snap = gameplay$popSnapshot();
        if (snap == null || !cir.getReturnValueZ() || !RelayDimensionManager.isManagingRelayActive()) {
            return;
        }
        if (!Objects.equals(snap.runnerId(), currentRunnerId())) {
            RelayDimensionManager.get().abnormalSwitchTracker().markAbnormalSwitch(snap.teamIndex());
        }
        gameplay$restoreTimerIfNeeded(snap);
        if (snap.phase() == RelayRuntime.Phase.RUNNING
                && snap.remainingTicks() > 0
                && snap.orderSize() > 1
                && order.size() == 1) {
            RelayDimensionManager.get().abnormalSwitchTracker()
                    .recordOrderShrinkToSolo(snap.teamIndex(), snap.remainingTicks(), snap.turnTotalTicks());
        }
    }
}
