package net.jhjack.gameplay.bingo;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 进服默认隐藏 Bingo「大厅模式」提示：玩家 JOIN 时把它自己的 Bingo 偏好
 * {@code hideLobbyPrompt} 置 true。
 *
 * <p><b>为什么用官方命令而不是反射 Koin 服务</b>：
 *
 * <ol>
 *   <li>Bingo 2.15.1 的 {@code Permission.CONFIGURE_PLAYER} 默认是 <b>ALLOW（任何玩家）</b>，
 *       {@code /bingoprefs hide_lobby_prompt true} 只要求「玩家自己的 command source」；</li>
 *   <li>该命令内部走 {@code PlayerSettingsService.write(...)}，会写入 {@code bingo.db} 并
 *       <b>清掉 10 分钟设置缓存</b>，因此紧接着的 Bingo JOIN 处理器读到的是新值；</li>
 *   <li>不依赖 Kotlin reflection/Koin 内部结构，Bingo 升级时更不容易坏。</li>
 * </ol>
 *
 * <p><b>时序</b>：监听器在 {@code GameplayMod.onInitialize()}（main entrypoint）注册，早于 Bingo 的
 * {@code server} entrypoint 注册的 Fabric JOIN 监听器（Bingo 的 {@code LobbyModeController} 由它触发），
 * 所以玩家进服时本处理器先跑、Bingo 后检查，提示不会出现。若 Fabric 以后改成别的顺序，需要 e2e 复验
 * （构建报告里已标注为待验证项）。
 *
 * <p>输出用 {@code withSuppressedOutput()} 的 source，命令成功的反馈不会刷玩家聊天栏；
 * 每个玩家只成功记录一次 INFO，失败每人只 WARN 一次，绝不每 tick 重试、也不阻断玩家进服。
 */
public final class BingoPrefsGuard {

    /** Bingo 的 mod id。 */
    public static final String BINGO_MOD_ID = "yet-another-minecraft-bingo";

    /** 官方偏好命令根节点。 */
    private static final String PREFS_ROOT = "bingoprefs";

    /** 官方字段名：{@code hideLobbyPrompt} 属性 → snake_case。 */
    private static final String HIDE_LOBBY_PROMPT_COMMAND_FIELD = "hide_lobby_prompt";

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 本会话内已经成功处理过的玩家（重进服不重复写库/刷日志）。 */
    private static final Set<UUID> applied = ConcurrentHashMap.newKeySet();
    /** 本会话内已经 WARN 过的玩家（失败只报一次）。 */
    private static final Set<UUID> warned = ConcurrentHashMap.newKeySet();

    private BingoPrefsGuard() {}

    /** 服务端启动：清空本会话状态。 */
    public static void onServerStarted() {
        applied.clear();
        warned.clear();
    }

    /**
     * {@code ServerPlayConnectionEvents.JOIN}：把加入玩家的 Bingo 偏好 {@code hideLobbyPrompt} 置 true。
     *
     * <p>未装 Bingo、配置关闭、Bingo 命令树还没注册时直接跳过；任何异常只记日志，不影响进服。
     */
    public static void onPlayerJoin(ServerPlayer player, MinecraftServer server) {
        if (player == null || server == null) {
            return;
        }
        GameplayConfig config = GameplayManager.get().config();
        if (config == null || config.bingo == null || !config.bingo.hideLobbyPrompt) {
            return;
        }
        if (!FabricLoader.getInstance().isModLoaded(BINGO_MOD_ID)) {
            return;
        }
        UUID uuid = player.getUUID();
        if (applied.contains(uuid)) {
            return;
        }
        if (!isBingoPrefsReady(server)) {
            // Bingo 还没初始化（命令树没有 /bingoprefs）或不在 Bingo 语境：本次跳过，不当错误处理。
            LOG.debug("[gameplay] 玩家 {} 进服时 Bingo 尚未就绪，跳过 hideLobbyPrompt 设置",
                    player.getScoreboardName());
            return;
        }
        try {
            // 以玩家自己的 command source 执行（命令要求玩家执行者）；抑制输出避免聊天栏刷两行反馈。
            CommandSourceStack source = player.createCommandSourceStack().withSuppressedOutput();
            int result = server.getCommands().getDispatcher()
                    .execute(PREFS_ROOT + ' ' + HIDE_LOBBY_PROMPT_COMMAND_FIELD + " true", source);
            if (result > 0) {
                applied.add(uuid);
                LOG.info("[gameplay] 已为玩家 {} 设定 Bingo 偏好 {}=true（进服不再弹大厅模式提示）",
                        player.getScoreboardName(), HIDE_LOBBY_PROMPT_COMMAND_FIELD);
            } else {
                warnOnce(uuid, player.getScoreboardName(), "命令 result=" + result);
            }
        } catch (Throwable t) {
            warnOnce(uuid, player.getScoreboardName(), t.toString());
        }
    }

    /** Bingo 偏好命令是否已经注册（= Bingo server scope 已初始化）。 */
    private static boolean isBingoPrefsReady(MinecraftServer server) {
        try {
            return server.getCommands().getDispatcher().getRoot().getChild(PREFS_ROOT) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void warnOnce(UUID uuid, String playerName, String reason) {
        if (warned.add(uuid)) {
            LOG.warn("[gameplay] 为玩家 {} 设定 Bingo 隐藏大厅提示失败（仅提示一次，不影响进服）: {}",
                    playerName, reason);
        }
    }
}
