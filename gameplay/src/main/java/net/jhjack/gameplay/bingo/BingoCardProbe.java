package net.jhjack.gameplay.bingo;

import java.lang.reflect.Method;
import net.jhjack.gameplay.GameplayConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 只读 Bingo 卡面（调试用）：通过 Bingo 2.15.1 官方 API 读取当前活动卡的 5×5 格。
 *
 * <p>链路（全部反射，不 import 任何 Bingo/Kotlin 类型）：
 *
 * <pre>
 * BingoApi.getINSTANCE() → IBingoApi.getCards() → ICardService.getActiveCard()
 *   → ICard.objective(x, y) → ICardEntry.getObjectiveId()/getObjectiveTier()
 *   → ICardObjective.hasTeamAchieved(队名)
 * </pre>
 *
 * <p>Bingo 未安装、版本不符、尚未生成卡面或反射失败时返回 {@code null}，只 WARN 一次，绝不影响主流程。
 * 「是否已达成」需要一个具体队名；队名取不到（没有队伍/反射失败）时只展示目标 id/tier，不显示达成状态。
 */
public final class BingoCardProbe {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static final String API_CLASS = "me.jfenn.bingo.api.BingoApi";
    private static final String API_INTERFACE = "me.jfenn.bingo.api.IBingoApi";
    private static final String CARD_SERVICE = "me.jfenn.bingo.api.card.ICardService";
    private static final String CARD = "me.jfenn.bingo.api.card.ICard";
    private static final String CARD_ENTRY = "me.jfenn.bingo.api.card.ICardEntry";
    private static final String CARD_OBJECTIVE = "me.jfenn.bingo.api.card.ICardObjective";
    private static final String TEAMS = "me.jfenn.bingo.api.data.IBingoTeams";
    private static final String TEAM = "me.jfenn.bingo.api.data.IBingoTeam";

    /** 5×5 卡面边长。 */
    public static final int SIZE = 5;

    private static boolean warned;

    private BingoCardProbe() {}

    /**
     * 一格：{@code x,y}、目标 id、档位、是否已达成（未知为 null）、{@code item} 格子的数量
     * （非 item 为 0）、复合目标的成员数（非复合/取不到为 0，0.6.0 起）、复合目标的显示名
     * （已由 Bingo 做过 {@code %min%}/{@code %max%} 替换；非复合为空串）。
     */
    public record Tile(int x, int y, String objectiveId, String tier, Boolean achieved, int count,
            int kinds, String label, String members, int faceCount) {}

    /** 一张卡的快照（{@code goal} 例如 {@code lines:1} / {@code items:25}，读不到为空串）。 */
    public record CardView(String cardId, long seed, List<Tile> tiles, String distribution, String goal) {}

    /**
     * 读当前活动卡；Bingo 不可用/无卡/反射失败返回 {@code null}（只 WARN 一次）。
     */
    public static CardView readActiveCard() {
        try {
            Class<?> apiClass = Class.forName(API_CLASS);
            Object api = apiClass.getMethod("getINSTANCE").invoke(null);
            if (api == null) {
                return null;
            }
            Class<?> apiInterface = Class.forName(API_INTERFACE);
            Object cardService = apiInterface.getMethod("getCards").invoke(api);
            if (cardService == null) {
                return null;
            }
            Class<?> serviceInterface = Class.forName(CARD_SERVICE);
            Object card = serviceInterface.getMethod("getActiveCard").invoke(cardService);
            if (card == null) {
                return null;
            }
            Class<?> cardInterface = Class.forName(CARD);
            Method objectiveMethod = cardInterface.getMethod("objective", int.class, int.class);

            String cardId = String.valueOf(cardInterface.getMethod("getId").invoke(card));
            Object seed = cardInterface.getMethod("getSeed").invoke(card);
            long seedValue = seed instanceof Number number ? number.longValue() : 0L;

            String teamName = firstTeamName(api, apiInterface);
            Class<?> entryInterface = Class.forName(CARD_ENTRY);
            Class<?> objectiveInterface = Class.forName(CARD_OBJECTIVE);
            Method objectiveIdMethod = entryInterface.getMethod("getObjectiveId");
            Method tierMethod = entryInterface.getMethod("getObjectiveTier");
            Method achievedMethod = objectiveInterface.getMethod("hasTeamAchieved", String.class);

            // 0.5.0：从 BingoCard#getObjectives() 里读 ItemEntry#getItemCount()，
            // 用于验证「item 格子数量随机化」是否生效（官方 ICardEntry 不暴露数量）。
            java.util.Map<?, ?> objectives = internalObjectives(card);
            List<Tile> tiles = new ArrayList<>(SIZE * SIZE);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    Object entry = objectiveMethod.invoke(card, x, y);
                    if (entry == null) {
                        tiles.add(new Tile(x, y, "<null>", "-", null, 0, 0, "", "", -1));
                        continue;
                    }
                    String objectiveId = String.valueOf(objectiveIdMethod.invoke(entry));
                    Object tier = tierMethod.invoke(entry);
                    String tierName = tier == null ? "?" : tier.toString();
                    Boolean achieved = null;
                    if (teamName != null) {
                        try {
                            Object value = achievedMethod.invoke(entry, teamName);
                            achieved = value instanceof Boolean bool ? bool : null;
                        } catch (Throwable ignored) {
                            // 该格未达成/队名不匹配等：只跳过达成状态，不影响卡面读取。
                        }
                    }
                    Object objective = objectives.get(objectiveId);
                    java.util.List<String> memberIds = CompositeGoalRandomizer.members(objective);
                    tiles.add(new Tile(x, y, objectiveId, tierName, achieved,
                            itemCount(objectives, objectiveId),
                            memberIds.size(),
                            compositeDisplayText(objectives, objectiveId),
                            joinMembers(memberIds),
                            faceCount(objectives, objectiveId)));
                }
            }
            String distribution = optionsDistribution(card);
            String goal = optionsGoal(card);
            return new CardView(cardId, seedValue, tiles, distribution, goal);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("[gameplay] 反射读取 Bingo 卡面失败（/gameplay bingo card 暂不可用）: {}", t.toString());
            }
            return null;
        }
    }

    /** 复合目标的成员 id 列表（最多展示 10 个，用“、”连接）。 */
    private static String joinMembers(java.util.List<String> members) {
        if (members == null || members.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (String id : members) {
            if (shown > 0) {
                sb.append('、');
            }
            sb.append(id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id);
            if (++shown >= 10) {
                if (members.size() > shown) {
                    sb.append("…");
                }
                break;
            }
        }
        return sb.toString();
    }

    /**
     * 复合目标（{@code all_of}/{@code one_of}/{@code some_of}）的显示名（已由 Bingo 做过
     * {@code %min%}/{@code %max%} 替换）；不是复合目标/取不到返回空串。
     */
    private static String compositeDisplayText(java.util.Map<?, ?> objectives, String objectiveId) {
        if (objectives == null || objectives.isEmpty() || objectiveId == null) {
            return "";
        }
        try {
            Object objective = objectives.get(objectiveId);
            if (objective == null) {
                return "";
            }
            Object display = objective.getClass().getMethod("getDisplay").invoke(objective);
            if (display == null) {
                return "";
            }
            Object name = display.getClass().getMethod("getName").invoke(display);
            if (name == null) {
                return "";
            }
            Object component = name.getClass().getMethod("getValue").invoke(name);
            return component instanceof net.minecraft.network.chat.Component text
                    ? text.getString() : String.valueOf(component);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 该卡 options 里的 {@code itemDistribution}（S/A/B/C/D 每档抽几格）；取不到返回空串。 */
    private static String optionsDistribution(Object card) {
        try {
            Object options = card.getClass().getMethod("getOptions").invoke(card);
            if (options == null) {
                return "";
            }
            Object value = options.getClass().getMethod("getItemDistribution").invoke(options);
            return value == null ? "" : value.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 读 Bingo 的 {@code winCondition}（打几张卡），规范成 {@code cards:N} / {@code infinite}
     * / {@code replace_goals}；读不到返回空串。
     */
    public static String winCondition() {
        try {
            Object optionsService = optionsService();
            if (optionsService == null) {
                return "";
            }
            Object value = optionsService.getClass().getMethod("getWinCondition").invoke(optionsService);
            if (value == null) {
                return "";
            }
            Object cards = readInt(value, "getCards");
            if (cards instanceof Integer count) {
                return "cards:" + count;
            }
            return value.getClass().getSimpleName()
                    .replace("$", "")
                    .toLowerCase(java.util.Locale.ROOT);
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 把 {@code winCondition} 设为 {@code cards:N}（走官方 API {@code IOptionsService#setWinCondition}）。
     *
     * @return 实际生效的值；失败返回 {@code null}
     */
    public static String setWinConditionCards(int cards) {
        try {
            Object optionsService = optionsService();
            if (optionsService == null) {
                return null;
            }
            Object condition = Class.forName("me.jfenn.bingo.api.options.BingoWinCondition$Cards")
                    .getConstructor(int.class).newInstance(Math.max(1, cards));
            Class<?> base = Class.forName("me.jfenn.bingo.api.options.BingoWinCondition");
            optionsService.getClass().getMethod("setWinCondition", base)
                    .invoke(optionsService, condition);
            return winCondition();
        } catch (Throwable t) {
            LOG.warn("[gameplay] 反射设置 Bingo winCondition 失败: {}", t.toString());
            return null;
        }
    }

    /** Bingo 的 {@code IOptionsService}（{@code BingoApi.getINSTANCE().getOptions()}）。 */
    private static Object optionsService() throws Exception {
        Class<?> apiClass = Class.forName(API_CLASS);
        Object api = apiClass.getMethod("getINSTANCE").invoke(null);
        if (api == null) {
            return null;
        }
        return Class.forName(API_INTERFACE).getMethod("getOptions").invoke(api);
    }

    /**
     * 把当前活动卡的 goal 改成指定值（{@code lines:N} / {@code items:N} / {@code full_card}）。
     *
     * <p>为什么需要它：Bingo 2.15.1 的 {@code /bingo goal lines N} / {@code /bingo goal items N}
     * 命令是坏的（{@code Expected integer}，见 docs/bingo-win-condition.md），运行期改 goal 只能反射。
     *
     * <p>安全性：{@code card.getOptions()} 就是 {@code BingoOptions.cards[i]} 的同一实例，
     * 所以改完会顺带被 Bingo 自己持久化到 {@code game-options.json}；调用方应只在 PREGAME 调用
     * （PLAYING 时改 goal 可能让已完成的线立刻判胜）。
     *
     * @return 实际生效的 goal（{@code lines:N} 形式）；失败返回 {@code null}
     */
    public static String setActiveCardGoal(String goal) {
        String normalized = GameplayConfig.normalizeCardGoal(goal);
        try {
            Class<?> apiClass = Class.forName(API_CLASS);
            Object api = apiClass.getMethod("getINSTANCE").invoke(null);
            if (api == null) {
                return null;
            }
            Class<?> apiInterface = Class.forName(API_INTERFACE);
            Object cardService = apiInterface.getMethod("getCards").invoke(api);
            if (cardService == null) {
                return null;
            }
            Object card = Class.forName(CARD_SERVICE).getMethod("getActiveCard").invoke(cardService);
            if (card == null) {
                return null;
            }
            Object options = card.getClass().getMethod("getOptions").invoke(card);
            if (options == null) {
                return null;
            }
            Class<?> goalBase = Class.forName("me.jfenn.bingo.api.options.BingoGoal");
            Object goalInstance;
            if ("full_card".equals(normalized)) {
                goalInstance = Class.forName("me.jfenn.bingo.api.options.BingoGoal$Items")
                        .getConstructor(int.class).newInstance(25);
            } else {
                int colon = normalized.indexOf(':');
                String type = normalized.substring(0, colon);
                int count = Integer.parseInt(normalized.substring(colon + 1));
                String className = "me.jfenn.bingo.api.options.BingoGoal$"
                        + ("lines".equals(type) ? "Lines" : "Items");
                goalInstance = Class.forName(className).getConstructor(int.class).newInstance(count);
            }
            options.getClass().getMethod("setGoal", goalBase).invoke(options, goalInstance);
            return optionsGoal(card);
        } catch (Throwable t) {
            LOG.warn("[gameplay] 反射设置 Bingo 卡面 goal 失败: {}", t.toString());
            return null;
        }
    }

    /**
     * 该卡 options 里的 {@code goal}，规范成 {@code lines:N} / {@code items:N}；取不到返回空串。
     *
     * <p>Bingo 的 {@code BingoGoal} 是 Kotlin sealed class（{@code $Lines} / {@code $Items}），
     * 官方 API 不暴露 goal 的读取，只能反射 {@code getOptions().getGoal()}。
     */
    static String optionsGoal(Object card) {
        try {
            Object options = card.getClass().getMethod("getOptions").invoke(card);
            if (options == null) {
                return "";
            }
            Object goal = options.getClass().getMethod("getGoal").invoke(options);
            if (goal == null) {
                return "";
            }
            Object lines = readInt(goal, "getLines");
            if (lines instanceof Integer value) {
                return "lines:" + value;
            }
            Object items = readInt(goal, "getItems");
            if (items instanceof Integer value) {
                return "items:" + value;
            }
            return "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static Object readInt(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 内部 {@code BingoCard#getObjectives()}（官方 API 不暴露）；取不到返回空 Map。 */
    private static java.util.Map<?, ?> internalObjectives(Object card) {
        try {
            Object value = card.getClass().getMethod("getObjectives").invoke(card);
            if (value instanceof java.util.Map<?, ?> map) {
                return map;
            }
        } catch (Throwable ignored) {
            // 只读展示用：拿不到就不显示数量。
        }
        return java.util.Map.of();
    }

    /** {@code BingoObjective.ItemEntry#getItemCount()}；不是 item 目标/取不到返回 0。 */
    private static int itemCount(java.util.Map<?, ?> objectives, String objectiveId) {
        if (objectives == null || objectives.isEmpty() || objectiveId == null) {
            return 0;
        }
        try {
            Object objective = objectives.get(objectiveId);
            if (objective == null) {
                return 0;
            }
            Object value = objective.getClass().getMethod("getItemCount").invoke(objective);
            return value instanceof Number number ? number.intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * 0.9.26：卡面（地图）上<b>画出来的</b>数量 —— Bingo 的 {@code MapRenderService} 用
     * {@code ObjectiveDisplay.Resolved#getItem()#getCount()} 画格子数字，所以这里读的就是
     * 玩家看到的数字。用来和 {@link #itemCount}（判定阈值）对比，验证「显示 == 实际所需」。
     *
     * <p>只读展示用：不是 item 目标 / 读不到（无 display、无 item、反射失败）返回 {@code -1}。
     */
    private static int faceCount(java.util.Map<?, ?> objectives, String objectiveId) {
        if (objectives == null || objectives.isEmpty() || objectiveId == null) {
            return -1;
        }
        try {
            Object objective = objectives.get(objectiveId);
            if (objective == null) {
                return -1;
            }
            // 0.9.26 修正：JSON 里显式写了 display（尤其 infinity_extra_goals 的 many_*：自带
            // item + 名字/范围文本）时，Bingo 的 ObjectiveDisplayService.resolve 会用
            // data.display.item 以 count=1 创建图标，且名字用 JSON 文本（不追加 xN）——
            // 地图上的数字是「图标数量 1」，不是判定阈值。这类格子改为按「显示文本里的范围」
            // 校验（见 describe() 的 range 分支），不能拿图标数量去比 itemCount。
            Object data = objective.getClass().getMethod("getData").invoke(objective);
            if (data != null) {
                Object dataDisplay = data.getClass().getMethod("getDisplay").invoke(data);
                if (dataDisplay != null) {
                    return -1;
                }
            }
            Object display = objective.getClass().getMethod("getDisplay").invoke(objective);
            if (display == null) {
                return -1;
            }
            Object item = display.getClass().getMethod("getItem").invoke(display);
            if (item == null) {
                return -1;
            }
            Object value = item.getClass().getMethod("getCount").invoke(item);
            return value instanceof Number number ? number.intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * 从卡面显示文本里解析「数量范围」（如 {@code 收集 4~16 个粗铜} → {@code [4,16]}）。
     *
     * <p>0.9.26：JSON 显式 display 的 item 目标（{@code infinity_extra_goals} 的 {@code many_*}）
     * 由 Bingo 用 JSON 文本做名字、图标数量恒 1，地图上不会画判定阈值；它们的判定阈值是
     * JSON {@code count}（{@code NumberProvider.random}）解析出的随机值，玩家需要的是「范围内的数量」。
     * 因此这类格子用「判定阈值是否落在显示范围」来校验。
     *
     * @return {@code [min,max]}；文本里没有可解析范围（或 min&gt;max）时返回 {@code null}
     */
    static int[] rangeOf(String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("([0-9]+)\\s*[~\\uFF5E]\\s*([0-9]+)")
                .matcher(label);
        if (!matcher.find()) {
            return null;
        }
        try {
            int min = Integer.parseInt(matcher.group(1));
            int max = Integer.parseInt(matcher.group(2));
            return min <= max ? new int[] {min, max} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 取任意一队名（Bingo 的 {@code IBingoTeams} 首个队伍 id）；取不到返回 {@code null}。 */
    private static String firstTeamName(Object api, Class<?> apiInterface) {
        try {
            Object teams = apiInterface.getMethod("getTeams").invoke(api);
            if (!(teams instanceof Iterable<?> iterable)) {
                return null;
            }
            Class<?> teamInterface = Class.forName(TEAM);
            Method idMethod = teamInterface.getMethod("getId");
            for (Object team : iterable) {
                if (team != null) {
                    Object id = idMethod.invoke(team);
                    if (id != null) {
                        return id.toString();
                    }
                }
            }
        } catch (Throwable ignored) {
            // 没有队伍/接口变动：跳过「已达成」展示即可。
        }
        return null;
    }

    /**
     * 卡面档位统计（调试/验证用）：{@code "档位统计：S=0 A=0 B=0 C=0 D=25（共 25 格）"}。
     *
     * <p>{@code /bingo difficulty} 之后调用它，可以确认分布真的作用到了「重生成后」的卡面：
     * 若数据包把 719 项全放 D、分布 {@code [0,0,0,0,25]}，应看到 D=25。
     *
     * @return 统计字符串；Bingo 不可用/无卡时返回 {@code null}
     */
    public static String tierSummary() {
        CardView card = readActiveCard();
        if (card == null) {
            return null;
        }
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        int freeSpace = 0;
        for (Tile tile : card.tiles()) {
            String tier = tile.tier() == null ? "?" : tile.tier();
            counts.merge(tier, 1, Integer::sum);
            if (tile.objectiveId() != null && tile.objectiveId().contains("free_space")) {
                freeSpace++;
            }
        }
        StringBuilder sb = new StringBuilder("档位统计：");
        boolean first = true;
        for (String tier : new String[] {"S", "A", "B", "C", "D"}) {
            Integer count = counts.get(tier);
            if (count == null) {
                continue;
            }
            if (!first) {
                sb.append(' ');
            }
            sb.append(tier).append('=').append(count);
            first = false;
        }
        for (java.util.Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (java.util.Arrays.asList("S", "A", "B", "C", "D").contains(entry.getKey())) {
                continue;
            }
            if (!first) {
                sb.append(' ');
            }
            sb.append(entry.getKey()).append('=').append(entry.getValue());
            first = false;
        }
        if (first) {
            sb.append("（无）");
        }
        sb.append("（共 ").append(card.tiles().size()).append(" 格");
        if (freeSpace > 0) {
            sb.append("，其中 free_space=").append(freeSpace);
        }
        sb.append("）");
        return sb.toString();
    }

    /** 给 {@code /gameplay bingo card} 的中文多行输出。 */
    public static String describe() {
        CardView card = readActiveCard();
        if (card == null) {
            return "Bingo 不可用或当前没有活动卡面（未安装 / 版本不符 / 尚未进入 pregame 之后）。";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Bingo 卡面：id=").append(card.cardId()).append("，seed=").append(card.seed());
        if (card.distribution() != null && !card.distribution().isEmpty()) {
            sb.append("，goal=").append(card.goal() == null || card.goal().isEmpty() ? "?" : card.goal())
                .append("，分布=").append(card.distribution());
        }
        int minecraftCount = 0;
        int otherCount = 0;
        int achievedCount = 0;
        int multiCount = 0;
        int maxCount = 0;
        int compositeCount = 0;
        int minKinds = Integer.MAX_VALUE;
        int maxKinds = 0;
        int faceMismatch = 0;
        int faceChecked = 0;
        int faceSkipped = 0;
        for (Tile tile : card.tiles()) {
            sb.append('\n').append(tile.x()).append(',').append(tile.y())
                    .append(" = ").append(tile.objectiveId())
                    .append(" [").append(tile.tier()).append(']');
            if (tile.kinds() > 0) {
                // 0.6.0：复合目标（all_of/one_of/some_of）的成员数，能读到就显示。
                sb.append("（").append(tile.kinds()).append(" 种）");
                compositeCount++;
                minKinds = Math.min(minKinds, tile.kinds());
                maxKinds = Math.max(maxKinds, tile.kinds());
            }
            if (tile.label() != null && !tile.label().isEmpty()) {
                sb.append("「").append(tile.label()).append("」");
            }
            if (tile.members() != null && !tile.members().isEmpty()) {
                sb.append(" [").append(tile.members()).append(']');
            }
            if (tile.count() > 0) {
                sb.append(" ×").append(tile.count());
                if (tile.faceCount() >= 0) {
                    // 0.9.26：括号里是「卡面/地图实际画出来的数字」，应与 ×N（判定阈值）相等。
                    faceChecked++;
                    sb.append("（绘制=").append(tile.faceCount()).append('）');
                    if (tile.faceCount() != tile.count()) {
                        faceMismatch++;
                        sb.append("！显示≠判定");
                    }
                } else {
                    // JSON 显式 display 的 item 格（many_* 等）：Bingo 图标数量恒 1、名字是
                    // JSON 文本（如「收集 4~16 个粗铜」），阈值是随机解析值。改为校验
                    // 「判定阈值是否落在显示文本的范围里」。
                    int[] range = rangeOf(tile.label());
                    if (range != null) {
                        faceChecked++;
                        sb.append("（范围=").append(range[0]).append('~').append(range[1]).append('）');
                        if (tile.count() < range[0] || tile.count() > range[1]) {
                            faceMismatch++;
                            sb.append("！数量越界");
                        }
                    } else {
                        // 没有可解析的范围（纯自定义文本/图标目标）：无法自动校验，只计数供人工看。
                        faceSkipped++;
                    }
                }
                if (tile.count() > 1) {
                    multiCount++;
                }
                if (tile.count() > maxCount) {
                    maxCount = tile.count();
                }
            }
            if (tile.achieved() != null) {
                if (tile.achieved()) {
                    achievedCount++;
                    sb.append(" ✓");
                } else {
                    sb.append(" ·");
                }
            }
            if (tile.objectiveId() != null && tile.objectiveId().startsWith("minecraft:")) {
                minecraftCount++;
            } else {
                otherCount++;
            }
        }
        if (maxCount > 0) {
            sb.append("\n数量：需要多个的格子 ").append(multiCount).append(" 个，最大 ×").append(maxCount);
        }
        if (faceChecked > 0) {
            sb.append("\n显示校验：").append(faceChecked).append(" 个可校验 item 格");
            if (faceMismatch == 0) {
                // ASCII 标记 [OK]/[MISMATCH]，方便 PS5.1 e2e 脚本（ASCII-only）做断言。
                sb.append("，卡面显示数量 == 判定阈值 [OK]");
            } else {
                // 0.9.26 的回归信号：卡面显示数量与判定阈值不一致（历史上是「第二趟随机化」造成的）。
                sb.append("，其中 ").append(faceMismatch).append(" 格显示≠判定 [MISMATCH]");
            }
            if (faceSkipped > 0) {
                // JSON 显式 display 且文本里没有可解析范围（纯自定义文本/图标目标）：不参与自动校验。
                sb.append("（另 ").append(faceSkipped).append(" 个 JSON 显式 display 目标无法自动校验，见 labels）");
            }
        }
        if (compositeCount > 0) {
            sb.append("\n复合目标：").append(compositeCount).append(" 格，成员数 ")
                    .append(minKinds).append("~").append(maxKinds)
                    .append("（all_of/one_of/some_of，K 由卡种子随机）");
        }
        sb.append("\n统计：minecraft:* 方块/物品目标 ").append(minecraftCount).append(" 格；")
                .append("非 minecraft:*（复合/统计/进度/积分/免费格）").append(otherCount).append(" 格");
        if (achievedCount > 0) {
            sb.append("；已达成 ").append(achievedCount).append(" 格");
        }
        return sb.toString();
    }

    /** 测试用：复位「只警告一次」的标记。 */
    static void resetWarning() {
        warned = false;
    }
}
