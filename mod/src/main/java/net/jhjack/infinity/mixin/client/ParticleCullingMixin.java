package net.jhjack.infinity.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.ClientDiagnostics;
import net.jhjack.infinity.client.ParticleCulling;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side particle radius limit for random {@code infinity:dim_<id>} dimensions.
 *
 * <h2>Target</h2>
 * 26.3 funnels every level-spawned particle through one private method:
 *
 * <pre>
 * ClientLevel#doAddParticle(ParticleOptions, boolean alwaysVisible, boolean force,
 *                           double x, double y, double z, double xd, double yd, double zd)
 * </pre>
 *
 * <p>All four public entry points ({@code addParticle} x2, {@code addAlwaysVisibleParticle} x2) and
 * the {@code ClientboundLevelParticlesPacket} handler call it. It is also where vanilla applies its
 * own {@code distanceToSqr(camera) > 1024} (32 block) cull for non-always-visible particles:
 *
 * <pre>
 * if (!alwaysVisible) {
 *     if (camera.position().distanceToSqr(x, y, z) > 1024.0) return;
 *     if (particleStatus == MINIMAL) return;
 * }
 * particleEngine.createParticle(options, x, y, z, xd, yd, zd);
 * </pre>
 *
 * <p>Injecting at {@code HEAD} and cancelling therefore drops the particle before any of that work,
 * for <b>all</b> particle kinds, without changing the return contract of
 * {@code ParticleEngine#createParticle} (which {@code FireworkParticles$Starter} casts to
 * {@code SparkParticle}; returning {@code null} there would NPE). Firework sparks that
 * {@code Starter} creates directly from its own position are intentionally not covered: they are
 * short-lived, attached to an explosion the player is watching, and have no level-spawn seam.
 *
 * <p>The handler is a no-op outside random infinity dimensions (see {@link ParticleCulling}), so the
 * Overworld, Nether, End and the 43 hard-coded dimensions keep their exact vanilla particle
 * behaviour.
 */
@Environment(EnvType.CLIENT)
@Mixin(ClientLevel.class)
public abstract class ParticleCullingMixin {

    /**
     * {@code private void doAddParticle(ParticleOptions, boolean, boolean, double, double, double,
     * double, double, double)} - spelled out so a rename or a second overload cannot silently make
     * the injection target the wrong method.
     */
    private static final String DO_ADD_PARTICLE =
            "doAddParticle(Lnet/minecraft/core/particles/ParticleOptions;ZZDDDDDD)V";

    @Inject(method = DO_ADD_PARTICLE, at = @At("HEAD"), cancellable = true)
    private void infinity$cullDistantParticle(ParticleOptions options,
                                              boolean alwaysVisible, boolean force,
                                              double x, double y, double z,
                                              double xd, double yd, double zd,
                                              CallbackInfo ci) {
        if (ParticleCulling.shouldCull(x, y, z)) {
            // Counter only (debug): -Dinfinity.debug.client=true. Reported once per 5 s by
            // ClientDiagnostics; the cull itself is unchanged.
            ClientDiagnostics.noteCulledParticle();
            ci.cancel();
        }
    }
}
