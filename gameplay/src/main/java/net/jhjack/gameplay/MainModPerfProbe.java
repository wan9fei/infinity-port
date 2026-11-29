package net.jhjack.gameplay;

import java.lang.reflect.Method;

/**
 * 主模组 M37「实体感知性能守卫」诊断的<b>只读</b>探测层（gameplay 0.9.19）。
 *
 * <h2>为什么要用反射</h2>
 *
 * <p>M37 给 {@code PerformanceGuard} 增加了三个只读 API（{@code entityCleanups()}、
 * {@code lastEntityCleanup()}、{@code lastCleanupSummary()}），但主模组版本号仍是
 * {@code 0.1.1+mc26.3}——玩家可能同时装着 M36.10 与 M37 两种 jar。直接调用会在旧 jar 上抛
 * {@link NoSuchMethodError}（{@link LinkageError}，不是 {@link Exception}）。本类只按方法名反射查找，
 * 找不到就返回「不可用」，因此 gameplay 用 M36 主模组也能正常启动。
 *
 * <h2>语义（见 {@code mod/docs/handover/25-watchdog-entity-cleanup.md}）</h2>
 *
 * <ul>
 *   <li><b>实体类卡顿</b>（维度内 {@code ItemEntity + FallingBlockEntity} ≥ 阈值，默认 1000）：
 *       主模组<b>原地清理</b>实体（保留玩家丢出的与玩家 16 格内的物品；下落方块全清），
 *       <b>不迁出玩家、不 quarantine</b> → {@code PerformanceGuard.quarantined()} <b>不会</b>出现该维度，
 *       因此 {@code RelayDimensionManager#detectWatchdogHops} 不会命中、<b>不会立即跳维</b>，
 *       队伍留在原维度继续接力。这是用户要求的行为。</li>
 *   <li><b>非实体类卡顿</b>（低于阈值 / 保留规则导致删不掉 / 扫描失败）：同一 tick 落回旧路径
 *       （迁出玩家 + quarantine）→ gameplay 仍立即跳维，与 0.9.4 起的链路一致。</li>
 * </ul>
 *
 * <p>本类<b>只做展示</b>，不参与任何跳维决策；{@code detectWatchdogHops} 仍只消费
 * {@code quarantined()}，不要把它扩展成「所有卡顿」。
 */
public final class MainModPerfProbe {

    /** 主模组的 {@code PerformanceGuard} 类名（M37 起有实体清理诊断）。 */
    private static final String GUARD_CLASS = "net.jhjack.infinity.server.PerformanceGuard";

    private static Method entityCleanupsMethod;
    private static Method lastCleanupSummaryMethod;
    private static boolean resolved;

    private MainModPerfProbe() {}

    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> guard = Class.forName(GUARD_CLASS);
            entityCleanupsMethod = guard.getMethod("entityCleanups");
            lastCleanupSummaryMethod = guard.getMethod("lastCleanupSummary");
        } catch (Throwable ignored) {
            // 旧版主模组（M36 及更早）没有这两个方法：保持不可用，不抛错、不打日志噪音。
            entityCleanupsMethod = null;
            lastCleanupSummaryMethod = null;
        }
    }

    /** 主模组是否提供 M37 的实体清理诊断 API（旧版主模组返回 {@code false}）。 */
    public static boolean available() {
        resolve();
        return entityCleanupsMethod != null && lastCleanupSummaryMethod != null;
    }

    /** 本 server session 主模组成功「原地清理实体」的总次数；不可用或读取失败时返回 {@code -1}。 */
    public static int entityCleanupCount() {
        resolve();
        if (entityCleanupsMethod == null) {
            return -1;
        }
        try {
            Object value = entityCleanupsMethod.invoke(null);
            return value instanceof Integer count ? count : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 最近一次实体清理的中文/英文摘要；没有清理过或不可用时返回空串（绝不返回 null）。 */
    public static String lastCleanupSummary() {
        resolve();
        if (lastCleanupSummaryMethod == null) {
            return "";
        }
        try {
            Object value = lastCleanupSummaryMethod.invoke(null);
            return value instanceof String text ? text : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * {@code /gameplay status} 的一行说明；主模组没有 M37 API 时返回 {@code null}（调用方跳过该行）。
     *
     * <p>含义固定为：「实体类卡顿已就地清理 N 次（最近：…）；非实体类卡顿仍迁出+隔离 → gameplay 立即跳维」。
     */
    public static String statusLine() {
        if (!available()) {
            return null;
        }
        int count = entityCleanupCount();
        if (count < 0) {
            return null;
        }
        String last = lastCleanupSummary();
        StringBuilder sb = new StringBuilder("主模组 watchdog：实体类卡顿就地清理（不迁出玩家、不跳维）")
                .append(count)
                .append(" 次");
        if (!last.isEmpty()) {
            sb.append("；最近：").append(last);
        }
        sb.append("。非实体类卡顿仍迁出+隔离 → gameplay 立即跳维");
        return sb.toString();
    }
}
