package net.jhjack.gameplay.speedrun;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.Routes.Activity;
import net.jhjack.gameplay.speedrun.Routes.Input;
import net.jhjack.gameplay.speedrun.RunPlanner.Hint;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/** Keep only two candidates per species from the existing living-entity scan. */
final class BreedingPairs {
    private final Map<String, Pair> pairs = new HashMap<>();

    private record Candidate(int id, BlockPos pos, double distance, boolean fed) {
        boolean before(@Nullable Candidate other) {
            if (other == null) return true;
            if (fed != other.fed) return fed;
            return distance < other.distance || distance == other.distance && id < other.id;
        }
    }

    private static final class Pair {
        Candidate first, second;

        void offer(Candidate animal) {
            if (first != null && first.id == animal.id || second != null && second.id == animal.id) return;
            if (animal.before(first)) {
                second = first;
                first = animal;
            } else if (animal.before(second)) second = animal;
        }
    }

    void observe(String mob, BlockPos pos, int id, double distance, int age, boolean canFeed, boolean fedByRunner) {
        // A positive age is the post-breeding cooldown. Vanilla canMate only succeeds
        // after both animals are in love, so it cannot select a pair before feeding.
        if (age != 0 || !canFeed && !fedByRunner) return;
        String species = mob.substring(1);
        if (!ActivityContext.breedingSpecies(species)) return;
        pairs.computeIfAbsent("$pair_" + species, ignored -> new Pair())
                .offer(new Candidate(id, pos, distance, fedByRunner));
    }

    void finish(Map<String, BlockPos> blocks) {
        pairs.forEach((key, pair) -> {
            if (pair.second == null) return;
            // Keep the first animal glowing after feeding and guide the runner to the other.
            if (pair.first.fed && !pair.second.fed) {
                var fed = pair.first;
                pair.first = pair.second;
                pair.second = fed;
            }
            blocks.put(key, pair.first.pos);
            if (pair.second.fed) blocks.put((pair.first.fed ? "$both_fed" : "$one_fed") + key, pair.second.pos);
        });
    }

    static Activity remainingFood(Activity activity, RunPlanner.View view) {
        var encounters = activity.encounters();
        if (encounters.size() != 1 || !encounters.getFirst().startsWith("$pair_")) return activity;
        String key = encounters.getFirst();
        if (view.blocks().containsKey("$both_fed" + key)) return new Activity(encounters, List.of(), "");
        if (!view.blocks().containsKey("$one_fed" + key)) return activity;
        var food = activity.items().getFirst();
        return new Activity(encounters, List.of(new Input(food.options(), 1, false)), "");
    }

    @Nullable Hint partner(@Nullable Hint primary) {
        if (primary == null || primary.action() != Action.PROGRESS || primary.pos() == null) return null;
        var pair = pairs.get(primary.subject());
        if (pair == null || pair.second == null || pair.first.pos != primary.pos()) return null;
        return new Hint(primary.slot(), primary.target(), Action.PROGRESS, "!" + primary.subject().substring(6),
                primary.product(), primary.count(), primary.station(), pair.second.pos, primary.cost(), primary.depth());
    }
}
