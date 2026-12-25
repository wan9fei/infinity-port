package net.jhjack.gameplay;

import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.bingo.BingoObjectiveThrottle;
import net.jhjack.gameplay.bingo.BingoPoolGuard;
import net.jhjack.gameplay.bingo.BingoPrefsGuard;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.jhjack.gameplay.recipe.GameStartRecipeUnlock;
import net.jhjack.gameplay.relay.RelayDimensionManager;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 0.4.0 的轻量入口：持有配置，把 tick 分发给两个很小的服务：
 *
 * <ul>
 *   <li>{@link RelayDimensionManager}：relay 接力者轮换时切随机 infinity 维度；</li>
 *   <li>{@link BingoPoolGuard}：Bingo 回到 pregame 时把卡池 filter / 卡面 difficulty 固定为配置值。</li>
 * </ul>
 *
 * <p>进服隐藏 Bingo 大厅提示由 {@link BingoPrefsGuard}（JOIN 事件）负责；客户端标题界面去品牌由
 * {@code GameplayPreLaunch}（preLaunch）负责。
 *
 * <p>玩法1（定时全服跳维）、玩法2（独立 Bingo 开局/收尾）、玩法3 的 Bingo 队伍同步/胜负判定
 * 都已在 0.3.1 移除：Bingo 由 relay-survival 1.42+ 内置，玩法1 也不再需要。
 */
public final class GameplayManager {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static final GameplayManager INSTANCE = new GameplayManager();

    public static GameplayManager get() {
        return INSTANCE;
    }

    private GameplayConfig config = new GameplayConfig();
    private Path configPath;
    private MinecraftServer server;

    private GameplayManager() {}

    /** {@code SERVER_STARTED}：读配置 + 启动 Bingo 卡池守卫。 */
    public void onServerStarted(MinecraftServer server) {
        this.server = server;
        BingoObjectiveThrottle.reset();
        this.configPath = FabricLoader.getInstance().getConfigDir().resolve("infinity-gameplay.json");
        this.config = GameplayConfig.load(configPath, LOG);
        LOG.info("[gameplay] 配置：{}", config.describe());
        LOG.info("[gameplay] 配置文件：{}", configPath);
        BingoPrefsGuard.onServerStarted();
        BingoPoolGuard.onServerStarted(server, config);
        RelayDimensionManager.get().onServerStarted(server);
        NonEntityDamageGuard.onConfig(config);
        // 0.9.18 动态配方：加载非精准采集池，按兜底种子先生成一轮，之后由 tick 检测换卡重算。
        DynamicRecipes.onServerStarted(server);
        // 0.9.33 游戏开始时解锁全部配方（等价 /recipe give @a *）：复位状态，tick 检测开局/JOIN 补发。
        GameStartRecipeUnlock.onServerStarted(server, config);
    }

    /** {@code SERVER_STOPPING}：清运行期状态。 */
    public void onServerStopping() {
        BingoObjectiveThrottle.reset();
        RelayDimensionManager.get().onServerStopping();
        if (server != null) net.jhjack.gameplay.speedrun.Speedrun.stop(server);
        DynamicRecipes.onServerStopping();
        GameStartRecipeUnlock.onServerStopping();
        VoidRescue.reset();
        NonEntityDamageGuard.reset();
        server = null;
    }

    /** {@code END_SERVER_TICK}：先处理 relay 换维，再推进 Bingo 卡池守卫（两者互不依赖）。 */
    public void onEndServerTick(MinecraftServer currentServer) {
        if (server == null) {
            server = currentServer;
        }
        RelayDimensionManager.get().onEndServerTick(currentServer, config);
        BingoPoolGuard.tick(currentServer, config);
        VoidRescue.tick(currentServer, config);
        // 0.9.30：每 2s 轮询 Bingo 卡种子（换卡就重算并写数据包热重载），
        // 同时对在线玩家幂等补发原版配方书解锁（覆盖迟到玩家/漏发；不再聊天栏广播）。
        DynamicRecipes.tick(currentServer);
        net.jhjack.gameplay.speedrun.Speedrun.tick(currentServer, config.speedrun);
        // 0.9.33：每 20 tick 检测「进入游戏」→ 开局对在线玩家解锁全部可学习配方（同一局只发一次）。
        GameStartRecipeUnlock.onEndServerTick(currentServer, config);
    }

    /** 重新读配置（{@code /gameplay reload}）。 */
    public boolean setSpeedrun(boolean enabled) {
        boolean before = config.speedrun;
        config.speedrun = enabled;
        if (configPath != null && config.save(configPath, LOG)) return true;
        config.speedrun = before;
        return false;
    }

    public boolean setSpeedrunOptions(GameplayConfig.SpeedrunOptions next) {
        var previous = config.speedrunOptions;
        config.speedrunOptions = next;
        if (configPath != null && config.save(configPath, LOG)) return true;
        config.speedrunOptions = previous;
        return false;
    }

    public boolean saveBingo(GameplayConfig.Bingo next) {
        GameplayConfig.Bingo previous = config.bingo;
        config.bingo = next;
        if (configPath != null && config.save(configPath, LOG)) return true;
        config.bingo = previous;
        return false;
    }

    public String reload() {
        if (configPath == null) {
            return "配置尚未初始化（服务器还没启动完）。";
        }
        config = GameplayConfig.load(configPath, LOG);
        NonEntityDamageGuard.onConfig(config);
        LOG.info("[gameplay] 配置已重载：{}", config.describe());
        return "配置已重载：\n" + config.describe();
    }

    /** {@code /gameplay status}。 */
    public String status() {
        StringBuilder sb = new StringBuilder();
        sb.append("infinity-gameplay ").append(GameplayMod.version());
        sb.append('\n').append(RelayDimensionManager.get().status());
        sb.append('\n').append(BingoPoolGuard.status(server, config));
        // 0.9.17: Bingo 目标判定节流的运行计数（ran/skipped），用于确认 mixin 是否真的生效。
        sb.append('\n').append(BingoObjectiveThrottle.describe());
        String spectatorLine = (config.relay != null && config.relay.freeBingoSpectators)
                ? "Bingo 模式完全不做旁观牵引（可自由跨维度观战）"
                : "Bingo 旁观牵引遵循 Relay 的 bingoLeashSpectators 设置";
        if (config.relay != null) {
            spectatorLine += "；换维 " + (config.relay.moveSpectators ? "带走本队旁观者" : "不带走旁观者");
        }
        sb.append('\n').append("旁观者：").append(spectatorLine);
        sb.append('\n').append(VoidRescue.status(config));
        sb.append('\n').append(NonEntityDamageGuard.status(config));
        // 0.9.18: 动态配方（每局 Bingo 卡种子 → 精准采集附魔书 / 附魔之瓶）。
        sb.append('\n').append(DynamicRecipes.status());
        // 0.9.33: 游戏开始时解锁全部配方（等价 /recipe give @a *）的诊断行。
        sb.append('\n').append(GameStartRecipeUnlock.statusLine(config));
        sb.append("\n主模组联动：床/重生锚设置重生点 = ")
                .append(config.mainmod != null && config.mainmod.enableBedAndAnchorRespawn
                        ? "开启（gameplay 会在 preLaunch 设置 bedAndAnchorRespawn=true）" : "关闭");
        // 0.9.19: 主模组 M37 起把卡顿拆成「实体类（就地清理，不迁出）」与「非实体类（迁出+隔离）」，
        // 后者才会进 PerformanceGuard.quarantined() 触发 gameplay 立即跳维。这里只做只读展示。
        String mainModPerf = MainModPerfProbe.statusLine();
        if (mainModPerf != null) {
            sb.append('\n').append(mainModPerf);
        }
        sb.append("\n配置文件：").append(configPath == null ? "未初始化" : configPath);
        sb.append("\n预览服务器预设请用 /gameplay defaults dry-run");
        return sb.toString();
    }

    public GameplayConfig config() {
        return config;
    }

    public MinecraftServer server() {
        return server;
    }
}

