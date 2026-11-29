package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.PostProcessGuard;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stops a chunk's promotion-time post-processing from starting a fluid flow inside a random
 * dimension.
 *
 * <h2>What post-processing does</h2>
 *
 * <p>26.3's {@code LevelChunk#postProcessGeneration(ServerLevel)} replays a small list of positions
 * that features marked via {@code BlockState#getPostProcessPos}. For each position it (1) calls
 * {@code FluidState#tick} if the block there is a fluid, (2) calls the {@code LiquidBlock} block tick,
 * and (3) otherwise runs {@code Block#updateFromNeighbourShapes}. The list is position-based and not
 * cleaned up: a mushroom or magma block marks a position, a later feature replaces it with water, and
 * at chunk promotion the water source is ticked once. That one tick calls
 * {@code FlowingFluid#spread}, washes every flower pot / torch / sapling it reaches, and schedules
 * further ticks. Vanilla's own generated lakes are static; this replay is the 26.3-specific source
 * of the M16 item floods.
 *
 * <h2>How this class stops it without a fragile redirect</h2>
 *
 * <p>The M27 prototype redirected the {@code FluidState#tick} call directly. That works in the dev
 * server but <b>cannot</b> coexist with C2ME: C2ME's {@code fluid_postprocessing.MixinWorldChunk}
 * redirects the same invocation to {@code ServerLevel#scheduleTick(pos, fluid, 1)}, so a second
 * {@code @Redirect} finds zero targets and Mixin aborts the whole class transform at bootstrap (the
 * 2026-11-16 client crash report). The current design therefore uses three cooperating, conflict-free
 * hooks:
 *
 * <ul>
 *   <li>this class marks a thread-local "post-processing a random dimension" scope around the whole
 *       method; C2ME's redirect, our own hooks and any other mod's redirect all run inside it;</li>
 *   <li>{@code FluidStateMixin} cancels a direct {@code FluidState#tick} while the scope is active
 *       (vanilla's path);</li>
 *   <li>{@code FluidTickDebugMixin}'s schedule filter drops a fluid tick scheduled while the scope is
 *       active (C2ME's path, and any other mod that converts the tick into a scheduled tick).</li>
 * </ul>
 *
 * <p>The neighbour-shape replay is still skipped here when possible. Its redirect is marked
 * {@code require = 0}: if another mod owns that invocation, the thread-local schedule filter still
 * protects the fluid side, and the shape replay can only cause vanilla-style shape updates, not a
 * generation-time flood.
 *
 * <p>Cave springs are untouched: {@code SpringFeature} schedules its tick during generation, not
 * inside {@code postProcessGeneration}; the scope is not active then.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkPostProcessMixin {

    /**
     * Opens the post-processing scope for a random dimension.
     *
     * <p>Set <b>before</b> the first hook that can schedule a fluid tick. The scope is closed at
     * {@code RETURN}; an exception inside the method already aborts the server tick, so there is no
     * useful recovery path that would need a finally block.
     *
     * <p>M36.8: the scope is also opened when only the gravity freeze is on, because
     * {@code GravityScheduleMixin} uses the same {@link PostProcessGuard} thread-local to drop the
     * shape replay's falling-block ticks. The fluid-side hooks keep checking their own
     * {@code worldgenSilentFluidTicks} switch, so opening the scope for the gravity switch alone
     * changes nothing about fluids.
     */
    @Inject(method = "postProcessGeneration", at = @At("HEAD"), require = 1)
    private void infinity$beginPostProcess(ServerLevel level, CallbackInfo ci) {
        if ((InfinityConfig.worldgenSilentFluidTicks()
                || InfinityConfig.gravityBlocksFreezeOnWorldgen())
                && RandomDimensions.isRandomDimension(level)) {
            PostProcessGuard.enter(level);
        }
    }

    /** Closes the scope even when the method returns early. */
    @Inject(method = "postProcessGeneration", at = @At("RETURN"), require = 1)
    private void infinity$endPostProcess(ServerLevel level, CallbackInfo ci) {
        PostProcessGuard.exit(level);
    }

    /**
     * Skips the post-processing neighbour-shape replay for non-fluid positions.
     *
     * <p>Returning the original state keeps the post-process block exactly as generated (what a 1.16
     * proto chunk would do) and, more importantly, stops {@code LiquidBlock#updateShape} on a water
     * neighbour from scheduling a tick outside the thread-local scope. {@code require = 0} keeps this
     * compatible with a future mod that redirects the same call; the fluid schedule filter is the
     * correctness backstop.
     */
    @Redirect(
            method = "postProcessGeneration",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/Block;"
                            + "updateFromNeighbourShapes("
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/LevelAccessor;"
                            + "Lnet/minecraft/core/BlockPos;)"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 0)
    private BlockState infinity$skipPostProcessNeighbourShapes(BlockState state,
                                                               LevelAccessor level,
                                                               BlockPos pos) {
        if (InfinityConfig.worldgenSilentFluidTicks()
                && level instanceof ServerLevel server
                && RandomDimensions.isRandomDimension(server)) {
            return state;
        }
        return Block.updateFromNeighbourShapes(state, level, pos);
    }
}
