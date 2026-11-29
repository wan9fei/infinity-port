package net.jhjack.gameplay.relay;

/** A missing runner freezes an active solo turn; it is not a new round on reconnect. */
enum SoloClockStep {
    CLEAR, HOLD, ADVANCE;

    static int secondsLeft(int ticks) {
        return ticks <= 0 ? 0 : 1 + (ticks - 1) / 20;
    }

    static SoloClockStep decide(int rosterSize, boolean active, String phase, boolean waiting, boolean online) {
        if (rosterSize != 1 || !active) return CLEAR;
        return !waiting && online && "RUNNING".equals(phase) ? ADVANCE : HOLD;
    }
}
