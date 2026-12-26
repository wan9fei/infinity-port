package net.jhjack.gameplay;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.bingo.BingoPrefsGuard;
import net.jhjack.gameplay.command.GameplayCommands;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.jhjack.gameplay.recipe.GameStartRecipeUnlock;
import net.jhjack.gameplay.relay.RelayBridge;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 0.4.0 入口：纯服务端逻辑（+ preLaunch 配置补丁），只做三件事——
 *
 * <ol>
 *   <li><b>relay 接力轮换时切随机 infinity 维度</b>（所有队伍/交接由 relay-survival 负责）；</li>
 *   <li><b>Bingo 卡池守卫</b>：把 Bingo 的 filter 固定到 {@code infinity-bingo} 数据包
 *       （719 个生存可获得方块 + 自定义复合目标），并把卡面难度分布固定为 {@code [0,0,0,0,25]}；</li>
 *   <li><b>Bingo 客户端/进服体验</b>：{@link GameplayPreLaunch} 在 Bingo 读配置前隐藏标题界面
 *       「BINGO!」按钮、把默认隐藏大厅提示写进 Bingo config；{@link BingoPrefsGuard} 在玩家 JOIN 时
 *       用官方 {@code /bingoprefs} 命令把该玩家的 {@code hideLobbyPrompt} 置 true。</li>
 * </ol>
 *
 * <p>玩家 JOIN 监听器必须注册在 <b>main entrypoint</b>（本方法）里：Fabric 先跑 main entrypoint、
 * 后跑 server entrypoint，因此本处理器一定早于 Bingo {@code server} entrypoint 注册的 JOIN 处理器，
 * 先于其 {@code LobbyModeController} 检查，进服提示才不会弹出来。
 *
 * <p>不再有玩法1（定时全服跳维）、玩法2（独立 Bingo 开局/收尾）或 Bingo 队伍同步/胜负判定：
 * relay-survival 1.42+ 已内置 Bingo 模式，队伍、颜色、HUD、胜负全部由它负责。
 */
public final class GameplayMod implements ModInitializer {

    public static final String MOD_ID = "infinity-gameplay";
    public static final Logger LOGGER = LoggerFactory.getLogger("gameplay");

    static String version() {
        return FabricLoader.getInstance().getModContainer(MOD_ID)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("dev");
    }

    @Override
    public void onInitialize() {
        net.jhjack.gameplay.bingo.BingoSettingsNetwork.register();
        net.jhjack.gameplay.speedrun.Speedrun.register();
        net.jhjack.gameplay.tutorial.Tutorial.register();
        GameplayManager manager = GameplayManager.get();

        ServerLifecycleEvents.SERVER_STARTED.register(manager::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> manager.onServerStopping());
        // Read the runner after Relay has finished handing off inventory and spectator state.
        // The order must not depend on which nested jar Fabric initialized first.
        Identifier afterRelay = Identifier.fromNamespaceAndPath(MOD_ID, "after_relay");
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, afterRelay);
        ServerTickEvents.END_SERVER_TICK.register(afterRelay, manager::onEndServerTick);
        boolean bingoLoaded = FabricLoader.getInstance().isModLoaded(GameplayPreLaunch.BINGO_MOD_ID);
        if (bingoLoaded) {
            net.jhjack.gameplay.bingo.TeamAdvancementSync.init();
            // Bingo 的目标判定钩子在 START_SERVER_TICK，所以计数器必须在那之前推进。
            ServerTickEvents.START_SERVER_TICK.register(
                    server -> net.jhjack.gameplay.bingo.BingoObjectiveThrottle.onServerTick());
        }
        CommandRegistrationCallback.EVENT.register(GameplayCommands::register);

        // 0.9.26 新功能（各自独立入口，互不改同一文件）：
        //   - /relay vote 投票跳过当前维度（relay/vote/RelayVoteManager）
        //   - 禁用远古守卫者挖掘疲劳（guardian/GuardianKeeper）
        if (RelayBridge.isAvailable()) {
            net.jhjack.gameplay.relay.vote.RelayVoteManager.init();
        }
        net.jhjack.gameplay.guardian.GuardianKeeper.init();

        // 非生物伤害免死（0.9.5）：虚空/摔落/窒息/火焰等伤害最多把生命压到半颗心。
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(NonEntityDamageGuard::onAllowDamage);

        // 进服默认隐藏 Bingo 大厅提示：必须早于 Bingo 的 server entrypoint JOIN 处理器（见类注释）。
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> BingoPrefsGuard.onPlayerJoin(handler.player, server));

        // 0.9.33：游戏进行中进服的迟到玩家补发全部可学习配方（紧挨 BingoPrefsGuard 注册）。
        // 开局批次由 GameplayManager#onEndServerTick 每 20 tick 检测「进入游戏」后发放；
        // 这里只处理「游戏已经开着、玩家后才进服」的补发（幂等，已解锁的不重复发包）。
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) ->
                        GameStartRecipeUnlock.onPlayerJoin(handler.player, server, manager.config()));

        // 0.9.30：原版配方书解锁本局动态配方（精准采集附魔书 / 附魔之瓶）。
        // 原版 join 流程已经发过一次全量配方书，这里只在 JOIN 时补解锁缺失的动态配方 key；
        // 换局/热重载完成后由 DynamicRecipeDatapack.whenComplete → unlockForOnlinePlayers 重新解锁。
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> DynamicRecipes.unlockCurrentFor(handler.player));

        LOGGER.info("[gameplay] infinity-gameplay {} 已加载", version());
        LOGGER.info("[gameplay] preLaunch 补丁：{}", GameplayPreLaunch.status());
        LOGGER.info("[gameplay] /gameplay status 查看状态，/gameplay defaults dry-run 预览配置");
        LOGGER.info("[gameplay] relay-survival：{}", RelayBridge.isAvailable()
                ? "已安装（用 /relay bingo 开局，本模组自动接管换维）"
                : "未安装（接力换维与投票关闭）");
        LOGGER.info("[gameplay] Yet Another Bingo：{}", bingoLoaded
                ? "已安装（卡池守卫 / 难度分布 / 进服提示生效）"
                : "未安装（Bingo 相关功能自动跳过）");
    }
}
