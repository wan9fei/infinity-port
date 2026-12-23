package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import java.util.Optional;
import java.util.function.Consumer;
import net.jhjack.infinity.server.BoundsGuard;
import net.jhjack.infinity.server.TerrainPoi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips {@code ServerLevel#updatePOIOnBlockStateChange} for a position outside the level's build
 * height, so an out-of-bounds POI task can never reach the POI manager's section storage.
 *
 * <h2>The 2026-11-22 00:24 incident</h2>
 *
 * <p>26.3's chain is
 *
 * <pre>
 * WorldGenRegion#setBlock                                  (generation write)
 *   -&gt; ServerLevel#updatePOIOnBlockStateChange(pos, old, new)   (unconditional, line 335)
 *      -&gt; server.execute(PoiManager#add(pos, type))          (only if the POI type changed)
 *         -&gt; SectionStorage#getOrCreate(sectionPos)
 *            -&gt; outsideStoredRange(sectionPos) is true -&gt;
 *               throw new IllegalArgumentException("sectionPos out of bounds")
 * </pre>
 *
 * <p>{@code SectionStorage#outsideStoredRange} is
 * {@code levelHeightAccessor.isOutsideBuildHeight(SectionPos.sectionToBlockCoord(y))} against the
 * POI storage's own height accessor, and {@code getOrCreate} throws instead of returning empty (its
 * {@code getOrLoad} siblings return {@code Optional.empty}; only {@code getOrCreate} - which
 * {@code PoiManager#add} uses - throws). A single exception is ~180 lines of stack trace; the live
 * server wrote 1,219 of them into 2 MB of log, 1.1 GB in 84 s, and the watchdog killed the server
 * while the main thread was inside {@code FileOutputStream.writeBytes}
 * ({@code crash-2026-11-22_00.24.18-server.txt}).
 *
 * <h2>Why this hook is unconditional</h2>
 *
 * <p>A POI update outside build height is meaningless in <b>every</b> dimension: the block cannot
 * exist there (the chunk stores {@code VOID_AIR}), so no POI can be added or removed. The skip cannot
 * change any valid behaviour, and there is no configuration switch to get wrong. It also covers
 * writers other than our own {@code WorldGenRegionMixin} (other mods, a vanilla structural edge case,
 * a future change), which is why it is kept next to the write-drop fix even though the write drop
 * removes the source we know about.
 *
 * <p>{@code updatePOIOnBlockStateChange} is also a hot path (every block state change of a POI-type
 * block), so the handler reads the level bounds and returns on the first line for every in-bounds
 * position - one field-free arithmetic check against two integers.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelPoiBoundsMixin {

    @Inject(method = "updatePOIOnBlockStateChange", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipOutOfBoundsPoi(BlockPos pos, BlockState oldState, BlockState newState,
                                             CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (BoundsGuard.shouldSkipPoi(level.getMinY(), level.getHeight(), pos.getY())) {
            BoundsGuard.recordPoiSkip(level, pos);
            ci.cancel();
        }
    }

    // In 26.3 the first ifPresent queues removal and the second queues addition.
    // Keep the latter intact even when the old block came from an unindexed palette.
    @WrapWithCondition(method = "updatePOIOnBlockStateChange", at = @At(value = "INVOKE",
            target = "Ljava/util/Optional;ifPresent(Ljava/util/function/Consumer;)V", ordinal = 0), require = 1)
    private boolean infinity$removeIndexedTerrainPoi(Optional<Holder<PoiType>> previous,
            Consumer<Holder<PoiType>> remove, BlockPos pos, BlockState oldState, BlockState newState) {
        return !TerrainPoi.queueRemoval((ServerLevel) (Object) this, pos, oldState, previous);
    }
}
