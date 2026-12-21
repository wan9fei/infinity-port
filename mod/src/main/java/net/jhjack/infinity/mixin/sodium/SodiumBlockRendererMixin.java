package net.jhjack.infinity.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.client.ClientSpecCache;
import net.jhjack.infinity.client.RenderDiagnostics;
import net.jhjack.infinity.client.TintTable;
import net.jhjack.infinity.client.batchc.BatchCState;
import net.jhjack.infinity.client.batchc.BatchCTintDiagnostics;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies 20w14's per-block extra tint ({@code getExtraTint}) to Sodium's chunk mesher.
 *
 * <p>Sodium replaces vanilla's {@code ModelBlockRenderer} and Fabric's Indigo
 * {@code AltModelBlockRendererImpl} with its own
 * {@code net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer}, which never
 * calls {@code ModelBlockRenderer#putQuadWithTint} or {@code AltModelBlockRendererImpl#transform}.
 * The two existing tint mixins ({@code net.jhjack.infinity.mixin.client.ModelBlockRendererMixin},
 * {@code IndigoAltModelBlockRendererMixin}) are therefore dead code under Sodium, which is exactly
 * why 20w14's block tint looked "not implemented" on a Sodium client (see
 * {@code docs/research/23-tint-lightmap-diagnosis.md} §5 and {@code docs/research/33-sodium-tint.md}).
 *
 * <p><b>Injection point.</b> Two places, both {@code @At("HEAD")} and both {@code require = 0}:
 *
 * <ul>
 *   <li>{@code renderModel(BlockStateModel, BlockState, BlockPos, BlockPos)} - captures the block
 *       state Sodium is about to mesh into a {@link Unique} field, and copies the block position into
 *       three {@code int}s. It is the same state Sodium
 *       itself stores in {@code AbstractBlockRenderContext.state} as the very first instruction of
 *       that method, so the field and Sodium's own field can never disagree. Capturing the
 *       <em>argument</em> rather than shadowing the field is deliberate: {@code state} is declared
 *       on the superclass {@code AbstractBlockRenderContext}, and {@code @Shadow} of an inherited
 *       field depends on how the installed Mixin resolves shadow members through the class
 *       hierarchy. A shadow that fails to resolve is a hard mixin-apply error (it would take the
 *       game down), while a field that is merely set at {@code renderModel} HEAD degrades to
 *       "no tint" if a future Sodium renames the method. The task brief explicitly asks for this
 *       hedge, and it is also fewer moving parts: no shadow, no accessor, one {@code PUTFIELD} per
 *       block.</li>
 *   <li>{@code bufferQuad(MutableQuadViewImpl, float[], Material)} - multiplies the quad colour.
 *       {@code BlockRenderer#processQuad} runs {@code tintQuad} (vanilla {@code BlockColors} tint,
 *       only for quads whose {@code sodium$getTintIndex() != -1}), then {@code shadeQuad} (AO /
 *       face shade), then {@code bufferQuad}, and {@code bufferQuad} is the method that copies
 *       {@code quad.baseColor(i)} into each vertex's colour as {@code ColorARGB.toABGR(...)}. A
 *       HEAD hook there therefore sees the fully tinted and fully shaded quad - the exact
 *       equivalent of 20w14's {@code f4/f5/f6 *= getExtraTint(...)} - and, unlike a
 *       {@code ColorProvider} replacement, it also reaches quads with <b>no</b> tint index
 *       ({@code tintQuad} returns immediately for those) and blocks with no {@code BlockColors}
 *       entry at all. It also carries transparency correctly because
 *       {@link TintTable#multiplyArgb(int, int)} copies the base alpha instead of multiplying it.
 *       {@code bufferQuad} is the only caller of the vertex write and every quad of every
 *       {@code renderModel} call goes through {@code processQuad -> bufferQuad}, including the
 *       translucent collector's early return (which happens after the colours are written).</li>
 * </ul>
 *
 * <p><b>Two tint routes in one hook.</b> The random dimensions' {@code tintVariants} are a table
 * indexed by block-state id, while the hard-coded positional dimensions need the <b>block
 * position</b> (G08 quadrants, G09 3-D checkerboard, G11 radial darkness). 20w14 multiplied both in
 * the same statement, so both are applied here in that order:
 * {@code tintVariants[id]} first, then {@link BatchCState#tintAt(int, int, int)}. The positional
 * multiplier is {@code -1} in every other dimension, so the extra cost there is one volatile read
 * plus one comparison per quad. Before this hook learned about positions, G08/G09/G11 were the three
 * hard-coded dimensions whose tint visibly did nothing under Sodium (the vanilla
 * {@code BatchCBlockTintMixin} only runs when Sodium is absent).
 *
 * <p><b>Thread safety.</b> {@code ChunkBuilderMeshingTask} uses a thread-confined {@code BlockRenderer}
 * (one per build context), calling {@code prepare(...)}, one {@code renderModel(...)} per block and
 * {@code release()}; the instance therefore belongs to a single meshing worker for its whole lifetime.
 * The
 * {@link Unique} state field is therefore plain (no volatile) - only that worker reads and writes
 * it - while the tint table it is combined with is a volatile snapshot
 * ({@link ClientSpecCache#tintVariants()}) replaced whole on the render thread when the dimension
 * changes. {@code ClientSpecCache}, {@code TintTable} and {@code RenderDiagnostics} are all
 * worker-safe: none of them touches {@code Minecraft}. The one shared datum is the
 * {@code static volatile} "already logged" flag, which may at worst print the session line twice
 * from two workers racing on first use.
 *
 * <p><b>Gating / fallback.</b> This class is only loaded when Sodium is installed: the config
 * {@code infinity.sodium.mixins.json} is {@code required: false}, carries
 * {@code InfinitySodiumMixinPlugin} (which returns {@code isModLoaded("sodium")} from
 * {@code shouldApplyMixin}) and every injector uses {@code require = 0}. A future Sodium that
 * renames {@code renderModel} or {@code bufferQuad} logs a mixin warning and loses the tint instead
 * of crashing the client; without Sodium the two vanilla/Indigo mixins remain the active path.
 * This bridge is pinned to {@code sodium-fabric 0.9.3-beta.4+mc26.3} (the version in
 * {@code gradle.properties}); {@code build.gradle} only compiles against it and never ships it.
 *
 * <p>Fluid tint is intentionally <b>not</b> applied here. Sodium renders fluids through its own
 * {@code FluidRenderer}/{@code FluidRendererImpl} path, and 20w14 only ever multiplied block-model
 * quads; leaving fluids untinted is therefore faithful to the snapshot (see
 * {@code docs/research/23-tint-lightmap-diagnosis.md} §5, gap K4), not a Sodium limitation.
 */
@Environment(EnvType.CLIENT)
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer")
public abstract class SodiumBlockRendererMixin {

    /**
     * The block state currently being meshed, captured at {@code renderModel} HEAD.
     *
     * <p>Uninitialised only before the first block of the first task on this renderer; the guard in
     * {@link #infinity$extraBlockTint} turns that into "no tint" rather than an NPE. A {@link Unique}
     * field is used instead of an inherited {@code @Shadow} (see the class javadoc for why).
     */
    @Unique
    private BlockState infinity$blockState;

    /**
     * World position of the block currently being meshed, captured at {@code renderModel} HEAD.
     *
     * <p>The three coordinates are copied out of the {@link BlockPos} argument rather than the
     * reference being kept: Sodium may hand over a reusable mutable position, and the tint hook runs
     * later, inside {@code bufferQuad}. {@code pos} is the <b>absolute</b> world position (Sodium
     * stores it in {@code AbstractBlockRenderContext.pos} and uses the separate {@code origin}
     * argument as the render offset), so the batch-C positional rules can use it unchanged.
     */
    @Unique
    private int infinity$posX;

    @Unique
    private int infinity$posY;

    @Unique
    private int infinity$posZ;

    /**
     * One-shot evidence line per session. Static because there is one {@code BlockRenderer} per
     * meshing worker and 20w14-tinted servers run many; volatile so two workers racing on the first
     * quad at worst both log (never a torn value - it is a boolean).
     */
    @Unique
    private static volatile boolean infinity$logged;

    /**
     * Captures the {@code state} argument of {@code renderModel} for the tint hook below.
     *
     * <p>{@code renderModel} is called once per block on this thread-confined renderer, right before
     * Sodium emits the block's quads through {@code processQuad -> bufferQuad}, so the field is
     * always current when {@link #infinity$extraBlockTint} reads it. {@code model}, {@code pos} and
     * {@code origin} are unused; the callback signature has to repeat them because Mixin matches the
     * target descriptor exactly.
     */
    @Inject(
            method = "renderModel(Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"),
            require = 0)
    private void infinity$captureBlockState(
            BlockStateModel model, BlockState state, BlockPos pos, BlockPos origin, CallbackInfo ci) {
        this.infinity$blockState = state;
        if (pos != null) {
            this.infinity$posX = pos.getX();
            this.infinity$posY = pos.getY();
            this.infinity$posZ = pos.getZ();
        }
    }

    /**
     * Multiplies all four vertex colours by the dimension tint, after Sodium's own vanilla tint and
     * shading, immediately before they are written into the vertex buffer.
     *
     * <p>The {@code tintVariants()} read is the hot path and the first thing that happens: a
     * dimension without a tint table (or {@code -Dinfinity.render.tint=false}) costs one volatile
     * read here and nothing else, exactly like the vanilla/Indigo mixins.
     */
    @Inject(
            method = "bufferQuad(Lnet/caffeinemc/mods/sodium/client/render/model/"
                    + "MutableQuadViewImpl;[F"
                    + "Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/material/Material;)V",
            at = @At("HEAD"),
            require = 0)
    private void infinity$extraBlockTint(
            MutableQuadViewImpl quad, float[] ao, Material material, CallbackInfo ci) {
        // Random dimensions: one table shared by the whole dimension, indexed by block-state id.
        float[] variants = ClientSpecCache.tintVariants();
        BlockState state = this.infinity$blockState;
        int tint = TintTable.NO_TINT;
        if (variants != null && state != null) {
            int stateId = Block.BLOCK_STATE_REGISTRY.getId(state);
            tint = TintTable.argb(variants, stateId);
        }
        // Hard-coded dimensions (G08/G09/G11): a multiplier that changes with the block position, so
        // it cannot come from the per-dimension table. 20w14 applied both in the same
        // `f4/f5/f6 *= getExtraTint(...)` statement; multiplying here in the same order is identical.
        int positional = BatchCState.tintAt(
                this.infinity$posX, this.infinity$posY, this.infinity$posZ);
        if (tint == TintTable.NO_TINT && positional == BatchCState.NO_TINT) {
            return;
        }
        boolean debug = RenderDiagnostics.ENABLED;
        int before = debug ? quad.baseColor(0) : 0;
        // Sodium quads are always 4 vertices and bufferQuad writes exactly those 4; the colour is
        // an ARGB multiplier per vertex (usually identical, but tintQuad may have set them from a
        // per-corner colour provider, so each vertex is multiplied on its own).
        for (int vertex = 0; vertex < 4; vertex++) {
            int colour = quad.baseColor(vertex);
            colour = TintTable.multiplyArgb(colour, tint);
            quad.setColor(vertex, TintTable.multiplyArgb(colour, positional));
        }
        if (debug) {
            BatchCTintDiagnostics.sodiumQuad(this.infinity$posX, this.infinity$posY,
                    this.infinity$posZ, state, tint, positional, before, quad.baseColor(0));
            int count = TintTable.variantCount(variants);
            // Sodium meshes on many worker threads; oncePerDimension keeps this to one line per
            // dimension per session instead of one per quad.
            RenderDiagnostics.oncePerDimension(ClientSpecCache.currentSpecId(), "sodium",
                    "[render-debug] tint applied (Sodium): dim={} variants={} pos={},{},{} tableTint={}"
                            + " positionalTint={} color {} -> {}",
                    ClientSpecCache.currentDimensionName(), count,
                    this.infinity$posX, this.infinity$posY, this.infinity$posZ,
                    RenderDiagnostics.hex(tint), RenderDiagnostics.hex(positional),
                    RenderDiagnostics.hexColour(before), RenderDiagnostics.hexColour(quad.baseColor(0)));
        }
        if (!infinity$logged) {
            infinity$logged = true;
            InfinityMod.LOGGER.info(
                    "[client] extra tint (Sodium): first quad pos={},{},{} tableTint={} positionalTint={}",
                    this.infinity$posX, this.infinity$posY, this.infinity$posZ,
                    RenderDiagnostics.hex(tint), RenderDiagnostics.hex(positional));
        }
    }
}
