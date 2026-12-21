package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.stream.Stream;
import net.jhjack.infinity.world.special.SpecialDecoration;
import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the G-series post-decoration pass after the vanilla one.
 *
 * <p>20w14's overworld-shaped easter eggs extend {@code OverworldLevelSource} and override
 * {@code applyBiomeDecoration}: call {@code super} first, then paint. 26.3's
 * {@link net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator} is final, so the equivalent
 * seam is the tail of {@code ChunkGenerator#applyBiomeDecoration} itself. For every level that is not
 * {@code infinity:dim_<id>} the hook is a no-op (see {@link SpecialDecoration}).
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorDecorationMixin {

    // STRUCTURE_REFERENCES is complete by FEATURES. Keep vanilla and other mods in their
    // original order. Skip the per-wrapper random seed, level lookup and start query when
    // this chunk cannot contain that wrapper. Include cross-border and pre-upgrade starts.
    @ModifyExpressionValue(method = "applyBiomeDecoration", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Registry;stream()Ljava/util/stream/Stream;"))
    private Stream<Structure> infinity$referencedWrappers(Stream<Structure> structures,
            @Local(argsOnly = true) ChunkAccess chunk) {
        var refs = chunk.getAllReferences();
        return structures.filter(s -> !(s instanceof UndergroundLandmark || s instanceof BiomeWrapperStructure)
                || refs.containsKey(s));
    }

    @Inject(method = "applyBiomeDecoration", at = @At("TAIL"))
    private void infinity$afterBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                               StructureManager structureManager, CallbackInfo ci) {
        SpecialDecoration.afterDecoration(level, chunk);
    }
}
