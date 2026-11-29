package net.jhjack.gameplay;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.jhjack.gameplay.game.GameActivity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 非生物伤害免死（0.9.5；0.9.33 修复保护/抗性下卡血）。
 *
 * <h2>规则</h2>
 *
 * <p>玩家受到<b>非生物</b>伤害（伤害源没有活着的攻击者，例如虚空、摔落、窒息、火焰/熔岩、溺水、挤压…）
 * 时，如果当前生命值高于保底线（默认 {@code 1.0} = 半颗心），则这一次伤害最多把生命值压到保底线，
 * <b>不会致死</b>；当生命值已经等于保底线时再受到这类伤害，不再保底，正常死亡。
 *
 * <p>如果被打到保底线的那一次是<b>火焰伤害</b>，额外把身上的火熄灭一次（“如果玩家还在熔岩里就无济于事”，
 * 因为熔岩会立刻重新点燃）。
 *
 * <h2>实现（0.9.33）</h2>
 *
 * <p>挂在 Fabric 的 {@code ServerLivingEntityEvents.ALLOW_DAMAGE}。判定不是看原始伤害，而是先<b>只读地</b>
 * 计算这次伤害经过原版减伤管线后的「有效伤害」：
 *
 * <ol>
 *   <li>护甲：{@link CombatRules#getDamageAfterAbsorb}（与 {@code LivingEntity#getDamageAfterArmorAbsorb}
 *       一致，但不调用有耐久副作用的 {@code hurtArmor}）；{@code BYPASSES_ARMOR} 时跳过；</li>
 *   <li>抗性/保护附魔：{@code LivingEntity#getDamageAfterMagicAbsorb} 的公式
 *       （{@code BYPASSES_EFFECTS}/{@code BYPASSES_RESISTANCE}/{@code BYPASSES_ENCHANTMENTS} 各自跳过）；
 *       保护值来自 {@link EnchantmentHelper#getDamageProtection(ServerLevel, LivingEntity, DamageSource)}；</li>
 *   <li>吸收：{@link LivingEntity#getAbsorptionAmount()}，扣血伤害 = max(有效伤害 - 吸收, 0)。</li>
 * </ol>
 *
 * <p>然后分三种情况：
 *
 * <ul>
 *   <li>生命值已 ≤ 保底线，或有效伤害 ≤ 生命值 - 保底线：<b>放行原始伤害</b>，交给原版处理
 *       （不会跌破保底线时不再取消重发，避免二次减伤；已到保底线时正常死亡）；</li>
 *   <li>否则（有效伤害会把生命值压到保底线以下/致死）：取消原始伤害，按旧语义重发
 *       {@code min(原始伤害, 生命值 - 保底线)} 的伤害（保留 hurt 动画/击退/护甲耐久/战斗统计），
 *       最后把 {@code Health} <b>精确校准</b>到保底线。重发伤害还会再走一次护甲/保护/抗性/吸收，
 *       所以必须强制校准，否则血量会永远停在保底线之上（0.9.32 的 2 血卡死 bug）。</li>
 * </ul>
 *
 * <p>只处理玩家（生物攻击、PvP、爆炸（有实体来源的）都不受影响）；生物伤害判断为
 * {@code source.getEntity()} 为 {@code null} 或不是 {@link LivingEntity}。
 *
 * <p>{@code /kill}（{@code generic_kill}）永远不保底；{@code onlyDuringGame} 语义不变；
 * 本模组自己施加的「重发伤害」用 {@link ThreadLocal} 重入标记放行，避免无限递归。
 */
public final class NonEntityDamageGuard {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 重入标记：本模组自己施加的「收口伤害」要放行。 */
    private static final ThreadLocal<Boolean> REENTRANT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 有效伤害与保底线比较时容忍的浮点误差（Health 是 float，1.0 就是 1.0）。 */
    static final float EPSILON = 1.0E-4F;

    /** 当前配置（服务器启动/重载时更新）。 */
    private static volatile GameplayConfig config;

    private static long protectedHits;
    private static String lastProtected = "尚未触发";

    private NonEntityDamageGuard() {}

    /** 服务器启动/配置重载时由 {@link GameplayManager} 调用。 */
    public static void onConfig(GameplayConfig newConfig) {
        config = newConfig;
    }

    /** 服务器停止时清状态。 */
    public static void reset() {
        config = null;
        protectedHits = 0;
        lastProtected = "尚未触发";
        REENTRANT.remove();
    }

    /** {@code ServerLivingEntityEvents.ALLOW_DAMAGE}：返回 {@code false} 表示取消原始伤害。 */
    public static boolean onAllowDamage(LivingEntity entity, DamageSource source, float amount) {
        GameplayConfig cfg = config;
        if (cfg == null || cfg.deathProtection == null || !cfg.deathProtection.enabled) {
            return true;
        }
        if (!(entity instanceof ServerPlayer player)) {
            return true;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return true;
        }
        if (amount <= 0.0F || !isNonEntityDamage(source)) {
            return true;
        }
        // /kill 指令（LivingEntity#kill -> hurtServer(genericKill, Float.MAX_VALUE)）永远不保底：
        // 管理员/调试/剧情需要「立即死亡」时必须真的死，不能被半颗心兜住。
        if (isKillCommandDamage(source)) {
            return true;
        }
        // 只在游戏内生效：未开局（大厅/等待）不做半颗心保底。
        if (cfg.deathProtection.onlyDuringGame && !GameActivity.inGame()) {
            return true;
        }
        if (REENTRANT.get()) {
            // 本模组自己施加的收口伤害：放行，不要再拦一次。
            return true;
        }
        float floor = (float) cfg.deathProtection.healthFloor;
        float health = player.getHealth();
        // 已经处在保底线（或更低）：不保底，放行原始伤害，正常受伤/死亡。
        if (health <= floor) {
            return true;
        }
        Mitigation mitigation = gatherMitigation(player, level, source);
        // 护甲步用官方 CombatRules（只读，不触发 hurtArmor 的耐久副作用）。
        float afterArmor = mitigation.bypassesArmor
                ? amount
                : CombatRules.getDamageAfterAbsorb(player, amount, source,
                        mitigation.armorValue, mitigation.armorToughness);
        EffectiveDamage effective = effectiveDamage(afterArmor, mitigation);
        FloorDecision decision = decideFloor(health, floor, effective.healthDamage());
        if (decision != FloorDecision.PROTECT) {
            // SAFE：有效伤害不会跌破保底线 -> 放行原版处理（避免取消重发的二次减伤）。
            // AT_FLOOR 已在前面提前放行，这里只是防御性分支。
            return true;
        }
        return applyFloorProtection(player, level, source, amount, health, floor, cfg, effective);
    }

    /** 会跌破保底线时：取消原始伤害、重发不致死伤害、把 Health 强制校准到保底线。 */
    private static boolean applyFloorProtection(ServerPlayer player, ServerLevel level, DamageSource source,
                                                float amount, float health, float floor, GameplayConfig cfg,
                                                EffectiveDamage effective) {
        float clamped = clampedDamage(health, floor, amount);
        boolean applied = false;
        REENTRANT.set(Boolean.TRUE);
        try {
            applied = player.hurtServer(level, source, clamped);
        } catch (Throwable t) {
            LOG.warn("[gameplay] 非生物伤害免死：施加收口伤害失败（放行原始伤害）: {}", t.toString());
            REENTRANT.remove();
            return true;
        } finally {
            REENTRANT.remove();
        }
        boolean alive = !player.isDeadOrDying();
        if (alive) {
            // 重发伤害仍然会经过护甲/保护附魔/抗性/吸收（二次减伤），实际掉血可能远小于 clamped。
            // 用户要求「GUI 正确显示 1 滴血」：这里把 Health 精确校准到保底线。
            float maxHealth = player.getMaxHealth();
            player.setHealth(floor <= maxHealth ? floor : maxHealth);
        } else {
            LOG.warn("[gameplay] 非生物伤害免死：收口伤害意外致死（保留原版死亡，不复活）：{}",
                    player.getName().getString());
        }
        boolean atFloor = player.getHealth() <= floor + EPSILON;
        if (atFloor && cfg.deathProtection.extinguishFire && isFire(source)) {
            player.clearFire();
        }
        protectedHits++;
        lastProtected = player.getName().getString() + " ← " + source.getMsgId()
                + "（原始 " + fmt(amount) + "，有效 " + fmt(effective.healthDamage())
                + "，重发 " + fmt(clamped) + (applied ? "" : "（被无敌帧/原版规则忽略）")
                + "，剩 " + fmt(player.getHealth()) + " 血"
                + (atFloor ? "，触发保底" + (isFire(source) && cfg.deathProtection.extinguishFire
                        ? "并熄火" : "") : "") + "）";
        LOG.info("[gameplay] 非生物伤害免死：{}", lastProtected);
        return false;
    }

    // ============================================================================================
    // 只读减伤计算（纯逻辑，可单测；不触碰玩家状态、不调用 hurtArmor）
    // ============================================================================================

    /**
     * 本模组自己施加的「收口伤害」上限（旧 0.9.5 语义，保留）：
     * {@code min(amount, health - floor)}；已到保底线时返回 {@code -1} 表示不再保底。
     */
    static float clampedDamage(float health, float floor, float amount) {
        if (Float.isNaN(amount) || !Float.isFinite(amount)) {
            // NaN/无穷：按「极大伤害」处理，收口到 health-floor（不能把 NaN 原样喂给 hurtServer）。
            amount = Float.MAX_VALUE;
        }
        if (amount <= 0.0F) {
            return 0.0F;
        }
        if (health <= floor) {
            return -1.0F;
        }
        return Math.min(amount, health - floor);
    }

    /** 保底线决策（纯逻辑）。 */
    enum FloorDecision {
        /** 已经处在保底线：放行原版，正常受伤/死亡。 */
        AT_FLOOR,
        /** 有效伤害不会把生命值压到保底线以下：放行原版，不做任何重发。 */
        SAFE,
        /** 有效伤害会跌破保底线/致死：取消重发并校准到保底线。 */
        PROTECT
    }

    /**
     * 只读减伤输入快照（全部数值化：护甲/坚韧/抗性等级/保护附魔值/吸收/BYPASSES 标签）。
     *
     * <p>这些数值都能从玩家身上只读取得；把它们与公式分离，单元测试无需加载 Minecraft 类。
     */
    static final class Mitigation {
        final float armorValue;
        final float armorToughness;
        /** 抗性提升药水等级；{@code -1} = 没有该效果。 */
        final int resistanceAmplifier;
        /** 保护附魔折算的「魔法护甲值」（{@code EnchantmentHelper#getDamageProtection}）。 */
        final float protectionPoints;
        final float absorption;
        final boolean bypassesArmor;
        final boolean bypassesEffects;
        final boolean bypassesResistance;
        final boolean bypassesEnchantments;

        Mitigation(float armorValue, float armorToughness, int resistanceAmplifier, float protectionPoints,
                   float absorption, boolean bypassesArmor, boolean bypassesEffects,
                   boolean bypassesResistance, boolean bypassesEnchantments) {
            this.armorValue = armorValue;
            this.armorToughness = armorToughness;
            this.resistanceAmplifier = resistanceAmplifier;
            this.protectionPoints = protectionPoints;
            this.absorption = absorption;
            this.bypassesArmor = bypassesArmor;
            this.bypassesEffects = bypassesEffects;
            this.bypassesResistance = bypassesResistance;
            this.bypassesEnchantments = bypassesEnchantments;
        }

        boolean hasResistance() {
            return resistanceAmplifier >= 0;
        }
    }

    /** 只读减伤结果（单位 = 生命值 HP）。 */
    record EffectiveDamage(float afterArmor, float afterMagic, float healthDamage) {}

    /** 从玩家身上只读采集减伤快照（护甲/坚韧/抗性/保护/吸收/BYPASSES 标签）。 */
    static Mitigation gatherMitigation(ServerPlayer player, ServerLevel level, DamageSource source) {
        float armorValue = (float) player.getArmorValue();
        float armorToughness = (float) player.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        int resistanceAmplifier = -1;
        if (player.hasEffect(MobEffects.RESISTANCE) && player.getEffect(MobEffects.RESISTANCE) != null) {
            resistanceAmplifier = player.getEffect(MobEffects.RESISTANCE).getAmplifier();
        }
        // 只读：遍历装备上的 DAMAGE_PROTECTION 附魔效果，不改变装备/生命值。
        float protectionPoints = EnchantmentHelper.getDamageProtection(level, player, source);
        float absorption = player.getAbsorptionAmount();
        return new Mitigation(armorValue, armorToughness, resistanceAmplifier, protectionPoints, absorption,
                source.is(DamageTypeTags.BYPASSES_ARMOR),
                source.is(DamageTypeTags.BYPASSES_EFFECTS),
                source.is(DamageTypeTags.BYPASSES_RESISTANCE),
                source.is(DamageTypeTags.BYPASSES_ENCHANTMENTS));
    }

    /**
     * 纯逻辑镜像：{@code CombatRules#getDamageAfterAbsorb}（仅护甲项）。
     *
     * <p>生产路径直接用官方 {@code CombatRules}；本镜像用于单测（不加载 Minecraft 类）。
     * 对非生物伤害源 {@code source.getWeaponItem()} 为 {@code null}，官方方法的
     * 「武器附魔修正护甲有效性」分支不会执行，因此这里只镜像 {@code CombatRules} 第 19-31 行。
     */
    static float damageAfterArmor(float damage, float totalArmor, float armorToughness, boolean bypassesArmor) {
        if (bypassesArmor || damage <= 0.0F) {
            return damage;
        }
        float toughness = 2.0F + armorToughness / 4.0F;
        float realArmor = clamp(totalArmor - damage / toughness, totalArmor * 0.2F, 20.0F);
        return damage * (1.0F - realArmor / 25.0F);
    }

    /**
     * 纯逻辑镜像：{@code LivingEntity#getDamageAfterMagicAbsorb}（抗性提升 + 保护附魔，26.3 第 1908-1949 行）。
     *
     * <p>先按抗性减伤（{@code (25 - (等级+1)*5)/25}），再按保护附魔减伤（{@code 1 - clamp(保护值,0,20)/25}）；
     * {@code BYPASSES_EFFECTS} 跳过全部魔法减伤，{@code BYPASSES_RESISTANCE}/{@code BYPASSES_ENCHANTMENTS}
     * 分别跳过抗性/保护。
     */
    static float damageAfterMagic(float damage, Mitigation m) {
        float dmg = damage;
        if (m.bypassesEffects) {
            return dmg;
        }
        if (m.hasResistance() && !m.bypassesResistance) {
            int absorbValue = (m.resistanceAmplifier + 1) * 5;
            int absorb = 25 - absorbValue;
            dmg = Math.max(dmg * absorb / 25.0F, 0.0F);
        }
        if (dmg <= 0.0F) {
            return 0.0F;
        }
        if (m.bypassesEnchantments) {
            return dmg;
        }
        if (m.protectionPoints > 0.0F) {
            dmg = dmg * (1.0F - clamp(m.protectionPoints, 0.0F, 20.0F) / 25.0F);
        }
        return dmg;
    }

    /**
     * 生产/单测共用的有效伤害复合：{@code afterArmor} 之后接抗性/保护附魔，再扣吸收。
     *
     * <p>{@code healthDamage} 就是这次伤害在完全按原版处理（且不取消重发）时会从 Health 扣掉的数值。
     */
    static EffectiveDamage effectiveDamage(float afterArmor, Mitigation m) {
        float afterMagic = damageAfterMagic(afterArmor, m);
        float healthDamage = Math.max(afterMagic - m.absorption, 0.0F);
        return new EffectiveDamage(afterArmor, afterMagic, healthDamage);
    }

    /** 保底线决策（纯逻辑）。 */
    static FloorDecision decideFloor(float health, float floor, float effectiveHealthDamage) {
        if (health <= floor) {
            return FloorDecision.AT_FLOOR;
        }
        if (effectiveHealthDamage <= health - floor) {
            return FloorDecision.SAFE;
        }
        return FloorDecision.PROTECT;
    }

    /** {@code /kill} 的伤害类型（{@code minecraft:generic_kill}）；其它来源一律返回 false。 */
    static boolean isKillCommandDamage(DamageSource source) {
        return source != null && source.is(DamageTypes.GENERIC_KILL);
    }

    /** 伤害源是否「非生物」（没有活着的攻击者）。 */
    static boolean isNonEntityDamage(DamageSource source) {
        if (source == null) {
            return true;
        }
        return !(source.getEntity() instanceof LivingEntity);
    }

    /** 火焰类伤害（{@code in_fire}/{@code on_fire}/{@code lava} 等由 {@code IS_FIRE} 标签覆盖）。 */
    static boolean isFire(DamageSource source) {
        return source != null && source.is(DamageTypeTags.IS_FIRE);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String fmt(float value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    /** 给 {@code /gameplay status} 的一行。 */
    public static String status(GameplayConfig cfg) {
        if (cfg == null || cfg.deathProtection == null || !cfg.deathProtection.enabled) {
            return "非生物伤害免死：关闭";
        }
        String scope = cfg.deathProtection.onlyDuringGame
                ? "仅游戏内生效（当前" + GameActivity.describe() + "；/kill 永远不保底）"
                : "全程生效（含大厅；/kill 永远不保底）";
        return "非生物伤害免死：开启（保底 "
                + String.format(java.util.Locale.ROOT, "%.1f", cfg.deathProtection.healthFloor)
                + " 血 = 半颗心，按减伤后有效伤害判定（护甲/保护附魔/抗性/吸收），触发时强制 Health=保底线；"
                + scope + "，已触发 " + protectedHits + " 次；上次：" + lastProtected + "）";
    }
}
