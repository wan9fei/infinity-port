package net.jhjack.gameplay.speedrun;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.GameplayPreLaunch;
import net.jhjack.gameplay.bingo.SpeedrunCard;
import net.jhjack.gameplay.bingo.SpeedrunCard.Board;
import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.jhjack.gameplay.speedrun.RunPlanner.Goal;
import net.jhjack.gameplay.speedrun.RunPlanner.Hint;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.jhjack.gameplay.speedrun.SpeedWire.Need;
import net.jhjack.gameplay.speedrun.SpeedWire.Tile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/** The server owns targeting, objective progress, and all interaction with the live level. */
public final class Speedrun {
    private Speedrun() {}
    private static final long BUDGET = 1_500_000;
    private static final Map<UUID, Session> ACTIVE = new HashMap<>();
    private static final Map<String, Focus> FOCUS = new HashMap<>();
    private static RecipeRoutes recipes;
    private static HarvestIndex drops;
    private static CompletableFuture<Map<String, List<HarvestIndex.Drop>>> loading;
    private static UUID card;
    private static int cursor, revision, nextTry;
    private static long elapsed, processed, maxCost, completed, visited;
    private static boolean ready, hasBingo;

    private record Focus(int slot, @Nullable Step action, String child) {
        static final Focus AUTO = new Focus(0, null, "");
        Goal restrict(Goal goal) { return goal.slot() == slot ? goal.child(child) : goal; }
        boolean matches(Step step) {
            return action != null && action.action() == step.action() && action.target().equals(step.target())
                    && action.product().equals(step.product()) && action.subject().equals(step.subject());
        }
    }

    public static void register() {
        hasBingo = FabricLoader.getInstance().isModLoaded(GameplayPreLaunch.BINGO_MOD_ID);
        SpeedWire.register();
        PlacedBlocks.register();
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) reset(server, false);
        });
    }

    static boolean tracking() { return recipes != null; }

    public static void stop(MinecraftServer server) {
        reset(server, true);
        elapsed = processed = maxCost = completed = visited = 0;
        nextTry = cursor = 0;
    }

    private static void reset(MinecraftServer server, boolean forgetFocus) {
        for (var p : server.getPlayerList().getPlayers())
            if (ACTIVE.containsKey(p.getUUID())) SpeedWire.send(p, Frame.EMPTY, false);
        ACTIVE.clear();
        recipes = null;
        drops = null;
        if (loading != null) loading.cancel(false);
        loading = null;
        ready = false;
        if (forgetFocus) { FOCUS.clear(); PlacedBlocks.clear(); card = null; }
    }

    public static void tick(MinecraftServer server, boolean enabled) {
        if (!hasBingo) return;
        if (!enabled) {
            if (recipes != null || !ACTIVE.isEmpty() || card != null) reset(server, true);
            return;
        }
        int tick = server.getTickCount();
        if (tick < nextTry) return;
        long start = System.nanoTime();
        try {
            var players = server.getPlayerList().getPlayers();
            if (players.isEmpty()) { ACTIVE.clear(); return; }
            if (loading == null) loading = HarvestIndex.read(server.getResourceManager());
            if (recipes == null || !recipes.current()) {
                recipes = new RecipeRoutes(server);
                ready = false;
                for (Session session : ACTIVE.values()) session.forget();
            }
            if (!ready) {
                if (!recipes.step(BUDGET) || !loading.isDone()) return;
                if (drops == null) drops = new HarvestIndex(loading.join());
                drops.install(recipes.book());
                ready = true;
            }
            if (!ACTIVE.isEmpty() && tick % 20 == 0)
                ACTIVE.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
            // Stagger runners. Stop after the current bounded unit if a tick hits the time budget.
            for (int i = 0; i < players.size(); i++) {
                var player = players.get(Math.floorMod(cursor++, players.size()));
                UUID id = player.getUUID();
                Session session = ACTIVE.get(id);
                if (!player.isAlive() || player.isSpectator() || !TeamAdvancementSync.canEarnTask(player)) {
                    if (ACTIVE.remove(id) != null) SpeedWire.send(player, Frame.EMPTY, false);
                    continue;
                }
                if (session == null || tick >= session.check || session.level != player.level()) {
                    Board board = SpeedrunCard.read(player);
                    if (board == null || board.goals().isEmpty()) {
                        if (ACTIVE.remove(id) != null) SpeedWire.send(player, Frame.EMPTY, false);
                        continue;
                    }
                    if (!board.card().equals(card)) { FOCUS.clear(); card = board.card(); }
                    if (session == null || session.level != player.level()
                            || !session.board.card().equals(board.card()) || !session.board.team().equals(board.team())) {
                        if (session != null) SpeedWire.send(player, Frame.EMPTY, false);
                        session = new Session(player, board);
                        ACTIVE.put(id, session);
                    } else if (!session.board.goals().equals(board.goals())) {
                        session.board = board;
                        session.forget();
                    }
                    session.check = tick + 10;
                }
                session.work(player, tick, start + BUDGET);
                if (System.nanoTime() >= start + BUDGET) break;
            }
        } catch (RuntimeException | LinkageError failure) {
            GameplayMod.LOGGER.warn("[speedrun] 暂停提示并重试，保留正常 Bingo 计分", failure);
            reset(server, false);
            nextTry = tick + 200;
        } finally {
            if (ready && !ACTIVE.isEmpty()) {
                long ns = System.nanoTime() - start;
                elapsed += ns;
                maxCost = Math.max(maxCost, ns);
                processed++;
            }
        }
    }

    private static final class Session {
        private Board board;
        private final net.minecraft.server.level.ServerLevel level;
        private int check, refresh, lastRequest = -100;
        private SceneScan scan;
        private final DimensionSurvey survey;
        private final FurnaceWatch ovens = new FurnaceWatch();
        private Map<String, Integer> bag = Map.of();
        private RunPlanner planner;
        private Iterator<Goal> remaining;
        private final Map<Integer, List<Hint>> actions = new HashMap<>();
        private Frame display = Frame.EMPTY;
        private Frame menu = Frame.EMPTY;
        private Frame priorMenu = Frame.EMPTY;
        private int menuTick;
        private boolean openSoon;

        Session(ServerPlayer player, Board goals) {
            level = player.level();
            survey = new DimensionSurvey(level);
            board = goals;
        }

        void forget() {
            scan = null;
            planner = null;
            remaining = null;
            refresh = 0;
            actions.clear();
        }

        void work(ServerPlayer player, int tick, long deadline) {
            ovens.observe(player);
            // The outer pass only uses a small slice of spare time. The near view remains
            // responsive while runners move and after a change of dimension.
            if (remaining == null && System.nanoTime() < deadline)
                survey.step(player.blockPosition(), Math.min(deadline, System.nanoTime() + 105_000L));
            if (scan == null && remaining == null && tick < refresh) return;
            if (remaining == null) {
                if (scan == null || scan.stale(player)) scan = new SceneScan(player, drops);
                if (!scan.step(deadline)) return;
                bag = RunItems.inventory(player);
                ovens.addTo(scan, player);
                var scene = scan.finish(player, bag,
                        board.goals().stream().anyMatch(g -> g.targets().stream().anyMatch(t -> t.item().contains("/structure/"))), survey);
                scan = null;
                planner = new RunPlanner(recipes.book(), scene);
                remaining = board.goals().iterator();
                actions.clear();
            }
            Focus focus = FOCUS.getOrDefault(board.team(), Focus.AUTO);
            while (remaining.hasNext() && System.nanoTime() < deadline) {
                Goal goal = remaining.next();
                var plan = planner.plan(focus.restrict(goal));
                visited += plan.visits();
                actions.put(goal.slot(), plan.choices());
            }
            if (remaining.hasNext()) return;
            remaining = null;
            if (!RunItems.inventory(player).equals(bag)) { forget(); return; }
            refresh = tick + 3;
            update(player);
            completed++;
        }

        private void update(ServerPlayer player) {
            Focus focus = FOCUS.getOrDefault(board.team(), Focus.AUTO);
            if (focus.slot() != 0 && !actions.containsKey(focus.slot())) {
                FOCUS.remove(board.team());
                focus = Focus.AUTO;
            }
            Hint best = focus.slot() == 0 ? planner.starter() : null;
            Goal owner = null;
            List<Tile> rows = new ArrayList<>();
            for (var goal : board.goals()) {
                List<Hint> candidates = actions.getOrDefault(goal.slot(), List.of());
                Hint step = candidates.isEmpty() ? null : candidates.getFirst();
                if (focus.slot() == goal.slot()) {
                    for (Hint hint : candidates) if (focus.matches(Step.of(hint))) { step = hint; break; }
                    best = step != null ? step : search(focus.restrict(goal));
                    owner = goal;
                } else if (focus.slot() == 0 && step != null && (best == null || planner.order().compare(step, best) < 0)) {
                    best = step;
                    owner = goal;
                }
                List<Need> needs = new ArrayList<>();
                for (var target : goal.targets()) {
                    if (needs.size() >= 40) break;
                    needs.add(new Need(target.item(), target.count(), bag.getOrDefault(target.item(), 0)));
                }
                rows.add(new Tile(goal.slot(), goal.title(), goal.icon(), goal.remaining(),
                        candidates.stream().map(Step::of).toList(), List.copyOf(needs)));
            }
            if (best == null) {
                owner = board.goals().getFirst();
                best = search(owner);
            }
            Step top = Step.of(best);
            String label = owner == null ? "" : owner.title();
            boolean changed = !top.equals(display.current()) || focus.slot() != display.focus()
                    || !label.equals(display.title());
            display = new Frame(++revision, focus.slot(), top, label, List.copyOf(rows));
            if (openSoon) open(player);
            else if (menu != Frame.EMPTY && level.getServer().getTickCount() >= menuTick
                    && !menu.tiles().equals(display.tiles())) {
                // While open, throttle full snapshots and tolerate one in-flight revision.
                priorMenu = menu;
                menu = display;
                menuTick = level.getServer().getTickCount() + 15;
                SpeedWire.send(player, display, false);
            } else if (changed) SpeedWire.send(player, display.summary(), false);
        }

        private Hint search(Goal goal) {
            var item = goal.targets().getFirst();
            return new Hint(goal.slot(), item.item(), Routes.Action.FIND, item.item(), item.item(),
                    item.count(), "", null, 1000, 0);
        }

        private void open(ServerPlayer player) {
            if (display == Frame.EMPTY) { openSoon = true; return; }
            openSoon = false;
            priorMenu = Frame.EMPTY;
            menu = display;
            menuTick = level.getServer().getTickCount() + 15;
            if (!SpeedWire.send(player, menu, true)) {
                menu = Frame.EMPTY;
                player.sendSystemMessage(Component.literal("请安装新版 Gameplay 客户端查看任务。也可以用 /speedrun select 1 至 25 锁定目标。"));
            }
        }

        private boolean select(ServerPlayer player, int slot, int option, Frame shown) {
            Focus before = FOCUS.getOrDefault(board.team(), Focus.AUTO);
            if (slot == 0) {
                FOCUS.remove(board.team());
            } else {
                Tile tile = shown.tiles().stream().filter(t -> t.slot() == slot).findFirst().orElse(null);
                if (tile == null || !SpeedWire.Pick.valid(tile, option)
                        || board.goals().stream().noneMatch(t -> t.slot() == slot)) return false;
                String child = option < -1 ? tile.needs().get(-2 - option).key() : "";
                FOCUS.put(board.team(), new Focus(slot, option < 0 ? null : tile.steps().get(option), child));
            }
            if (option < -1 || !before.child().isEmpty()) forget();
            else if (planner != null && remaining == null && !actions.isEmpty()) update(player);
            refresh = 0;
            return true;
        }
    }

    public static void choose(ServerPlayer player, SpeedWire.Pick request) {
        var s = ACTIVE.get(player.getUUID());
        if (s == null || request.slot() < -1 || request.slot() > 25 || s.menu == Frame.EMPTY) return;
        if (request.slot() == -1) {
            s.menu = s.priorMenu = Frame.EMPTY;
            return;
        }
        var shown = request.revision() == s.menu.revision() ? s.menu : s.priorMenu;
        if (shown == Frame.EMPTY || request.revision() != shown.revision() || session(player) != s) return;
        s.menu = s.priorMenu = Frame.EMPTY;
        s.select(player, request.slot(), request.option(), shown);
    }

    private static @Nullable Session session(ServerPlayer player) {
        if (!hasBingo || !GameplayManager.get().config().speedrun || !TeamAdvancementSync.canEarnTask(player)) return null;
        Session s = ACTIVE.get(player.getUUID());
        if (s == null || s.level != player.level()) return null;
        Board current = SpeedrunCard.read(player);
        return current != null && s.board.team().equals(current.team()) && s.board.card().equals(current.card()) ? s : null;
    }

    public static void registerTasks(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(tasks("speedrun"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> tasks(String name) {
        return Commands.literal(name)
                .executes(ctx -> request(ctx.getSource(), -1))
                .then(Commands.literal("tasks").executes(ctx -> request(ctx.getSource(), -1)))
                .then(Commands.literal("auto").executes(ctx -> request(ctx.getSource(), 0)))
                .then(Commands.literal("select").then(Commands.argument("slot", IntegerArgumentType.integer(1, 25))
                        .executes(ctx -> request(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "slot")))));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return tasks("speedrun")
                .then(Commands.literal("on").executes(ctx -> toggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> toggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> {
                    String line = status();
                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                    return 1;
                }));
    }

    private static int request(CommandSourceStack source, int slot)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var s = session(player);
        if (s == null) {
            source.sendFailure(Component.literal(!GameplayManager.get().config().speedrun
                    ? "服务器未开启速通模式" : !ready ? "正在整理配方，请稍后再试" : "仅进行中且卡面公开的 Bingo 接力者可选择任务"));
            return 0;
        }
        int tick = source.getServer().getTickCount();
        if (tick - s.lastRequest < 3) return 0;
        s.lastRequest = tick;
        if (slot < 0) s.open(player);
        else if (!s.select(player, slot, -1, s.display)) {
            source.sendFailure(Component.literal("该格已完成或暂不可用"));
            return 0;
        }
        return 1;
    }

    private static int toggle(CommandSourceStack source, boolean enabled) {
        if (enabled && !hasBingo) {
            source.sendFailure(Component.literal("速通模式需要安装 Bingo"));
            return 0;
        }
        if (!GameplayManager.get().setSpeedrun(enabled)) {
            source.sendFailure(Component.literal("无法保存速通设置"));
            return 0;
        }
        if (!enabled) reset(source.getServer(), true);
        source.sendSuccess(() -> Component.literal(enabled ? "已开启速通模式，接力者使用 /speedrun 选择目标" : "已关闭速通模式"), false);
        return 1;
    }

    public static String status() {
        StringBuilder msg = new StringBuilder(String.format(Locale.ROOT,
                "speedrun=%s ready=%s routes=%d runners=%d completed=%d nodes=%d mean=%.3fms max=%.3fms",
                GameplayManager.get().config().speedrun, ready, recipes == null ? 0 : recipes.book().size(),
                ACTIVE.size(), completed, visited, processed == 0 ? 0 : elapsed / 1e6 / processed, maxCost / 1e6));
        for (var s : ACTIVE.values()) {
            Step step = s.display.current();
            if (step != null) msg.append(" | ").append(s.board.team()).append(" #").append(step.slot())
                    .append(" ").append(step.action()).append(" ").append(step.subject()).append(" -> ")
                    .append(step.product()).append(" x").append(step.count()).append(" pinned=").append(s.display.focus());
        }
        return msg.toString();
    }
}
