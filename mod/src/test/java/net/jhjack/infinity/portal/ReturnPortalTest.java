package net.jhjack.infinity.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the return-portal arrival maths.
 *
 * <p>No server is needed: {@link ReturnPortal#anchor}, {@link ReturnPortal#positionInPortal},
 * {@link ReturnPortal#rotationOffset} and {@link ReturnPortal#horizontalAxis} are the parts of the
 * 1.16 arrival algorithm that can be checked on a bare JVM. Everything that needs a
 * {@code ServerLevel} ({@code PortalForcer}, block placement) is exercised through RCON instead
 * (see {@code PORTAL-FIX-REPORT.md}).
 */
class ReturnPortalTest {

    private static final float PLAYER_WIDTH = 0.6F;
    private static final float PLAYER_HEIGHT = 1.8F;

    // ---------------------------------------------------------------------------------------
    // Anchor: x/z 1:1, y kept (and clamped into the target's build height)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the destination anchor keeps the entry x/z and y (no 1/8 scaling)")
    void anchorKeepsCoordinates() {
        BlockPos anchor = ReturnPortal.anchor(new BlockPos(128, 70, -4096), -64, 320);
        assertEquals(128, anchor.getX());
        assertEquals(70, anchor.getY());
        assertEquals(-4096, anchor.getZ());
    }

    @Test
    @DisplayName("the anchor y is clamped into [minY+1, maxY-1]")
    void anchorClampsHeight() {
        assertEquals(319, ReturnPortal.anchor(new BlockPos(3, 400, 4), -64, 320).getY());
        assertEquals(-63, ReturnPortal.anchor(new BlockPos(3, -100, 4), -64, 320).getY());
        assertEquals(64, ReturnPortal.anchor(new BlockPos(3, 64, 4), 0, 128).getY());
    }

    @Test
    @DisplayName("degenerate build heights never produce an out-of-range y")
    void anchorHandlesTinyHeight() {
        BlockPos anchor = ReturnPortal.anchor(new BlockPos(0, 0, 0), 0, 1);
        assertEquals(1, anchor.getY());
    }

    // ---------------------------------------------------------------------------------------
    // Arrival point inside a portal (26.3 createDimensionTransition / 1.16 getPortalOutput)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("x-axis portal: entering at the bottom centre lands at the bottom centre")
    void xAxisPortalBottomCentre() {
        Vec3 position = ReturnPortal.positionInPortal(new BlockPos(10, 64, 20), Direction.Axis.X,
                2, 3, new Vec3(0.0, 0.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        assertEquals(10.3, position.x(), 1e-6);
        assertEquals(64.0, position.y(), 1e-6);
        assertEquals(20.5, position.z(), 1e-6);
    }

    @Test
    @DisplayName("x-axis portal: the top right corner of the source maps to the top right corner")
    void xAxisPortalTopRight() {
        Vec3 position = ReturnPortal.positionInPortal(new BlockPos(10, 64, 20), Direction.Axis.X,
                2, 3, new Vec3(1.0, 1.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        // alongX = 0.3 + (2 - 0.6) * 1 = 1.7 ; up = (3 - 1.8) * 1 = 1.2
        assertEquals(11.7, position.x(), 1e-6);
        assertEquals(65.2, position.y(), 1e-6);
        assertEquals(20.5, position.z(), 1e-6);
    }

    @Test
    @DisplayName("z-axis portal swaps the horizontal and depth offsets")
    void zAxisPortalUsesTheOtherHorizontalAxis() {
        Vec3 bottom = ReturnPortal.positionInPortal(new BlockPos(10, 64, 20), Direction.Axis.Z,
                2, 3, new Vec3(0.0, 0.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        assertEquals(10.5, bottom.x(), 1e-6);
        assertEquals(64.0, bottom.y(), 1e-6);
        assertEquals(20.3, bottom.z(), 1e-6);

        Vec3 top = ReturnPortal.positionInPortal(new BlockPos(10, 64, 20), Direction.Axis.Z,
                2, 3, new Vec3(1.0, 1.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        assertEquals(10.5, top.x(), 1e-6);
        assertEquals(65.2, top.y(), 1e-6);
        assertEquals(21.7, top.z(), 1e-6);
    }

    @Test
    @DisplayName("the relative z offset (plane depth) survives the trip")
    void relativeDepthIsPreserved() {
        Vec3 position = ReturnPortal.positionInPortal(new BlockPos(10, 64, 20), Direction.Axis.X,
                2, 3, new Vec3(0.0, 0.0, 0.4), PLAYER_WIDTH, PLAYER_HEIGHT);
        assertEquals(20.9, position.z(), 1e-6, "across = 0.5 + 0.4");
    }

    @Test
    @DisplayName("a 3-wide portal moves the entity less than a 2-wide one")
    void widerPortalLeavesMoreRoom() {
        Vec3 narrow = ReturnPortal.positionInPortal(new BlockPos(0, 64, 0), Direction.Axis.X,
                2, 3, new Vec3(1.0, 0.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        Vec3 wide = ReturnPortal.positionInPortal(new BlockPos(0, 64, 0), Direction.Axis.X,
                3, 3, new Vec3(1.0, 0.0, 0.0), PLAYER_WIDTH, PLAYER_HEIGHT);
        assertEquals(1.7, narrow.x(), 1e-6);
        assertEquals(2.7, wide.x(), 1e-6);
    }

    @Test
    @DisplayName("a tall entity is aligned to the portal ceiling instead of the floor")
    void tallerEntityShiftsDown() {
        // A 2.9 high entity in a 3 high portal: up = (3 - 2.9) * 0 = 0, (3 - 2.9) * 1 = 0.1
        Vec3 bottom = ReturnPortal.positionInPortal(new BlockPos(0, 64, 0), Direction.Axis.X,
                2, 3, new Vec3(0.0, 0.0, 0.0), 1.0F, 2.9F);
        Vec3 top = ReturnPortal.positionInPortal(new BlockPos(0, 64, 0), Direction.Axis.X,
                2, 3, new Vec3(0.0, 1.0, 0.0), 1.0F, 2.9F);
        assertEquals(64.0, bottom.y(), 1e-6);
        assertEquals(64.1, top.y(), 1e-6);
    }

    // ---------------------------------------------------------------------------------------
    // Rotation / axis helpers
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("perpendicular portal planes rotate the entity by 90 degrees")
    void rotationOffsetFollowsThePlanes() {
        assertEquals(0.0F, ReturnPortal.rotationOffset(Direction.Axis.X, Direction.Axis.X));
        assertEquals(0.0F, ReturnPortal.rotationOffset(Direction.Axis.Z, Direction.Axis.Z));
        assertEquals(90.0F, ReturnPortal.rotationOffset(Direction.Axis.X, Direction.Axis.Z));
        assertEquals(90.0F, ReturnPortal.rotationOffset(Direction.Axis.Z, Direction.Axis.X));
    }

    @Test
    @DisplayName("only x and z are portal axes; y and null degrade to x")
    void horizontalAxisFallbacks() {
        assertEquals(Direction.Axis.X, ReturnPortal.horizontalAxis(null));
        assertEquals(Direction.Axis.X, ReturnPortal.horizontalAxis(Direction.Axis.Y));
        assertEquals(Direction.Axis.X, ReturnPortal.horizontalAxis(Direction.Axis.X));
        assertEquals(Direction.Axis.Z, ReturnPortal.horizontalAxis(Direction.Axis.Z));
    }
}
