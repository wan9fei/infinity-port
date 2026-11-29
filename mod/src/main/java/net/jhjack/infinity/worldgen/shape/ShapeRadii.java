package net.jhjack.infinity.worldgen.shape;

/**
 * The radius lottery of {@code ShapeConfiguration#random(Random)}.
 *
 * <pre>
 * radiusMin = 1 + nextFloat() * 5          // 1 .. 6
 * radiusMax = min(radiusMin + nextFloat() * 10, 15)
 * </pre>
 *
 * <p>Pure arithmetic on the two rolls, so it can be unit tested without a Minecraft bootstrap. The
 * resulting radius window is the "1–15 blocks" the wiki reports for shapes; {@link ShapeFeature}
 * then draws one more {@code nextFloat()} and lerps inside the window.
 */
public record ShapeRadii(float min, float max) {

    public ShapeRadii {
        if (!(min > 0.0F) || max < min) {
            throw new IllegalArgumentException("invalid shape radii: " + min + ".." + max);
        }
    }

    /** The two rolls in draw order ({@code nextFloat()} for the minimum, then for the maximum). */
    public static ShapeRadii draw(float minRoll, float maxRoll) {
        float radiusMin = 1.0F + minRoll * 5.0F;
        float radiusMax = Math.min(radiusMin + maxRoll * 10.0F, 15.0F);
        return new ShapeRadii(radiusMin, radiusMax);
    }

    /** {@code Mth.lerp(roll, min, max)}: the radius actually used by one placement. */
    public float lerp(float roll) {
        return min + roll * (max - min);
    }
}
