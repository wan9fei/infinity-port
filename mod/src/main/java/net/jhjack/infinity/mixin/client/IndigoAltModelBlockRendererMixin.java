package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.TintTable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies 20w14's per-block extra tint ({@code getExtraTint}) to Fabric's Indigo chunk renderer.
 *
 * <p>Fabric API ships Indigo, which replaces the vanilla chunk-meshing path: its
 * {@code AltModelBlockRenderer} does <b>not</b> extend {@code ModelBlockRenderer}, so the
 * {@link ModelBlockRendererMixin} hook only runs on a vanilla renderer. This mixin covers the
 * renderer that is actually active in a normal Fabric install.
 *
 * <p>Indigo pushes itself as a {@code QuadTransform} into the {@code QuadEmitter}; every quad of
 * the block model goes through {@code transform(MutableQuadView)}, which for a VANILLA shade mode
 * calls {@code shadeQuad} (AO / face shading) and then {@code tintQuad} (vanilla {@code BlockColors}
 * tint). Injecting immediately after the {@code tintQuad} call is the exact equivalent of 20w14's
 * {@code f4/f5/f6 *= getExtraTint(...)}: the vanilla tint has been applied, and multiplying the
 * quad colour now adds the extra tint on top.
 *
 * <p>{@code blockState} is the private per-block field set at the top of {@code tesselateBlock};
 * Indigo creates one renderer instance per {@code SectionCompiler}, so the field is thread-confined
 * to the meshing worker. The variant table is a volatile snapshot
 * ({@link ClientSpecCache#tintVariants()}); when it is {@code null} (non-infinity dimension,
 * dimension without {@code tintVariants}, or {@code -Dinfinity.render.tint=false}) this hook is a
 * single volatile read and changes nothing.
 *
 * <p>Targeting a Fabric API implementation class is a deliberate trade-off: there is no
 * renderer-agnostic "per-block colour" event in the 26.3 renderer API, and
 * {@code AltModelBlockRenderer} has no colour hook. The class name is pinned by the Fabric API
 * version this mod declares ({@code 0.165.2+26.3}); a future API rename would make the mixin fail
 * loudly at class load (the config is {@code required} with {@code defaultRequire: 1}) rather than
 * silently stop tinting. Sodium/Iris replace both renderers and are not covered.
 */
@Environment(EnvType.CLIENT)
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AltModelBlockRendererImpl")
public abstract class IndigoAltModelBlockRendererMixin {

    /** The block state currently being meshed (set by {@code tesselateBlock}). */
    @Shadow
    @Final
    private BlockState blockState;

    /** One-shot evidence line per session (Indigo creates one renderer per worker thread). */
    @Unique
    private static boolean infinity$logged;

    @Inject(
            method = "transform",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/fabricmc/fabric/impl/client/indigo/renderer/render/"
                            + "AltModelBlockRendererImpl;"
                            + "tintQuad(Lnet/fabricmc/fabric/api/client/renderer/v1/mesh/MutableQuadView;)V",
                    shift = At.Shift.AFTER))
    private void infinity$extraBlockTint(MutableQuadView quad, CallbackInfoReturnable<Boolean> cir) {
        float[] variants = ClientSpecCache.tintVariants();
        if (variants == null) {
            return;
        }
        int stateId = Block.BLOCK_STATE_REGISTRY.getId(this.blockState);
        int tint = TintTable.argb(variants, stateId);
        if (tint == TintTable.NO_TINT) {
            return;
        }
        boolean debug = RenderDiagnostics.ENABLED;
        int before = debug ? quad.color(0) : 0;
        quad.multiplyColor(tint);
        if (debug) {
            int count = TintTable.variantCount(variants);
            RenderDiagnostics.oncePerDimension(ClientSpecCache.currentSpecId(), "indigo",
                    "[render-debug] tint applied (Indigo): dim={} variants={} stateId={} variant={} "
                            + "tint={} color {} -> {}",
                    ClientSpecCache.currentDimensionName(), count, stateId,
                    TintTable.variantIndex(stateId, count), RenderDiagnostics.hex(tint),
                    RenderDiagnostics.hex(before), RenderDiagnostics.hex(quad.color(0)));
        }
        if (!infinity$logged) {
            infinity$logged = true;
            InfinityMod.LOGGER.info(
                    "[client] extra tint (Indigo): first quad blockStateId={} variant={} tint=#{}{}{}",
                    stateId,
                    TintTable.variantIndex(stateId, TintTable.variantCount(variants)),
                    String.format("%02x", tint >> 16 & 0xFF),
                    String.format("%02x", tint >> 8 & 0xFF),
                    String.format("%02x", tint & 0xFF));
        }
    }
}
