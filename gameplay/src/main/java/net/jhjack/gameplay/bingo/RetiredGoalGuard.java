package net.jhjack.gameplay.bingo;

import com.mojang.brigadier.CommandDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 「退役物品目标」自检与自愈（0.9.21，0.9.30 扩展生物头颅）。
 *
 * <h2>为什么需要</h2>
 *
 * <p>0.9.18 起，22 张音乐唱片与 9 张结构探险家地图从随机物品池（{@code infinity_all_items}）移出，
 * 改为 {@code one_of_music_disc} / {@code one_of_explorer_map}（任意 1 张即可）；0.9.30 起 6 个生物头颅
 * 也从随机池移出，改为 {@code one_of_mob_head}（6 选 1，任意 1 个即完成）。但实测仍可能看到
 * <b>单张唱片 / 单张地图 / 单个头颅</b>的物品目标，原因是卡面并非每次都按当前数据包重掷：
 *
 * <ul>
 *   <li>加载存档时，Bingo 会恢复持久化的旧卡；</li>
 *   <li>新世界也可能沿用配置目录内旧的 {@code infinity_all_items.tierlist.json}，混入单项铜方块；</li>
 *   <li>服务端仍装着旧版 gameplay jar（{@code infinity_all_items} 里还有唱片/地图）时，
 *       无论怎么重掷都会出现单品目标；</li>
 *   <li>存档里残留旧版 {@code datapacks/infinity-bingo.zip}（0.4.0 时代的打平版）时，tierlist 可能与 jar 不一致。</li>
 * </ul>
 *
 * <p>本类只做两件事：
 *
 * <ol>
 *   <li><b>检测</b>：读当前活动卡，找出单项唱片、结构地图、生物头颅及铜方块；</li>
 *   <li><b>自愈</b>：处于 <b>PREGAME</b> 且该卡还没重掷过时，执行 {@code /bingo card seed <随机 long>} 重掷一次卡面，
 *       让旧持久化卡被当前（干净的）tierlist 取代。每张卡最多重掷 {@link #MAX_REROLLS_PER_CARD} 次；
 *       重掷后仍然出现（= 服务端数据包/版本问题）则只 WARN，不再反复重掷。</li>
 * </ol>
 *
 * <p>不改变任何游戏规则、不改 tierlist、不碰 {@code quarantined()} 之类的其它守卫；
 * 全部反射式读取（{@link BingoCardProbe}），Bingo 未安装时完全不动作。
 */
public final class RetiredGoalGuard {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 每张卡最多重掷次数（防止卡面本身有问题时无限重掷）。 */
    static final int MAX_REROLLS_PER_CARD = 2;

    /** 0.9.18 起从随机池移出的 22 张音乐唱片。 */
    private static final Set<String> RETIRED_MUSIC_DISCS = Set.of(
            "minecraft:music_disc_11",
            "minecraft:music_disc_13",
            "minecraft:music_disc_5",
            "minecraft:music_disc_blocks",
            "minecraft:music_disc_bounce",
            "minecraft:music_disc_cat",
            "minecraft:music_disc_chirp",
            "minecraft:music_disc_creator",
            "minecraft:music_disc_creator_music_box",
            "minecraft:music_disc_far",
            "minecraft:music_disc_lava_chicken",
            "minecraft:music_disc_mall",
            "minecraft:music_disc_mellohi",
            "minecraft:music_disc_otherside",
            "minecraft:music_disc_pigstep",
            "minecraft:music_disc_precipice",
            "minecraft:music_disc_relic",
            "minecraft:music_disc_stal",
            "minecraft:music_disc_strad",
            "minecraft:music_disc_tears",
            "minecraft:music_disc_wait",
            "minecraft:music_disc_ward");

    /** 0.9.18 起从随机池移出的 9 张结构探险家地图。 */
    private static final Set<String> RETIRED_EXPLORER_MAPS = Set.of(
            "minecraft:abandoned_camp_map",
            "minecraft:buried_ancient_city_map",
            "minecraft:buried_mineshaft_map",
            "minecraft:buried_treasure_map",
            "minecraft:buried_trial_chambers_map",
            "minecraft:desert_pyramid_map",
            "minecraft:jungle_pyramid_map",
            "minecraft:warm_ocean_ruins_map",
            "minecraft:woodland_mansion_map");

    /**
     * 0.9.30 起从随机池移出的 6 个生物头颅（改由 {@code one_of_mob_head} 6 选 1 负责）。
     * 旧存档 {@code bingo.db} 里持久化的卡可能仍带「单品头颅」格，本守卫会把它重掷掉。
     */
    private static final Set<String> RETIRED_MOB_HEADS = Set.of(
            "minecraft:creeper_head",
            "minecraft:dragon_head",
            "minecraft:piglin_head",
            "minecraft:skeleton_skull",
            "minecraft:wither_skeleton_skull",
            "minecraft:zombie_head");

    /** 已经处理过的卡（cardId → 已重掷次数），上限 {@link #MAX_TRACKED_CARDS} 条，避免长期运行堆积。 */
    private static final ConcurrentHashMap<String, Integer> HANDLED_CARDS = new ConcurrentHashMap<>();
    private static final int MAX_TRACKED_CARDS = 64;

    private static String lastResult = "尚未检查";

    private RetiredGoalGuard() {}

    // ------------------------------------------------------------------ 纯函数（单测直接调）

    /** Test the actual block registry, keeping copper equipment, ingots, nuggets and raw copper. */
    static boolean copperBlock(String id) {
        if (!id.contains("copper") && !id.endsWith("lightning_rod")) return false;
        Identifier key = Identifier.tryParse(id);
        return key != null && key.getNamespace().equals("minecraft") && BuiltInRegistries.BLOCK.containsKey(key);
    }

    /** 单项目标的退役名单。复合目标的子项不经此检查。 */
    public static boolean isRetiredObjective(String objectiveId) {
        if (objectiveId == null || objectiveId.isBlank()) {
            return false;
        }
        return RETIRED_MUSIC_DISCS.contains(objectiveId)
                || RETIRED_EXPLORER_MAPS.contains(objectiveId)
                || RETIRED_MOB_HEADS.contains(objectiveId)
                || copperBlock(objectiveId);
    }

    /** 卡片上所有退役单品目标的 objective id（按格顺序，可能重复；空列表 = 干净）。 */
    public static List<String> findRetired(BingoCardProbe.CardView card) {
        List<String> found = new ArrayList<>();
        if (card == null || card.tiles() == null) {
            return found;
        }
        for (BingoCardProbe.Tile tile : card.tiles()) {
            if (tile == null) {
                continue;
            }
            if (isRetiredObjective(tile.objectiveId())) {
                found.add(tile.objectiveId());
            }
        }
        return found;
    }

    /** 退役目标的种类数（去重），用于日志/状态行。 */
    public static int retiredKindCount(List<String> retired) {
        if (retired == null || retired.isEmpty()) {
            return 0;
        }
        return (int) retired.stream().distinct().count();
    }

    // ------------------------------------------------------------------ 运行时

    /**
     * 每个守卫周期调用一次（PREGAME 时由 {@link BingoPoolGuard#tick} 调用）。
     *
     * @return 本次是否执行了重掷
     */
    public static boolean tick(MinecraftServer server, boolean managed) {
        BingoCardProbe.CardView card = BingoCardProbe.readActiveCard();
        if (card == null) {
            lastResult = "读不到活动卡（Bingo 未安装/未建卡），跳过";
            return false;
        }
        List<String> retired = findRetired(card);
        if (!managed) retired.removeIf(RetiredGoalGuard::copperBlock);
        if (retired.isEmpty()) {
            lastResult = "干净（卡面 " + card.cardId() + " 无退役单品目标）";
            return false;
        }
        int kinds = retiredKindCount(retired);
        String sample = retired.stream().distinct().limit(3).reduce((a, b) -> a + ", " + b).orElse("");
        String cardId = card.cardId();
        int already = HANDLED_CARDS.getOrDefault(cardId, 0);
        if (already >= MAX_REROLLS_PER_CARD) {
            lastResult = "仍然发现 " + kinds + " 种退役单品目标（" + sample + "），已重掷 " + already
                    + " 次仍未清除 —— 请确认服务端 gameplay jar 版本（≥0.9.30 生物头颅 / ≥0.9.18 唱片与结构地图）、"
                    + "且存档 datapacks 里没有旧的 infinity-bingo.zip";
            LOG.warn("[gameplay] 退役目标自检：卡面 {} 仍有 {} 种退役单品目标（{}），已重掷 {} 次仍未清除；"
                    + "请检查服务端 gameplay jar 版本与存档里的旧数据包", cardId, kinds, sample, already);
            return false;
        }
        if (HANDLED_CARDS.size() > MAX_TRACKED_CARDS) {
            HANDLED_CARDS.clear();
        }
        boolean ok = rerollCardSeed(server);
        HANDLED_CARDS.put(cardId, already + 1);
        if (ok) {
            lastResult = "发现 " + kinds + " 种退役单品目标（" + sample + "），已重掷卡面（第 "
                    + (already + 1) + " 次）";
            LOG.warn("[gameplay] 退役目标自检：卡面 {} 出现 {} 种退役单品目标（{}）；已执行 /bingo card seed 重掷"
                            + "（第 {} 次，可能是 bingo.db 恢复的旧卡或旧版 jar/数据包）",
                    cardId, kinds, sample, already + 1);
        } else {
            lastResult = "发现 " + kinds + " 种退役单品目标（" + sample + "），但重掷命令执行失败";
            LOG.warn("[gameplay] 退役目标自检：卡面 {} 出现退役单品目标（{}），/bingo card seed 执行失败",
                    cardId, sample);
        }
        return ok;
    }

    /** 执行 {@code /bingo card seed <随机 long>}；成功返回 true。 */
    static boolean rerollCardSeed(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        long seed = ThreadLocalRandom.current().nextLong();
        String command = "bingo card seed " + seed;
        try {
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
            dispatcher.execute(command, source);
            LOG.info("[gameplay] 已重掷 Bingo 卡种子：{}", seed);
            return true;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 重掷 Bingo 卡种子失败：{}", t.toString());
            return false;
        }
    }

    /** {@code /gameplay bingo status} 的一行。 */
    public static String status() {
        return "退役目标自检（唱片/结构地图/生物头颅/铜方块）：" + lastResult;
    }

    /** 单测/重载用：清空「已处理卡」记录。 */
    public static void reset() {
        HANDLED_CARDS.clear();
        lastResult = "尚未检查";
    }
}
