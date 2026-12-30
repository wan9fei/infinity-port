package net.jhjack.gameplay.speedrun;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayConfig.SpeedrunOptions;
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
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.jspecify.annotations.Nullable;

/** The server owns targeting, objective progress, and all interaction with the live level. */
public final class Speedrun {
    private Speedrun() {}
    private static final long BUDGET = 1_500_000;
    private static final Map<UUID, Session> ACTIVE = new HashMap<>();
    private record Mirror(ServerPlayer watcher, ServerPlayer runner, Frame frame) {}
    private static final Map<UUID, Mirror> WATCHING = new HashMap<>();
    private static final Map<ServerPlayer, SpeedWire.Inspect> INSPECTIONS = new java.util.LinkedHashMap<>();
    private static final Map<String, Focus> FOCUS = new HashMap<>();
    private static final Map<String, Integer> DISABLED = new HashMap<>();
    private static SpeedrunOptions options = new SpeedrunOptions(false, false);
    // Follows the connection across respawns and team changes. No player preferences on disk here.
    private static final Set<ServerGamePacketListenerImpl> UPGRADE_CONNECTIONS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<ServerGamePacketListenerImpl> CRAFT_FIRST =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<ServerGamePacketListenerImpl> PARTIAL_CRAFT =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static RecipeRoutes recipes;
    private static HarvestIndex drops;
    private static CompletableFuture<Map<String, List<HarvestIndex.Drop>>> loading;
    private static UUID card;
    private static int cursor, revision, nextTry;
    private static long elapsed, processed, maxCost, completed, visited;
    private static boolean ready, hasBingo;

    record Focus(int slot, @Nullable Step action, String child) {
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
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UPGRADE_CONNECTIONS.remove(handler);
            CRAFT_FIRST.remove(handler);
            PARTIAL_CRAFT.remove(handler);
            WATCHING.values().removeIf(mirror -> mirror.watcher.connection == handler);
            INSPECTIONS.keySet().removeIf(p -> p.connection == handler);
        });
        PlacedBlocks.register();
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) reset(server, false);
        });
    }

    static boolean tracking() { return recipes != null; }

    static boolean prefersUpgrades(ServerPlayer player) {
        return UPGRADE_CONNECTIONS.contains(player.connection);
    }

    static void setUpgradePreference(ServerPlayer player, boolean enabled) {
        var connection = player.connection;
        if (connection == null) return;
        boolean changed = enabled ? UPGRADE_CONNECTIONS.add(connection) : UPGRADE_CONNECTIONS.remove(connection);
        var session = ACTIVE.get(player.getUUID());
        if (changed && session != null && session.runner.connection == connection) {
            session.upgrade = null;
            session.refresh = 0;
        }
    }

    static boolean collectFirst(ServerPlayer player) {
        return !CRAFT_FIRST.contains(player.connection);
    }

    static void setCollectFirst(ServerPlayer player, boolean collectFirst) {
        setOptOut(player, CRAFT_FIRST, !collectFirst);
    }

    static boolean fullCraft(ServerPlayer player) {
        return !PARTIAL_CRAFT.contains(player.connection);
    }

    static void setFullCraft(ServerPlayer player, boolean fullCraft) {
        setOptOut(player, PARTIAL_CRAFT, !fullCraft);
    }

    private static void setOptOut(ServerPlayer player, Set<ServerGamePacketListenerImpl> clients, boolean optOut) {
        var connection = player.connection;
        if (connection == null) return;
        boolean changed = optOut ? clients.add(connection) : clients.remove(connection);
        if (!changed) return;
        var session = ACTIVE.get(player.getUUID());
        if (session != null && session.runner.connection == connection) session.forget();
    }

    public static void stop(MinecraftServer server) {
        UPGRADE_CONNECTIONS.clear();
        CRAFT_FIRST.clear();
        PARTIAL_CRAFT.clear();
        reset(server, true);
        elapsed = processed = maxCost = completed = visited = 0;
        nextTry = cursor = 0;
    }

    private static void reset(MinecraftServer server, boolean forgetFocus) {
        for (var p : server.getPlayerList().getPlayers())
            if (ACTIVE.containsKey(p.getUUID()) || WATCHING.containsKey(p.getUUID()))
                SpeedWire.send(p, Frame.EMPTY, false);
        WATCHING.clear();
        INSPECTIONS.clear();
        ACTIVE.clear();
        recipes = null;
        drops = null;
        if (loading != null) loading.cancel(false);
        loading = null;
        ready = false;
        if (forgetFocus) { FOCUS.clear(); DISABLED.clear(); PlacedBlocks.clear(); card = null; }
    }

    public static void tick(MinecraftServer server, boolean enabled) {
        if (!hasBingo) return;
        if (!enabled) {
            if (recipes != null || !ACTIVE.isEmpty() || card != null) reset(server, true);
            return;
        }
        var currentOptions = GameplayManager.get().config().speedrunOptions;
        if (!currentOptions.equals(options)) {
            // A settings change must not keep an old menu or any stale positioning data alive.
            for (var p : server.getPlayerList().getPlayers())
                if (ACTIVE.containsKey(p.getUUID()) || WATCHING.containsKey(p.getUUID()))
                    SpeedWire.send(p, Frame.EMPTY, false);
            WATCHING.clear();
            ACTIVE.clear();
            options = currentOptions;
            if (options.restricted()) FOCUS.clear();
        }
        int tick = server.getTickCount();
        if (tick < nextTry) return;
        long start = System.nanoTime();
        try {
            var players = server.getPlayerList().getPlayers();
            if (players.isEmpty()) { ACTIVE.clear(); WATCHING.clear(); return; }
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
            if (!INSPECTIONS.isEmpty()) inspectNext();
            // Stagger runners. Stop after the current bounded unit if a tick hits the time budget.
            for (int i = 0; i < players.size(); i++) {
                var player = players.get(Math.floorMod(cursor++, players.size()));
                UUID id = player.getUUID();
                Session session = ACTIVE.get(id);
                if (!player.isAlive() || player.isSpectator() || !TeamAdvancementSync.canEarnTask(player)) {
                    if (ACTIVE.remove(id) != null) SpeedWire.send(player, Frame.EMPTY, false);
                    continue;
                }
                if (WATCHING.remove(id) != null) SpeedWire.send(player, Frame.EMPTY, false);
                if (session == null || session.runner != player || tick >= session.check || session.level != player.level()) {
                    Board board = SpeedrunCard.read(player);
                    if (board == null || board.goals().isEmpty()) {
                        if (ACTIVE.remove(id) != null) SpeedWire.send(player, Frame.EMPTY, false);
                        continue;
                    }
                    if (!board.card().equals(card)) { FOCUS.clear(); DISABLED.clear(); card = board.card(); }
                    if (session == null || session.runner != player || session.level != player.level()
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
            if (tick % 4 == 0) mirror(players);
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

    static void inspect(ServerPlayer player, SpeedWire.Inspect request) {
        if (!net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, SpeedWire.TreeReply.TYPE)) return;
        if (recipes == null || options.restricted() || request.count() < 1 || request.count() > 65536
                || request.choice() < 0 || request.index() < -1 || request.key().isBlank()) {
            SpeedWire.reply(player, request, null);
            return;
        }
        // Only the most recent tab matters. Bound the extra work to one
        // tree per server tick across all connections, even while scrolling.
        INSPECTIONS.put(player, request);
    }

    private static void inspectNext() {
        var it = INSPECTIONS.entrySet().iterator();
        var entry = it.next();
        ServerPlayer player = entry.getKey();
        var request = entry.getValue();
        it.remove();
        if (player.hasDisconnected()) return;
        RecipeTree tree = null;
        try {
            ServerPlayer runner = player.isSpectator() ? RelayView.runner(player) : player;
            var session = runner == null ? null : ACTIVE.get(runner.getUUID());
            if (!options.restricted() && session != null && session.runner == runner
                    && session.level == player.level() && !runner.isSpectator() && runner.isAlive()
                    && !runner.hasDisconnected() && TeamAdvancementSync.canEarnTask(runner)
                    && (!options.soloOnly() || runner == player) && session.display != Frame.EMPTY) {
                tree = expand(request, recipes.book(), session.bag, session.display);
            }
        } catch (RuntimeException invalid) {
            GameplayMod.LOGGER.debug("[speedrun] 物品详情暂不可用", invalid);
        }
        SpeedWire.reply(player, request, tree);
    }

    static @Nullable RecipeTree expand(SpeedWire.Inspect request, Routes book, Map<String, Integer> bag, Frame frame) {
        if (frame.restricted()) return null;
        if (request.index() >= 0) {
            var reasons = frame.reasons().getOrDefault(request.key(), List.of());
            if (request.index() >= reasons.size()) return null;
            var reason = reasons.get(request.index());
            if (reason.hashCode() != request.reasonHash() || reason.path().isEmpty()) return null;
            return RecipeTree.build(book, bag, reason.path(), reason.counts(), request.choice());
        }
        // Item browsing is read-only. It never changes focus or supplies an
        // arbitrary recipe, objective list or ingredient counts for the planner.
        String key = request.key();
        if (key.startsWith("^") || key.startsWith("!")) {
            boolean visible = frame.tiles().stream().flatMap(tile -> tile.needs().stream())
                    .anyMatch(need -> need.key().equals(key));
            if (!visible) return null;
        }
        return RecipeTree.build(book, bag, List.of(key), List.of(request.count()), request.choice());
    }

    // Read-only. No second planner or menu, no cross-team or cross-level observations.
    private static void mirror(List<ServerPlayer> players) {
        if (ACTIVE.isEmpty() && WATCHING.isEmpty()) return;
        for (var watcher : players) {
            var id = watcher.getUUID();
            var prior = WATCHING.get(id);
            var runner = watcher.isSpectator() && !options.soloOnly() ? RelayView.runner(watcher) : null;
            var session = runner == null ? null : ACTIVE.get(runner.getUUID());
            if (session == null || session.runner != runner || !runner.isAlive() || runner.isSpectator()
                    || watcher.level() != runner.level() || session.level != runner.level()
                    || !TeamAdvancementSync.canEarnTask(runner) || session.display == Frame.EMPTY) {
                if (WATCHING.remove(id) != null) SpeedWire.send(watcher, Frame.EMPTY, false);
                continue;
            }
            if (ACTIVE.containsKey(id)) continue;
            var view = session.display.spectator();
            boolean same = prior != null && prior.watcher == watcher && prior.runner == runner;
            var before = same ? prior.frame : Frame.EMPTY;
            boolean reuse = same && before.useful().equals(view.useful()) && before.reasons().equals(view.reasons());
            if (reuse && sameSummary(view, before)) continue;
            if (SpeedWire.send(watcher, view.summary(reuse), false))
                WATCHING.put(id, new Mirror(watcher, runner, view));
        }
    }

    static boolean sameSummary(Frame a, Frame b) {
        return java.util.Objects.equals(a.current(), b.current()) && a.focus() == b.focus()
                && a.title().equals(b.title()) && a.disabled() == b.disabled()
                && a.completed() == b.completed() && a.restricted() == b.restricted()
                && a.relatedSlots() == b.relatedSlots() && a.icon().equals(b.icon())
                && a.watching() == b.watching() && a.nearby().equals(b.nearby());
    }

    private static final class Session {
        private Board board;
        private final ServerPlayer runner;
        private final net.minecraft.server.level.ServerLevel level;
        private int check, refresh, lastRequest = -100;
        private SceneScan scan;
        private final DimensionSurvey survey;
        private final FurnaceWatch ovens = new FurnaceWatch();
        private Map<String, Integer> bag = Map.of();
        private RunItems.Bag carried;
        private RunPlanner.View scene;
        private Map<net.minecraft.core.BlockPos, Integer> entityIds = Map.of();
        private BreedingPairs breedingPairs;
        private InventoryGuide inventory;
        private RunPlanner planner;
        private Hint upgrade;
        private Map<String, Integer> useful = Map.of();
        private int disabled() { return options.restricted() ? 0 : DISABLED.getOrDefault(board.team(), 0); }

        private boolean skipped(int slot) {
            return slot >= 1 && slot <= 25 && (disabled() & (1 << (slot - 1))) != 0;
        }

        private Iterator<Goal> remaining;
        private final Map<Integer, List<Hint>> actions = new HashMap<>();
        private Frame display = Frame.EMPTY;
        private Frame menu = Frame.EMPTY;
        private Frame priorMenu = Frame.EMPTY;
        private int menuTick;
        private boolean openSoon;

        Session(ServerPlayer player, Board goals) {
            runner = player;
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
            if (scene != null && scene.origin().distSqr(player.blockPosition()) > 16 * 16) {
                // Teleports can also happen halfway through planning, after the scan has finished.
                forget();
                scene = null;
                display = menu = priorMenu = Frame.EMPTY;
                SpeedWire.send(player, Frame.EMPTY, false);
            }
            ovens.observe(player);
            // The outer pass only uses a small slice of spare time. The near view remains
            // responsive while runners move and after a change of dimension.
            if (remaining == null && System.nanoTime() < deadline)
                survey.step(player.blockPosition(), Math.min(deadline, System.nanoTime() + 105_000L));
            if (scan == null && remaining == null && tick < refresh) return;
            if (remaining == null) {
                if (scan == null || scan.stale(player)) scan = new SceneScan(player, drops);
                if (!scan.step(deadline)) return;
                carried = RunItems.inspect(player);
                bag = carried.all();
                ovens.addTo(scan, player);
                scene = scan.finish(player, bag,
                        board.goals().stream().anyMatch(g -> g.targets().stream().anyMatch(t -> t.item().contains("/structure/"))), survey);
                entityIds = scan.entityIds;
                breedingPairs = scan.breedingPairs;
                if (!options.restricted()) {
                    var key = new InventoryGuide.Key(board.goals(), bag, scan.boxContents, disabled(),
                            FOCUS.getOrDefault(board.team(), Focus.AUTO), collectFirst(player), fullCraft(player),
                            prefersUpgrades(player));
                    if (inventory == null || !inventory.matches(recipes.book(), key))
                        inventory = new InventoryGuide(recipes.book(), key);
                }
                scan = null;
                planner = new RunPlanner(recipes.book(), scene, collectFirst(player), fullCraft(player));
                remaining = board.goals().iterator();
                actions.clear();
            }
            Focus focus = FOCUS.getOrDefault(board.team(), Focus.AUTO);
            while (remaining.hasNext() && System.nanoTime() < deadline) {
                Goal goal = remaining.next();
                if (skipped(goal.slot())) continue;
                var chosen = focus.restrict(goal);
                var plan = focus.slot() == goal.slot() && focus.action() != null
                        ? planner.plan(chosen, h -> focus.matches(Step.of(h))) : planner.plan(chosen);
                visited += plan.visits();
                var packed = PackedSteps.objective(chosen, carried);
                if (packed == null) actions.put(goal.slot(), plan.choices());
                else {
                    var choices = new ArrayList<>(plan.choices());
                    choices.addFirst(packed);
                    actions.put(goal.slot(), List.copyOf(choices));
                }
            }
            if (remaining.hasNext() || System.nanoTime() >= deadline) return;
            if (inventory != null && !inventory.work(deadline)) return;
            remaining = null;
            var fresh = RunItems.inspect(player);
            if (!fresh.all().equals(bag) || !fresh.loose().equals(carried.loose())) { forget(); return; }
            carried = fresh;
            // A manual focus must still be able to finish a single card with the
            // supplies on hand. Only automatic mode gathers for other tiles.
            var needs = focus.slot() == 0 ? planner.finishBoard(actions) : planner.useful();
            useful = options.restricted() ? Map.of() : needs;
            upgrade = null;
            if (prefersUpgrades(player) && focus.slot() == 0) {
                var leading = actions.values().stream().filter(list -> !list.isEmpty()).map(List::getFirst)
                        .min(planner.order()).orElse(null);
                Hint starter = actions.isEmpty() ? null : planner.starter();
                if (starter != null && (leading == null || planner.order().compare(starter, leading) <= 0))
                    leading = starter;
                var result = UpgradePlan.choose(scene, recipes.book(), leading);
                if (result != null) {
                    upgrade = result.step();
                    if (!options.restricted()) {
                        var merged = new HashMap<>(useful);
                        result.materials().forEach((key, count) -> merged.merge(key, count, Math::max));
                        useful = Map.copyOf(merged);
                    }
                }
            }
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
            Hint best = focus.slot() == 0 && !actions.isEmpty() ? planner.starter() : null;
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
                if (options.restricted()) continue;
                List<Need> needs = new ArrayList<>();
                for (var target : goal.targets()) {
                    if (needs.size() >= 40) break;
                    needs.add(new Need(target.item(), target.count(), bag.getOrDefault(target.item(), 0)));
                }
                rows.add(new Tile(goal.slot(), goal.title(), goal.icon(), goal.remaining(),
                        candidates.stream().map(this::asStep).toList(), List.copyOf(needs), goal.preview()));
            }
            if (focus.slot() == 0 && upgrade != null) {
                best = upgrade;
                owner = null;
            }
            if (best == null && focus.slot() == 0 && !actions.isEmpty()) {
                for (var goal : board.goals()) {
                    if (skipped(goal.slot())) continue;
                    best = search(goal);
                    if (best == null) continue;
                    owner = goal;
                    break;
                }
            }
            Map<String, Integer> marked = useful;
            if (best != null && !options.restricted() && best.slot() == 0 && upgrade == null
                    && best.action() == Routes.Action.CRAFT) {
                var starter = new HashMap<>(useful);
                starter.merge(best.subject(), PackedSteps.starterCount(best), Math::max);
                if (best.product().equals("wooden_pickaxe")) starter.merge("stick", 2, Math::max);
                marked = Map.copyOf(starter);
            }
            if (best != null) {
                var inputs = planner.inputsFor(best, marked);
                best = PackedSteps.before(best, carried, recipes.book(), scene, inputs);
                if (!options.restricted()) marked = planner.markAction(best, marked, inputs);
            }
            if (!options.restricted() && best != null && best.action() == Routes.Action.TAKE
                    && best.pos() != null && best.subject().endsWith("shulker_box")) {
                // A recipe tag can name planks while the chosen nearby source
                // actually holds logs. Mark the requested stack in the open box.
                String key = best.station().startsWith("$") && !best.station().equals("$fuel")
                        ? best.station() : best.product();
                int needed = bag.getOrDefault(key, 0) + best.count();
                if (marked.getOrDefault(key, 0) < needed) {
                    var taking = new HashMap<>(marked);
                    taking.put(key, needed);
                    marked = Map.copyOf(taking);
                }
            }
            Step top = best == null ? null : asStep(best);
            String label = owner != null ? owner.title() : best != null && upgrade != null ? "装备升级" : "";
            var nearby = new ArrayList<Step>(4);
            if (!options.restricted() && best != null) {
                var partner = breedingPairs == null ? null : breedingPairs.partner(best);
                if (partner != null && entityIds.containsKey(partner.pos())) nearby.add(asStep(partner));
                for (var secondary : AlongTheWay.select(scene, best, actions, marked)) {
                    if ((secondary.action() == Routes.Action.PICK_UP || secondary.subject().startsWith("!"))
                            && !entityIds.containsKey(secondary.pos())) continue;
                    nearby.add(asStep(secondary));
                }
            }
            Map<String, List<SpeedWire.Reason>> reasons = Map.of();
            if (inventory != null && !options.restricted()) {
                marked = inventory.apply(marked);
                reasons = inventory.details();
            }
            boolean sameItems = display != Frame.EMPTY && display.useful().equals(marked)
                    && display.reasons().equals(reasons);
            int related = best == null || best.slot() <= 0 || options.restricted() ? 0
                    : planner.relatedSlots(best, actions);
            var next = new Frame(++revision, focus.slot(), top, label, List.copyOf(rows), marked, disabled(),
                    options.restricted(), 25 - board.goals().size(), false, 3, related, owner == null ? "" : owner.icon(),
                    reasons, nearby, false);
            boolean changed = !sameItems || !sameSummary(next, display);
            display = next;
            if (openSoon) open(player);
            else if (menu != Frame.EMPTY && level.getServer().getTickCount() >= menuTick
                    && (!menu.tiles().equals(display.tiles()) || menu.disabled() != display.disabled())) {
                // While open, throttle full snapshots and tolerate one in-flight revision.
                priorMenu = menu;
                menu = display;
                menuTick = level.getServer().getTickCount() + 15;
                SpeedWire.send(player, display, false);
            } else if (changed) SpeedWire.send(player, display.summary(sameItems), false);
        }

        private Step asStep(Hint hint) {
            var step = Step.of(hint);
            return hint.pos() == null ? step : step.withEntity(entityIds.getOrDefault(hint.pos(), 0));
        }

        private @Nullable Hint search(Goal goal) {
            var stored = PackedSteps.objective(goal, carried);
            if (stored != null) return stored;
            return planner.search(goal);
        }

        private boolean setDisabled(int slot, boolean muted) {
            if (options.restricted() || slot < 1 || slot > 25
                    || board.goals().stream().noneMatch(g -> g.slot() == slot)) return false;
            int bit = 1 << (slot - 1);
            int mask = muted ? disabled() | bit : disabled() & ~bit;
            DISABLED.put(board.team(), mask);
            if (muted && FOCUS.getOrDefault(board.team(), Focus.AUTO).slot() == slot) FOCUS.remove(board.team());
            for (var other : ACTIVE.values()) {
                if (!other.board.team().equals(board.team())) continue;
                other.forget();
                other.menuTick = 0;
            }
            return true;
        }

        private void open(ServerPlayer player) {
            if (options.restricted()) return;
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
            if (options.restricted() || skipped(slot)) return false;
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
            // An explicit recipe changes the supplies even when the goal is
            // unchanged. Do not pair its new HUD step with the previous list.
            if (option != -1 || before.action() != null || !before.child().isEmpty() || before.slot() != slot) forget();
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
        if (request.option() == SpeedWire.Pick.TOGGLE && request.slot() > 0) {
            if (shown.disabled(request.slot()) != s.skipped(request.slot())) return;
            if (s.setDisabled(request.slot(), !s.skipped(request.slot()))) s.refresh = 0;
            return;
        }
        s.menu = s.priorMenu = Frame.EMPTY;
        s.select(player, request.slot(), request.option(), shown);
    }

    private static @Nullable Session session(ServerPlayer player) {
        if (!hasBingo || !GameplayManager.get().config().speedrun || GameplayManager.get().config().speedrunOptions.restricted() || !TeamAdvancementSync.canEarnTask(player)) return null;
        Session s = ACTIVE.get(player.getUUID());
        if (s == null || s.runner != player || s.level != player.level()) return null;
        Board current = SpeedrunCard.read(player);
        return current != null && s.board.team().equals(current.team()) && s.board.card().equals(current.card()) ? s : null;
    }

    public static void registerTasks(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(tasks("speedrun"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> tasks(String name) {
        return Commands.literal(name)
                .executes(ctx -> request(ctx.getSource(), -1))
                .then(muteCommand("disable", true))
                .then(muteCommand("enable", false))
                .then(Commands.literal("tasks").executes(ctx -> request(ctx.getSource(), -1)))
                .then(Commands.literal("auto").executes(ctx -> request(ctx.getSource(), 0)))
                .then(Commands.literal("select").then(Commands.argument("slot", IntegerArgumentType.integer(1, 25))
                        .executes(ctx -> request(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "slot")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> muteCommand(String name, boolean muted) {
        return Commands.literal(name).then(Commands.argument("slot", IntegerArgumentType.integer(1, 25))
                .executes(ctx -> {
                    var source = ctx.getSource();
                    var s = session(source.getPlayerOrException());
                    int slot = IntegerArgumentType.getInteger(ctx, "slot");
                    if (s == null || !s.setDisabled(slot, muted)) {
                        source.sendFailure(Component.literal("请在允许选择任务的对局中指定未完成格"));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.literal("已" + (muted ? "停用" : "恢复") + "第 " + slot + " 格推荐"), false);
                    return 1;
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> setting(String key) {
        return Commands.literal(key)
                .then(Commands.literal("on").executes(c -> configure(c.getSource(), key, true)))
                .then(Commands.literal("off").executes(c -> configure(c.getSource(), key, false)));
    }

    static SpeedrunOptions withOption(SpeedrunOptions s, String key, boolean value) {
        return switch (key) {
            case "solo" -> new SpeedrunOptions(value, s.restricted());
            case "restricted" -> new SpeedrunOptions(s.soloOnly(), value);
            default -> throw new IllegalArgumentException(key);
        };
    }

    private static int configure(CommandSourceStack source, String key, boolean value) {
        var manager = GameplayManager.get();
        if (!manager.setSpeedrunOptions(withOption(manager.config().speedrunOptions, key, value))) {
            source.sendFailure(Component.literal("无法保存速通设置"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("速通 " + key + (value ? " 已启用" : " 已关闭")), false);
        return 1;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return tasks("speedrun")
                .then(setting("solo")).then(setting("restricted"))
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
                    ? "服务器未开启速通模式" : GameplayManager.get().config().speedrunOptions.restricted()
                    ? "受限模式仅显示当前推荐" : !ready ? "正在整理配方，请稍后再试" : "仅进行中且卡面公开的 Bingo 接力者可选择任务"));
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
        msg.append(" ").append(GameplayManager.get().config().speedrunOptions);
        for (var s : ACTIVE.values()) {
            Step step = s.display.current();
            if (step != null) msg.append(" | ").append(s.board.team()).append(" #").append(step.slot())
                    .append(" ").append(step.action()).append(" ").append(step.subject()).append(" -> ")
                    .append(step.product()).append(" x").append(step.count()).append(" pinned=").append(s.display.focus())
                    .append(" upgrades=").append(prefersUpgrades(s.runner))
                    .append(" collectFirst=").append(collectFirst(s.runner))
                    .append(" fullCraft=").append(fullCraft(s.runner));
        }
        return msg.toString();
    }
}
