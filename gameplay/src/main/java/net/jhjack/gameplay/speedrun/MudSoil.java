package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.View;

/** One water bottle works on either soil. Two dirt and two gravel can
 * stretch a limited supply of dirt to four coarse dirt. */
record MudSoil(int dirt, int coarse) {
    static boolean applies(Rule rule) {
        return rule.action() == Action.USE && rule.result().equals("mud");
    }

    static MudSoil plan(Routes routes, View view, int amount) {
        if (view.count("dirt") >= amount) return new MudSoil(amount, 0);
        int coarse = Math.min(amount, view.count("coarse_dirt"));
        // Loose drops and boxes have no placed substrate. Keep their
        // collection route even if there is no gravel to craft more.
        int ready = 0;
        for (var point : view.sources("coarse_dirt")) {
            if ((point.action() == Action.PICK_UP || point.action() == Action.TAKE) && view.has(point.tool()))
                ready = Math.max(ready, point.yield());
        }
        coarse += Math.min(ready, Math.max(0, amount - view.count("dirt") - coarse));
        int rest = amount - coarse;
        int shortfall = rest - view.count("dirt");
        // Don't manufacture coarse dirt to replace one or two dirt: the
        // recipe would consume at least as much dirt as it saves.
        if (shortfall > 0 && rest > 2 && (view.has("gravel") || !view.sources("gravel").isEmpty())
                && routes.forItem("coarse_dirt").stream().anyMatch(MudSoil::standardRecipe)) {
            int batches = Math.min((rest + 1) / 4, Math.ceilDiv(shortfall, 2));
            coarse += Math.min(rest, 4 * batches);
        }
        return new MudSoil(amount - coarse, coarse);
    }

    static boolean standardRecipe(Rule rule) {
        return rule.action() == Action.CRAFT && rule.result().equals("coarse_dirt")
                && rule.yield() == 4 && rule.inputs().size() == 2
                && rule.inputs().contains(Input.of("dirt", 2)) && rule.inputs().contains(Input.of("gravel", 2));
    }
}
