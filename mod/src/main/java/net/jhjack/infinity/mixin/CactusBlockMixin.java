package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes a generated cactus in a random dimension ignore its support/neighbour checks (M36.10).
 *
 * <h2>Why</h2>
 *
 * <p>{@code CactusBlock#canSurvive} rejects a cactus when any horizontal neighbour is solid or when
 * its floor is not sand/another cactus. A 20w14 shape can be a solid volume of cactus, so every
 * cactus in it has a solid neighbour and the block schedules a 1-tick destroy from
 * {@code updateShape}; a 1,024-block shape turns into 1,024 item entities when the chunk is
 * promoted (the live server measured a cactus-tiling dimension doing exactly this). The same
 * mechanic produced the "cactus drops keep the random dimension busy" report.
 *
 * <p>Returning {@code true} here leaves the blocks exactly where world generation put them. It does
 * not add any drop and does not touch the player's own placement rules in the overworld/nether/end
 * or the hand-built G dimensions: only random {@code infinity:dim_<id>} dimensions are affected, and
 * the switch {@link InfinityConfig#cactusIgnoresSupportChecks()} restores vanilla for A/B.
 */
@Mixin(CactusBlock.class)
public abstract class CactusBlockMixin {

    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$ignoreSupportChecks(BlockState state, LevelReader level, BlockPos pos,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (!InfinityConfig.cactusIgnoresSupportChecks()) {
            return;
        }
        if (level instanceof LevelAccessor accessor && RandomDimensions.isRandomDimension(accessor)) {
            cir.setReturnValue(true);
        }
    }
}
