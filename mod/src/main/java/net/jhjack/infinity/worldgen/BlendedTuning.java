package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import org.jspecify.annotations.Nullable;

/**
 * Deep-noise tuning for the <b>blended-noise</b> world families: nether, sky (floating islands)
 * and end.
 *
 * <p>Those presets have no {@code offset/factor/jaggedness} splines. Their whole terrain is
 * {@code slide(BlendedNoise)} fed through {@code postProcess}, so the overworld relief rebuild does
 * not apply. The three knobs that are meaningful there are:
 *
 * <ul>
 *   <li>{@code freq} - horizontal feature size; it multiplies {@code xz_scale} of the base noise.
 *       Larger = smaller/finer islands and ridges, smaller = broader features.</li>
 *   <li>{@code relief} - vertical feature size, applied as {@code y_scale / relief}. 1 is vanilla;
 *       below 1 stretches the noise vertically (flatter/rounder terrain).</li>
 *   <li>{@code sharp} - vertical smear, applied as {@code smear / sharp}. The smear is the
 *       staircase height in blocks; the vanilla values already equal the 4x8 cell height, so
 *       larger sharp means a softer vertical transition.</li>
 * </ul>
 *
 * <p>Scaling the noise amplitude alone is a no-op for the surface (the zeros of {@code s*N} are the
 * zeros of {@code N}); the frequency/smear parameters are the real controls. The independent
 * per-family limits are documented in {@code docs/research/46-nether-sky-noise.md}.
 */
public final class BlendedTuning {

    /** The three families that use {@code BlendedNoise}. */
    public enum Family {
        NETHER,
        SKY,
        END
    }

    /** The result of a rebuild. */
    public record Result(NoiseRouter router, boolean changed) {}

    /**
     * The explicit slide anchors of a sky/end rebuild, in the {@link NoiseRouterData#slide} parameter
     * space ({@code minY}/{@code height} are passed separately to that method).
     *
     * @param topStartY  start of the top air ramp (relative: {@code minY+height-topStartY = topAnchorAbs})
     * @param topEndY    end of the top air ramp
     * @param bottomStartY start of the bottom air ramp (relative: {@code minY+bottomStartY})
     * @param bottomEndY end of the bottom air ramp
     */
    public record Anchors(int topStartY, int topEndY, int bottomStartY, int bottomEndY) {}

    /** Pre-M39 absolute top anchor of the sky-islands slide (y=184). */
    public static final int SKY_TOP_ANCHOR_ABS = 184;

    /** Pre-M39 absolute top anchor of the sky-islands slide where the top target wins (y=440). */
    public static final int SKY_TOP_END_ABS = 440;

    /** Pre-M39 absolute top anchor of the end slide (y=56). */
    public static final int END_TOP_ANCHOR_ABS = 56;

    /** Pre-M39 absolute top anchor of the end slide where the top target wins (y=312). */
    public static final int END_TOP_END_ABS = 312;

    /** Pre-M39 bottom air ramp bounds (absolute y=4..32). */
    public static final int BOTTOM_AIR_START_ABS = 4;
    public static final int BOTTOM_AIR_END_ABS = 32;

    /** M39 {@code world.floating.dropToMinY}: the bottom air ramp is placed below the world bottom. */
    public static final int DROP_BOTTOM_RAMP_BELOW_MIN_Y = 16;

    /** The pre-M39 top target of both sky/end slides. */
    private static final float TOP_TARGET = -23.4375F;
    /** The pre-M39 bottom target of both sky/end slides. */
    private static final float BOTTOM_TARGET = -0.234375F;

    /** Nether base noise: BlendedNoise(0.25, 0.375, 80, 60, 8). */
    private static final double NETHER_XZ = 0.25D;
    private static final double NETHER_Y = 0.375D;
    private static final double NETHER_XZ_FACTOR = 80.0D;
    private static final double NETHER_Y_FACTOR = 60.0D;
    private static final double NETHER_SMEAR = 8.0D;

    /** Sky/end base noise: BlendedNoise(0.25, 0.25, 80, 160, 4). */
    private static final double SKY_XZ = 0.25D;
    private static final double SKY_Y = 0.25D;
    private static final double SKY_XZ_FACTOR = 80.0D;
    private static final double SKY_Y_FACTOR = 160.0D;
    private static final double SKY_SMEAR = 4.0D;

    /** Hard upper bound from the {@code lambda_main_y} constraint (see doc 46). */
    public static final double NETHER_MAX_Y_SCALE = 0.70D;
    public static final double SKY_MAX_Y_SCALE = 1.80D;
    public static final double MAX_XZ_SCALE = 3.0D;

    private BlendedTuning() {}

    /**
     * Applies a blended-noise rebuild.
     *
     * @param access the server registries
     * @param base   the preset router
     * @param family nether, sky or end
     * @param params the shared test parameters; only freq/relief/sharp are used
     * @return the original router when the parameters are the identity
     */
    public static Result apply(RegistryAccess access, NoiseRouter base, Family family,
                               ReliefParams params) {
        return apply(access, base, family, params, 0, 128, 128);
    }

    /**
     * Applies a blended-noise rebuild with an explicit vertical box and noise top.
     *
     * <p>{@code minY}/{@code height} are the <b>dimension's</b> noise volume (it must match
     * {@code NoiseSettings} of the generator settings, otherwise sections outside the volume are
     * never filled and can end up as a solid slab); {@code ceiling} is the height where the noise
     * top ramp ends. Random caves dimensions use {@code -64..320} with a random ceiling, so the
     * terrain exists below y=0 and the volume above the ceiling is forced to air instead of being
     * left outside the sampled box.
     */
    public static Result apply(RegistryAccess access, NoiseRouter base, Family family,
                               ReliefParams params, int minY, int height, int ceiling) {
        boolean noTuning = params == null || params.isIdentity();
        if (base == null || (noTuning && ceiling >= minY + height)) {
            return new Result(base, false);
        }
        try {
            return new Result(rebuild(access, base, family, noTuning ? ReliefParams.NONE : params,
                    minY, height, ceiling, null), true);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[blended] could not rebuild {} density ({}); keeping vanilla",
                    family, t.toString(), t);
            return new Result(base, false);
        }
    }

    /**
     * M39: the floating-island rebuild used by {@code world.floating.dropToMinY=true}.
     *
     * <p>Unlike {@link #apply}, this always rebuilds (even for the identity relief parameters),
     * because the whole point is the re-based slide anchors: the preset's density graph is
     * absolute-Y and hard-codes "air below y=4", so without a rebuild an enlarged noise box would
     * still never put an island body at y<0. The island <b>top</b> keeps its pre-M39 absolute y
     * ({@value #SKY_TOP_ANCHOR_ABS}/{@value #SKY_TOP_END_ABS} for sky islands,
     * {@value #END_TOP_ANCHOR_ABS}/{@value #END_TOP_END_ABS} for the End style); the bottom air ramp
     * moves <b>below the world bottom</b> ({@code minY-16 .. minY}), so the noise owns the density
     * from {@code minY} upward and island bodies can really generate at -64 (user item 4). The
     * surface-rule bedrock floor is skipped for this branch in {@code RandomWorldPlan}.
     *
     * @param params relief parameters; identity is fine (the anchors are what this rebuild is for)
     */
    public static Result applyFloating(RegistryAccess access, NoiseRouter base, Family family,
                                       ReliefParams params, int minY, int height) {
        if (base == null) {
            return new Result(base, false);
        }
        try {
            return new Result(rebuild(access, base, family,
                    params == null ? ReliefParams.NONE : params, minY, height, minY + height,
                    floatingAnchors(family, minY, height)), true);
        } catch (Throwable t) {
            // A failed re-base must not kill the dimension: fall back to the pre-M39 graph (the
            // order below is exactly the caller's "no drop" path).
            InfinityMod.LOGGER.warn("[blended] could not re-base the {} slide ({}); keeping the "
                    + "preset's density (islands stay above y=0)", family, t.toString(), t);
            return new Result(base, false);
        }
    }

    /**
     * The M39 floating slide anchors: top anchors are unchanged in <b>absolute</b> y, and the preset's
     * bottom air ramp is moved <b>below the world bottom</b> so the noise is fully in charge from
     * {@code minY} upward.
     *
     * <h2>Why "below the world bottom" and not "start at minY"</h2>
     *
     * <p>{@link NoiseRouterData#slide} applies the bottom target (air, {@code -0.234375}) at the
     * start of the bottom ramp and the raw noise at its <b>end</b>:
     * {@code lerp(yClampedGradient(minY+start, minY+end, 0,1), airTarget, noise)}. If the ramp were
     * {@code minY+0 .. minY+24}, y=minY would be forced to air and an island body could never reach
     * -64 (it could only start around -50). Placing the ramp at {@code minY-16 .. minY} keeps the
     * smoothing band <b>outside</b> the sampled box, so:
     * <ul>
     *   <li>{@code y = minY} already has the full noise value (bottomFactor = 1), i.e. island bodies
     *       can generate exactly at the world bottom (user item 4: "浮岛最低能生成在 -64 处");</li>
     *   <li>the whole {@code -64..-40} band is raw noise (no attenuation);</li>
     *   <li>the island top is still the pre-M39 absolute y (sky 184/440, end 56/312).</li>
     * </ul>
     * The bottom "solid sea" risk of a full-noise bottom is accepted by the user request and is
     * bounded by the island shape of {@link BlendedNoise}; the surface-rule bedrock floor is
     * <b>skipped</b> for this branch (see {@code RandomWorldPlan#shouldPaintBedrockFloor}).
     *
     * <p>Pure arithmetic (no registries), so the "slide anchor maths" acceptance test can assert it
     * directly: for the default box ({@code minY=-64}, {@code height=384}) the top anchors resolve to
     * the pre-M39 absolute 184/440 (sky) or 56/312 (end) and the bottom anchors are -16/0 relative
     * (= -80/-64 absolute).
     */
    public static Anchors floatingAnchors(Family family, int minY, int height) {
        int topStartAbs = family == Family.END ? END_TOP_ANCHOR_ABS : SKY_TOP_ANCHOR_ABS;
        int topEndAbs = family == Family.END ? END_TOP_END_ABS : SKY_TOP_END_ABS;
        // NoiseRouterData#slide computes minY + height - topStartY, so this keeps the absolute island
        // top exactly where the preset had it.
        int topStartY = minY + height - topStartAbs;
        int topEndY = minY + height - topEndAbs;
        // The bottom air ramp lies below the sampled box (minY-16 .. minY): at minY the noise already
        // owns the density (bottomFactor = 1), so island bodies can touch -64.
        int bottomStartY = -DROP_BOTTOM_RAMP_BELOW_MIN_Y;
        int bottomEndY = 0;
        return new Anchors(topStartY, topEndY, bottomStartY, bottomEndY);
    }

    /**
     * A pure (Minecraft-free) mirror of {@link NoiseRouterData#slide}'s arithmetic at one y, used by
     * the M39 acceptance test to prove the re-based anchors are finite and keep the island top.
     */
    public static float slideValueAt(Family family, int y, int minY, int height, float noiseValue,
                                     boolean dropToMinY) {
        int boxMinY;
        int boxHeight;
        AnchorPair pair;
        if (dropToMinY) {
            boxMinY = minY;
            boxHeight = height;
            pair = pairOf(floatingAnchors(family, minY, height));
        } else {
            // Pre-M39: the sky preset used its own 0/256 box, the end preset 0/128.
            boxMinY = 0;
            boxHeight = family == Family.END ? 128 : 256;
            pair = pairOf(new Anchors(72, -184, BOTTOM_AIR_START_ABS, BOTTOM_AIR_END_ABS));
        }
        // yClampedGradient(a, b, 1, 0): 1 below a, 0 above b.
        float topFactor = gradient(y, boxMinY + boxHeight - pair.topStartY(),
                boxMinY + boxHeight - pair.topEndY(), 1.0F, 0.0F);
        float topValue = topFactor * noiseValue + (1.0F - topFactor) * TOP_TARGET;
        // yClampedGradient(a, b, 0, 1): 0 below a, 1 above b.
        float bottomFactor = gradient(y, boxMinY + pair.bottomStartY(),
                boxMinY + pair.bottomEndY(), 0.0F, 1.0F);
        return bottomFactor * topValue + (1.0F - bottomFactor) * BOTTOM_TARGET;
    }

    private static AnchorPair pairOf(Anchors anchors) {
        return new AnchorPair(anchors.topStartY(), anchors.topEndY(),
                anchors.bottomStartY(), anchors.bottomEndY());
    }

    private record AnchorPair(int topStartY, int topEndY, int bottomStartY, int bottomEndY) {}

    /** {@code yClampedGradient} in scalar form; total (a==b never divides by zero). */
    private static float gradient(int y, int from, int to, float fromValue, float toValue) {
        if (from == to) {
            return y < from ? fromValue : toValue;
        }
        float t = (y - (float) from) / (to - (float) from);
        t = Math.max(0.0F, Math.min(1.0F, t));
        return fromValue + t * (toValue - fromValue);
    }

    private static NoiseRouter rebuild(RegistryAccess access, NoiseRouter base, Family family,
                                       ReliefParams params, int minY, int height, int ceiling,
                                       @Nullable Anchors floatingAnchors) {
        Registry<DensityFunction> functions = access.lookupOrThrow(Registries.DENSITY_FUNCTION);
        double xz;
        double y;
        double xzFactor;
        double yFactor;
        double smear;
        if (family == Family.NETHER) {
            xz = clamp(NETHER_XZ * params.baseFreq(), 0.05D, MAX_XZ_SCALE);
            // Nether: relief < 1 lowers y_scale (the direction the user asked for after the
            // yScale=2/4 experiment showed no visible difference); yScale is the explicit
            // experimental multiplier. The normal bound is 0.70, raised to 2.0 only for yScale>1.
            double yMax = params.yScale() == 1.0F ? NETHER_MAX_Y_SCALE : 2.0D;
            y = clamp(NETHER_Y * params.relief() * params.yScale(), 0.05D, yMax);
            xzFactor = NETHER_XZ_FACTOR;
            yFactor = NETHER_Y_FACTOR;
            smear = clamp(NETHER_SMEAR / Math.max(1.0F, params.sharpness()), 1.0D, 8.0D);
        } else {
            xz = clamp(SKY_XZ * params.baseFreq(), 0.05D, 1.5D);
            y = clamp(SKY_Y * params.yScale() / Math.max(0.30F, params.relief()),
                    0.05D, SKY_MAX_Y_SCALE);
            xzFactor = SKY_XZ_FACTOR;
            yFactor = SKY_Y_FACTOR;
            smear = clamp(SKY_SMEAR / Math.max(1.0F, params.sharpness()), 1.0D, 8.0D);
        }
        DensityFunction noise = new BlendedNoise(xz, y, xzFactor, yFactor, smear);
        DensityFunction finalDensity;
        if (family == Family.NETHER) {
            // The slide must be anchored so its top ramp ends exactly at `ceiling` (24 blocks below
            // it is the solid roof), while the sampled volume spans the whole dimension. Above the
            // ceiling a hard air gate keeps the rest of the dimension open (features/shapes can
            // still place blocks there).
            int boxTop = minY + height;
            int topEndY = boxTop - ceiling;
            int topStartY = topEndY + 24;
            int bottomStart = 0;
            int bottomEnd = Math.min(24, Math.max(8, (ceiling - minY) / 4));
            DensityFunction slid = NoiseRouterData.slide(noise, minY, height, topStartY, topEndY,
                    0.9375F, bottomStart, bottomEnd, 2.5F);
            if (ceiling < boxTop) {
                DensityFunction gate = DensityFunctions.yClampedGradient(ceiling,
                        Math.min(boxTop, ceiling + 16), 1.0F, -1.0F);
                slid = DensityFunctions.min(slid, gate);
            }
            finalDensity = DensityFunctions.add(
                    NoiseRouterData.postProcess(slid, 4, 8), DensityFunctions.beardifier());
        } else {
            // Sky: slide around the end islands; end: slide(end/islands + N, 0, 128).
            DensityFunction sloped = family == Family.END
                    ? DensityFunctions.add(holder(functions, "end/islands"), noise)
                    : noise;
            DensityFunction slide;
            if (floatingAnchors != null) {
                // M39 dropToMinY: the box is the plan's box (-64/384 by default) and the bottom ramp
                // is re-based; the top anchors stay at the pre-M39 absolute y (see floatingAnchors).
                Anchors anchors = floatingAnchors;
                slide = NoiseRouterData.slide(sloped, minY, height,
                        anchors.topStartY(), anchors.topEndY(), TOP_TARGET,
                        anchors.bottomStartY(), anchors.bottomEndY(), BOTTOM_TARGET);
            } else if (family == Family.SKY) {
                // Pre-M39 behaviour, bit for bit: the preset's own 0/256 box and its 4..32 air ramp.
                slide = NoiseRouterData.slide(sloped, 0, 256, 72, -184, TOP_TARGET, 4, 32,
                        BOTTOM_TARGET);
            } else {
                slide = NoiseRouterData.slideEndLike(sloped, 0, 128);
            }
            finalDensity = DensityFunctions.add(
                    NoiseRouterData.postProcess(slide, 8, 4), DensityFunctions.beardifier());
        }
        InfinityMod.LOGGER.info("[blended] {} xz={} y={} xzFactor={} yFactor={} smear={}",
                family, xz, y, xzFactor, yFactor, smear);
        return new NoiseRouter(
                base.temperature(),
                base.vegetation(),
                base.continents(),
                base.erosion(),
                base.depth(),
                base.ridges(),
                base.chunkSurfaceLevel(),
                finalDensity);
    }

    private static DensityFunction holder(Registry<DensityFunction> functions, String path) {
        return new DensityFunctions.HolderHolder(functions.getOrThrow(ResourceKey.create(
                Registries.DENSITY_FUNCTION,
                Identifier.fromNamespaceAndPath("minecraft", path))));
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
