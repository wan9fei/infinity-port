package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 动态配方引擎（0.9.18 起，0.9.30 改原版配方书）：每局按 Bingo 卡种子生成
 * 「精准采集附魔书 / 附魔之瓶」两个合成配方。
 *
 * <h2>配方生效方式（两条路径）</h2>
 *
 * <ol>
 *   <li><b>数据包模式（正常路径，0.9.25+）</b>：把两个配方写成世界数据包
 *       {@code infinity-gameplay-dynamic}。换卡时优先定向刷新两条配方，之后合成、原版配方书、
 *       客户端同步全部走原版 {@code RecipeManager} 链路（见 {@link DynamicRecipeDatapack}）。</li>
 *   <li><b>运行期注入回退模式</b>：数据包写盘/启用失败时，{@code RecipeManager#getRecipeFor} mixin
 *       （{@link net.jhjack.gameplay.recipe.mixin.RecipeManagerMixin}）直接命中
 *       {@link DynamicCraftingRecipe}，玩家手动摆材料可合成。注意该模式下配方
 *       {@code isSpecial()=true} 且不在原版 {@code RecipeManager} 里，<b>无法</b>解锁原版配方书。</li>
 * </ol>
 *
 * <h2>原版配方书解锁（0.9.30）</h2>
 *
 * <p>定向更新或热重载成功完成后，在 {@code MinecraftServer} 线程上遍历在线玩家
 * 调用 {@link ServerPlayer#awardRecipesByKey(List)}，把
 * {@code infinity_gameplay:dynamic_silk_touch_book} / {@code dynamic_experience_bottle}
 * 解锁进原版配方书：
 *
 * <ul>
 *   <li>{@link DynamicRecipeDatapack} 的配方更新完成后调用
 *       {@link #unlockForOnlinePlayers(MinecraftServer)}；</li>
 *   <li>{@code ServerPlayConnectionEvents.JOIN} 调用 {@link #unlockCurrentFor(ServerPlayer)}
 *       （迟到玩家进服也能拿到；原版 join 时已经发过一次全量配方书）；</li>
 *   <li>tick 每 {@value #CARD_POLL_INTERVAL_TICKS} tick 对所有在线玩家幂等补发一次
 *       （覆盖重载完成后才进服/漏发）；</li>
 *   <li>换卡后配方 id 相同、内容变化，定向更新将替换已知条目。完整重载时，26.3 原版 {@code PlayerList#reloadResources()} 在每次资源重载后
 *       会对全部在线玩家 {@code sendInitialRecipeBook} 全量重发（客户端配方书因此刷新到新内容），
 *       本模组再在重载完成后 award 一次把尚未解锁的玩家补上（幂等，已解锁的玩家不重复发包）。</li>
 * </ul>
 *
 * <h2>不再聊天栏广播</h2>
 *
 * <p>0.9.29 及以前每局会在聊天栏广播「[动态配方] 本局材料」；0.9.30 起<b>完全移除</b>，玩家以原版
 * 配方书为准。材料只保留在管理员命令 {@code /gameplay recipe} 的输出里（诊断用）。
 *
 * <h2>种子来源（确定性与兜底）</h2>
 *
 * <ol>
 *   <li>Bingo 有活动卡（读 {@code ICard#getSeed()}）→ 用卡种子；card id / seed 变化即重算；</li>
 *   <li>Bingo 已装但当前没有活动卡 → 沿用上一次读到的卡种子；</li>
 *   <li>Bingo 从未开局/未安装 → 服务器世界种子（{@code ServerLevel#getSeed()}）兜底，
 *       保证 e2e 在没开局时也能跑（世界种子兜底不写数据包、不解锁配方书）。</li>
 * </ol>
 *
 * <p>同 seed + 同池 → 同结果（见 {@link DynamicRecipeSampler}）。
 */
public final class DynamicRecipes {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /**
     * 卡种子轮询 / 原版配方书幂等补发的间隔（tick）：与
     * {@link DynamicRecipeUnlockPolicy#TOPUP_INTERVAL_TICKS} 一致（40 tick = 2 秒）。
     */
    private static final int CARD_POLL_INTERVAL_TICKS =
            DynamicRecipeUnlockPolicy.TOPUP_INTERVAL_TICKS;

    /** 同一原因的原版配方书 WARN 节流（毫秒）。 */
    private static final long UNLOCK_WARN_THROTTLE_MS = 60_000L;

    private static MinecraftServer server;
    private static DynamicRecipePool pool;
    private static Holder<Enchantment> silkTouch;
    private static volatile DynamicRecipeSet current;

    /** Read-only snapshot used by the speedrun planner, including the in-memory fallback. */
    public static DynamicRecipeSet activeSet() { return current; }

    private static long worldSeed;
    private static String lastCardId;
    private static Long lastCardSeed;

    private static int tickCounter;
    private static String disabledReason;

    /** 最近一次解锁批次的 identity（{@code null} = 本局还没解锁/换卡后待解锁）。 */
    private static String lastUnlockIdentity;
    /** 最近一次解锁批次检查的在线玩家数 / 其中新收到解锁包的玩家数。 */
    private static int lastUnlockPlayers;
    private static int lastUnlockAwards;
    /** 解锁 WARN 节流状态（同一原因 60s 只打一次，避免每 40 tick 刷日志）。 */
    private static String lastUnlockWarn;
    private static long lastUnlockWarnAtMs;

    private DynamicRecipes() {}

    // ----------------------------------------------------------------------------------
    // 生命周期
    // ----------------------------------------------------------------------------------

    /** {@code SERVER_STARTED}：加载池、取精准采集附魔 holder、按兜底种子先生成一轮。 */
    public static void onServerStarted(MinecraftServer startedServer) {
        reset();
        server = startedServer;
        worldSeed = startedServer.overworld().getSeed();
        pool = DynamicRecipePool.load(LOG);
        try {
            silkTouch = startedServer.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.SILK_TOUCH);
        } catch (Throwable t) {
            silkTouch = null;
            LOG.warn("[gameplay] 取不到精准采集附魔（动态配方禁用）：{}", t.toString());
        }
        if (pool == null) {
            disabledReason = "非精准采集池加载失败";
        } else if (silkTouch == null) {
            disabledReason = "取不到精准采集附魔";
        }
        if (pool != null && silkTouch != null) {
            recompute(DynamicRecipeSet.SOURCE_WORLD, worldSeed, null);
            LOG.info("[gameplay] 动态配方已就绪：池 {} 项，兜底种子={}（Bingo 开局后按卡种子重算；"
                    + "数据包热重载完成后自动解锁原版配方书）", pool.size(), worldSeed);
        } else {
            LOG.warn("[gameplay] 动态配方未启用：{}", disabledReason);
        }
    }

    /** {@code SERVER_STOPPING}：清状态。 */
    public static void onServerStopping() {
        reset();
    }

    private static void reset() {
        DynamicRecipeDatapack.reset();
        server = null;
        pool = null;
        silkTouch = null;
        current = null;
        worldSeed = 0L;
        lastCardId = null;
        lastCardSeed = null;
        tickCounter = 0;
        disabledReason = null;
        lastUnlockIdentity = null;
        lastUnlockPlayers = 0;
        lastUnlockAwards = 0;
        lastUnlockWarn = null;
        lastUnlockWarnAtMs = 0L;
    }

    /**
     * {@code END_SERVER_TICK}：每 40 tick 轮询 Bingo 换卡（换卡时重算并同步动态配方）；
     * 同时给在线玩家幂等补发一次原版配方书解锁（覆盖迟到玩家/漏发）。
     */
    public static void tick(MinecraftServer currentServer) {
        if (server == null) {
            server = currentServer;
        }
        if (current == null) {
            return;
        }
        if (++tickCounter < CARD_POLL_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;
        pollCard();
        topUpOnlineUnlocks();
    }

    // ----------------------------------------------------------------------------------
    // 换卡检测 / 重算
    // ----------------------------------------------------------------------------------

    private static void pollCard() {
        BingoCardSeedProbe.CardSeed card = BingoCardSeedProbe.poll();
        if (card == null) {
            // Bingo 未装/未开局/读不到：保留上一轮（上次卡种子或世界种子兜底）。
            return;
        }
        boolean changed = !card.cardId().equals(lastCardId)
                || lastCardSeed == null || lastCardSeed != card.seed();
        lastCardId = card.cardId();
        lastCardSeed = card.seed();
        if (changed) {
            recompute(DynamicRecipeSet.SOURCE_CARD, card.seed(), card.cardId());
            LOG.info("[gameplay] 检测到 Bingo 活动卡（id={}，seed={}），动态配方已按卡种子重算",
                    card.cardId(), card.seed());
        }
    }

    private static void recompute(String source, long seed, String cardId) {
        if (pool == null || silkTouch == null || server == null) {
            return;
        }
        try {
            DynamicRecipeSet set = DynamicRecipeSet.build(server.registryAccess(), seed, source,
                    cardId, pool);
            DynamicRecipeSet previous = current;
            current = set;
            boolean identityChanged = previous == null || !previous.identity().equals(set.identity());
            if (identityChanged) {
                // 换局/换内容：等本次更新完成后的批量解锁（unlockForOnlinePlayers）。
                lastUnlockIdentity = null;
            }
            // 数据包模式：持久化原版无序配方，已安装时优先定向更新两条记录。
            // 世界种子兜底（无 Bingo 局）不写数据包，避免服务器启动时触发一次无意义的热重载。
            // 两条应用路径完成校验或重载后都会自动解锁原版配方书。
            boolean datapackApplied = source != DynamicRecipeSet.SOURCE_WORLD
                    && DynamicRecipeDatapack.apply(server, set);
            if (!datapackApplied && identityChanged) JeiRecipeSync.changed(server);
            if (source != DynamicRecipeSet.SOURCE_WORLD && !datapackApplied) {
                warnUnlockThrottled("fallback",
                        "[gameplay] 动态配方数据包未生效（运行期注入回退模式）：原版配方书不会解锁这两个配方，"
                                + "只能按材料手动合成");
            }
            LOG.info("[gameplay] 动态配方已刷新（{}）：精准采集附魔书 = {}；附魔之瓶 = {}",
                    set.seedSourceText(), set.bookMaterialLine(), set.bottleMaterialLine());
        } catch (Throwable t) {
            LOG.warn("[gameplay] 生成动态配方失败：{}", t.toString());
        }
    }

    // ----------------------------------------------------------------------------------
    // 原版配方书解锁（0.9.30；不再有任何 REI 逻辑）
    // ----------------------------------------------------------------------------------

    private static List<ResourceKey<Recipe<?>>> requiredRecipeKeys() {
        return List.of(
                recipeKey(DynamicRecipeDatapack.BOOK_RECIPE_ID),
                recipeKey(DynamicRecipeDatapack.BOTTLE_RECIPE_ID));
    }

    private static ResourceKey<Recipe<?>> recipeKey(String path) {
        return ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath(DynamicRecipeSet.RECIPE_NAMESPACE, path));
    }

    /**
     * 配方更新完成 → 给所有在线玩家解锁本局两个动态配方（原版配方书）。
     *
     * <p>由 {@link DynamicRecipeDatapack} 在服务器线程上调用：
     * 此时 {@code RecipeManager} 已经更新，{@code byKey} 能取到本局配方。
     */
    public static void unlockForOnlinePlayers(MinecraftServer currentServer) {
        if (currentServer == null) {
            return;
        }
        DynamicRecipeSet set = current;
        List<ServerPlayer> players;
        try {
            players = currentServer.getPlayerList().getPlayers();
        } catch (Throwable t) {
            LOG.warn("[gameplay] 读取在线玩家列表失败，跳过原版配方书解锁：{}", t.toString());
            return;
        }
        int awards = 0;
        for (ServerPlayer player : players) {
            if (unlock(player, DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE)) {
                awards++;
            }
        }
        if (set != null) {
            lastUnlockIdentity = set.identity();
            lastUnlockPlayers = players.size();
            lastUnlockAwards = awards;
        }
        LOG.info("[gameplay] 原版配方书解锁：在线 {} 名玩家，{} 名收到配方解锁包",
                players.size(), awards);
    }

    /**
     * 玩家进服时解锁本局动态配方（幂等）。
     *
     * <p>由 {@code ServerPlayConnectionEvents.JOIN} 调用（在 {@code BingoPrefsGuard} 旁边注册）；
     * 原版 join 流程已经发过一次全量配方书，这里只补解锁缺失的动态配方 key。
     *
     * @return 本次是否新解锁（false = 已解锁/未就绪/该玩家不需要）
     */
    public static boolean unlockCurrentFor(ServerPlayer player) {
        return unlock(player, DynamicRecipeUnlockPolicy.Trigger.JOIN);
    }

    /** 每 40 tick 的幂等补发（tick 调用；重载进行中时跳过，等 whenComplete 批量解锁）。 */
    private static void topUpOnlineUnlocks() {
        MinecraftServer currentServer = server;
        DynamicRecipeSet set = current;
        if (currentServer == null || set == null) {
            return;
        }
        if (DynamicRecipeDatapack.isReloadPending()) {
            return;
        }
        int checked = 0;
        int newly = 0;
        try {
            for (ServerPlayer player : currentServer.getPlayerList().getPlayers()) {
                checked++;
                if (unlock(player, DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP)) {
                    newly++;
                }
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 原版配方书补发时读取在线玩家失败：{}", t.toString());
            return;
        }
        if (newly > 0) {
            LOG.info("[gameplay] 原版配方书补发解锁：{} 名在线玩家中 {} 名新解锁", checked, newly);
        }
    }

    /** 对一个玩家做「检查 → 必要时 awardRecipesByKey」；全 try/catch，失败只 WARN 不崩。 */
    private static boolean unlock(ServerPlayer player, DynamicRecipeUnlockPolicy.Trigger trigger) {
        if (player == null) {
            return false;
        }
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            try {
                currentServer = player.level().getServer();
            } catch (Throwable ignored) {
                currentServer = null;
            }
        }
        DynamicRecipeUnlockPolicy.Snapshot snapshot = snapshotFor(currentServer, player);
        DynamicRecipeUnlockPolicy.Plan plan =
                DynamicRecipeUnlockPolicy.plan(trigger, snapshot);
        boolean alreadyUnlocked = snapshot.allKnown();
        switch (plan.action()) {
            case AWARD -> {
                try {
                    player.awardRecipesByKey(requiredRecipeKeys());
                    DynamicRecipeSet set = current;
                    if (set != null) {
                        if (!set.identity().equals(lastUnlockIdentity)) {
                            lastUnlockIdentity = set.identity();
                            lastUnlockPlayers = onlinePlayerCount();
                            lastUnlockAwards = 0;
                        }
                        lastUnlockAwards++;
                    }
                    return !alreadyUnlocked;
                } catch (Throwable t) {
                    warnUnlockThrottled("award-failed",
                            "[gameplay] 原版配方书解锁失败（不影响手动合成）：" + t);
                    return false;
                }
            }
            case SKIP_RECIPES_MISSING -> warnUnlockThrottled(
                    "missing:" + snapshot.missingFromManager(),
                    "[gameplay] 原版配方书解锁跳过：必需配方 key 不在 RecipeManager（尚未重载完/数据包未加载）："
                            + snapshot.missingFromManager());
            case SKIP_NOT_DATAPACK -> {
                DynamicRecipeSet set = current;
                if (set != null && !DynamicRecipeSet.SOURCE_WORLD.equals(set.source())) {
                    warnUnlockThrottled("fallback",
                            "[gameplay] 原版配方书解锁跳过：数据包模式未生效（运行期注入回退模式）");
                }
            }
            case SKIP_RELOAD_PENDING, SKIP_NO_CURRENT, NO_OP -> {
                // 正常等待/幂等：不刷日志。
            }
        }
        return false;
    }

    /** 构造策略输入快照（纯字符串，不把 MC 类型交给策略类）。 */
    private static DynamicRecipeUnlockPolicy.Snapshot snapshotFor(MinecraftServer currentServer,
                                                                  ServerPlayer player) {
        DynamicRecipeSet set = current;
        if (set == null) {
            return DynamicRecipeUnlockPolicy.Snapshot.empty();
        }
        List<ResourceKey<Recipe<?>>> required = requiredRecipeKeys();
        List<String> requiredIds = new ArrayList<>(required.size());
        List<String> presentIds = new ArrayList<>(required.size());
        List<String> knownIds = new ArrayList<>(required.size());
        for (ResourceKey<Recipe<?>> key : required) {
            String id = key.identifier().toString();
            requiredIds.add(id);
            boolean present = false;
            if (currentServer != null) {
                try {
                    present = currentServer.getRecipeManager().byKey(key).isPresent();
                } catch (Throwable t) {
                    present = false;
                }
            }
            if (present) {
                presentIds.add(id);
            }
            boolean known = false;
            if (player != null) {
                try {
                    known = player.getRecipeBook().contains(key);
                } catch (Throwable t) {
                    known = false;
                }
            }
            if (known) {
                knownIds.add(id);
            }
        }
        return new DynamicRecipeUnlockPolicy.Snapshot(
                true,
                DynamicRecipeDatapack.isActive(),
                DynamicRecipeDatapack.isReloadPending(),
                requiredIds, presentIds, knownIds);
    }

    /** 当前在线玩家数（状态行用；读取失败返回 0）。 */
    private static int onlinePlayerCount() {
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            return 0;
        }
        try {
            return currentServer.getPlayerList().getPlayers().size();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 每个在线玩家当前原版配方书里两个动态配方的已解锁数（诊断/验收用）。 */
    private static String knownPlayersLine() {
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            return "无（服务器未启动完）";
        }
        try {
            List<ServerPlayer> players = currentServer.getPlayerList().getPlayers();
            if (players.isEmpty()) {
                return "无在线玩家";
            }
            StringBuilder sb = new StringBuilder();
            for (ServerPlayer player : players) {
                DynamicRecipeUnlockPolicy.Snapshot snapshot = snapshotFor(currentServer, player);
                if (sb.length() > 0) {
                    sb.append("；");
                }
                sb.append(player.getGameProfile().name())
                        .append(' ')
                        .append(snapshot.playerKnownKeys().size())
                        .append("/2")
                        .append(snapshot.allKnown() ? "（已解锁）" : "（未解锁）");
            }
            return sb.toString();
        } catch (Throwable t) {
            return "读取失败：" + t;
        }
    }

    /** 同一原因 60 秒只 WARN 一次（解锁路径每 40 tick 会被调用，不能刷屏）。 */
    private static void warnUnlockThrottled(String reasonKey, String message) {
        long now = System.currentTimeMillis();
        if (reasonKey.equals(lastUnlockWarn) && now - lastUnlockWarnAtMs < UNLOCK_WARN_THROTTLE_MS) {
            return;
        }
        lastUnlockWarn = reasonKey;
        lastUnlockWarnAtMs = now;
        LOG.warn(message);
    }

    /** {@code /gameplay recipe} 里的「原版配方书解锁状态」一行。 */
    private static String unlockStatusLine() {
        DynamicRecipeSet set = current;
        if (set == null) {
            return "尚未初始化";
        }
        if (!DynamicRecipeDatapack.isActive()) {
            if (DynamicRecipeSet.SOURCE_WORLD.equals(set.source())) {
                return "等待 Bingo 开局写入动态配方数据包（当前为世界种子兜底，数据包模式未生效）";
            }
            return "数据包模式未生效（运行期注入回退：原版配方书不含动态配方，只能手动摆材料合成）";
        }
        if (DynamicRecipeDatapack.isReloadPending()) {
            return "等待数据包热重载完成后解锁";
        }
        int online = onlinePlayerCount();
        if (lastUnlockIdentity != null && lastUnlockIdentity.equals(set.identity())) {
            if (lastUnlockPlayers == 0) {
                return "本局配方已就绪（热重载完成时无在线玩家；玩家进服 JOIN 会自动补发解锁）";
            }
            return "已向 " + lastUnlockPlayers + " 名在线玩家解锁（其中 " + lastUnlockAwards
                    + " 名收到配方解锁包；当前在线 " + online + " 名）";
        }
        return "已排队等待解锁（每 " + CARD_POLL_INTERVAL_TICKS + " tick 自动补发；当前在线 "
                + online + " 名）";
    }

    // ----------------------------------------------------------------------------------
    // mixin 入口（RecipeManager.getRecipeFor 三参 HEAD）
    // ----------------------------------------------------------------------------------

    /**
     * 供 {@link net.jhjack.gameplay.recipe.mixin.RecipeManagerMixin} 调用：如果当前动态配方命中输入，
     * 返回对应 holder。
     *
     * <p>只处理 {@link RecipeType#CRAFTING} + {@link CraftingInput}；其它配方类型/输入直接返回
     * {@link Optional#empty()}（mixin 不取消，落回原版逻辑）。数据包模式生效时让路给原版 RecipeManager。
     */
    public static Optional<RecipeHolder<CraftingRecipe>> matchCrafting(RecipeType<?> type,
                                                                     RecipeInput input, Level level) {
        // 数据包模式生效时，合成由原版 RecipeManager 直接命中，mixin 注入必须让路（否则两套配方并存）。
        if (DynamicRecipeDatapack.isActive()) {
            return Optional.empty();
        }
        if (type != RecipeType.CRAFTING) {
            return Optional.empty();
        }
        DynamicRecipeSet set = current;
        if (set == null || !(input instanceof CraftingInput craftingInput)) {
            return Optional.empty();
        }
        if (set.matchesBook(craftingInput, level)) {
            return Optional.of(set.bookHolder());
        }
        if (set.matchesBottle(craftingInput, level)) {
            return Optional.of(set.bottleHolder());
        }
        return Optional.empty();
    }

    // ----------------------------------------------------------------------------------
    // 命令输出
    // ----------------------------------------------------------------------------------

    /** {@code /gameplay recipe}：当前两个配方的确切材料 + 种子来源 + 原版配方书解锁状态。 */
    public static String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append("动态配方（每局随 Bingo 卡种子变化；服务器自动解锁给在线玩家的原版配方书，"
                + "玩家无需执行任何命令）：");
        DynamicRecipeSet set = current;
        if (set == null) {
            sb.append("\n尚未初始化：")
                    .append(disabledReason == null ? "服务器还没启动完" : disabledReason);
            return sb.toString();
        }
        sb.append("\n种子：").append(set.seedSourceText());
        sb.append("\n材料池：").append(pool == null ? 0 : pool.size())
                .append(" 项非精准采集池（infinity/non_silk_touch_pool.json）");
        sb.append('\n').append(set.bookLine());
        sb.append('\n').append(set.bottleLine());
        sb.append("\n数据包模式：").append(DynamicRecipeDatapack.statusText());
        sb.append("\n原版配方书解锁：").append(unlockStatusLine());
        sb.append("\n各在线玩家配方书：").append(knownPlayersLine());
        sb.append("\n命令：/gameplay recipe refresh（重算）| test（自检匹配）| verify（校验静态配方）| "
                + "resync（强制重写+热重载+重新解锁）");
        return sb.toString();
    }

    /** {@code /gameplay recipe refresh}：立即重新读卡/兜底种子并重算，然后打印材料与解锁状态。 */
    public static String refreshNow() {
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            return "服务器还没启动完，无法刷新动态配方。";
        }
        if (pool == null || silkTouch == null) {
            return "动态配方未启用：" + (disabledReason == null ? "未知原因" : disabledReason);
        }
        BingoCardSeedProbe.CardSeed card = BingoCardSeedProbe.poll();
        long seed;
        String source;
        String cardId;
        if (card != null) {
            lastCardId = card.cardId();
            lastCardSeed = card.seed();
            seed = card.seed();
            source = DynamicRecipeSet.SOURCE_CARD;
            cardId = card.cardId();
        } else if (lastCardSeed != null) {
            seed = lastCardSeed;
            source = DynamicRecipeSet.SOURCE_LAST_CARD;
            cardId = lastCardId;
        } else {
            seed = worldSeed;
            source = DynamicRecipeSet.SOURCE_WORLD;
            cardId = null;
        }
        recompute(source, seed, cardId);
        DynamicRecipeSet set = current;
        if (set == null) {
            return "刷新失败：生成动态配方时出错（看服务器日志）。";
        }
        StringBuilder sb = new StringBuilder("动态配方已刷新：")
                .append(set.seedSourceText());
        sb.append('\n').append(set.bookLine());
        sb.append('\n').append(set.bottleLine());
        sb.append("\n配方生效方式：").append(DynamicRecipeDatapack.statusText());
        sb.append("\n原版配方书解锁：").append(unlockStatusLine());
        return sb.toString();
    }

    /** {@code /gameplay recipe test}：构造期望输入，调用 RecipeManager 查询并校验命中 + 产物。 */
    public static String selfTest() {
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            return "服务器还没启动完，无法自检动态配方。";
        }
        DynamicRecipeSet set = current;
        if (set == null) {
            return "动态配方未启用：" + (disabledReason == null ? "尚未初始化" : disabledReason);
        }
        if (DynamicRecipeDatapack.isActive()) {
            return selfTestDatapack(currentServer, set);
        }
        StringBuilder sb = new StringBuilder("动态配方自检（调用 RecipeManager.getRecipeFor 查询）：");
        sb.append("\n精准采集附魔书材料：").append(set.bookMaterialLine());
        sb.append("\n附魔之瓶材料：").append(set.bottleMaterialLine());
        sb.append("\n种子：").append(set.seedSourceText());
        int pass = 0;
        int total = 0;

        // 书配方
        total++;
        CraftingInput bookInput = set.bookInput();
        Optional<RecipeHolder<CraftingRecipe>> bookHit = currentServer.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, bookInput, currentServer.overworld());
        if (bookHit.isEmpty()) {
            sb.append("\nFAIL 精准采集附魔书：RecipeManager 查询未命中（mixin 未生效或配方不匹配）");
        } else {
            String problem = checkHit(bookHit.get(), set.bookRecipe(),
                    Items.ENCHANTED_BOOK, DynamicCraftingRecipe.Kind.SILK_TOUCH_BOOK,
                    bookInput, true);
            if (problem == null) {
                pass++;
                sb.append("\nPASS 精准采集附魔书：命中，产物 minecraft:enchanted_book ×1，精准采集 I");
            } else {
                sb.append("\nFAIL 精准采集附魔书：").append(problem);
            }
        }

        // 附魔之瓶
        total++;
        CraftingInput bottleInput = set.bottleInput();
        Optional<RecipeHolder<CraftingRecipe>> bottleHit = currentServer.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, bottleInput, currentServer.overworld());
        if (bottleHit.isEmpty()) {
            sb.append("\nFAIL 附魔之瓶：RecipeManager 查询未命中（mixin 未生效或配方不匹配）");
        } else {
            String problem = checkHit(bottleHit.get(), set.bottleRecipe(),
                    Items.EXPERIENCE_BOTTLE, DynamicCraftingRecipe.Kind.EXPERIENCE_BOTTLE,
                    bottleInput, false);
            if (problem == null) {
                pass++;
                sb.append("\nPASS 附魔之瓶：命中，产物 minecraft:experience_bottle ×1");
            } else {
                sb.append("\nFAIL 附魔之瓶：").append(problem);
            }
        }

        // 配方可见性：数据包模式/回退模式下 RecipeManager.getRecipes 都应能枚举到这两个配方
        // （RecipeManagerRecipesMixin 在回退模式追加；数据包模式本来就在）。这里统计作为 e2e 证据。
        try {
            java.util.Collection<RecipeHolder<?>> all = currentServer.getRecipeManager().getRecipes();
            int visible = 0;
            if (all != null) {
                for (RecipeHolder<?> holder : all) {
                    if (holder != null && (holder.id().equals(set.bookHolder().id())
                            || holder.id().equals(set.bottleHolder().id()))) {
                        visible++;
                    }
                }
            }
            sb.append("\nRecipeManager.getRecipes 可见性：").append(visible).append("/2")
                    .append(visible == 2 ? "（配方查看器/配方数据来源正常）"
                            : "（不足 2 个：mixin 未生效或动态配方未就绪）");
        } catch (Throwable t) {
            sb.append("\nRecipeManager.getRecipes 可见性：读取失败 ").append(t);
        }

        sb.append("\n汇总：PASS ").append(pass).append('/').append(total);
        if (pass < total) {
            sb.append("，FAIL ").append(total - pass);
        }
        return sb.toString();
    }

    /**
     * 数据包模式自检（0.9.25）：按固定 id 从 {@code RecipeManager} 取原版配方，校验产物与附魔。
     */
    private static String selfTestDatapack(MinecraftServer currentServer, DynamicRecipeSet set) {
        StringBuilder sb = new StringBuilder("动态配方自检（数据包模式）：");
        sb.append("\n种子：").append(set.seedSourceText());
        sb.append("\n精准采集附魔书材料：").append(set.bookMaterialLine());
        sb.append("\n附魔之瓶材料：").append(set.bottleMaterialLine());
        if (DynamicRecipeDatapack.isReloadPending()) {
            sb.append("\n数据包热重载进行中，请稍后再执行 /gameplay recipe test");
        }
        int pass = 0;
        int total = 2;
        String bookProblem = checkDatapackRecipe(currentServer, set, DynamicRecipeDatapack.BOOK_RECIPE_ID,
                Items.ENCHANTED_BOOK, true);
        if (bookProblem == null) {
            pass++;
            sb.append("\nPASS 精准采集附魔书：数据包配方 infinity_gameplay:")
                    .append(DynamicRecipeDatapack.BOOK_RECIPE_ID)
                    .append(" 已加载，产物 minecraft:enchanted_book ×1，精准采集 I");
        } else {
            sb.append("\nFAIL 精准采集附魔书：").append(bookProblem);
        }
        String bottleProblem = checkDatapackRecipe(currentServer, set, DynamicRecipeDatapack.BOTTLE_RECIPE_ID,
                Items.EXPERIENCE_BOTTLE, false);
        if (bottleProblem == null) {
            pass++;
            sb.append("\nPASS 附魔之瓶：数据包配方 infinity_gameplay:")
                    .append(DynamicRecipeDatapack.BOTTLE_RECIPE_ID)
                    .append(" 已加载，产物 minecraft:experience_bottle ×1");
        } else {
            sb.append("\nFAIL 附魔之瓶：").append(bottleProblem);
        }
        try {
            Optional<RecipeHolder<CraftingRecipe>> bookHit = currentServer.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, set.bookInput(), currentServer.overworld());
            Optional<RecipeHolder<CraftingRecipe>> bottleHit = currentServer.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, set.bottleInput(), currentServer.overworld());
            String bookId = bookHit.map(h -> h.id().identifier().toString()).orElse("<未命中>");
            String bottleId = bottleHit.map(h -> h.id().identifier().toString()).orElse("<未命中>");
            sb.append("\n材料匹配（RecipeManager.getRecipeFor）：书→").append(bookId)
                    .append("，瓶→").append(bottleId);
        } catch (Throwable t) {
            sb.append("\n材料匹配：查询失败 ").append(t);
        }
        sb.append("\n数据包：").append(DynamicRecipeDatapack.statusText());
        sb.append("\n原版配方书解锁：").append(unlockStatusLine());
        sb.append("\n汇总：PASS ").append(pass).append('/').append(total);
        if (pass < total) {
            sb.append("，FAIL ").append(total - pass);
        }
        return sb.toString();
    }

    /** 校验一个数据包配方：存在 + 产物 item / 数量 / （可选）精准采集附魔。 */
    private static String checkDatapackRecipe(MinecraftServer currentServer, DynamicRecipeSet set,
                                               String recipePath, Item expectedItem,
                                               boolean expectSilkTouch) {
        try {
            ResourceKey<Recipe<?>> key = recipeKey(recipePath);
            Optional<RecipeHolder<?>> hit = currentServer.getRecipeManager().byKey(key);
            if (hit.isEmpty()) {
                return "数据包配方未加载（" + key.identifier() + "）；可能还在热重载，稍后重试";
            }
            Object value = hit.get().value();
            if (!(value instanceof Recipe<?> recipe)) {
                return "配方类型异常：" + value.getClass().getSimpleName();
            }
            @SuppressWarnings("unchecked")
            Recipe<CraftingInput> crafting = (Recipe<CraftingInput>) recipe;
            CraftingInput input = expectSilkTouch ? set.bookInput() : set.bottleInput();
            DynamicRecipePatch.verify(currentServer, hit.get(),
                    expectSilkTouch ? set.bookRecipe() : set.bottleRecipe(), input);
            ItemStack result = crafting.assemble(input);
            if (result.isEmpty()) {
                return "产物为空";
            }
            if (result.getItem() != expectedItem) {
                return "产物物品不是 " + expectedItem.getDescriptionId()
                        + "（实际 " + result.getItem().getDescriptionId() + "）";
            }
            if (result.getCount() != 1) {
                return "产物数量 " + result.getCount() + " != 1";
            }
            if (expectSilkTouch) {
                Holder<Enchantment> holder = silkTouch;
                if (holder == null) {
                    return "取不到精准采集附魔 holder";
                }
                int level = EnchantmentHelper.getEnchantmentsForCrafting(result).getLevel(holder);
                if (level != 1) {
                    return "精准采集等级 " + level + " != 1";
                }
            }
            return null;
        } catch (Throwable t) {
            return "校验异常：" + t;
        }
    }

    /**
     * 校验一次 RecipeManager 查询结果。
     *
     * @return {@code null} = 通过；否则为失败原因
     */
    private static String checkHit(RecipeHolder<CraftingRecipe> hit,
                                   DynamicCraftingRecipe expectedRecipe,
                                   Item expectedItem,
                                   DynamicCraftingRecipe.Kind expectedKind,
                                   CraftingInput input, boolean expectSilkTouch) {
        if (hit.value() != expectedRecipe) {
            return "命中的不是本模组动态配方（实际 " + hit.value().getClass().getSimpleName()
                    + "，id=" + hit.id().identifier() + "）";
        }
        if (!(hit.value() instanceof DynamicCraftingRecipe dynamic)
                || dynamic.kind() != expectedKind) {
            return "命中配方 kind 不对";
        }
        ItemStack result = hit.value().assemble(input);
        if (result.isEmpty()) {
            return "产物为空";
        }
        if (result.getItem() != expectedItem) {
            return "产物物品不是 " + expectedItem.getDescriptionId()
                    + "（实际 " + result.getItem().getDescriptionId() + "）";
        }
        if (result.getCount() != 1) {
            return "产物数量 " + result.getCount() + " != 1";
        }
        if (expectSilkTouch) {
            Holder<Enchantment> holder = silkTouch;
            if (holder == null) {
                return "取不到精准采集附魔 holder";
            }
            int level = EnchantmentHelper.getEnchantmentsForCrafting(result).getLevel(holder);
            if (level != 1) {
                return "精准采集等级 " + level + " != 1";
            }
        }
        return null;
    }

    /**
     * 当前这一局的两个动态配方 {@link RecipeHolder}（0.9.22）。
     *
     * <p>给 {@code RecipeManagerRecipesMixin} 用：运行期注入回退模式下把这两个配方追加进
     * {@code RecipeManager#getRecipes()}，让任何枚举该方法的代码（配方查看器/调试）也能看到它们。
     * 数据包模式生效时 {@code RecipeManager} 里本来就有，返回空列表避免重复。
     */
    public static java.util.List<RecipeHolder<?>> extraRecipes() {
        if (DynamicRecipeDatapack.isActive()) {
            return java.util.List.of();
        }
        DynamicRecipeSet set = current;
        if (set == null || set.bookHolder() == null || set.bottleHolder() == null) {
            return java.util.List.of();
        }
        return java.util.List.of(set.bookHolder(), set.bottleHolder());
    }

    /**
     * {@code /gameplay recipe resync}：强制重写数据包 + 热重载 + 重新解锁原版配方书。
     *
     * <p>跳过同一张卡的去重和定向更新，强制写盘并完整重载；
     * 热重载完成（{@code whenComplete}）后会自动对在线玩家重新解锁原版配方书。
     */
    public static String forceResync() {
        MinecraftServer currentServer = server;
        if (currentServer == null) {
            return "服务器尚未启动，无法刷新动态配方";
        }
        DynamicRecipeSet set = current;
        if (set == null) {
            return "动态配方尚未初始化（" + (disabledReason == null ? "等待服务器启动" : disabledReason)
                    + "），无法刷新";
        }
        DynamicRecipeDatapack.forceRewrite(currentServer, set);
        return "已强制重写动态配方数据包并触发热重载；热重载完成后会自动重新解锁原版配方书。"
                + "\n数据包模式：" + DynamicRecipeDatapack.statusText()
                + "\n原版配方书解锁：" + unlockStatusLine();
    }

    /** {@code /gameplay recipe verify}：校验 11 个静态配方。 */
    public static String verifyStaticRecipes() {
        return StaticRecipeVerifier.verify(server);
    }

    /** {@code /gameplay status} 的一行摘要。 */
    public static String status() {
        DynamicRecipeSet set = current;
        if (set == null) {
            return "动态配方：未启用（" + (disabledReason == null ? "尚未初始化" : disabledReason) + "）";
        }
        return "动态配方：已启用（" + set.seedSourceText() + "；精准采集附魔书 "
                + set.bookExtraCount() + " 种随机材料，附魔之瓶 "
                + set.bottleExtraCount() + " 种，池 " + set.poolSize() + " 项；"
                + DynamicRecipeDatapack.statusText() + "；原版配方书：" + unlockStatusLine() + "）";
    }
}
