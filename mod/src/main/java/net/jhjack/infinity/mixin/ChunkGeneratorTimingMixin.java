package net.jhjack.infinity.mixin;

import net.jhjack.infinity.world.PerformanceLog;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times {@code ChunkGenerator#applyBiomeDecoration} and reports slow chunks.
 *
 * <h2>Why a mixin of its own</h2>
 * {@code mixin.ChunkGeneratorDecorationMixin} already injects at {@code TAIL} of the same method to run
 * the G-series post-decoration pass. Keeping the timer in a separate class means the G-series hook stays
 * exactly as it is (one injection, one job), and the timing can be dropped by removing one line from
 * {@code infinity.mixins.json} when it is no longer needed.
 *
 * <h2>Which methods are covered</h2>
 * The injection targets {@link ChunkGenerator#applyBiomeDecoration}, which is the implementation both
 * {@code RandomNoiseChunkGenerator} and the legacy {@code InfinityChunkGenerator} inherit, so every
 * random dimension is measured. A G-series generator that overrides the method and does not call
 * {@code super} (G06's one-shape-per-chunk pass, for example) is deliberately <b>not</b> measured: its
 * cost is fixed and small by construction.
 *
 * <h2>Timing</h2>
 * 26.3 runs decoration on the {@code Worker-Main-*} pool, so the start time is kept in a
 * {@link ThreadLocal} stack inside {@link PerformanceLog} rather than in a field of this mixin. A
 * {@code RETURN} injection (not {@code TAIL}) is used so an exception thrown by the vanilla body cannot
 * leave a dangling frame: on the exceptional path nothing is logged, which is the desired behaviour (the
 * failure is already logged by 26.3).
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorTimingMixin {

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void infinity$decorationStart(WorldGenLevel level, ChunkAccess chunk,
                                          StructureManager structureManager, CallbackInfo ci) {
        PerformanceLog.decorationStarted();
    }

    @Inject(method = "applyBiomeDecoration", at = @At("RETURN"))
    private void infinity$decorationEnd(WorldGenLevel level, ChunkAccess chunk,
                                        StructureManager structureManager, CallbackInfo ci) {
        PerformanceLog.decorationFinished(level, chunk);
    }
}
