package net.jhjack.infinity.content;

import net.minecraft.core.Direction;

/**
 * The Langton's-Ant rule of 20w14's {@code AntBlock}, isolated from the world so it can be unit
 * tested without a Minecraft bootstrap.
 *
 * <pre>
 * cell below WHITE -&gt; turn right (clockwise), paint it BLACK
 * cell below BLACK -&gt; turn left  (counter-clockwise), paint it WHITE
 * </pre>
 */
public final class AntRules {

    /** The colour of a cell, in the two concrete blocks the original reads and writes. */
    public enum Cell {
        WHITE,
        BLACK
    }

    private AntRules() {}

    /** {@code facing.getClockWise()} for a white cell, {@code getCounterClockWise()} for black. */
    public static Direction turned(Direction facing, Cell cell) {
        return cell == Cell.WHITE ? facing.getClockWise() : facing.getCounterClockWise();
    }

    /** The cell colour the ant flips the block it is leaving to. */
    public static Cell painted(Cell cell) {
        return cell == Cell.WHITE ? Cell.BLACK : Cell.WHITE;
    }
}
