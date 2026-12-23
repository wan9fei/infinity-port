package net.jhjack.gameplay.bingo;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.jhjack.gameplay.GameplayConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bingo 卡池守卫：保证 Bingo 的卡面只从 {@code infinity-bingo} 数据包的
 * {@code infinity_all_items}（1304 个「生存可获得」的物品，含全部方块；已扣除 8 类 one_of 分类与世界生成黑名单）+ {@code infinity_extra_goals}
 * （自定义复合目标）里抽取，并把卡面难度分布固定为 {@code [0,0,0,0,25]}。
 *
 * <p>0.9.30：6 个生物头颅从随机池移出、改为 {@code one_of_mob_head}（6 选 1，任意 1 个头即完成），
 * 因此随机池 1310 → 1304、稀缺物品固定数量 1 的 singleton 16 → 10、自定义目标 143 → 144（B 档 12 → 13）。
 *
 * <p>实现方式极简：每次 Bingo 回到 {@code pregame}（开服、上一局结束、被取消）时，按<b>固定顺序</b>
 * 执行两条官方命令：
 *
 * <ol>
 *   <li>{@code /bingo filter <filter>} —— 决定卡池；</li>
 *   <li>{@code /bingo difficulty 0 0 0 0 25} —— 决定每档抽几格。该命令会让 Bingo <b>立刻重生成卡面</b>，
 *       所以必须排在 filter 之后，否则卡面会基于旧卡池重绘。</li>
 * </ol>
 *
 * <p>不碰 Bingo 的队伍、状态机、计分板或胜负——这些全部由 relay-survival 1.42+ 的 Bingo 模式负责。
 *
 * <p>为什么用轮询而不是事件：Bingo 2.15.1 没有公开的「回到 PREGAME」事件，官方 API 只有
 * {@code getState()}；5 秒一次的反射读开销可以忽略。失败日志沿用 0.3.x 策略：每局只尝试一次、
 * 失败只记一条 WARN，不每 5 秒刷屏。
 */
public final class BingoPoolGuard {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static final String ROOT = "bingo";

    private static int tickCounter;
    private static boolean appliedForPregame;
    private static String lastState;
    private static String lastFilterResult = "尚未执行";
    private static String lastDifficultyResult = "尚未执行";

    /** 最近一次卡面 goal 套用结果（0.9.10：默认 lines:1）。 */
    private static String lastGoalResult = "尚未执行";

    /** 最近一次 winCondition 套用结果（0.9.10：默认 cards:1）。 */
    private static String lastWinConditionResult = "尚未执行";
    /** 本局 pregame 已经尝试套用的次数（用于 transient 失败时的有限重试）。 */
    private static int pregameAttempts;

    /**
     * 同一局 pregame 最多尝试几次。Bingo 在 SERVER_STARTED 早期可能还没建好 card/scope，
     * 首次 {@code /bingo difficulty} 会 transient 失败；此时不能立刻标记「本局已套用」，
     * 否则 5 秒后的检查不会再试、整局卡面会停在默认 [0,0,0,9,16]。失败后由下一次检查重试，
     * 达到上限才放弃（避免刷屏）。
     */
    private static final int MAX_PREGAME_ATTEMPTS = 3;

    private BingoPoolGuard() {}

    /** 启动时只重置。Bingo 的游戏实例与命令条件须等所有 SERVER_STARTED 监听器执行完。 */
    public static void onServerStarted(MinecraftServer server, GameplayConfig config) {
        tickCounter = 0;
        appliedForPregame = false;
        pregameAttempts = 0;
        lastState = null;
        lastFilterResult = "尚未执行";
        lastDifficultyResult = "尚未执行";
        lastGoalResult = "尚未执行";
        lastWinConditionResult = "尚未执行";
        if (!config.bingo.applyFilter && !config.bingo.applyCardDifficulty
                && !config.bingo.applyCardGoal && !config.bingo.applyWinCondition) {
            lastFilterResult = "配置关闭（bingo.applyFilter=false）";
            lastDifficultyResult = "配置关闭（bingo.applyCardDifficulty=false）";
            lastGoalResult = "配置关闭（bingo.applyCardGoal=false）";
            lastWinConditionResult = "配置关闭（bingo.applyWinCondition=false）";
            return;
        }
    }

    /** {@code END_SERVER_TICK}：每 {@code checkIntervalTicks} 检查一次状态。 */
    public static void tick(MinecraftServer server, GameplayConfig config) {
        if (!config.bingo.applyFilter && !config.bingo.applyCardDifficulty
                && !config.bingo.applyCardGoal && !config.bingo.applyWinCondition) {
            return;
        }
        if (++tickCounter != 1 && tickCounter % Math.max(20, config.bingo.checkIntervalTicks) != 0) {
            return;
        }
        if (!isInstalled(server)) {
            return;
        }
        String state = BingoStateProbe.state();
        lastState = state;
        if (state == null) {
            return;
        }
        if ("pregame".equals(state)) {
            if (!appliedForPregame) {
                tryApply(server, config, "Bingo 回到 pregame");
            } else if (pregameAttempts < MAX_PREGAME_ATTEMPTS && !cardMatchesConfig(server, config)) {
                // 已标记「本局已套用」，但活动卡面又被换回了旧分布 —— 实测 Bingo 会在
                // SERVER_STARTED 之后从 bingo.db 恢复上一局的卡（带着旧 filter/分布），
                // 把守卫刚做的套用覆盖掉。这里检测到不一致就再套用一次（最多 MAX 次）。
                appliedForPregame = false;
                tryApply(server, config, "卡面被 Bingo 恢复成旧分布，重新套用");
            }
            // 0.9.21: 退役物品目标自检（22 张唱片 + 9 张结构地图已在 0.9.18 移出随机池，只应出现在
            // one_of 里）。bingo.db 恢复的旧卡 / 服务端旧 jar / 存档旧数据包都可能让单品目标复现；
            // 这里在 PREGAME 检测到就重掷一次卡面（每张卡最多 2 次）。
            RetiredGoalGuard.tick(server);
        } else {
            // 离开 pregame：下一局回到 pregame 时需要重新套用（Bingo 可能被外部改过 filter/distribution）。
            appliedForPregame = false;
            pregameAttempts = 0;
        }
    }

    /** 手动套用一次（{@code /gameplay bingo filter}）：同样先 filter、后 difficulty。 */
    public static String applyNow(MinecraftServer server, GameplayConfig config) {
        if (!isInstalled(server)) {
            return "未检测到 Yet Another Bingo（命令树里没有 /bingo）。";
        }
        int applied = 0;
        String filterResult = "filter 跳过（bingo.filter 为空）";
        if (config.bingo.applyFilter && config.bingo.filter != null
                && !config.bingo.filter.isBlank()) {
            ApplyResult result = executeFilter(server, config.bingo.filter);
            lastFilterResult = result.message();
            filterResult = result.message();
            applied++;
        } else if (config.bingo.applyFilter) {
            lastFilterResult = "filter 为空，跳过（卡池会退化为 Bingo 自带 Everything）";
            filterResult = lastFilterResult;
        } else {
            lastFilterResult = "配置关闭（bingo.applyFilter=false）";
            filterResult = lastFilterResult;
        }
        ApplyResult difficulty = applyDifficulty(server, config);
        if (config.bingo.applyCardDifficulty) {
            applied++;
        }
        if (applied == 0) {
            return "两条命令都被配置关闭：filter=" + config.bingo.applyFilter
                    + "，difficulty=" + config.bingo.applyCardDifficulty;
        }
        return filterResult + "\n" + lastDifficultyResult;
    }

    /** 给 {@code /gameplay status} / {@code /gameplay bingo status} 的多行状态。 */
    public static String status(MinecraftServer server, GameplayConfig config) {
        StringBuilder sb = new StringBuilder();
        sb.append("Bingo 卡池守卫：")
                .append(config.bingo.applyFilter ? "开启" : "关闭")
                .append("（难度分布：").append(config.bingo.applyCardDifficulty ? "开启" : "关闭").append("）");
        sb.append("\n  filter：").append(config.bingo.filter == null || config.bingo.filter.isBlank()
                ? "（空，不执行）" : config.bingo.filter);
        sb.append(config.bingo.probabilityMode ? "\n  逐格概率 (%) " : "\n  固定格数 ")
                .append(GameplayConfig.formatDistribution(config.bingo.probabilityMode
                        ? config.bingo.slotWeights : config.bingo.itemDistribution))
                .append("（S/A/B/C1 击杀/C2 寻找结构/C3 其他进度/D）");
        sb.append("\n  Bingo：").append(isInstalled(server) ? "已安装" : "未安装");
        boolean bac = BingoDistribution.hasPack(server);
        sb.append("\n  接力池：S 铜系列 / A 随机复合（全收集 ").append(config.bingo.allOfMinKinds)
                .append("–").append(config.bingo.allOfMaxKinds).append(" 种）/ B 固定复合 / C ")
                .append(bac ? "综合进度（普通击杀、寻找结构、其他进度）" : "条件包不完整，使用原版进度")
                .append("共 ").append(BingoDistribution.poolSize(bac)).append(" 项，最多 ")
                .append(BingoDistribution.capacity(bac)).append(" 格 / D 物品");
        sb.append("\n  物品数量：").append(config.bingo.randomizeItemCount
                ? "随机 " + config.bingo.itemCountMin + "~" + config.bingo.itemCountMax
                        + "（按物品堆叠上限收口）"
                : "关闭（Bingo 默认值）");
        RandomGoalPool randomPool = RandomGoalPool.get();
        if (!config.bingo.randomizeCompositeGoals) {
            sb.append("\n  随机复合目标：关闭（固定目标与随机目标都保持 JSON 静态成员）");
        } else if (randomPool == null) {
            sb.append("\n  随机复合目标：开启（资源未就绪，退化为 JSON 静态成员）");
        } else {
            sb.append("\n  随机复合目标：开启（").append(randomPool.randomGoalCount())
                    .append(" 个目标从 ").append(randomPool.poolSize())
                    .append(" 个物品池抽取；同 tag 家族亲和 ")
                    .append(String.format(java.util.Locale.ROOT, "%.0f",
                            100 - config.bingo.randomGoalEscapeProbability * 100))
                    .append("%）")
                    .append(CompositeGoalRandomizer.statusSuffix());
        }
        sb.append("\n  固定复合目标：保持 JSON 成员（护甲/工具套装等）");
        BingoCardProbe.CardView card = BingoCardProbe.readActiveCard();
        if (card != null && card.distribution() != null && !card.distribution().isEmpty()) {
            sb.append("\n  当前卡面分布：").append(card.distribution())
                    .append(cardMatchesConfig(server, config) ? "（与配置一致）" : "（与配置不一致，等待守卫重试）");
            if (BingoDistribution.managed(config.bingo)) {
                int[] c = BingoDistribution.progressOn(card);
                sb.append("\n  当前进度格：击杀 ").append(c[0]).append("，寻找结构 ").append(c[1])
                        .append("，其他进度 ").append(c[2]);
            }
        }
        String state = isInstalled(server) ? BingoStateProbe.state() : null;
        sb.append("\n  当前状态：").append(state == null ? "读不到（反射失败/未安装）" : state);
        sb.append("\n  上次 filter：").append(lastFilterResult);
        sb.append("\n  上次 difficulty：").append(lastDifficultyResult);
        sb.append("\n  卡面目标：").append(GameplayConfig.normalizeCardGoal(config.bingo.cardGoal))
                .append("（完成 ")
                .append("lines".equals(GameplayConfig.normalizeCardGoal(config.bingo.cardGoal).split(":")[0])
                        ? "N 条连线" : "N 格")
                .append(" 即完成一张卡；winCondition=cards:1）")
                .append(" ｜ 上次：").append(lastGoalResult);
        sb.append("\n  胜利条件：winCondition=")
                .append(config.bingo.applyWinCondition
                        ? "cards:" + config.bingo.winConditionCards + "（打完 "
                                + config.bingo.winConditionCards + " 张卡结束整局）"
                        : "不接管")
                .append(" ｜ 上次：").append(lastWinConditionResult);
        // 0.9.21: 退役单品目标（唱片/结构地图）自检结果。
        sb.append("\n  ").append(RetiredGoalGuard.status());
        return sb.toString();
    }

    private static void tryApply(MinecraftServer server, GameplayConfig config, String reason) {
        if (!isInstalled(server)) {
            lastFilterResult = "未检测到 Bingo，跳过（" + reason + "）";
            lastDifficultyResult = "未检测到 Bingo，跳过（" + reason + "）";
            return;
        }
        String state = BingoStateProbe.state();
        lastState = state;
        if (!"pregame".equals(state)) {
            // /bingo filter 与 /bingo difficulty 的 requires 都是 PREGAME/PLAYING；不在 pregame 就等下一次。
            lastFilterResult = "当前 state=" + state + "，等回到 pregame 再套用（" + reason + "）";
            lastDifficultyResult = lastFilterResult;
            LOG.info("[gameplay] Bingo 卡池守卫：{}", lastFilterResult);
            return;
        }
        pregameAttempts++;
        boolean filterOk = true;
        if (config.bingo.applyFilter) {
            if (config.bingo.filter == null || config.bingo.filter.isBlank()) {
                lastFilterResult = "filter 为空，跳过（" + reason + "）";
                filterOk = true;
            } else {
                ApplyResult result = executeFilter(server, config.bingo.filter);
                lastFilterResult = result.message();
                filterOk = result.ok();
                if (result.ok()) {
                    LOG.info("[gameplay] Bingo 卡池守卫（{}）：{}", reason, lastFilterResult);
                } else {
                    LOG.warn("[gameplay] Bingo 卡池守卫（{}）未生效：{}", reason, lastFilterResult);
                }
            }
        } else {
            lastFilterResult = "配置关闭（bingo.applyFilter=false）";
        }
        // 顺序固定：difficulty 必须在 filter 之后（它会让 Bingo 立即按新卡池重生成卡面）。
        ApplyResult difficulty = applyDifficulty(server, config);
        if (config.bingo.applyCardDifficulty) {
            if (difficulty.ok()) {
                LOG.info("[gameplay] Bingo 难度分布（{}）：{}", reason, lastDifficultyResult);
            } else {
                LOG.warn("[gameplay] Bingo 难度分布（{}）未生效：{}", reason, lastDifficultyResult);
            }
        }
        // 卡面 goal（0.9.10）：默认 lines:1（完成 1 条线算完成一张卡），配合 winCondition=cards:1
        // 就是「完成 1 条连线就算获胜」。Bingo 2.15.1 的 /bingo goal lines N 命令是坏的，只能反射设。
        boolean goalOk = true;
        if (config.bingo.applyCardGoal) {
            BingoCardProbe.CardView cardNow = BingoCardProbe.readActiveCard();
            String wantGoal = GameplayConfig.normalizeCardGoal(config.bingo.cardGoal);
            if (cardNow != null && wantGoal.equals(cardNow.goal())) {
                lastGoalResult = "已是 " + wantGoal;
                goalOk = true;
            } else if (cardNow == null) {
                // 服务器刚启动时 Bingo 还没建卡：不算失败，等下一次 5 秒检查（preLaunch 已把
                // game-options.json 的 goal 写好，所以建出来的卡本来就是目标值）。
                lastGoalResult = "等待 Bingo 建卡后校验（目标 " + wantGoal + "）";
                goalOk = false;
                LOG.info("[gameplay] Bingo 卡面 goal（{}）：尚未建卡，{} 秒后重试", reason,
                        Math.max(1, config.bingo.checkIntervalTicks / 20));
            } else {
                String applied = BingoCardProbe.setActiveCardGoal(wantGoal);
                if (applied != null && applied.equals(wantGoal)) {
                    lastGoalResult = "已设为 " + applied;
                    goalOk = true;
                    LOG.info("[gameplay] Bingo 卡面 goal（{}）：{}", reason, lastGoalResult);
                } else {
                    lastGoalResult = "设置失败（当前 " + (cardNow == null ? "读不到卡" : cardNow.goal())
                            + "，目标 " + wantGoal + "）";
                    goalOk = false;
                    LOG.warn("[gameplay] Bingo 卡面 goal（{}）未生效：{}", reason, lastGoalResult);
                }
            }
        } else {
            lastGoalResult = "配置关闭（bingo.applyCardGoal=false）";
        }
        // winCondition（0.9.10）：默认 cards:1（打完 1 张卡即结束整局）。Bingo 会把上一局的
        // winCondition 持久化到 bingo.db 并在启动时恢复（RestoreWinCondition），所以必须在 PREGAME 修正。
        boolean winConditionOk = true;
        if (config.bingo.applyWinCondition && config.bingo.winConditionCards > 0) {
            String want = "cards:" + config.bingo.winConditionCards;
            String current = BingoCardProbe.winCondition();
            if (want.equals(current)) {
                lastWinConditionResult = "已是 " + want;
                winConditionOk = true;
            } else {
                String applied = BingoCardProbe.setWinConditionCards(config.bingo.winConditionCards);
                if (want.equals(applied)) {
                    lastWinConditionResult = "已设为 " + applied;
                    winConditionOk = true;
                    LOG.info("[gameplay] Bingo winCondition（{}）：{}", reason, lastWinConditionResult);
                } else {
                    lastWinConditionResult = "设置失败（当前 " + (current.isEmpty() ? "读不到" : current)
                            + "，目标 " + want + "）";
                    winConditionOk = false;
                    LOG.warn("[gameplay] Bingo winCondition（{}）未生效：{}", reason, lastWinConditionResult);
                }
            }
        } else if (!config.bingo.applyWinCondition) {
            lastWinConditionResult = "配置关闭（bingo.applyWinCondition=false）";
        } else {
            lastWinConditionResult = "winConditionCards=0，不接管";
        }
        // 只有「配置关闭」或「两步都成功」才标记本局已套用；transient 失败（SERVER_STARTED 早期
        // Bingo 的 card/scope 还没建好、/bingo difficulty 抛异常）保持未套用，交给下一次 5 秒检查重试，
        // 最多 MAX_PREGAME_ATTEMPTS 次，避免整局卡面停在默认分布。
        // 读回活动卡面，确认 filter/difficulty 真的作用到「当前这张卡」上。
        // 实测：Bingo 会把上一局的活动卡持久化在 bingo.db 里，SERVER_STARTED 时还没恢复，
        // 守卫的两次命令会打到旧卡对象上；等 Bingo 恢复完，卡面仍是旧 filter/分布。
        // 因此这里做一次校验，不一致就不标记已套用，交给 5 秒检查重试。
        boolean cardMatches = cardMatchesConfig(server, config);
        if (filterOk && difficulty.ok() && !cardMatches) {
            LOG.warn("[gameplay] 卡面未采用新 filter/分布（Bingo 恢复了持久化卡面？），{} 秒后重试",
                    Math.max(1, config.bingo.checkIntervalTicks / 20));
        }
        if (filterOk && difficulty.ok() && goalOk && winConditionOk && cardMatches) {
            appliedForPregame = true;
            pregameAttempts = 0;
        } else if (pregameAttempts >= MAX_PREGAME_ATTEMPTS) {
            appliedForPregame = true;
            LOG.warn("[gameplay] Bingo 卡池/难度守卫已尝试 {} 次仍失败，本局不再重试"
                    + "（可修好后执行 /gameplay bingo filter 手动补一次）", pregameAttempts);
        } else {
            LOG.warn("[gameplay] Bingo 卡池/难度守卫第 {} 次未完全生效，{} 秒后重试（最多 {} 次）",
                    pregameAttempts, Math.max(1, config.bingo.checkIntervalTicks / 20),
                    MAX_PREGAME_ATTEMPTS);
        }
    }

    /**
     * 活动卡面的 {@code itemDistribution} 是否等于配置值（用于校验 difficulty 真的生效）。
     *
     * <p>读不到卡面（无卡/反射失败）时返回 {@code true}：宁可认为「没问题」，也不要因为读不到就无限重试。
     */
    static boolean cardMatchesConfig(MinecraftServer server, GameplayConfig config) {
        BingoCardProbe.CardView card = BingoCardProbe.readActiveCard();
        if (card == null || card.distribution() == null || card.distribution().isEmpty()) {
            return true;
        }
        int[] actual = parseDistribution(card.distribution());
        int[] categories = BingoDistribution.categories(config.bingo, card.seed(), BingoDistribution.hasPack(server));
        boolean distributionOk = actual != null
                && java.util.Arrays.equals(actual, GameplayConfig.yambDistribution(categories));
        if (distributionOk && config.bingo.applyCardDifficulty && BingoDistribution.managed(config.bingo)) {
            distributionOk = java.util.Arrays.equals(BingoDistribution.progressOn(card),
                    java.util.Arrays.copyOfRange(categories, 3, 6));
        }
        if (!config.bingo.applyCardGoal) {
            return distributionOk;
        }
        String wantGoal = GameplayConfig.normalizeCardGoal(config.bingo.cardGoal);
        String actualGoal = card.goal() == null ? "" : card.goal();
        return distributionOk && wantGoal.equals(actualGoal);
    }

    /** {@code "[0, 0, 8, 2, 15]"} -> {@code {0, 0, 8, 2, 15}}；解析失败返回 {@code null}。 */
    static int[] parseDistribution(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("[")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.endsWith("]")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        String[] parts = trimmed.split(",");
        int[] values = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                values[i] = Integer.parseInt(parts[i].trim());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return values;
    }

    /**
     * 执行 {@code /bingo difficulty <itemDistribution>}；成功后立刻用 {@link BingoCardProbe}
     * 重读一次卡面档位统计，写进状态行（验证 difficulty 是否真的作用到重生成后的卡面）。
     */
    private static ApplyResult applyDifficulty(MinecraftServer server, GameplayConfig config) {
        if (!config.bingo.applyCardDifficulty) {
            lastDifficultyResult = "配置关闭（bingo.applyCardDifficulty=false）";
            return new ApplyResult(true, lastDifficultyResult);
        }
        String command = "bingo difficulty " + difficultyArgs(GameplayConfig.yambDistribution(config.bingo.itemDistribution));
        ApplyResult result = execute(server, command);
        lastDifficultyResult = result.message();
        if (result.ok()) {
            String tierSummary = BingoCardProbe.tierSummary();
            if (tierSummary != null) {
                lastDifficultyResult += "；重生成后" + tierSummary;
            }
        }
        return result;
    }

    /** {@code [0, 0, 0, 0, 25]} -> {@code "0 0 0 0 25"}（/bingo difficulty 接受 5 个整数）。 */
    static String difficultyArgs(int[] itemDistribution) {
        if (itemDistribution == null || itemDistribution.length == 0) {
            return "0 0 0 0 25";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < itemDistribution.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(itemDistribution[i]);
        }
        return sb.toString();
    }

    private static ApplyResult executeFilter(MinecraftServer server, String filter) {
        return execute(server, "bingo filter " + filter);
    }

    private static ApplyResult execute(MinecraftServer server, String command) {
        try {
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
            int result = dispatcher.execute(command, source);
            if (result > 0) {
                return new ApplyResult(true, "已套用 /" + command + "（result=" + result + "）");
            }
            return new ApplyResult(false, "未生效：/" + command + " result=" + result
                    + "（数据包未装、filter 名不对或分布非法）");
        } catch (CommandSyntaxException e) {
            return new ApplyResult(false, "语法/状态错误：" + e.getMessage());
        } catch (Throwable t) {
            LOG.warn("[gameplay] 执行 /{} 失败: {}", command, t.toString());
            return new ApplyResult(false, "执行异常：" + t);
        }
    }

    private static boolean isInstalled(MinecraftServer server) {
        try {
            return server != null && server.getCommands().getDispatcher().getRoot().getChild(ROOT) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private record ApplyResult(boolean ok, String message) {}
}
