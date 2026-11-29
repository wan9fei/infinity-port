package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stops leaves from decaying inside {@code infinity:dim_<id>} dimensions.
 *
 * <h2>Why</h2>
 *
 * <p>20w14 generates leaves non-persistent ({@code PERSISTENT=false}, {@code DISTANCE=7} once the
 * feature is done), so vanilla's {@link LeavesBlock#randomTick} treats every generated leaf as a
 * decay candidate: it calls {@code decaying(state)}, drops a sapling/stick via
 * {@code dropResources} and removes the block. A random dimension whose trees cover thousands of
 * blocks therefore produces a permanent stream of item entities and block updates — the user-visible
 * symptom was severe lag plus carpeted ground.
 *
 * <p>Two layers fix it, because there are two ways a leaf can end up in one of these dimensions:
 *
 * <ol>
 *   <li>{@code DrawContext#safeState()} / {@code DrawContext#material()} force
 *       {@code PERSISTENT=true} on every leaf state the palette hands to a feature, which is enough
 *       for every tree / shape this mod places itself;</li>
 *   <li>this mixin covers the rest — leaves a vanilla structure, a tag-driven feature or a player
 *       places inside the dimension without going through the palette. Cancelling the random tick is
 *       also what keeps a pre-existing world (generated before layer 1 existed) from continuing to
 *       spoil.</li>
 * </ol>
 *
 * <p><b>Signature check.</b> {@code javap -classpath minecraft-merged.jar
 * net.minecraft.world.level.block.LeavesBlock} in 26.3 reports:
 *
 * <pre>
 * protected void randomTick(BlockState, ServerLevel, BlockPos, RandomSource)
 * </pre>
 *
 * <p>Only the decay lives in {@code randomTick}; {@code tick} only re-propagates {@code DISTANCE} and
 * drops nothing, so cancelling here is sufficient and does not leave "zombie" leaves that never
 * update. Vanilla dimensions are untouched (the namespace check is the whole condition), and the
 * leaves of the overworld still decay normally.
 */
@Mixin(LeavesBlock.class)
public abstract class LeavesBlockMixin {

    /**
     * {@code protected void randomTick(BlockState, ServerLevel, BlockPos, RandomSource)}.
     *
     * <p>Written out because the mixin processor cannot see the inherited descriptor and a plain
     * {@code "randomTick"} would silently match nothing if 26.4 adds another overload.
     */
    private static final String RANDOM_TICK =
            "randomTick(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)V";

    @Inject(method = RANDOM_TICK, at = @At("HEAD"), cancellable = true)
    private void infinity$noLeafDecay(BlockState state, ServerLevel level, BlockPos pos,
                                      RandomSource random, CallbackInfo ci) {
        if (InfinityMod.MOD_ID.equals(level.dimension().identifier().getNamespace())) {
            // No dropResources(), no removeBlock(): the leaf simply stays.
            ci.cancel();
        }
    }
}
