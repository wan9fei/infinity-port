package net.jhjack.infinity.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Drops client particles that spawn farther than {@code R} blocks from the player, but <b>only</b>
 * in random {@code infinity:dim_<id>} dimensions.
 *
 * <h2>Why this exists</h2>
 * The 20w14 ambient-particle attribute gives every fifth {@code _generated} biome a particle with a
 * probability of up to 0.2 per sampled block. 26.3's {@code ClientLevel#animateTick} samples
 * {@code 667 * 2} positions around the player every tick, so a particle-heavy dimension can create
 * and tick hundreds of particles per tick. This hook bounds the area those particles may occupy and
 * makes the bound configurable.
 *
 * <h2>Where the hook sits (26.3 javap evidence)</h2>
 * <pre>
 * ClientLevel#doAddParticle(ParticleOptions, alwaysVisible, force, x, y, z, xd, yd, zd)  // one funnel
 *   - alwaysVisible -> ParticleEngine#createParticle(...)                // no vanilla distance check
 *   - otherwise     -> camera.position().distanceToSqr(x,y,z) > 1024 -> return   // vanilla 32 blocks
 *   - otherwise     -> ParticleEngine#createParticle(...)
 * </pre>
 * The mixin cancels at {@code doAddParticle} HEAD, i.e. before the vanilla 32-block check and before
 * any {@code makeParticle}/particle-limit work. It does <b>not</b> intercept the return value of
 * {@code ParticleEngine#createParticle}: {@code FireworkParticles$Starter} casts that return value to
 * {@code SparkParticle}, so returning {@code null} there would NPE. Always-visible particle types,
 * which bypass the vanilla check, are covered because they use the same funnel.
 *
 * <p>The default radius is {@value ParticleRadius#DEFAULT_RADIUS} blocks, deliberately <b>below</b>
 * the vanilla 32-block cut-off: with a larger limit the ordinary particles would already have been
 * discarded before the hook mattered, making the feature a no-op. 24 trims the outer quarter of the
 * vanilla particle sphere, which is where a 20w14 particle-heavy biome puts most of its ambient
 * particles.
 *
 * <h2>Configuration</h2>
 * <ul>
 *   <li>{@code -Dinfinity.particles.radius=<blocks>} - defaults to
 *       {@value ParticleRadius#DEFAULT_RADIUS}; {@code 0} or a negative value disables the hook.
 *       (A config key can be wired later; {@code InfinityConfig} is owned by another change.)</li>
 *   <li>{@code -Dinfinity.debug.particles=true} - log one line per 1024 culled particles, with the
 *       current dimension name, for in-game evidence.</li>
 * </ul>
 *
 * <p>The dimension gate is {@link ClientSpecCache#inGeneratedDimension()}, a volatile boolean
 * maintained by {@link ClientSpecCache#refresh}: {@code false} for vanilla dimensions, for malformed
 * {@code infinity:*} keys and for the 43 hard-coded dimensions, {@code true} only for random
 * {@code infinity:dim_<id>} dimensions. (The spec id itself cannot be used as the gate: 20w14 ids
 * may be negative.) Reading one volatile boolean per particle keeps the check allocation-free; the
 * expensive work happens once per dimension change, not per particle.
 */
@Environment(EnvType.CLIENT)
public final class ParticleCulling {

    /** System property holding the cull radius in blocks. */
    public static final String RADIUS_PROPERTY = "infinity.particles.radius";

    /** System property enabling the {@code [particles]} evidence log. */
    public static final String DEBUG_PROPERTY = "infinity.debug.particles";

    private static final double RADIUS =
            ParticleRadius.parseRadius(System.getProperty(RADIUS_PROPERTY));
    private static final boolean DEBUG = Boolean.getBoolean(DEBUG_PROPERTY);

    /** Only touched when {@link #DEBUG} is on, so the hot path stays a single boolean check. */
    private static long dropped;

    private ParticleCulling() {}

    /**
     * True when the particle at {@code (x, y, z)} must not be created.
     *
     * <p>Safe to call from any client thread: it only reads the cached dimension id, the player's
     * coordinates and the final static radius.
     *
     * @param x particle spawn x
     * @param y particle spawn y
     * @param z particle spawn z
     * @return true when inside a random infinity dimension and farther than the configured radius
     *         from the player's eyes
     */
    public static boolean shouldCull(double x, double y, double z) {
        if (RADIUS <= 0.0) {
            return false;
        }
        if (!ClientSpecCache.inGeneratedDimension()) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player == null) {
            return false;
        }
        if (!ParticleRadius.isOutside(x, y, z,
                player.getX(), player.getEyeY(), player.getZ(), RADIUS)) {
            return false;
        }
        if (DEBUG) {
            dropped++;
            if ((dropped & 1023L) == 1L) {
                InfinityMod.LOGGER.info(
                        "[particles] culled beyond {} blocks: {} total (dimension={}, radius={})",
                        RADIUS, dropped, ClientSpecCache.currentDimensionName(), RADIUS);
            }
        }
        return true;
    }

    /** The configured radius in blocks; {@code <= 0} means the hook is disabled. */
    public static double radius() {
        return RADIUS;
    }

    /** Number of culled particles since start; only counted while {@code -Dinfinity.debug.particles}. */
    public static long droppedCount() {
        return dropped;
    }
}
