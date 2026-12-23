package net.jhjack.gameplay.bingo;

import java.util.UUID;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.BingoEvents;
import me.jfenn.bingo.api.IBingoApi;
import me.jfenn.bingo.api.data.IBingoTeam;
import me.jfenn.bingo.api.state.GameState;
import me.jfenn.bingo.platform.player.PlayerProfile;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.jhjack.gameplay.relay.RelayBridge;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Authoritative team progress for the current game. On handoff, actual criteria and not just
 * completed objectives have to survive. Backfill only the criteria a team earned this game.
 * All hooks run on the server thread. No polling, registry scans or world access on tick.
 */
public final class TeamAdvancementSync {
    private static final TeamAdvancementLedger LEDGER = new TeamAdvancementLedger();
    private static boolean freshGame;

    private TeamAdvancementSync() {}

    public static void init() {
        // A catalog without this goal should incur no per-death structure checks.
        if (BingoDistribution.includesGoal(AncientCityGoal.ID)) {
            ServerLivingEntityEvents.AFTER_DEATH.register(AncientCityGoal::afterDeath);
        }
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (playing(BingoApi.getINSTANCE())) StructureDiscovery.tick(server);
        });
        BingoEvents.GAME_STARTING.register(ignored -> startGame());
        // Relay's watchdog may force PLAYING directly if an automated start never left PREGAME.
        BingoEvents.STATE_CHANGED.register(event -> {
            if (!freshGame && GameState.PREGAME.equals(event.from) && GameState.PLAYING.equals(event.to)) {
                startGame();
            }
        });
        BingoEvents.GAME_RESET.register(ignored -> reset());
        BingoEvents.CLOSE.register(ignored -> reset());
        BingoEvents.TEAM_CHANGED.register(event -> {
            IBingoApi api = BingoApi.getINSTANCE();
            if (api == null || !freshGame) return;
            ServerPlayer player = api.getServer().getPlayerList().getPlayer(event.getPlayer());
            if (player != null) restore(player);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> restore(handler.player));
    }

    private static void reset() {
        freshGame = false;
        LEDGER.clear();
        TeamKillProgress.reset();
    }

    private static void startGame() {
        reset();
        IBingoApi api = BingoApi.getINSTANCE();
        if (api == null) return;
        freshGame = true;
        MinecraftServer server = api.getServer();
        for (AdvancementHolder holder : server.getAdvancements().getAllAdvancements()) {
            if (!isTask(holder)) continue;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                clearTask(player, holder);
            }
        }
    }

    private static void clearTask(ServerPlayer player, AdvancementHolder holder) {
        var tracker = player.getAdvancements();
        var progress = tracker.getOrStartProgress(holder);
        if (!progress.hasProgress()) return;
        // revoke() restores the vanilla trigger listeners needed for another game.
        for (String criterion : progress.getCompletedCriteria()) {
            tracker.revoke(holder, criterion);
        }
    }

    public static boolean isTask(AdvancementHolder holder) {
        return TeamAdvancementLedger.isTask(holder.id());
    }

    private static boolean inRelayBingo() {
        return RelayBridge.isAvailable() && RelayBridge.isBingo() && RelayBridge.isRunning();
    }

    public static boolean canAnnounce(ServerPlayer player) {
        return !inRelayBingo() || (!player.isSpectator() && RelayBridge.isActiveBingoRunner(player));
    }

    private static boolean playing(IBingoApi api) {
        return api != null && api.getGame() != null && GameState.PLAYING.equals(api.getGame().getState());
    }

    /** Block stale lobby, spectator and starting-kit triggers even when the private display is hidden. */
    public static boolean canEarnTask(ServerPlayer player) {
        IBingoApi api = BingoApi.getINSTANCE();
        return !player.isSpectator() && playing(api) && canAnnounce(player)
                && teamOf(api, player.getUUID()) != null;
    }

    /** Server-side events for which a plain data-pack trigger would also accept false positives. */
    public static void event(ServerPlayer player, String key) {
        if (!canEarnTask(player)) return;
        var id = Identifier.fromNamespaceAndPath("infinity_bingo", "bac/" + key);
        var holder = player.level().getServer().getAdvancements().get(id);
        if (holder != null && holder.value().criteria().containsKey("event")) {
            player.getAdvancements().award(holder, "event");
        }
    }

    static IBingoTeam teamOf(IBingoApi api, UUID player) {
        for (IBingoTeam team : api.getTeams()) {
            if (team.getPlayers().contains(player)) return team;
        }
        return null;
    }

    /** Direct YAMB games share private goals too. Only Relay shares normal display advancements. */
    public static void earned(ServerPlayer source, AdvancementHolder holder, String criterion) {
        if (!isTask(holder) && (holder.value().display().isEmpty() || !inRelayBingo())) return;
        IBingoApi api = BingoApi.getINSTANCE();
        if (!playing(api) || source.isSpectator() || !canAnnounce(source)) return;
        IBingoTeam team = teamOf(api, source.getUUID());
        if (team == null) return;
        if (source.getAdvancements().getOrStartProgress(holder).isDone()) {
            LEDGER.completed(team.getId(), holder.id(), source.getUUID(), source.getGameProfile().name());
        }
        if (!LEDGER.record(team.getId(), holder.id(), criterion)) return;
        for (UUID member : team.getPlayers()) {
            if (member.equals(source.getUUID())) continue;
            ServerPlayer target = api.getServer().getPlayerList().getPlayer(member);
            if (target != null) copy(target, holder, criterion);
        }
    }

    /** All mirrors can be complete on the same tick. Name the player who completed it before the copy. */
    public static PlayerProfile scoringPlayer(String team, String advancement, PlayerProfile fallback) {
        Identifier id = Identifier.tryParse(advancement);
        if (id == null) return fallback;
        var earner = LEDGER.earner(team, id);
        if (earner != null) return new PlayerProfile(earner.player(), earner.name());
        // YAMB supports a team-only message for a completion restored without a known runner.
        return inRelayBingo() && TeamAdvancementLedger.isTask(id) ? null : fallback;
    }

    /**
     * On a team switch discard only the player's private mirrors, never the old team's ledger.
     * The initial JOIN may precede YAMB team assignment, in which case TEAM_CHANGED follows.
     */
    private static void restore(ServerPlayer player) {
        IBingoApi api = BingoApi.getINSTANCE();
        if (api == null || !freshGame) return;
        var manager = api.getServer().getAdvancements();
        for (AdvancementHolder holder : manager.getAllAdvancements()) {
            if (isTask(holder)) clearTask(player, holder);
        }
        IBingoTeam team = teamOf(api, player.getUUID());
        if (team == null) return;
        LEDGER.replay(team.getId(), (id, criterion) -> {
            AdvancementHolder holder = manager.get(id);
            if (holder != null && holder.value().criteria().containsKey(criterion)) {
                copy(player, holder, criterion);
            }
        });
    }

    private static void copy(ServerPlayer target, AdvancementHolder holder, String criterion) {
        if (target.getAdvancements() instanceof TeamAdvancementAccess access) {
            access.gameplay$mirrorCriterion(holder, criterion);
        }
    }
}
