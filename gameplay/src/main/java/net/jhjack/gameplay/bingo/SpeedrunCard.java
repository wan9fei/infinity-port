package net.jhjack.gameplay.bingo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.state.GameState;
import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import net.jhjack.gameplay.relay.RelayBridge;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.RunPlanner.Goal;
import net.jhjack.gameplay.speedrun.RunPlanner.Target;
import net.jhjack.gameplay.speedrun.SpeedWire.Preview;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/** Only the runner's own, unhidden and unfinished objectives. Never infer the team from list order. */
public final class SpeedrunCard {
    private SpeedrunCard() {}
    public record Board(UUID card, String team, List<Goal> goals) {}

    public static @Nullable Board read(ServerPlayer runner) {
        if (runner.isSpectator() || !runner.isAlive()) return null;
        var api = BingoApi.getINSTANCE();
        // YAMB restores a new GameState instance when resuming a saved game.
        if (api == null || api.getGame() == null || !GameState.PLAYING.equals(api.getGame().getState())) return null;
        if (RelayBridge.isAvailable() && RelayBridge.isRunning() && (!RelayBridge.isBingo()
                || !RelayBridge.isActiveBingoRunner(runner))) return null;
        if (!(api.getCards().getActiveCard() instanceof BingoCard card) || card.getOptions().isHiddenItemsMode())
            return null;
        var membership = TeamAdvancementSync.teamOf(api, runner.getUUID());
        if (membership == null) return null;
        if (net.jhjack.gameplay.GameplayManager.get().config().speedrunOptions.soloOnly()
                && membership.getPlayers().size() != 1) return null;
        String team = membership.getId();
        List<Goal> goals = new ArrayList<>();
        for (int y = 0; y < BingoCardProbe.SIZE; y++) for (int x = 0; x < BingoCardProbe.SIZE; x++) {
            var cell = card.objective(x, y);
            if (cell == null || cell.hasTeamAchieved(team)) continue;
            var objective = cell.getObjective();
            if (objective == null) continue;
            int number = 1 + y * BingoCardProbe.SIZE + x;
            int remaining = 1;
            Preview preview = Preview.ITEM;
            List<Target> targets = new ArrayList<>();
            if (objective instanceof BingoObjective.SomeOfEntry group) {
                preview = CompositeGoalRandomizer.KIND_ONE_OF.equals(CompositeGoalRandomizer.kindOf(group.getData()))
                        ? Preview.STACK : Preview.GRID;
                int completed = 0;
                for (String id : group.getSomeOfObjectives()) {
                    var child = card.getObjectives().get(id);
                    if (child == null) continue;
                    if (child.hasTeamAchieved(team)) { completed++; continue; }
                    add(targets, child, runner);
                }
                remaining = Math.min(group.getSomeOfObjectives().size(), group.getValueMin()) - completed;
                if (remaining <= 0) continue;
            } else add(targets, objective, runner);
            var display = objective.getDisplay();
            String icon = display != null && display.getItem() != null
                    ? RunItems.key(display.getItem().getStack()) : "";
            String title = "";
            if (objective instanceof BingoObjective.ItemEntry && !targets.isEmpty()) {
                icon = targets.getFirst().item();
            } else if (display != null && display.getName() != null) {
                title = display.getName().getValue().getString();
                if (objective instanceof BingoObjective.StatsEntry stats)
                    title = title.replace("%min%", String.valueOf(stats.getValueMin()));
                if (objective instanceof BingoObjective.SomeOfEntry group)
                    title = title.replace("%min%", String.valueOf(group.getValueMin()));
            }
            if (objective instanceof BingoObjective.SomeOfEntry && title.isBlank()) title = "复合目标";
            if (title.length() > 96) title = title.substring(0, 96);
            if (targets.isEmpty()) targets.add(new Target("^" + objective.getId(), 1));
            goals.add(new Goal(number, title, icon, targets, remaining, preview));
        }
        return new Board(card.getId(), team, List.copyOf(goals));
    }

    private static void add(List<Target> targets, BingoObjective objective, ServerPlayer player) {
        if (objective instanceof BingoObjective.ItemEntry item) {
            var id = Identifier.tryParse(item.getItemId());
            String key = id == null ? "" : RunItems.key(id);
            var stack = item.getItemStack();
            if (stack != null && !stack.getStack().isEmpty()) key = RunItems.key(stack.getStack());
            if (!key.isEmpty()) targets.add(new Target(key, Math.max(1, item.getItemCount())));
        } else if (objective instanceof BingoObjective.StatsEntry stats
                && "minecraft:killed".equals(stats.getData().getStatType())) {
            var id = Identifier.tryParse(stats.getData().getStatName());
            if (id != null) targets.add(new Target("!" + RunItems.key(id), Math.max(1,
                    stats.getValueMin() - Math.max(0, TeamKillProgress.value(stats, player.getUUID())))));
        } else if (objective instanceof BingoObjective.AdvancementEntry entry) {
            targets.add(new Target("^" + entry.getAdvancementId(), 1));
        }
    }
}
