package net.jhjack.infinity.client.batchd;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.DimensionKeys;
import net.jhjack.infinity.world.special.g14.G14ChannelFilter;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The client-side G14 selector snapshot used by the batch-D channel-filter mixins.
 *
 * <p>20w14's {@code G14} is a per-dimension object: every render hook asks the level's
 * {@code Dimension} for its selector. 26.3 has no per-dimension render hooks, so the selector is
 * derived from the level key instead: {@code infinity:dim_<id>} → id → {@link G14ChannelFilter}.
 *
 * <p>The snapshot is <b>volatile</b> because two of the consumers run on chunk-meshing worker threads
 * ({@code ModelBlockRenderer}/{@code Lightmap} quads are built off-thread), exactly like the M5c
 * {@code ClientSpecCache#tintVariants} table. It is refreshed on the client thread by
 * {@code G14ClientStateMixin} (world join / dimension change / tick) and by
 * {@code G14SkyMixin} (once per frame); a worker either sees the old selector or the new one, never a
 * partially written array.
 */
@Environment(EnvType.CLIENT)
public final class G14TintState {

    /** {@code null} when the current dimension is not one of the three G14 colours. */
    @Nullable
    private static volatile float[] selector;

    /** The current dimension id, or {@link Integer#MIN_VALUE} outside a G14 dimension. */
    private static volatile int dimensionId = Integer.MIN_VALUE;

    private G14TintState() {}

    /**
     * The selector of the current dimension ({@code [1,0,0]} / {@code [0,1,0]} / {@code [0,0,1]}).
     *
     * @return the selector, or {@code null} outside a G14 dimension (all mixins then do nothing)
     */
    @Nullable
    public static float[] selector() {
        return selector;
    }

    /** The id of the current G14 dimension, or {@link Integer#MIN_VALUE}. */
    public static int dimensionId() {
        return dimensionId;
    }

    /** Recomputes the snapshot from a level (the client thread only). */
    public static void refresh(@Nullable ClientLevel level) {
        if (level == null) {
            selector = null;
            dimensionId = Integer.MIN_VALUE;
            return;
        }
        Identifier key = level.dimension().identifier();
        Integer id = DimensionKeys.parseId(key.getNamespace(), key.getPath());
        if (id == null) {
            selector = null;
            dimensionId = Integer.MIN_VALUE;
            return;
        }
        dimensionId = id;
        selector = G14ChannelFilter.selector(id);
    }

    /** Clears the snapshot (tests / shutdown). */
    public static void clear() {
        selector = null;
        dimensionId = Integer.MIN_VALUE;
    }

    @Override
    public String toString() {
        return "G14TintState[id=" + dimensionId + "]";
    }
}
