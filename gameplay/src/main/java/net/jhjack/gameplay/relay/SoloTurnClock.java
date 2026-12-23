package net.jhjack.gameplay.relay;

/** The HUD and preloader share one deadline. Relay settings are sampled only at turn boundaries. */
final class SoloTurnClock {
    final int totalTicks;
    private int remainingTicks;

    SoloTurnClock(int totalTicks, int remainingTicks) {
        this.totalTicks = totalTicks;
        this.remainingTicks = remainingTicks;
    }

    /** Relay does not advance its own turn for a one-player team. Its snapshot can therefore
     * describe the first turn even after several natural dimension changes. */
    static int nextTurnTicks(int teamOverrideSeconds, int relaySeconds, int snapshotTicks, int legacySeconds) {
        if (teamOverrideSeconds > 0) return teamOverrideSeconds * 20;
        if (relaySeconds > 0) return relaySeconds * 20;
        if (snapshotTicks > 0) return snapshotTicks;
        return Math.max(1, legacySeconds) * 20;
    }

    int remainingTicks() {
        return remainingTicks;
    }

    int advance() {
        if (remainingTicks > 0) remainingTicks--;
        return remainingTicks;
    }
}
