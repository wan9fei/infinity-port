package net.jhjack.gameplay.guardian;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.gameplay.GameplayConfig;
import org.junit.jupiter.api.Test;

/**
 * {@link GuardianKeeper} 的纯逻辑单测（不加载 Minecraft 类）。
 *
 * <p>覆盖「是否取消远古守卫者挖掘疲劳」的完整真值表：
 * <pre>
 * 拦截 ⇔ 配置开启 ∧ 效果是挖掘疲劳 ∧ 来源是远古守卫者 ∧ (不限制对局 ∨ 当前在游戏内)
 * </pre>
 * 以及配置段缺失（{@code null}）时的默认值回退、默认配置值、状态摘要文本。
 */
class GuardianKeeperTest {

    /**
     * 完整真值表：5 个输入布尔共 32 种组合，逐一断言与语义公式一致。
     *
     * <p>同时覆盖这些反例：{@code /effect} 命令（source 不是远古守卫者）、其它实体施加的挖掘疲劳、
     * 远古守卫者施加其它效果、配置关闭、onlyDuringGame 但不在对局中。
     */
    @Test
    void truthTableMatchesSemantics() {
        for (int mask = 0; mask < 32; mask++) {
            boolean enabled = (mask & 0b10000) != 0;
            boolean onlyDuringGame = (mask & 0b01000) != 0;
            boolean inGame = (mask & 0b00100) != 0;
            boolean miningFatigue = (mask & 0b00010) != 0;
            boolean elderSource = (mask & 0b00001) != 0;
            boolean expected = enabled
                    && miningFatigue
                    && elderSource
                    && (!onlyDuringGame || inGame);
            boolean actual = GuardianKeeper.shouldSuppress(
                    enabled, onlyDuringGame, inGame, miningFatigue, elderSource);
            assertEquals(expected, actual, "mask=" + Integer.toBinaryString(mask)
                    + " enabled=" + enabled
                    + " onlyDuringGame=" + onlyDuringGame
                    + " inGame=" + inGame
                    + " miningFatigue=" + miningFatigue
                    + " elderSource=" + elderSource);
        }
    }

    /** 默认配置（开、全程生效）：远古守卫者的挖掘疲劳被拦，不管是否在游戏内。 */
    @Test
    void defaultBehaviorSuppressesElderGuardianMiningFatigue() {
        assertTrue(GuardianKeeper.shouldSuppress(true, false, false, true, true));
        assertTrue(GuardianKeeper.shouldSuppress(true, false, true, true, true));
    }

    /** 配置关闭：完全放行，不改变原版行为。 */
    @Test
    void disabledNeverSuppresses() {
        for (boolean onlyDuringGame : new boolean[] {false, true}) {
            for (boolean inGame : new boolean[] {false, true}) {
                for (boolean miningFatigue : new boolean[] {false, true}) {
                    for (boolean elderSource : new boolean[] {false, true}) {
                        assertFalse(GuardianKeeper.shouldSuppress(
                                false, onlyDuringGame, inGame, miningFatigue, elderSource));
                    }
                }
            }
        }
    }

    /** 其它来源的挖掘疲劳（命令 /effect、药水、其它实体）不受影响。 */
    @Test
    void otherSourcesOfMiningFatigueAreNotSuppressed() {
        assertFalse(GuardianKeeper.shouldSuppress(true, false, true, true, false),
                "source 不是远古守卫者（如 /effect give）必须放行");
        assertFalse(GuardianKeeper.shouldSuppress(true, false, false, true, false));
    }

    /** 远古守卫者来源的其它效果不受影响（只拦挖掘疲劳）。 */
    @Test
    void otherEffectsFromElderGuardianAreNotSuppressed() {
        assertFalse(GuardianKeeper.shouldSuppress(true, false, true, false, true));
        assertFalse(GuardianKeeper.shouldSuppress(true, false, false, false, true));
    }

    /** onlyDuringGame=true 时：对局内拦，对局外（大厅/等待/赛后）不拦。 */
    @Test
    void onlyDuringGameRequiresActiveGame() {
        assertTrue(GuardianKeeper.shouldSuppress(true, true, true, true, true),
                "对局进行中应拦截");
        assertFalse(GuardianKeeper.shouldSuppress(true, true, false, true, true),
                "未开局（大厅/等待）不应拦截");
    }

    /**
     * {@link GuardianKeeper#shouldSuppressNow} 的快速拒绝路径：两个 MC 侧条件任一不成立时
     * 直接返回 false（既不读配置也不查对局状态）。
     */
    @Test
    void runtimeEntryFastRejectsNonGuardianOrNonFatigue() {
        assertFalse(GuardianKeeper.shouldSuppressNow(false, false));
        assertFalse(GuardianKeeper.shouldSuppressNow(false, true));
        assertFalse(GuardianKeeper.shouldSuppressNow(true, false));
    }

    /** 配置段缺失（手写 JSON 里 {@code "elderGuardian": null}）时回退默认：开 + 全程生效。 */
    @Test
    void missingConfigSectionFallsBackToDefaults() {
        assertEquals(GuardianKeeper.Settings.DEFAULT, GuardianKeeper.settingsOf(null));
        GuardianKeeper.Settings defaults = GuardianKeeper.settingsOf(null);
        assertTrue(defaults.disableMiningFatigue(), "缺段时默认开启");
        assertFalse(defaults.onlyDuringGame(), "缺段时默认全程生效");
    }

    /** {@code GameplayConfig} 预置的默认值必须是「默认开启、onlyDuringGame=false」。 */
    @Test
    void gameplayConfigDefaultsAreExpected() {
        GameplayConfig config = new GameplayConfig();
        assertTrue(config.elderGuardian.disableMiningFatigue, "默认禁用挖掘疲劳");
        assertFalse(config.elderGuardian.onlyDuringGame, "默认不限制只在游戏内生效");
        assertEquals(GuardianKeeper.Settings.DEFAULT, GuardianKeeper.settingsOf(config.elderGuardian));
    }

    /** 配置段字段如实映射到 {@link GuardianKeeper.Settings}。 */
    @Test
    void settingsReflectConfigSection() {
        GameplayConfig.ElderGuardian section = new GameplayConfig.ElderGuardian();
        section.disableMiningFatigue = false;
        section.onlyDuringGame = true;
        GuardianKeeper.Settings settings = GuardianKeeper.settingsOf(section);
        assertFalse(settings.disableMiningFatigue());
        assertTrue(settings.onlyDuringGame());

        section.disableMiningFatigue = true;
        section.onlyDuringGame = false;
        assertEquals(GuardianKeeper.Settings.DEFAULT, GuardianKeeper.settingsOf(section));
    }

    /** 状态摘要文本包含两个开关，便于线上日志核对；关闭时要标明「关闭」。 */
    @Test
    void describeSettingsIsReadable() {
        assertEquals("disableMiningFatigue=true, onlyDuringGame=false",
                GuardianKeeper.describeSettings(GuardianKeeper.Settings.DEFAULT));
        String off = GuardianKeeper.describeSettings(new GuardianKeeper.Settings(false, true));
        assertTrue(off.contains("disableMiningFatigue=false"));
        assertTrue(off.contains("onlyDuringGame=true"));
        assertTrue(off.contains("关闭"));
        assertEquals("disableMiningFatigue=true, onlyDuringGame=false",
                GuardianKeeper.describeSettings(null), "null 摘要回退默认值");
    }
}
