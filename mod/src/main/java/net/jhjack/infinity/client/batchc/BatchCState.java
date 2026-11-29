package net.jhjack.infinity.client.batchc;

import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.g08.G08Quadrants;
import net.jhjack.infinity.world.special.g09.G09Chess;
import net.jhjack.infinity.world.special.g11.G11Darkness;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Client-side state of batch C: which 20w14 dimension the client is in, and the per-position vertex
 * colour multiplier its render hooks should apply.
 *
 * <p>Batch C's four visual dimensions are all "<b>positional</b>" tints, which the existing
 * {@code ClientSpecCache} cannot express: it exposes one table for the current dimension, indexed by
 * registry id, while G08/G09/G11 need the <b>block position</b> (quadrant, 3-D checkerboard parity,
 * distance from the origin) of every single quad. Rather than touching {@code client/**} (out of
 * bounds for this batch), the mixins in this package read the dimension id from here and call the
 * pure classes in {@code world/special/gNN}.
 *
 * <p><b>Threading.</b> Chunk meshing runs on worker threads, so the id is a plain {@code volatile
 * int}: {@link #setLevel(Level)} is called from the client thread (a {@code Minecraft#setLevel} hook
 * and once per frame from the lightmap hook) and worker threads only read it. The initial value
 * {@link #NO_DIMENSION} never matches a special id, so a fresh client renders vanilla.
 *
 * <p>{@link #tintAt(int, int, int)} returns {@link #NO_TINT} for every other dimension, which is what
 * keeps all three batch-C tint hooks to a single no-op comparison outside G08/G09/G11.
 */
public final class BatchCState {

    /** "No multiplier": multiplying by this value is the identity. */
    public static final int NO_TINT = -1;

    /** "No level / not an infinity dimension". */
    public static final int NO_DIMENSION = Integer.MIN_VALUE;

    /** Volatile: written on the client thread, read from chunk-meshing workers. */
    private static volatile int dimensionId = NO_DIMENSION;

    private BatchCState() {}

    /**
     * Records the level the client is in (or {@code null} when leaving the world).
     *
     * <p>Must be called from the client thread; worker threads only call {@link #dimensionId()} and
     * {@link #tintAt(int, int, int)}.
     */
    public static void setLevel(@Nullable Level level) {
        dimensionId = level == null ? NO_DIMENSION : DimensionManager.idFromKey(level.dimension());
    }

    /** The current {@code infinity:dim_<id>} id, or {@link #NO_DIMENSION}. */
    public static int dimensionId() {
        return dimensionId;
    }

    /** True inside {@code /warp colors}. */
    public static boolean isColors() {
        return dimensionId == SpecialDimensionIds.G08;
    }

    /** True inside {@code /warp chess}. */
    public static boolean isChess() {
        return dimensionId == SpecialDimensionIds.G09;
    }

    /** True inside {@code /warp blacklight}. */
    public static boolean isBlacklight() {
        return dimensionId == SpecialDimensionIds.G10;
    }

    /** True inside {@code /warp darkness}. */
    public static boolean isDarkness() {
        return dimensionId == SpecialDimensionIds.G11;
    }

    /**
     * The opaque ARGB multiplier for one block/entity position in the current dimension.
     *
     * @param x block x (entity: {@code floor(x)})
     * @param y block y
     * @param z block z
     * @return the multiplier, or {@link #NO_TINT} when the current dimension has no positional tint
     */
    public static int tintAt(int x, int y, int z) {
        int id = dimensionId;
        if (id == SpecialDimensionIds.G08) {
            return G08Quadrants.argb(x, z);
        }
        if (id == SpecialDimensionIds.G09) {
            return G09Chess.argb(x, y, z);
        }
        if (id == SpecialDimensionIds.G11) {
            return G11Darkness.argb(x, z);
        }
        return NO_TINT;
    }

    /** One-line description of the current render state, for the client log. */
    public static String describe() {
        int id = dimensionId;
        if (id == NO_DIMENSION) {
            return "no level";
        }
        if (id == SpecialDimensionIds.G08) {
            return "colors (" + id + "): Microsoft-logo quadrant tint";
        }
        if (id == SpecialDimensionIds.G09) {
            return "chess (" + id + "): (x^y^z)&1 black checkerboard";
        }
        if (id == SpecialDimensionIds.G10) {
            return "blacklight (" + id + "): inverted lightmap";
        }
        if (id == SpecialDimensionIds.G11) {
            return "darkness (" + id + "): " + G11Darkness.describe();
        }
        return (SpecialDimensionIds.isSpecial(id) ? "special dimension" : "dimension") + " (" + id
                + "): no positional tint";
    }

    @Override
    public String toString() {
        return "BatchCState[" + describe() + "]";
    }
}
