package net.jhjack.infinity.client;

/**
 * Pure distance test for the client-side particle radius limit.
 *
 * <p>26.3 spawns ambient particles through {@code ClientLevel#animateTick}, which already samples
 * only blocks within 32 blocks of the player, and {@code ClientLevel#doAddParticle} drops ordinary
 * (non-always-visible) particles farther than 32 blocks. This class is the <i>configurable</i> limit
 * used by {@link ParticleCulling} on top of that: it is applied at the head of
 * {@code ClientLevel#doAddParticle}, i.e. before every vanilla filter, so it also catches
 * always-visible particle types (which bypass the vanilla 32-block check).
 *
 * <p>Radius semantics:
 *
 * <ul>
 *   <li>{@code radius > 0}: a particle is culled when its distance to the player's eye is
 *       <b>strictly greater</b> than {@code radius}; a particle at exactly {@code radius} is
 *       kept (the boundary belongs to the visible sphere);</li>
 *   <li>{@code radius <= 0} or a non-finite radius: the limit is disabled, nothing is culled;</li>
 *   <li>the default is {@value #DEFAULT_RADIUS} blocks — deliberately <b>below</b> vanilla's own
 *       32-block particle cut-off, because a limit above 32 would never be reached by the ordinary
 *       particles and would reduce nothing (see {@link ParticleCulling}).</li>
 * </ul>
 *
 * <p>No Minecraft type is touched, so the maths is covered by {@code ParticleRadiusTest}.
 */
public final class ParticleRadius {

    /** Default radius in blocks: {@code -Dinfinity.particles.radius=24}. */
    public static final double DEFAULT_RADIUS = 24.0;

    private ParticleRadius() {}

    /**
     * Parses the {@code -Dinfinity.particles.radius} value.
     *
     * @param raw the system property value, may be {@code null} or blank
     * @return the radius in blocks, or {@link #DEFAULT_RADIUS} when the value is missing, not a
     *         number, NaN, or infinite. {@code 0} and negative values are kept: they mean
     *         "disabled", not "invalid".
     */
    public static double parseRadius(String raw) {
        if (raw == null) {
            return DEFAULT_RADIUS;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return DEFAULT_RADIUS;
        }
        try {
            double radius = Double.parseDouble(value);
            return Double.isFinite(radius) ? radius : DEFAULT_RADIUS;
        } catch (NumberFormatException notANumber) {
            return DEFAULT_RADIUS;
        }
    }

    /**
     * True when a particle at {@code (x, y, z)} is outside the player's radius.
     *
     * @param x       particle x
     * @param y       particle y
     * @param z       particle z
     * @param centreX player eye x
     * @param centreY player eye y
     * @param centreZ player eye z
     * @param radius  radius in blocks; {@code <= 0} disables the limit
     * @return true only for a positive, finite radius and a squared distance strictly greater than
     *         {@code radius * radius}
     */
    public static boolean isOutside(double x, double y, double z,
                                    double centreX, double centreY, double centreZ,
                                    double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) {
            return false;
        }
        return squaredDistance(x, y, z, centreX, centreY, centreZ) > radius * radius;
    }

    /** Squared Euclidean distance between a particle and the player's eye. */
    public static double squaredDistance(double x, double y, double z,
                                         double centreX, double centreY, double centreZ) {
        double dx = x - centreX;
        double dy = y - centreY;
        double dz = z - centreZ;
        return dx * dx + dy * dy + dz * dz;
    }
}
