package net.jhjack.gameplay.speedrun;

import java.util.UUID;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.data.IBingoTeam;
import me.jfenn.bingo.api.state.GameState;
import net.jhjack.gameplay.relay.RelayBridge;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/** Read-only guide source for a waiting Relay teammate. Never grants a session or control of the runner. */
final class RelayView {
    private RelayView() {}

    static @Nullable ServerPlayer runner(ServerPlayer watcher) {
        if (!watcher.isSpectator() || !watcher.isAlive() || watcher.hasDisconnected()
                || !RelayBridge.isAvailable()) return null;
        ServerPlayer runner = RelayBridge.bingoRunnerFor(watcher);
        if (runner == null || runner.level() != watcher.level() || runner.isSpectator()
                || !runner.isAlive() || runner.hasDisconnected()) return null;
        var api = BingoApi.getINSTANCE();
        if (api == null || api.getServer() != watcher.level().getServer()
                || api.getGame() == null || !GameState.PLAYING.equals(api.getGame().getState())) return null;
        return teammates(api.getTeams(), watcher.getUUID(), runner.getUUID()) ? runner : null;
    }

    // Relay's queue and Bingo's live roster can briefly disagree during a team change.
    static boolean teammates(Iterable<IBingoTeam> teams, UUID watcher, UUID runner) {
        if (watcher.equals(runner)) return false;
        for (var team : teams) {
            var members = team.getPlayers();
            boolean watching = members.contains(watcher);
            boolean playing = members.contains(runner);
            if (watching || playing) return watching && playing;
        }
        return false;
    }
}
