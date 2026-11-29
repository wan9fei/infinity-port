package net.jhjack.gameplay.guardian;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.game.GameActivity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 远古守卫者（Elder Guardian）挖掘疲劳禁用（0.9.26）。
 *
 * <h2>机制（MC 26.3 实际调用链）</h2>
 *
 * <p>用 javap 反编译 26.3 客户端/服务端合并 jar 确认：
 *
 * <pre>
 * ElderGuardian#customServerAiStep(ServerLevel)
 *   → new MobEffectInstance(MobEffects.MINING_FATIGUE, 6000, 2)
 *   → MobEffectUtil.addEffectToPlayersAround(level, elderGuardian, position, 50.0, instance, 1200)
 *     → ServerPlayer#addEffect(MobEffectInstance.copy(), elderGuardian)   // 两参重载
 *       → LivingEntity#addEffect(MobEffectInstance, Entity)               // 唯一真正的生效入口
 * </pre>
 *
 * <p>因此拦截点选在 <b>{@code LivingEntity#addEffect(MobEffectInstance, Entity)} 的 HEAD</b>：
 * 它同时是 {@code /effect}（单参重载会以 {@code source=null} 转发进来）等所有效果来源的<b>唯一汇合点</b>，
 * 只取消「效果是挖掘疲劳」且「source 实体是远古守卫者」的调用，其它来源（命令、其它实体、药水、
 * 未来 mod）一律放行。客户端 {@code ClientboundUpdateMobEffectPacket} 走的是
 * {@code forceAddEffect}（另一个方法），不受影响。
 *
 * <h2>配置</h2>
 *
 * <ul>
 *   <li>{@code elderGuardian.disableMiningFatigue}（默认 {@code true}）：总开关；
 *       {@code false} 时完全放行（与原版一致）。</li>
 *   <li>{@code elderGuardian.onlyDuringGame}（默认 {@code false}）：{@code true} 时只在
 *       {@link GameActivity#inGame()}（relay 对局进行中 / Bingo 进行中）拦截，
 *       大厅/等待/赛后不拦。</li>
 * </ul>
 *
 * <p>拦截逻辑每次调用都<b>实时读取</b> {@link GameplayManager#config()}，所以
 * {@code /gameplay reload} 后立即生效，不需要重启服务器。
 *
 * <h2>失败降级</h2>
 *
 * <p>本类只做纯逻辑 + 读配置；任何异常（配置段缺失、反射/探针异常）都走
 * <b>fail-open</b>（不拦截、记一次 WARN），保证不会因为本功能让服务器崩溃或让游戏变卡死。
 * 真正对 MC 类型的判断在 {@code guardian/mixin/LivingEntityAddEffectMixin} 里，且整段用
 * {@code try/catch(Throwable)} 包住，异常时放行原版逻辑。
 */
public final class GuardianKeeper {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 日志统一前缀（中文，便于服务器日志检索）。 */
    private static final String PREFIX = "[gameplay] 远古守卫者挖掘疲劳：";

    /** {@link #init()} 幂等标记。 */
    private static volatile boolean initialized;

    /** 是否已经输出过「首次拦截」INFO（避免每个受影响玩家都刷一条）。 */
    private static volatile boolean firstSuppressionLogged;

    /** 运行期异常是否已经输出过 WARN（避免刷屏）。 */
    private static volatile boolean errorLogged;

    /** 已拦截次数（仅服务端主线程调用；调试用）。 */
    private static long suppressedCount;

    private GuardianKeeper() {}

    /**
     * 注册状态日志入口；由 {@code GameplayMod#onInitialize} 调用。
     *
     * <p>mixin 的生效不依赖本方法（mixin 在目标类加载时应用），本方法只负责：
     * 在服务器启动完成、配置读完后打一行状态日志，方便线上确认功能开关。
     */
    public static void init() {
        if (initialized) {
            LOG.info("{}init() 重复调用，忽略（状态日志已注册）", PREFIX);
            return;
        }
        initialized = true;
        // GameplayManager 先于本方法注册 SERVER_STARTED（见 GameplayMod#onInitialize），
        // 所以这里注册的监听器在其之后执行，读到的是真正加载好的 config。
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Settings settings = settings();
            LOG.info("{}已启用，拦截点 LivingEntity#addEffect(MobEffectInstance, Entity) HEAD（{}）",
                    PREFIX, describeSettings(settings));
        });
        LOG.info("{}功能入口已注册（mixin 配置 infinity-gameplay.guardian.mixins.json；"
                + "配置项 elderGuardian.disableMiningFatigue / onlyDuringGame）", PREFIX);
    }

    /**
     * 只读配置快照。
     *
     * @param disableMiningFatigue 是否禁用远古守卫者挖掘疲劳（默认开）
     * @param onlyDuringGame       是否只在游戏进行中拦截（默认关）
     */
    public record Settings(boolean disableMiningFatigue, boolean onlyDuringGame) {
        /** 默认值：开 + 全程生效（与 {@link GameplayConfig.ElderGuardian} 的字段默认值一致）。 */
        public static final Settings DEFAULT = new Settings(true, false);
    }

    /**
     * 纯函数（可单测）：当前配置段为 {@code null}（旧配置 / 手写 JSON 里被置 null）时回退默认值。
     *
     * <p>默认值 = {@code disableMiningFatigue=true}、{@code onlyDuringGame=false}。
     */
    public static Settings settingsOf(GameplayConfig.ElderGuardian section) {
        if (section == null) {
            return Settings.DEFAULT;
        }
        return new Settings(section.disableMiningFatigue, section.onlyDuringGame);
    }

    /**
     * 读取运行期配置；任何异常都 fail-open（返回默认值并记一次 WARN）。
     *
     * <p>不缓存配置对象：{@code /gameplay reload} 会替换 {@link GameplayManager} 里的 config 实例，
     * 每次读取才能保证即时生效。
     */
    public static Settings settings() {
        try {
            GameplayConfig config = GameplayManager.get().config();
            return settingsOf(config == null ? null : config.elderGuardian);
        } catch (Throwable t) {
            noteError("读取配置", t);
            return Settings.DEFAULT;
        }
    }

    /**
     * 纯函数（可单测）：这次 {@code addEffect} 是否应该被取消。
     *
     * <p>语义是最小化、可解释的合取：
     * <pre>
     * 拦截 ⇔ 配置开启 ∧ 效果是挖掘疲劳 ∧ 来源是远古守卫者 ∧ (不限制对局 ∨ 当前在游戏内)
     * </pre>
     * 因此命令 {@code /effect give}（source 为 {@code null}）、药水、其它实体/其它 mod 施加的
     * 挖掘疲劳都不受影响。
     */
    public static boolean shouldSuppress(
            boolean disableMiningFatigue,
            boolean onlyDuringGame,
            boolean inGame,
            boolean effectIsMiningFatigue,
            boolean sourceIsElderGuardian) {
        return disableMiningFatigue
                && effectIsMiningFatigue
                && sourceIsElderGuardian
                && (!onlyDuringGame || inGame);
    }

    /**
     * mixin 调用的运行期入口：mixin 已经用 MC 类型判断出「效果是挖掘疲劳」「来源是远古守卫者」，
     * 这里补上「配置是否开启」「是否只在游戏内」两个条件。
     *
     * <p>{@link GameActivity#inGame()} 只在 {@code onlyDuringGame=true} 时才求值（例如拦截命令
     * 施加的普通效果不会触发探针）；两个布尔任一为 false 时提前返回，不读配置。
     */
    public static boolean shouldSuppressNow(boolean effectIsMiningFatigue, boolean sourceIsElderGuardian) {
        if (!effectIsMiningFatigue || !sourceIsElderGuardian) {
            return false;
        }
        Settings settings = settings();
        if (!settings.disableMiningFatigue()) {
            return false;
        }
        boolean inGame = false;
        if (settings.onlyDuringGame()) {
            try {
                inGame = GameActivity.inGame();
            } catch (Throwable t) {
                noteError("读取对局状态", t);
            }
        }
        return shouldSuppress(
                settings.disableMiningFatigue(),
                settings.onlyDuringGame(),
                inGame,
                true,
                true);
    }

    /** 记录一次拦截；首次用 INFO，之后用 DEBUG（默认日志级别下不会刷屏）。 */
    public static void noteSuppressed() {
        suppressedCount++;
        if (!firstSuppressionLogged) {
            firstSuppressionLogged = true;
            LOG.info("{}已拦截远古守卫者施加的挖掘疲劳（首次；后续拦截记 DEBUG，累计 {} 次）",
                    PREFIX, suppressedCount);
        } else {
            LOG.debug("{}已拦截远古守卫者施加的挖掘疲劳（累计 {} 次）", PREFIX, suppressedCount);
        }
    }

    /**
     * mixin 内异常统一入口：第一次 WARN（含堆栈），之后 DEBUG。
     *
     * <p>mixin 会吞掉异常并放行原版逻辑，保证不会因本功能把服务器 tick 打崩。
     */
    public static void noteSuppressionError(Throwable t) {
        noteError("mixin 拦截点异常（已放行原版逻辑）", t);
    }

    private static void noteError(String action, Throwable t) {
        if (!errorLogged) {
            errorLogged = true;
            LOG.warn("{} {}失败（已 fail-open，不拦截）：{}", PREFIX, action, t.toString(), t);
        } else {
            LOG.debug("{} {}失败（已 fail-open，不拦截）：{}", PREFIX, action, t.toString());
        }
    }

    /** 给日志/测试用的一行摘要。 */
    public static String describeSettings(Settings settings) {
        Settings s = settings == null ? Settings.DEFAULT : settings;
        return "disableMiningFatigue=" + s.disableMiningFatigue()
                + ", onlyDuringGame=" + s.onlyDuringGame()
                + (s.disableMiningFatigue() ? "" : "（关闭：完全放行原版行为）");
    }
}
