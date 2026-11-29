package net.jhjack.infinity.portal;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Server-side index of the Funky Portal blocks that are currently loaded.
 *
 * <p>20w14 registers {@code Blocks.NEITHER_PORTAL} in {@code PoiType.NETHER_PORTAL}, which is how
 * {@code PortalForcer#findAndMoveToPortal} finds the original portal when the player returns to the
 * overworld (and therefore never builds a duplicate frame next to it). 26.3's POI types are immutable
 * code-defined values in a frozen registry, so the port keeps its own index instead: every loaded
 * {@link net.jhjack.infinity.content.InfinityPortalEntity} is tracked here, and the return trip asks
 * for the nearest one within the same 128-block radius vanilla uses.
 *
 * <p>Only loaded block entities are in the index. That is exactly the vanilla POI situation — an
 * unloaded chunk has no POI either — and the overworld portal that sent the player away is inside the
 * chunk they were standing in, so it is practically always present. A miss simply falls back to the
 * vanilla {@code findClosestPortalPosition}/{@code createPortal} path.
 */
public final class PortalIndex {

    private static final Map<ResourceKey<Level>, Set<BlockPos>> BY_LEVEL = new ConcurrentHashMap<>();

    private PortalIndex() {}

    /** Adds a loaded funky portal block. Safe to call repeatedly. */
    public static void track(Level level, BlockPos pos) {
        if (level == null || level.isClientSide()) {
            return;
        }
        BY_LEVEL.computeIfAbsent(level.dimension(), key -> ConcurrentHashMap.newKeySet())
                .add(pos.immutable());
    }

    /** Removes a funky portal block whose chunk block entity is being unloaded. */
    public static void untrack(Level level, BlockPos pos) {
        if (level == null) {
            return;
        }
        Set<BlockPos> positions = BY_LEVEL.get(level.dimension());
        if (positions != null) {
            positions.remove(pos);
        }
    }

    /**
     * The nearest tracked funky portal block within {@code maxDistance}.
     *
     * @return the position, or {@code null} when the index has no candidate in range
     */
    public static @Nullable BlockPos nearest(Level level, BlockPos anchor, double maxDistance) {
        if (level == null) {
            return null;
        }
        Set<BlockPos> positions = BY_LEVEL.get(level.dimension());
        if (positions == null || positions.isEmpty()) {
            return null;
        }
        BlockPos best = null;
        double bestDistance = maxDistance * maxDistance;
        for (BlockPos candidate : positions) {
            double distance = candidate.distSqr(anchor);
            if (distance <= bestDistance && (best == null || distance < bestDistance
                    || (distance == bestDistance && candidate.getY() < best.getY()))) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Test/diagnostic hook: number of tracked blocks in a level. */
    public static int size(ResourceKey<Level> level) {
        Set<BlockPos> positions = BY_LEVEL.get(level);
        return positions == null ? 0 : positions.size();
    }
}
