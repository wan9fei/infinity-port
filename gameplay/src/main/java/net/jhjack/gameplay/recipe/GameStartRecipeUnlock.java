package net.jhjack.gameplay.recipe;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.game.GameActivity;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 游戏开始时把<b>全部可学习配方</b>解锁给在线玩家（0.9.33）。
 *
 * <h2>用户需求</h2>
 *
 * <p>「游戏开始时，直接用 recipe 给予玩家所有配方」= 等价原版 {@code /recipe give @a *}。
 * 原版那条命令的实现（MC 26.3 {@code RecipeCommand#giveRecipes}）是：
 * {@code server.getRecipeManager().getLearnableRecipes()} → 对每个玩家
 * {@code ServerPlayer#awardRecipes(Collection<RecipeHolder<?>>)}。本类不做命令 dispatch，
 * 直接调用同一套 API（等价实现，避免权限/选择器依赖），见
 * {@link #awardAll(MinecraftServer)}。
 *
 * <p>{@code getLearnableRecipes()} 是原版对全部配方过滤 {@code !recipe.isSpecial()} 的结果，
 * 覆盖：原版全部配方 + 本模组静态 11 个 + 每局动态 2 个 + 其它 mod 的配方；特殊配方
 * （special：地图/烟火等「只看不摆」的配方）由原版跳过——与 {@code /recipe give @a *} 完全一致。
 *
 * <h2>触发时序</h2>
 *
 * <ul>
 *   <li>{@link #onEndServerTick(MinecraftServer, GameplayConfig)}：每
 *       {@value GameStartRecipeUnlockPolicy#CHECK_INTERVAL_TICKS} tick 用
 *       {@link GameActivity#inGame()} 检测 false→true（relay 对局阶段 ∪ Bingo 状态，两者任一
 *       进入进行中都算开局）；<b>同一局只发一次</b>（{@link GameStartRecipeUnlockPolicy.Session}）。</li>
 *   <li>开局时在线玩家 0 人 → 保持待发放，等第一个玩家 JOIN（或下一次 tick 在线数 &gt; 0）补发。</li>
 *   <li>{@link #onPlayerJoin(ServerPlayer, MinecraftServer, GameplayConfig)}：游戏进行中进服的迟到玩家
 *       单独补发全部配方（由 {@code GameplayMod} 的 JOIN 事件调用，紧挨 {@code BingoPrefsGuard}）。</li>
 *   <li>离开游戏（relay/Bingo 都结束，连续 2 次检查 inGame=false）→ 复位，下一局开局重新发。</li>
 * </ul>
 *
 * <h2>与「每局动态配方自动解锁」的关系</h2>
 *
 * <p>0.9.30 起 {@link DynamicRecipes} 会在数据包热重载完成后把
 * {@code infinity_gameplay:dynamic_silk_touch_book} / {@code dynamic_experience_bottle}
 * 解锁进原版配方书。本类<b>不替换</b>这条逻辑：开局批次发放时如果动态配方数据包还没热重载完
 * （{@code GameActivity} 的 Bingo {@code starting/preloading} 阶段就可能先判定开局），
 * 这两个配方会由 {@link DynamicRecipes} 在重载完成后补解锁；其他所有可学习配方在开局时一次发完。
 * 迟到玩家 JOIN 时 {@link DynamicRecipes#unlockCurrentFor(ServerPlayer)} 也会照常补发动态配方。
 *
 * <h2>包大小/性能</h2>
 *
 * <p>与 {@code /recipe give @a *} 完全相同的一次性成本：每个在线玩家一份
 * {@code ClientboundRecipeBookAddPacket}（数千条 display），以及每条新配方一次
 * {@code RECIPE_UNLOCKED} 进度触发。只在每局开局/迟到进服时各做一次，之后 tick 走
 * {@link GameStartRecipeUnlockPolicy.Session} 的空操作分支，不重复发包。
 */
public final class GameStartRecipeUnlock {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 轮询「是否进入游戏」的间隔（tick）；20 tick = 1 秒。 */
    public static final int CHECK_INTERVAL_TICKS =
            GameStartRecipeUnlockPolicy.CHECK_INTERVAL_TICKS;

    /** 「等待玩家进服」日志最小间隔（毫秒），避免在线 0 人时每 20 tick 刷一行。 */
    private static final long WAIT_LOG_INTERVAL_MS = 60_000L;

    /** 本模组静态 11 个配方的 id（{@code infinity_bingo:*}，仅用于诊断计数）。 */
    private static final List<String> STATIC_RECIPE_IDS = StaticRecipeVerifier.expectedRecipeIds();

    /** 每局动态 2 个配方的 id（仅用于诊断计数）。 */
    private static final List<String> DYNAMIC_RECIPE_IDS = List.of(
            DynamicRecipeSet.RECIPE_NAMESPACE + ":" + DynamicRecipeDatapack.BOOK_RECIPE_ID,
            DynamicRecipeSet.RECIPE_NAMESPACE + ":" + DynamicRecipeDatapack.BOTTLE_RECIPE_ID);

    private static MinecraftServer server;
    private static final GameStartRecipeUnlockPolicy.Session SESSION =
            new GameStartRecipeUnlockPolicy.Session();
    private static int tickCounter;
    private static long lastWaitLogAtMs;

    /** 最近一次轮询到的「是否在游戏内」（诊断用）。 */
    private static boolean lastObservedInGame;

    /** 最近一次解锁结果（诊断用；null = 本服务器启动以来还没发放过）。 */
    private static LastResult lastResult;

    private GameStartRecipeUnlock() {}

    // ----------------------------------------------------------------------------------
    // 生命周期 / tick / JOIN
    // ----------------------------------------------------------------------------------

    /** {@code SERVER_STARTED}：复位状态并记下服务器引用。 */
    public static void onServerStarted(MinecraftServer startedServer, GameplayConfig config) {
        reset();
        server = startedServer;
        boolean onStart = unlockOnGameStart(config);
        boolean lateJoin = unlockForLateJoiners(config);
        LOG.info("[gameplay] 全配方解锁已就绪：开局发放={}，迟到进服补发={}（每局开局对在线玩家解锁 "
                + "RecipeManager#getLearnableRecipes 的全部可学习配方，等价 /recipe give @a *）",
                onStart ? "开" : "关", lateJoin ? "开" : "关");
    }

    /** {@code SERVER_STOPPING}：清状态。 */
    public static void onServerStopping() {
        reset();
    }

    /** 清运行期状态（服务器停止/测试 reset）。 */
    public static void reset() {
        server = null;
        SESSION.reset();
        tickCounter = 0;
        lastWaitLogAtMs = 0L;
        lastObservedInGame = false;
        lastResult = null;
    }

    /**
     * {@code END_SERVER_TICK}：每 {@value #CHECK_INTERVAL_TICKS} tick 检测一次「进入游戏」，
     * 开局批次只发一次；在线 0 人时等待 JOIN/下一次检查。
     */
    public static void onEndServerTick(MinecraftServer currentServer, GameplayConfig config) {
        if (currentServer == null) {
            return;
        }
        if (server == null) {
            server = currentServer;
        }
        if (++tickCounter < CHECK_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;
        try {
            boolean inGame = GameActivity.inGame();
            lastObservedInGame = inGame;
            int online = onlinePlayerCount(currentServer);
            GameStartRecipeUnlockPolicy.Action action = SESSION.tick(
                    inGame, online, unlockOnGameStart(config));
            switch (action) {
                case AWARD_START_BATCH -> awardStartBatch(currentServer, null, "游戏开始");
                case WAIT_FOR_PLAYERS -> logWaitForPlayers(currentServer);
                case NONE, AWARD_LATE_JOIN -> {
                    // AWARD_LATE_JOIN 只由 JOIN 入口产生，tick 里不会出现。
                }
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 全配方解锁检查失败（不影响游戏，下次检查重试）：{}", t.toString());
        }
    }

    /**
     * 玩家 JOIN：若当前在游戏内，按状态机决定「补开场批次」或「迟到玩家补发」。
     *
     * <p>由 {@code GameplayMod} 的 {@code ServerPlayConnectionEvents.JOIN} 调用
     * （紧挨 {@code BingoPrefsGuard} 注册）。
     */
    public static void onPlayerJoin(ServerPlayer player, MinecraftServer currentServer,
                                    GameplayConfig config) {
        if (player == null || currentServer == null) {
            return;
        }
        if (server == null) {
            server = currentServer;
        }
        try {
            if (!GameActivity.inGame()) {
                // 不在游戏内：什么都不做；开局时玩家若已在线会被开局批次覆盖，否则进服后由 tick 检测开局。
                lastObservedInGame = false;
                return;
            }
            lastObservedInGame = true;
            GameStartRecipeUnlockPolicy.Action action = SESSION.join(
                    true, unlockOnGameStart(config), unlockForLateJoiners(config));
            switch (action) {
                case AWARD_START_BATCH -> awardStartBatch(currentServer, player, "游戏开始");
                case AWARD_LATE_JOIN -> awardLateJoin(player, currentServer);
                case NONE, WAIT_FOR_PLAYERS -> {
                    // 等待玩家只由 tick 产生。
                }
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 玩家进服时的全配方解锁失败（不影响进服）：{}", t.toString());
        }
    }

    // ----------------------------------------------------------------------------------
    // 发放实现（等价 /recipe give @a *）
    // ----------------------------------------------------------------------------------

    /**
     * 把 {@code getLearnableRecipes()} 全部解锁给所有在线玩家。
     *
     * <p>这就是原版 {@code /recipe give @a *} 的实现路径：
     * {@code ServerPlayer#awardRecipes(Collection)} → {@code ServerRecipeBook#addRecipes}
     * （跳过 {@code isSpecial()}、identity set 幂等、按 display 发
     * {@code ClientboundRecipeBookAddPacket}）。
     *
     * <p><b>JOIN 时序注意</b>：Fabric 的 {@code ServerPlayConnectionEvents.JOIN} 在
     * {@code PlayerList#placeNewPlayer} 的早期触发（此时玩家<b>还不在</b>
     * {@code PlayerList#getPlayers()} 里，实测在线数 = 0）。所以 JOIN 触发的开局批次必须把
     * 「刚进服的这名玩家」显式加入本次发放列表（{@link #playersForBatch}），否则会漏发。
     *
     * @param extraPlayer 需要额外并入本次发放的玩家（JOIN 触发时传入；tick 触发传 {@code null}）
     * @return 发放结果；读取配方/玩家列表失败返回 {@code null}（调用方保留待发放状态重试）
     */
    private static AwardResult awardAll(MinecraftServer currentServer, ServerPlayer extraPlayer) {
        Collection<RecipeHolder<?>> learnable;
        try {
            learnable = currentServer.getRecipeManager().getLearnableRecipes();
        } catch (Throwable t) {
            LOG.warn("[gameplay] 读取可学习配方失败（下次检查重试）：{}", t.toString());
            return null;
        }
        return award(playersForBatch(currentServer, extraPlayer), learnable);
    }

    /**
     * 本次发放的玩家列表 = {@code PlayerList#getPlayers()} + 额外的 JOIN 玩家（按 UUID 去重）。
     *
     * <p>读取在线列表失败时仍保留 extra 玩家（JOIN 批次不能因为读列表失败而漏发）。
     */
    private static List<ServerPlayer> playersForBatch(MinecraftServer currentServer,
                                                      ServerPlayer extraPlayer) {
        List<ServerPlayer> players = new ArrayList<>();
        try {
            players.addAll(currentServer.getPlayerList().getPlayers());
        } catch (Throwable t) {
            LOG.warn("[gameplay] 读取在线玩家列表失败（本次只发放显式传入的玩家）：{}", t.toString());
        }
        if (extraPlayer != null && !containsPlayer(players, extraPlayer)) {
            players.add(extraPlayer);
        }
        return players;
    }

    private static boolean containsPlayer(List<ServerPlayer> players, ServerPlayer player) {
        try {
            java.util.UUID id = player.getUUID();
            for (ServerPlayer candidate : players) {
                if (candidate != null && candidate.getUUID().equals(id)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return players.contains(player);
        }
    }

    /** 对给定玩家集合发放全部可学习配方（逐玩家 try/catch，单玩家失败不影响其它玩家）。 */
    private static AwardResult award(List<ServerPlayer> players, Collection<RecipeHolder<?>> learnable) {
        List<String> learnableIds;
        if (learnable == null) {
            learnable = List.of();
        }
        learnableIds = new ArrayList<>();
        for (RecipeHolder<?> holder : learnable) {
            if (holder != null) {
                learnableIds.add(holder.id().identifier().toString());
            }
        }
        int recipes = learnable.size();
        int newlyUnlocked = 0;
        int displaysSent = 0;
        int processed = 0;
        for (ServerPlayer player : players) {
            if (player == null) {
                continue;
            }
            processed++;
            try {
                int missingBefore = countMissing(player, learnable);
                int sent = player.awardRecipes(learnable);
                newlyUnlocked += Math.max(0, missingBefore);
                displaysSent += Math.max(0, sent);
            } catch (Throwable t) {
                LOG.warn("[gameplay] 全配方解锁失败（玩家 {}）：{}", playerName(player), t.toString());
            }
        }
        int staticPresent = countPresent(learnableIds, STATIC_RECIPE_IDS);
        int dynamicPresent = countPresent(learnableIds, DYNAMIC_RECIPE_IDS);
        return new AwardResult(processed, recipes, newlyUnlocked, displaysSent,
                staticPresent, dynamicPresent);
    }

    /**
     * 开局批次（在线 0 人时由 JOIN 补发的那一批也算开局批次）。
     *
     * @param extraPlayer JOIN 触发的批次需要显式并入的玩家（tick 传 {@code null}）
     */
    private static void awardStartBatch(MinecraftServer currentServer, ServerPlayer extraPlayer,
                                        String kind) {
        AwardResult result = awardAll(currentServer, extraPlayer);
        if (result == null) {
            return; // 保留待发放状态，下一次 tick/JOIN 重试。
        }
        SESSION.markStartAwarded();
        recordResult(kind, result);
        LOG.info("[gameplay] 游戏开始：已向 {} 名在线玩家解锁全部配方（{} 个可学习配方）",
                result.players(), result.recipes());
        LOG.info("[gameplay] 全配方解锁明细：本次新解锁 {} 条（按玩家累计），发出配方书条目 {} 条；"
                        + "可学习列表含本模组静态配方 {}/{}、动态配方 {}/{}",
                result.newlyUnlocked(), result.displaysSent(),
                result.staticPresent(), STATIC_RECIPE_IDS.size(),
                result.dynamicPresent(), DYNAMIC_RECIPE_IDS.size());
    }

    /** 游戏进行中进服的迟到玩家补发。 */
    private static void awardLateJoin(ServerPlayer player, MinecraftServer currentServer) {
        Collection<RecipeHolder<?>> learnable;
        try {
            learnable = currentServer.getRecipeManager().getLearnableRecipes();
        } catch (Throwable t) {
            LOG.warn("[gameplay] 迟到玩家补发全配方时读取配方失败：{}", t.toString());
            return;
        }
        AwardResult result = award(List.of(player), learnable);
        recordResult("迟到进服补发", result);
        LOG.info("[gameplay] 游戏进行中进服补发：已向玩家「{}」解锁全部配方（{} 个可学习配方）",
                playerName(player), result.recipes());
    }

    /** 等待玩家进服时的日志（同一原因 60 秒最多一行）。 */
    private static void logWaitForPlayers(MinecraftServer currentServer) {
        long now = System.currentTimeMillis();
        if (now - lastWaitLogAtMs < WAIT_LOG_INTERVAL_MS) {
            return;
        }
        lastWaitLogAtMs = now;
        SESSION.countWaitLog();
        LOG.info("[gameplay] 游戏开始：当前没有在线玩家，等待玩家进服后补发全部配方（{} 个可学习配方）",
                learnableRecipeCount(currentServer));
    }

    // ----------------------------------------------------------------------------------
    // 手动命令 / 诊断
    // ----------------------------------------------------------------------------------

    /**
     * {@code /gameplay recipe all}：立即对全部在线玩家解锁全部可学习配方（管理员手动触发）。
     *
     * <p>正常流程不需要它（开局/JOIN 自动完成）；用于 e2e 验证、掉线重连后手动补救。
     * 不受「同一局只发一次」限制（幂等，已解锁玩家不会重复发包）。
     */
    public static String awardAllNow(MinecraftServer currentServer, GameplayConfig config) {
        if (currentServer == null) {
            return "服务器还没启动完，无法解锁全部配方。";
        }
        if (server == null) {
            server = currentServer;
        }
        AwardResult result = awardAll(currentServer, null);
        if (result == null) {
            return "解锁失败：读取配方/在线玩家列表异常（详见服务器日志）。";
        }
        recordResult("手动触发", result);
        LOG.info("[gameplay] 全配方解锁（手动触发）：已向 {} 名在线玩家解锁全部配方（{} 个可学习配方）",
                result.players(), result.recipes());
        StringBuilder sb = new StringBuilder();
        if (result.players() == 0) {
            sb.append("当前没有在线玩家；开局/进服时会自动补发（可学习配方 ")
                    .append(result.recipes()).append(" 个）。");
            return sb.toString();
        }
        sb.append("已向 ").append(result.players()).append(" 名在线玩家解锁全部配方（")
                .append(result.recipes()).append(" 个可学习配方；本次新解锁 ")
                .append(result.newlyUnlocked()).append(" 条，发出配方书条目 ")
                .append(result.displaysSent()).append(" 条）");
        sb.append("\n可学习列表含本模组静态配方 ").append(result.staticPresent()).append('/')
                .append(STATIC_RECIPE_IDS.size()).append("、动态配方 ")
                .append(result.dynamicPresent()).append('/').append(DYNAMIC_RECIPE_IDS.size())
                .append(result.dynamicPresent() < DYNAMIC_RECIPE_IDS.size()
                        ? "（动态配方数据包可能还没热重载完，见 /gameplay recipe）" : "");
        sb.append("\n各在线玩家配方书：").append(playerBookLine(currentServer));
        return sb.toString();
    }

    /**
     * {@code /gameplay recipe} 追加的详细诊断（多行）。
     *
     * @param config 当前配置（可能为 null，按默认开启处理）
     */
    public static String describe(GameplayConfig config) {
        StringBuilder sb = new StringBuilder("全配方解锁（游戏开始时等价 /recipe give @a *）：");
        sb.append("\n配置：开局发放=").append(unlockOnGameStart(config) ? "开" : "关")
                .append("，迟到进服补发=").append(unlockForLateJoiners(config) ? "开" : "关");
        sb.append("\n当前：").append(GameActivity.describe());
        sb.append("\n状态：").append(sessionStateText());
        if (lastResult != null) {
            sb.append("\n上次：").append(lastResult.text());
        } else {
            sb.append("\n上次：本服务器启动以来还没发放过");
        }
        MinecraftServer currentServer = server;
        if (currentServer != null) {
            sb.append("\n可学习配方：").append(learnableRecipeCount(currentServer))
                    .append(" 个（本模组静态 ").append(modulePresenceLine(currentServer, false))
                    .append("；动态 ").append(modulePresenceLine(currentServer, true)).append("）");
            sb.append("\n各在线玩家配方书：").append(playerBookLine(currentServer));
        } else {
            sb.append("\n可学习配方：服务器未启动完，未知");
        }
        sb.append("\n命令：/gameplay recipe all（立即对全部在线玩家解锁；正常开局/JOIN 自动完成）");
        return sb.toString();
    }

    /** {@code /gameplay status} 里的一行摘要。 */
    public static String statusLine(GameplayConfig config) {
        String flags = "开局发放=" + (unlockOnGameStart(config) ? "开" : "关")
                + "，迟到补发=" + (unlockForLateJoiners(config) ? "开" : "关");
        if (server == null) {
            return "全配方解锁：未初始化（" + flags + "）";
        }
        if (SESSION.startAwardPending()) {
            return "全配方解锁：等待游戏开始/等待玩家进服后补发（" + flags + "）";
        }
        if (lastResult != null) {
            String text = lastResult.text();
            return "全配方解锁：上次" + text + "（" + flags + "）";
        }
        return "全配方解锁：等待游戏开始（" + flags + "）";
    }

    // ----------------------------------------------------------------------------------
    // 内部工具
    // ----------------------------------------------------------------------------------

    private static boolean unlockOnGameStart(GameplayConfig config) {
        return config == null || config.recipeBook == null || config.recipeBook.unlockAllOnGameStart;
    }

    private static boolean unlockForLateJoiners(GameplayConfig config) {
        return config == null || config.recipeBook == null || config.recipeBook.unlockAllForLateJoiners;
    }

    private static int onlinePlayerCount(MinecraftServer currentServer) {
        try {
            return currentServer.getPlayerList().getPlayers().size();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int learnableRecipeCount(MinecraftServer currentServer) {
        try {
            return currentServer.getRecipeManager().getLearnableRecipes().size();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 玩家配方书里还缺多少条可学习配方（发放前统计「本次新解锁」）。 */
    private static int countMissing(ServerPlayer player, Collection<RecipeHolder<?>> learnable) {
        int missing = 0;
        for (RecipeHolder<?> holder : learnable) {
            if (holder == null) {
                continue;
            }
            try {
                if (!player.getRecipeBook().contains(holder.id())) {
                    missing++;
                }
            } catch (Throwable ignored) {
                // 单条读失败不影响整体统计。
            }
        }
        return missing;
    }

    /** 可学习配方 id 列表里包含多少个给定 id（诊断「静态 11 个 / 动态 2 个是否在列」）。 */
    private static int countPresent(List<String> learnableIds, List<String> wanted) {
        if (wanted == null || wanted.isEmpty()) {
            return 0;
        }
        int present = 0;
        for (String id : wanted) {
            if (learnableIds.contains(id)) {
                present++;
            }
        }
        return present;
    }

    /** 当前 {@code RecipeManager} 可学习列表里本模组静态/动态配方各在列几个。 */
    private static String modulePresenceLine(MinecraftServer currentServer, boolean dynamic) {
        List<String> wanted = dynamic ? DYNAMIC_RECIPE_IDS : STATIC_RECIPE_IDS;
        try {
            List<RecipeHolder<?>> learnable = new ArrayList<>(
                    currentServer.getRecipeManager().getLearnableRecipes());
            List<String> ids = new ArrayList<>(learnable.size());
            for (RecipeHolder<?> holder : learnable) {
                if (holder != null) {
                    ids.add(holder.id().identifier().toString());
                }
            }
            return countPresent(ids, wanted) + "/" + wanted.size();
        } catch (Throwable t) {
            return "?" + "/" + wanted.size();
        }
    }

    /** 各在线玩家「已解锁可学习配方 / 全部可学习配方」+ 本模组静态/动态解锁情况（命令输出用）。 */
    private static String playerBookLine(MinecraftServer currentServer) {
        List<ServerPlayer> players;
        Collection<RecipeHolder<?>> learnable;
        try {
            players = currentServer.getPlayerList().getPlayers();
            learnable = currentServer.getRecipeManager().getLearnableRecipes();
        } catch (Throwable t) {
            return "读取失败：" + t;
        }
        if (players == null || players.isEmpty()) {
            return "无在线玩家";
        }
        StringBuilder sb = new StringBuilder();
        for (ServerPlayer player : players) {
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append(playerName(player)).append(' ');
            try {
                int known = 0;
                for (RecipeHolder<?> holder : learnable) {
                    if (holder != null && player.getRecipeBook().contains(holder.id())) {
                        known++;
                    }
                }
                sb.append(known).append('/').append(learnable.size());
                sb.append("（静态 ").append(countKnownIds(player, STATIC_RECIPE_IDS)).append('/')
                        .append(STATIC_RECIPE_IDS.size())
                        .append("，动态 ").append(countKnownIds(player, DYNAMIC_RECIPE_IDS)).append('/')
                        .append(DYNAMIC_RECIPE_IDS.size()).append('）');
                sb.append(known >= learnable.size() ? "已全解锁" : "未全解锁");
            } catch (Throwable t) {
                sb.append("读取失败 ").append(t);
            }
        }
        return sb.toString();
    }

    /** 玩家配方书里已知多少个给定 id（诊断用；id 不存在也安全）。 */
    private static int countKnownIds(ServerPlayer player, List<String> ids) {
        int known = 0;
        for (String id : ids) {
            try {
                if (player.getRecipeBook().contains(recipeKey(id))) {
                    known++;
                }
            } catch (Throwable ignored) {
                // 单条失败跳过。
            }
        }
        return known;
    }

    /** 把 {@code namespace:path} 转成配方 key（与 DynamicRecipes 同一方式）。 */
    private static ResourceKey<Recipe<?>> recipeKey(String fullId) {
        int colon = fullId.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : fullId.substring(0, colon);
        String path = colon < 0 ? fullId : fullId.substring(colon + 1);
        return ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath(namespace, path));
    }

    private static String playerName(ServerPlayer player) {
        try {
            return player.getGameProfile().name();
        } catch (Throwable t) {
            return String.valueOf(player);
        }
    }

    private static String sessionStateText() {
        String text = switch (SESSION.phase()) {
            case IDLE -> "未开局（等待 relay/Bingo 进入进行中）";
            case NEED_START_AWARD -> "已开局，开局批次待发放（在线 0 人或上次发放失败）";
            case STARTED -> "本局开局批次已发放（只对迟到玩家补发）";
        };
        if (lastObservedInGame && SESSION.phase() == GameStartRecipeUnlockPolicy.Phase.IDLE) {
            text += "（刚检测到进入游戏，最多 " + CHECK_INTERVAL_TICKS + " tick 内发放）";
        }
        return text;
    }

    private static void recordResult(String kind, AwardResult result) {
        lastResult = new LastResult(kind, result.players(), result.recipes(),
                result.newlyUnlocked(), result.displaysSent(),
                result.staticPresent(), result.dynamicPresent(), System.currentTimeMillis());
    }

    /** 一次发放的结果（诊断/日志用）。 */
    private record AwardResult(int players, int recipes, int newlyUnlocked, int displaysSent,
                               int staticPresent, int dynamicPresent) {}

    /** 最近一次发放的摘要。 */
    private record LastResult(String kind, int players, int recipes, int newlyUnlocked, int displaysSent,
                              int staticPresent, int dynamicPresent, long atMs) {
        String text() {
            return "「" + kind + "」于 " + timeText(atMs) + " 向 " + players + " 名在线玩家解锁（可学习 "
                    + recipes + " 个配方，本次新解锁 " + newlyUnlocked + " 条；列表含静态 "
                    + staticPresent + "/" + STATIC_RECIPE_IDS.size() + "、动态 "
                    + dynamicPresent + "/" + DYNAMIC_RECIPE_IDS.size() + "）";
        }

        private static String timeText(long atMs) {
            return LocalTime.ofInstant(Instant.ofEpochMilli(atMs), ZoneId.systemDefault()).toString();
        }
    }
}
