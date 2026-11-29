package net.jhjack.infinity.mixin;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Diagnostic only: logs the first {@code Block#dropResources} call of every distinct call site.
 *
 * <p>Turned on with {@code -Dinfinity.debug.drops=true}; used to locate the remaining per-chunk item
 * burst after fluid freezing (see {@code docs/research/34-drop-suppression.md}). The mixin is
 * harmless when the switch is off (one memoised boolean read per drop, and drops are rare); it is
 * kept as a gated diagnostic so a future "items everywhere" regression can be traced from a log.
 */
@Mixin(Block.class)
public abstract class DropDebugMixin {

    /** {@code Block#dropResources(BlockState, LevelAccessor, BlockPos, BlockEntity)}. */
    private static final String DROP_RESOURCES =
            "dropResources(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/entity/BlockEntity;)V";

    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    @Inject(method = DROP_RESOURCES, at = @At("HEAD"))
    private static void infinity$logDropSite(BlockState state, LevelAccessor level, BlockPos pos,
                                             BlockEntity blockEntity, CallbackInfo ci) {
        if (!InfinityConfig.dropDebug()) {
            return;
        }
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder key = new StringBuilder();
        for (int i = 1; i < stack.length && i <= 6; i++) {
            StackTraceElement frame = stack[i];
            if (frame.getClassName().startsWith("net.jhjack.infinity.mixin")
                    || frame.getClassName().equals("net.minecraft.world.level.block.Block")) {
                continue;
            }
            key.append(frame.getClassName()).append('#').append(frame.getMethodName())
                    .append(':').append(frame.getLineNumber()).append(" <- ");
        }
        String site = key.toString();
        if (site.isEmpty() || !SEEN.add(site)) {
            return;
        }
        InfinityMod.LOGGER.info("[drop-debug] {} at {} from {}", state, pos, site);
    }
}
