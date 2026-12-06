package net.jhjack.gameplay.bingo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure (Bingo-dependency-free) progress & completion evaluation for composite objectives (#5).
 */
public final class CompositeProgressPolicy {

    private CompositeProgressPolicy() {}

    public record Evaluation(float progress, boolean satisfied, Instant completionInstant) {}

    /**
     * Evaluates a composite objective for one team given the completion instants of its achieved
     * child objectives.
     */
    public static Evaluation evaluateTeamProgress(
            int valueMin,
            int valueMax,
            int childCount,
            List<Instant> achievedInstants) {
        int total = Math.max(0, childCount);
        int achieved = achievedInstants == null ? 0 : achievedInstants.size();
        int coercedProgressMin = Math.max(1, Math.min(valueMin, Math.max(1, total)));
        float progress = total <= 0
                ? 0f
                : Math.min(1f, Math.max(0f, (float) achieved / (float) coercedProgressMin));
        int minToComplete = Math.min(Math.max(0, valueMin), total);
        boolean satisfied = total > 0 && achieved >= minToComplete && achieved <= valueMax;
        Instant completionInstant = null;
        if (satisfied) {
            if (achievedInstants == null || achievedInstants.isEmpty()) {
                completionInstant = Instant.EPOCH;
            } else {
                List<Instant> sorted = new ArrayList<>(achievedInstants);
                Collections.sort(sorted);
                int idx = Math.min(sorted.size() - 1, Math.max(0, minToComplete - 1));
                completionInstant = sorted.get(idx);
            }
        }
        return new Evaluation(progress, satisfied, completionInstant);
    }
}
