package net.jhjack.gameplay.speedrun;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunPlanner.Hint;
import net.jhjack.gameplay.speedrun.RunPlanner.View;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Optional stops from the same observation and card choices as the main guide. */
final class AlongTheWay {
    private static final int LIMIT = 3;
    private static final double NEAR = 5, AHEAD = 24, SIDE = 3.5, HEIGHT = 3.5;
    private record Stop(Hint hint, double score) {}
    private static final Comparator<Stop> ORDER = Comparator.comparingDouble(Stop::score)
            .thenComparingInt(s -> s.hint.slot()).thenComparing(s -> s.hint.product());

    private AlongTheWay() {}

    static List<Hint> select(View scene, @Nullable Hint primary, Map<Integer, List<Hint>> actions,
                             Map<String, Integer> useful) {
        if (primary == null || actions.isEmpty()) return List.of();
        var origin = scene.position();
        var route = primary.pos() == null ? Vec3.ZERO : Vec3.atCenterOf(primary.pos()).subtract(origin);
        var forward = route.normalize();
        double length = route.length();
        var stops = new ArrayList<Stop>();
        for (var row : actions.entrySet()) {
            if (RunPlanner.slotBit(row.getKey()) == 0) continue;
            for (Hint hint : row.getValue()) {
                var pos = hint.pos();
                if (hint.slot() != row.getKey() || pos == null || overlaps(hint, primary)
                        || !needed(scene, hint, useful)) continue;
                var offset = Vec3.atCenterOf(pos).subtract(origin);
                double distance = offset.length();
                if (distance > AHEAD || Math.abs(offset.y) > HEIGHT) continue;
                if (distance > NEAR) {
                    double along = offset.dot(forward);
                    if (along <= 0 || along > length || offset.lengthSqr() - along * along > SIDE * SIDE) continue;
                }
                // Estimate the extra walk via this point. Favour quick pickups and earlier stops.
                double extra = distance + offset.distanceTo(route) - length;
                int effort = switch (hint.action()) {
                    case PICK_UP -> 0;
                    case KILL, HUNT -> 5;
                    default -> 1;
                };
                stops.add(new Stop(hint, extra + distance * .25 + Math.abs(offset.y) + effort));
            }
        }
        stops.sort(ORDER);
        var selected = new ArrayList<Hint>(LIMIT);
        next: for (var stop : stops) {
            for (Hint other : selected) if (overlaps(stop.hint, other)) continue next;
            selected.add(stop.hint);
            if (selected.size() == LIMIT) break;
        }
        return List.copyOf(selected);
    }

    private static boolean overlaps(Hint hint, Hint other) {
        if (hint.pos().equals(other.pos()) || hint.product().equals(other.product())) return true;
        // A kill or drop suggestion must not compete with either animal of a breeding pair.
        return hint.subject().startsWith("!") && (hint.subject().equals(other.subject())
                || other.subject().startsWith("$pair_") && other.subject().substring(6).equals(hint.subject().substring(1)));
    }

    private static boolean needed(View scene, Hint hint, Map<String, Integer> useful) {
        if (hint.count() <= 0 || !scene.has(hint.station())) return false;
        String item = hint.product();
        boolean direct = hint.depth() == 0 && hint.target().equals(item);
        switch (hint.action()) {
            case KILL -> {
                // Kill statistics have no inventory quota. Never suggest incidental XP targets.
                if (!direct || !item.startsWith("!") || !item.equals(hint.subject())) return false;
            }
            case COLLECT, MINE, PICK_UP, HUNT -> {
                if (hint.action() == Action.HUNT && (!direct || !scene.mobDrops())) return false;
                if (item.startsWith("$") || useful.getOrDefault(item, 0) <= scene.count(item)) return false;
            }
            default -> { return false; }
        }
        // SceneScan keys entity IDs by BlockPos identity. Equal coordinates alone
        // could refer to a different entity or a previous observation.
        boolean block = hint.action() == Action.COLLECT || hint.action() == Action.MINE;
        for (var point : scene.sources(item)) {
            if (point.action() == hint.action() && point.source().equals(hint.subject())
                    && point.tool().equals(hint.station()) && point.product(item).equals(item)
                    && (block ? point.pos().equals(hint.pos()) : point.pos() == hint.pos())) return true;
        }
        return false;
    }
}
