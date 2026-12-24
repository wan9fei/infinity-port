package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class GravityWakeTest {
    private final Object world = new Object();
    private final BlockPos origin = new BlockPos(15, 81, -16);

    @Test
    void playerEditAndDepartureHaveDifferentEffects() {
        for (Direction face : Direction.values()) {
            assertTrue(GravityWake.allow(world, origin, face));
            assertEquals(face == Direction.DOWN, GravityWake.scoped(world, origin, true,
                    () -> GravityWake.allow(world, origin, face)));
            assertFalse(GravityWake.scoped(world, origin, false, () -> GravityWake.allow(world, origin, face)));
        }
    }

    @Test
    void otherPositionsAndLevelsStillReceiveTheirUpdates() {
        var cursor = origin.mutable();
        assertTrue(GravityWake.scoped(world, cursor, true, () -> {
            cursor.move(Direction.NORTH);
            assertTrue(GravityWake.allow(world, cursor, Direction.EAST));
            assertTrue(GravityWake.allow(new Object(), origin, Direction.EAST));
            assertFalse(GravityWake.allow(world, origin, Direction.EAST));
            assertFalse(GravityWake.scoped(world, cursor, false, () -> GravityWake.allow(world, cursor, Direction.DOWN)));
            return GravityWake.allow(world, origin, Direction.DOWN);
        }));
    }

    @Test
    void nestedWritesAndExceptionsRestoreThePreviousScope() {
        assertThrows(IllegalStateException.class, () -> GravityWake.scoped(world, origin, true, () -> {
            assertFalse(GravityWake.scoped(world, origin, false, () -> GravityWake.allow(world, origin, Direction.DOWN)));
            assertTrue(GravityWake.allow(world, origin, Direction.DOWN));
            throw new IllegalStateException();
        }));
        assertTrue(GravityWake.allow(world, origin, Direction.EAST));
    }
}
