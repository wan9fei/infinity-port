package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link NonEntityDamageGuard} 的纯逻辑单测（不加载 Minecraft 类，0.9.33）。
 *
 * <p>覆盖：
 *
 * <ul>
 *   <li>护甲减伤镜像（{@code CombatRules#getDamageAfterAbsorb}）：无甲/全甲/小伤害/大伤害/坚韧/BYPASSES_ARMOR；</li>
 *   <li>抗性与保护附魔减伤镜像（{@code getDamageAfterMagicAbsorb}）：各等级、保护值、两者组合、
 *       BYPASSES_EFFECTS / BYPASSES_RESISTANCE / BYPASSES_ENCHANTMENTS；</li>
 *   <li>吸收：有效伤害扣吸收后剩多少会扣 Health；</li>
 *   <li>保底线决策：已到保底线 / 有效伤害安全 / 会跌破保底线 三分支与边界值；</li>
 *   <li>旧语义回归：{@code clampedDamage} 收口算术、NaN/无穷、配置关闭。</li>
 * </ul>
 */
class NonEntityDamageGuardTest {

    /** 保底线 = 半颗心。 */
    private static final float FLOOR = 1.0F;
    private static final float DELTA = 1.0E-3F;

    /** 无任何减伤的快照（护甲 0、无抗性、无保护、无吸收、无 BYPASSES）。 */
    private static NonEntityDamageGuard.Mitigation plain() {
        return new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, -1, 0.0F, 0.0F,
                false, false, false, false);
    }

    /** 全钻石护甲（20 甲 / 8 坚韧）+ 保护 IV 全套（16 点）+ 抗性提升 I。 */
    private static NonEntityDamageGuard.Mitigation protectionIvResistanceI() {
        return new NonEntityDamageGuard.Mitigation(20.0F, 8.0F, 0, 16.0F, 0.0F,
                false, false, false, false);
    }

    /** 只有钻石胸甲（8 甲 / 2 坚韧）+ 保护 IV（4 点）+ 抗性提升 I。 */
    private static NonEntityDamageGuard.Mitigation chestProtectionIvResistanceI() {
        return new NonEntityDamageGuard.Mitigation(8.0F, 2.0F, 0, 4.0F, 0.0F,
                false, false, false, false);
    }

    private static NonEntityDamageGuard.Mitigation withAbsorption(NonEntityDamageGuard.Mitigation base,
                                                                   float absorption) {
        return new NonEntityDamageGuard.Mitigation(base.armorValue, base.armorToughness,
                base.resistanceAmplifier, base.protectionPoints, absorption,
                base.bypassesArmor, base.bypassesEffects, base.bypassesResistance, base.bypassesEnchantments);
    }

    // ===================== 旧语义回归：收口算术 =====================

    @Test
    void lethalDamageIsClampedToFloor() {
        // 20 血吃 30 点虚空伤害 → 只掉到 1.0
        assertEquals(19.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, 30.0F));
    }

    @Test
    void smallDamageIsUnchanged() {
        assertEquals(3.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, 3.0F));
    }

    @Test
    void damageExactlyToFloorIsClamped() {
        assertEquals(19.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, 19.0F));
    }

    @Test
    void atFloorIsNotProtected() {
        assertEquals(-1.0F, NonEntityDamageGuard.clampedDamage(FLOOR, FLOOR, 5.0F),
                "已经半颗心时再受伤不保底");
        assertEquals(-1.0F, NonEntityDamageGuard.clampedDamage(0.5F, FLOOR, 5.0F));
    }

    @Test
    void zeroOrNegativeDamageIsNoop() {
        assertEquals(0.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, 0.0F));
        assertEquals(0.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, -3.0F));
    }

    @Test
    void nonFiniteDamageIsTreatedAsHuge() {
        // NaN / 无穷不能原样喂给 hurtServer，按「极大伤害」收口。
        assertEquals(19.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, Float.NaN));
        assertEquals(19.0F, NonEntityDamageGuard.clampedDamage(20.0F, FLOOR, Float.POSITIVE_INFINITY));
        assertEquals(1.5F, NonEntityDamageGuard.clampedDamage(2.0F, 0.5F, 10.0F));
    }

    // ===================== 护甲减伤镜像 =====================

    @Test
    void noArmorLeavesDamageUnchanged() {
        assertEquals(10.0F, NonEntityDamageGuard.damageAfterArmor(10.0F, 0.0F, 0.0F, false), DELTA);
    }

    @Test
    void fullDiamondArmorSmallHitAbsorbsAbout79Percent() {
        // 10 点伤害：坚韧 8 → toughness=4，realArmor=clamp(20-2.5,4,20)=17.5 → 10*(1-0.7)=3.0
        assertEquals(3.0F, NonEntityDamageGuard.damageAfterArmor(10.0F, 20.0F, 8.0F, false), DELTA);
        // 1 点伤害：realArmor=clamp(20-0.25,4,20)=19.75 → 1*(1-0.79)=0.21
        assertEquals(0.21F, NonEntityDamageGuard.damageAfterArmor(1.0F, 20.0F, 8.0F, false), DELTA);
    }

    @Test
    void hugeHitReducesArmorEffectivenessToMinimumRatio() {
        // 100 点伤害：realArmor=clamp(20-25, 20*0.2=4, 20)=4（MIN_ARMOR_RATIO）→ 100*(1-0.16)=84
        assertEquals(84.0F, NonEntityDamageGuard.damageAfterArmor(100.0F, 20.0F, 8.0F, false), DELTA);
        // 单胸甲（8 甲 / 2 坚韧）：toughness=2.5，realArmor=clamp(8-40, 1.6, 20)=1.6 → 100*0.936=93.6
        assertEquals(93.6F, NonEntityDamageGuard.damageAfterArmor(100.0F, 8.0F, 2.0F, false), DELTA);
    }

    @Test
    void bypassesArmorSkipsArmor() {
        assertEquals(100.0F, NonEntityDamageGuard.damageAfterArmor(100.0F, 20.0F, 8.0F, true), DELTA);
        assertEquals(0.0F, NonEntityDamageGuard.damageAfterArmor(0.0F, 20.0F, 8.0F, false), DELTA);
    }

    // ===================== 抗性 / 保护附魔减伤镜像 =====================

    @Test
    void noResistanceNoProtectionLeavesDamageUnchanged() {
        assertEquals(10.0F, NonEntityDamageGuard.damageAfterMagic(10.0F, plain()), DELTA);
    }

    @Test
    void resistanceLevelsUseVanillaFormula() {
        // 抗性 I（amplifier 0）：(25-5)/25 = 0.8 → 10 → 8
        assertEquals(8.0F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 0, 0.0F, 0.0F, false, false, false, false)), DELTA);
        // 抗性 II（amplifier 1）：(25-10)/25 = 0.6 → 6
        assertEquals(6.0F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 1, 0.0F, 0.0F, false, false, false, false)), DELTA);
        // 抗性 IV（amplifier 3）：(25-20)/25 = 0.2 → 2
        assertEquals(2.0F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 3, 0.0F, 0.0F, false, false, false, false)), DELTA);
    }

    @Test
    void protectionPointsCapAt20() {
        // 保护 16 点：1-16/25=0.36 → 3.6
        assertEquals(3.6F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, -1, 16.0F, 0.0F, false, false, false, false)), DELTA);
        // 保护 20 点（上限）：1-20/25=0.2 → 2
        assertEquals(2.0F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, -1, 20.0F, 0.0F, false, false, false, false)), DELTA);
        // 超过 20 按 20 处理
        assertEquals(2.0F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, -1, 30.0F, 0.0F, false, false, false, false)), DELTA);
    }

    @Test
    void resistanceAndProtectionCombineMultiplicatively() {
        // 抗性 I 10→8，再保护 16 点 8→2.88
        assertEquals(2.88F, NonEntityDamageGuard.damageAfterMagic(10.0F,
                new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 0, 16.0F, 0.0F, false, false, false, false)), DELTA);
    }

    @Test
    void bypassesEffectsSkipsResistanceAndProtection() {
        NonEntityDamageGuard.Mitigation m = new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 0, 16.0F, 0.0F,
                false, true, false, false);
        assertEquals(10.0F, NonEntityDamageGuard.damageAfterMagic(10.0F, m), DELTA);
    }

    @Test
    void bypassesResistanceKeepsProtection() {
        NonEntityDamageGuard.Mitigation m = new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 0, 16.0F, 0.0F,
                false, false, true, false);
        assertEquals(3.6F, NonEntityDamageGuard.damageAfterMagic(10.0F, m), DELTA);
    }

    @Test
    void bypassesEnchantmentsKeepsResistance() {
        NonEntityDamageGuard.Mitigation m = new NonEntityDamageGuard.Mitigation(0.0F, 0.0F, 0, 16.0F, 0.0F,
                false, false, false, true);
        assertEquals(8.0F, NonEntityDamageGuard.damageAfterMagic(10.0F, m), DELTA);
    }

    // ===================== 有效伤害复合（含吸收） =====================

    @Test
    void effectiveDamageAppliesResistanceProtectionThenAbsorption() {
        // 10 原始 → 抗性 I 8 → 保护 16 点 2.88 → 吸收 1.0 后扣血 1.88
        NonEntityDamageGuard.Mitigation m = withAbsorption(new NonEntityDamageGuard.Mitigation(
                0.0F, 0.0F, 0, 16.0F, 0.0F, false, false, false, false), 1.0F);
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(10.0F, m);
        assertEquals(10.0F, eff.afterArmor(), DELTA, "输入即护甲后伤害");
        assertEquals(2.88F, eff.afterMagic(), DELTA);
        assertEquals(1.88F, eff.healthDamage(), DELTA);
    }

    @Test
    void absorptionCanFullyAbsorbHit() {
        NonEntityDamageGuard.Mitigation m = withAbsorption(new NonEntityDamageGuard.Mitigation(
                0.0F, 0.0F, 0, 16.0F, 1.0F, false, false, false, false), 100.0F);
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(10.0F, m);
        assertEquals(0.0F, eff.healthDamage(), DELTA, "吸收足够时不会扣血");
        assertEquals(NonEntityDamageGuard.FloorDecision.SAFE,
                NonEntityDamageGuard.decideFloor(2.0F, FLOOR, eff.healthDamage()));
    }

    @Test
    void effectiveDamageOfProtectionIvResistanceILethalHit() {
        // 100 原始：护甲 84（全甲大伤害生效比例降到 20%）→ 抗性 I 67.2 → 保护 IV 24.192
        NonEntityDamageGuard.Mitigation m = protectionIvResistanceI();
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(84.0F, m);
        assertEquals(84.0F, eff.afterArmor(), DELTA);
        assertEquals(24.192F, eff.afterMagic(), DELTA);
        assertEquals(24.192F, eff.healthDamage(), DELTA);
    }

    @Test
    void effectiveDamageOfChestOnlyProtectionIvResistanceILethalHit() {
        // 100 原始：单胸甲 93.6 → 抗性 I 74.88 → 保护 IV 62.8992
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(93.6F,
                chestProtectionIvResistanceI());
        assertEquals(62.8992F, eff.afterMagic(), DELTA);
    }

    // ===================== 保底线决策 =====================

    @Test
    void atOrBelowFloorAlwaysLetsVanillaHandle() {
        assertEquals(NonEntityDamageGuard.FloorDecision.AT_FLOOR,
                NonEntityDamageGuard.decideFloor(1.0F, FLOOR, 100.0F), "已经半颗心：正常死亡");
        assertEquals(NonEntityDamageGuard.FloorDecision.AT_FLOOR,
                NonEntityDamageGuard.decideFloor(0.5F, FLOOR, 100.0F));
    }

    @Test
    void safeWhenEffectiveDamageCannotBreakFloor() {
        assertEquals(NonEntityDamageGuard.FloorDecision.SAFE,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, 19.0F), "正好打到保底线：仍放行原版");
        assertEquals(NonEntityDamageGuard.FloorDecision.SAFE,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, 0.0605F));
        assertEquals(NonEntityDamageGuard.FloorDecision.PROTECT,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, 19.0001F), "越过保底线即拦截");
    }

    @Test
    void protectionIvResistanceIAtTwoHealthMustProtect() {
        // 用户报告场景：保护 IV 全套 + 抗性 I，2 血吃 100 点摔落/熔岩：
        // 有效伤害 24.192 > 2-1=1 → 必须拦截并校准到 1.0。
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(
                84.0F, protectionIvResistanceI());
        assertEquals(NonEntityDamageGuard.FloorDecision.PROTECT,
                NonEntityDamageGuard.decideFloor(2.0F, FLOOR, eff.healthDamage()));
        // 同一份伤害在 20 血时也致命（24.192 > 19）→ 仍须保底到 1.0。
        assertEquals(NonEntityDamageGuard.FloorDecision.PROTECT,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, eff.healthDamage()));
    }

    @Test
    void noProtectionControlStillProtectsLethalHit() {
        // 无保护/抗性对照组：2 血吃 100 → 100 > 1 → 拦截；20 血吃 100 → 100 > 19 → 拦截。
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(100.0F, plain());
        assertEquals(NonEntityDamageGuard.FloorDecision.PROTECT,
                NonEntityDamageGuard.decideFloor(2.0F, FLOOR, eff.healthDamage()));
        assertEquals(NonEntityDamageGuard.FloorDecision.PROTECT,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, eff.healthDamage()));
    }

    @Test
    void noProtectionSmallHitIsNotProtected() {
        // 无保护旧行为回归：20 血吃 3 点摔落不会被拦截（旧实现会取消重发但结果相同）。
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(3.0F, plain());
        assertEquals(NonEntityDamageGuard.FloorDecision.SAFE,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, eff.healthDamage()));
    }

    @Test
    void protectionIvSmallHitOnHighHealthIsNotProtected() {
        // 20 血 + 保护 IV 全套 + 抗性 I，摔落 10 点：护甲后 3.0 → 抗性 2.4 → 保护 0.864，
        // 远小于 20-1=19 → 不跌破保底线，放行原版（避免取消重发的二次减伤）。
        NonEntityDamageGuard.EffectiveDamage eff = NonEntityDamageGuard.effectiveDamage(3.0F,
                protectionIvResistanceI());
        assertEquals(0.864F, eff.healthDamage(), DELTA);
        assertEquals(NonEntityDamageGuard.FloorDecision.SAFE,
                NonEntityDamageGuard.decideFloor(20.0F, FLOOR, eff.healthDamage()));
    }

    // ===================== 配置/状态回归 =====================

    @Test
    void protectionDisabledByConfig() {
        GameplayConfig config = new GameplayConfig();
        config.deathProtection.enabled = false;
        assertFalse(NonEntityDamageGuard.status(config).contains("开启"));
        config.deathProtection.enabled = true;
        assertEquals(1.0, config.deathProtection.healthFloor, 1e-9);
        assertTrue(NonEntityDamageGuard.status(config).contains("按减伤后有效伤害判定"));
    }

    /** 给 {@code GameActivityTest} 复用：收口算术 + 有效伤害判定仍保证「最多掉到半颗心」。 */
    static boolean clampStillProtects() {
        return NonEntityDamageGuard.clampedDamage(20.0F, 1.0F, 100.0F) == 19.0F
                && NonEntityDamageGuard.clampedDamage(1.0F, 1.0F, 5.0F) == -1.0F
                && NonEntityDamageGuard.decideFloor(2.0F, 1.0F,
                        NonEntityDamageGuard.effectiveDamage(84.0F, protectionIvResistanceI()).healthDamage())
                        == NonEntityDamageGuard.FloorDecision.PROTECT
                && NonEntityDamageGuard.decideFloor(1.0F, 1.0F, 0.0F)
                        == NonEntityDamageGuard.FloorDecision.AT_FLOOR;
    }
}
