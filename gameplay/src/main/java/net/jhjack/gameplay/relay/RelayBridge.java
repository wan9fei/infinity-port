package net.jhjack.gameplay.relay;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.jhjack.relay.game.RelayGame;
import com.jhjack.relay.game.RelayRuntime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * relay-survival 的桥接层：<b>唯一</b> import {@code com.jhjack.relay.*} 的类。
 *
 * <p><b>加载安全</b>：本类的方法体里才会解析 relay 的类；调用方必须先用
 * {@link #isAvailable()}（只依赖 FabricLoader，不碰 relay）判断，再调用其余方法。
 * JVM 的符号引用是惰性解析的，因此没装 relay 时只要不进入这些方法就不会触发
 * {@code NoClassDefFoundError}。{@link RelayTeamState} / {@link RelayDimensionManager}
 * 里完全没有 relay 类型，进一步保证这一点。
 *
 * <p>0.3.0 起只保留「读状态 + 队伍快照 + 写重生点 + 单人队剩余秒数 + 停止」这些 relay
 * 公开方法；不再改 relay 的 gameMode/challengeTeams/tasksEnabled（Bingo 模式由 relay 自己管）。
 */
public final class RelayBridge {

    /** relay-survival 的 mod id。 */
    public static final String MOD_ID = "relay_survival";

    private static final String ROOT = "relay";
    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private RelayBridge() {}

    /** 是否安装了 relay-survival；只查 FabricLoader，不触碰 relay 类。 */
    public static boolean isAvailable() {
        return FabricLoader.getInstance().isModLoaded(MOD_ID);
    }

    /** 命令树里是否有 {@code /relay}（作为 isAvailable 之外的第二重佐证）。 */
    public static boolean hasCommand(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        try {
            return server.getCommands().getDispatcher().getRoot().getChild(ROOT) != null;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 探测 /relay 命令失败: {}", t.toString());
            return false;
        }
    }

    // ---- 以下方法只能在 isAvailable() 为 true 时调用 -------------------------------------

    /** relay 是否有一局正在跑（含开局倒计时）。 */
    public static boolean isRunning() {
        RelayGame game = RelayGame.get();
        return game != null && game.isRunning();
    }

    /** {@code CLASSIC}/{@code CHALLENGE}/{@code INFECTION}/{@code BINGO}；未运行时返回 {@code null}。 */
    public static String modeName() {
        RelayGame game = RelayGame.get();
        if (game == null || game.mode() == null) {
            return null;
        }
        return game.mode().name();
    }

    /** 当前是否是 relay 内置的 Bingo 竞速模式。 */
    public static boolean isBingo() {
        RelayGame game = RelayGame.get();
        return game != null && game.isBingo();
    }

    /** Only the active body may earn a criterion. A non-runner can be in survival during a handoff. */
    public static boolean isActiveBingoRunner(net.minecraft.server.level.ServerPlayer player) {
        RelayRuntime team = RelayGame.get().runtimeOf(player);
        return team != null && team.phase() == RelayRuntime.Phase.RUNNING && team.isRunner(player);
    }

    /** Resolve the actual turn owner. RelayRuntime.currentRunner() can fall through to another online member. */
    public static @Nullable ServerPlayer bingoRunnerFor(ServerPlayer member) {
        RelayGame game = RelayGame.get();
        if (game == null || !game.isBingo() || game.server() != member.level().getServer()) return null;
        RelayRuntime team = game.runtimeOf(member);
        if (team == null || team.phase() != RelayRuntime.Phase.RUNNING
                || Boolean.TRUE.equals(dimensionWaiting(team))) return null;
        UUID id = team.currentRunnerId();
        if (id == null || id.equals(member.getUUID())) return null;
        ServerPlayer runner = game.server().getPlayerList().getPlayer(id);
        return runner != null && game.runtimeOf(runner) == team ? runner : null;
    }

    /** 本轮剩余秒数（relay 自己的计时）。 */
    public static int remainingSeconds() {
        RelayGame game = RelayGame.get();
        return game == null ? -1 : game.remainingSeconds();
    }

    /** relay 全局阶段名：{@code IDLE/RUNNING/PAUSED/COUNTDOWN/WAITING/FINISHED}。 */
    public static String phase() {
        RelayGame game = RelayGame.get();
        if (game == null || game.phase() == null) {
            return null;
        }
        return game.phase().name();
    }

    /** relay 是否处于「等待掉线接力者回来」的全局等待期。 */
    public static boolean isWaiting() {
        RelayGame game = RelayGame.get();
        return game != null && game.isWaiting();
    }

    /** 取所有队伍的快照（按 teamIndex 排序；开局前返回空列表）。 */
    public static List<RelayTeamState> snapshot() {
        RelayGame game = RelayGame.get();
        List<RelayTeamState> out = new ArrayList<>();
        if (game == null) {
            return out;
        }
        for (RelayRuntime runtime : game.runtimes()) {
            if (runtime == null) {
                continue;
            }
            Object runtimeObj = runtime;
            int remTicks = runtimeObj instanceof RelayTimerAccess access
                    ? access.gameplay$getRemainingTicks()
                    : runtime.remainingSeconds() * 20;
            int totalTicks = runtimeObj instanceof RelayTimerAccess access
                    ? access.gameplay$getTurnTotalTicks()
                    : runtime.turnTotalSeconds() * 20;
            out.add(new RelayTeamState(
                    runtime.teamIndex(),
                    runtime.teamName(),
                    runtime.currentRunnerId(),
                    runtime.isRunning(),
                    runtime.isWaiting(),
                    runtime.onlineMembers(),
                    runtime.order(), runtime.phase().name(),
                    remTicks, totalTicks, runtime.countdownSeconds(), runtime));
        }
        out.sort((a, b) -> Integer.compare(a.teamIndex, b.teamIndex));
        return out;
    }

    /** Follow RelayRuntime's per-team override (infection) and then the saved /relay settings. */
    static int nextSoloTurnTicks(RelayTeamState team, int legacySeconds) {
        int override = -1;
        int base = -1;
        try {
            base = com.jhjack.relay.RelayConfig.get().baseTurnSeconds;
            if (team.runtime instanceof RelayRuntime runtime) override = runtime.turnSecondsOverride;
        } catch (LinkageError ex) {
            LOG.debug("[gameplay] 当前 Relay 版本没有提供完整的回合设置", ex);
        }
        return SoloTurnClock.nextTurnTicks(override, base, team.turnTotalTicks, legacySeconds);
    }

    private static final class SwitchHudApi {
        static final java.lang.reflect.Method UPDATE = find("updateDimensionSwitchCountdown", int.class);
        static final java.lang.reflect.Method WAITING = find("setDimensionWaiting", boolean.class);
        static final java.lang.reflect.Method IS_WAITING = find("isDimensionWaiting");
        private static java.lang.reflect.Method find(String name, Class<?>... parameters) {
            try {
                return RelayRuntime.class.getMethod(name, parameters);
            } catch (ReflectiveOperationException | LinkageError ex) {
                return null;
            }
        }
    }

    /** A null result preserves the one-shot fallback for Relay versions without this API. */
    static Boolean dimensionWaiting(Object runtime) {
        if (runtime == null || SwitchHudApi.IS_WAITING == null || SwitchHudApi.WAITING == null) return null;
        try {
            return (Boolean) SwitchHudApi.IS_WAITING.invoke(runtime);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOG.debug("[gameplay] 无法读取接力队的等待换维状态", ex);
            return null;
        }
    }

    /** Relay 1.51.2+ owns movement, turn freeze and title. Never change its global WAITING phase. */
    static boolean setDimensionWaiting(Object runtime, boolean waiting) {
        if (runtime == null || SwitchHudApi.WAITING == null) return false;
        try {
            SwitchHudApi.WAITING.invoke(runtime, waiting);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOG.warn("[gameplay] 无法更新接力队的等待换维状态 ({})", waiting, ex);
            return false;
        }
    }

    static boolean publishSwitchCountdown(Object runtime, int seconds) {
        if (runtime == null || SwitchHudApi.UPDATE == null) return false;
        try {
            return Boolean.TRUE.equals(SwitchHudApi.UPDATE.invoke(runtime, seconds));
        } catch (ReflectiveOperationException ex) {
            LOG.debug("[gameplay] relay switch HUD unavailable", ex);
            return false;
        }
    }

    // Resolve both optional hooks together: a legacy relay must retain its actionbar fallback.
    private static final class SoloHudApi {
        static final java.lang.reflect.Method[] METHODS = find();
        private static java.lang.reflect.Method[] find() {
            try {
                Class<?> net = Class.forName("com.jhjack.relay.net.RelayNetworking");
                java.lang.reflect.Method panel;
                try {
                    panel = net.getMethod("hasTimerPanel", net.minecraft.server.level.ServerPlayer.class);
                } catch (NoSuchMethodException olderRelay) {
                    panel = net.getMethod("hasCountdownHud", net.minecraft.server.level.ServerPlayer.class);
                }
                return new java.lang.reflect.Method[]{
                        RelayRuntime.class.getMethod("updateSoloDimensionTimer", int.class, int.class, boolean.class), panel};
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }

    /** Publish gameplay's real dimension timer. True only when this runner can actually see the HUD. */
    static boolean publishSoloTimer(int index, int left, int total, boolean cue,
            net.minecraft.server.level.ServerPlayer runner) {
        var methods = SoloHudApi.METHODS;
        RelayGame game = RelayGame.get();
        if (methods == null || game == null) return false;
        for (RelayRuntime rt : game.runtimes()) {
            if (rt == null || rt.teamIndex() != index) continue;
            try {
                return Boolean.TRUE.equals(methods[0].invoke(rt, left, total, cue)) && runner != null
                        && Boolean.TRUE.equals(methods[1].invoke(null, runner));
            } catch (ReflectiveOperationException ex) {
                LOG.debug("[gameplay] relay solo HUD unavailable", ex);
                return false;
            }
        }
        return false;
    }

    /** 写入某队「本回合剩余秒数」（单人队计时用，保持 relay 内部值一致）。 */
    public static boolean setRemainingSeconds(int teamIndex, int seconds) {
        RelayGame game = RelayGame.get();
        if (game == null) {
            return false;
        }
        for (RelayRuntime runtime : game.runtimes()) {
            if (runtime != null && runtime.teamIndex() == teamIndex) {
                try {
                    runtime.setRemainingSeconds(Math.max(0, seconds));
                    return true;
                } catch (Throwable t) {
                    LOG.warn("[gameplay] 设置队伍 {} 剩余秒数失败: {}", teamIndex, t.toString());
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * 把「本队当前所在维度/落点」写进 relay 的重生点。
     *
     * <p>relay 的死亡重生会读这个点，这样接力者在随机维度里死亡后仍在同一维度重生，
     * 而不是被丢回主世界。
     *
     * @return 是否写入成功（找不到对应 runtime 时为 false）
     */
    public static boolean recordRespawnPoint(int teamIndex, ResourceKey<Level> dimension, Vec3 position) {
        RelayGame game = RelayGame.get();
        if (game == null || dimension == null || position == null) {
            return false;
        }
        boolean recorded = false;
        for (RelayRuntime runtime : game.runtimes()) {
            if (runtime != null && runtime.teamIndex() == teamIndex) {
                try {
                    runtime.recordRespawnPoint(dimension, position);
                    recorded = true;
                } catch (Throwable t) {
                    LOG.warn("[gameplay] relay 队伍 {} 记录重生点失败: {}", teamIndex, t.toString());
                }
            }
        }
        return recorded;
    }

    /** 直接停止 relay 对局（内部会恢复玩家并清空 runtimes）。 */
    public static void stop(String reason) {
        RelayGame game = RelayGame.get();
        if (game != null) {
            LOG.info("[gameplay] 调用 RelayGame.stopGame(\"{}\")", reason);
            game.stopGame(reason);
        }
    }

    /** 执行一条以 {@code /} 开头的命令，返回结果码。 */
    public static int executeCommand(String raw) {
        MinecraftServer server = RelayGame.get() == null ? null : RelayGame.get().server();
        if (server == null) {
            LOG.warn("[gameplay] relay 命令 {} 无法执行：RelayGame 没有绑定服务器", raw);
            return 0;
        }
        String command = raw.startsWith("/") ? raw.substring(1) : raw;
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        CommandSourceStack source = server.createCommandSourceStack();
        try {
            int result = dispatcher.execute(command, source);
            LOG.info("[gameplay] 执行命令 /{} -> result={}", command, result);
            return result;
        } catch (CommandSyntaxException e) {
            LOG.warn("[gameplay] 命令 /{} 语法/参数错误: {}", command, e.getMessage());
            return 0;
        } catch (Throwable t) {
            LOG.error("[gameplay] 命令 /{} 执行异常: {}", command, t.toString(), t);
            return 0;
        }
    }
}
