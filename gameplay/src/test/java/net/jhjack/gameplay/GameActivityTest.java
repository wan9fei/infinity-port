package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.gameplay.game.GameActivity;
import org.junit.jupiter.api.Test;

/**
 * {@link GameActivity} 的纯函数单测（不加载 Minecraft/relay/Bingo 类）。
 *
 * <p>覆盖「游戏内」判定：relay 的 COUNTDOWN/RUNNING/PAUSED/WAITING 与 Bingo 的
 * starting/preloading/loading/countdown/playing 算游戏内；IDLE/FINISHED/pregame/postgame/null 不算。
 */
class GameActivityTest {

    @Test
    void relayPhases() {
        assertTrue(GameActivity.isActiveRelayPhase("COUNTDOWN"));
        assertTrue(GameActivity.isActiveRelayPhase("RUNNING"));
        assertTrue(GameActivity.isActiveRelayPhase("PAUSED"));
        assertTrue(GameActivity.isActiveRelayPhase("WAITING"));
        assertFalse(GameActivity.isActiveRelayPhase("IDLE"));
        assertFalse(GameActivity.isActiveRelayPhase("FINISHED"));
        assertFalse(GameActivity.isActiveRelayPhase(null));
        assertFalse(GameActivity.isActiveRelayPhase(""));
    }

    @Test
    void bingoStates() {
        assertTrue(GameActivity.isActiveBingoState("starting"));
        assertTrue(GameActivity.isActiveBingoState("preloading"));
        assertTrue(GameActivity.isActiveBingoState("loading"));
        assertTrue(GameActivity.isActiveBingoState("countdown"));
        assertTrue(GameActivity.isActiveBingoState("playing"));
        assertFalse(GameActivity.isActiveBingoState("pregame"));
        assertFalse(GameActivity.isActiveBingoState("postgame"));
        assertFalse(GameActivity.isActiveBingoState(null));
    }

    @Test
    void configDefaultIsOnlyDuringGame() {
        GameplayConfig config = new GameplayConfig();
        assertTrue(config.deathProtection.onlyDuringGame, "默认只在游戏内保底");
    }

    @Test
    void guardClampStillWorksAtFloor() {
        // 未游戏内时由 guard 直接放行，这里的纯函数只覆盖收口算术（与 0.9.5 行为一致）。
        assertTrue(NonEntityDamageGuardTest.clampStillProtects());
    }
}
