package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps support-dependent blocks of a random dimension from popping off while nobody is near (M38).
 *
 * <h2>The funnel</h2>
 * {@code BlockBehaviour.BlockStateBase#updateShape} is the <b>one</b> public method that dispatches to
 * the block's own {@code updateShape}; every "I can no longer survive" decision (carpet, door, lantern,
 * torch, sapling, ...) comes back through it as {@link net.minecraft.world.level.block.Blocks#AIR}.
 * Injecting at {@code RETURN} therefore sees every pop-off regardless of which path asked (chunk
 * promotion, a neighbour update from a feature step, a foreign mod's rewrite).
 *
 * <h2>Why only the air answer is replaced</h2>
 * {@link net.minecraft.world.level.block.state.BlockState#updateShape} is also the ordinary shape
 * recalculation for stairs, fences, walls and redstone dust. Replacing <i>every</i> answer would make
 * those stop connecting to their neighbours, which is a visible regression. Keeping only the
 * "original block survives instead of air" transition is the minimal change that fixes the reported
 * symptom (generated carpets/doors/lanterns vanishing) without touching legitimate shape logic.
 *
 * <p>The decision itself, including the "a player is near, so it may pop" rule, lives in
 * {@link WorldgenUpdateFreeze} so it is unit-tested without a world.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateUpdateShapeFreezeMixin {

    /**
     * The exact descriptor of the shape-update funnel: seven parameters (reader, scheduled-tick
     * access, position, direction, neighbour position, neighbour state, random). Pinned so a future
     * 26.x overload cannot make the injection ambiguous; {@code require = 1} turns a rename into a
     * loud bootstrap failure instead of a silently unfixed crash.
     */
    private static final String UPDATE_SHAPE =
            "updateShape("
                    + "Lnet/minecraft/world/level/LevelReader;"
                    + "Lnet/minecraft/world/level/ScheduledTickAccess;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/core/Direction;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/util/RandomSource;"
                    + ")Lnet/minecraft/world/level/block/state/BlockState;";

    @Inject(method = UPDATE_SHAPE, at = @At("RETURN"), cancellable = true, require = 1)
    private void infinity$freezeGeneratedShapeUpdate(LevelReader level, ScheduledTickAccess ticks,
                                                     BlockPos pos, Direction direction,
                                                     BlockPos neighbourPos,
                                                     BlockState neighbourState, RandomSource random,
                                                     CallbackInfoReturnable<BlockState> cir) {
        BlockState result = cir.getReturnValue();
        if (result == null) {
            return;
        }
        BlockState original = (BlockState) (Object) this;
        if (WorldgenUpdateFreeze.keepBlock(level, pos, original, result)) {
            cir.setReturnValue(original);
        }
    }
}
