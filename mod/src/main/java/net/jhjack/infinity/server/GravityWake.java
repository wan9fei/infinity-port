package net.jhjack.infinity.server;

import java.util.function.BooleanSupplier;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Tag only the synchronous neighbour notifications from a falling entity removing
 * its source or writing its landing block. A real edit still wakes all six faces.
 * During a fall only the block losing support directly above it needs another tick.
 */
public final class GravityWake {
    private record Write(Object level, BlockPos pos, boolean departing) {}
    private static final ScopedValue<Write> WRITE = ScopedValue.newInstance();

    private GravityWake() {}

    public static boolean update(Level level, BlockPos pos, boolean departing, BooleanSupplier write) {
        if (!(level instanceof ServerLevel server) || !RandomDimensions.isRandomDimension(server)
                || !InfinityConfig.gravityBlocksFreezeOnWorldgen()) {
            return write.getAsBoolean();
        }
        return scoped(level, pos, departing, write);
    }

    static boolean scoped(Object level, BlockPos pos, boolean departing, BooleanSupplier write) {
        return ScopedValue.where(WRITE, new Write(level, pos.immutable(), departing)).call(write::getAsBoolean);
    }

    public static boolean allow(Object level, BlockPos source, Direction directionToSource) {
        if (!WRITE.isBound()) return true;
        Write change = WRITE.get();
        return change.level != level || !change.pos.equals(source)
                || (change.departing && directionToSource == Direction.DOWN);
    }
}
