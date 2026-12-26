package net.jhjack.gameplay.tutorial.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import net.minecraft.resources.Identifier;

/** Annotations use native screenshot pixels, so crop, fullscreen and UI scale all agree. */
final class GuidePages {
    record Mark(int x, int y, int w, int h, String label, String text) {}
    record Page(String chapter, String title, String picture, int width, int height, int u, int v, int w, int h,
                Mark first, Mark second, String tip) {
        Identifier texture() {
            return Identifier.fromNamespaceAndPath("infinity_gameplay", "textures/guide/" + picture + ".png");
        }
    }
    private GuidePages() {}

    // Minecraft's normal wrapper breaks at the space inside a command and can
    // strand Chinese punctuation. Treat short commands and counters as one unit.
    private static final Pattern UNIT = Pattern.compile(
            "(?:/[a-z]+(?: [a-z]+)?|[a-zA-Z0-9×]+|「[^」]+」|.)[，。！？、」]*");

    static List<String> wrap(String text, int limit, ToIntFunction<String> width) {
        List<String> lines = new ArrayList<>();
        var matcher = UNIT.matcher(text);
        var line = new StringBuilder();
        int used = 0;
        while (matcher.find()) {
            String token = matcher.group();
            int pixels = width.applyAsInt(token);
            if (used + pixels > limit && !line.isEmpty()) {
                lines.add(line.toString().stripTrailing());
                line.setLength(0);
                used = 0;
            }
            if (line.isEmpty() && token.isBlank()) continue;
            line.append(token);
            used += pixels;
        }
        if (!line.isEmpty()) lines.add(line.toString().stripTrailing());
        return lines;
    }

    static final List<Page> ALL = List.of(
        new Page("开局", "一队一张卡，每次一人行动", "south", 1536, 864, 0, 0, 1536, 864,
            new Mark(8, 10, 346, 372, "认领这一棒",
                "左上角是队伍的 5×5 卡片。轮到你就采集、合成或完成进度。旁观时帮队友找材料、想路线。"),
            new Mark(1205, 352, 263, 40, "先看胜利条件",
                "图中只需连成一条线。横排、竖列或两条大对角线，任意一条的五格全部完成即可。"),
            "房主用 /relay bingo 开局。普通玩家开局前进服，等待分队即可。"),
        new Page("选线", "先找有把握的五格", "amber", 1536, 864, 0, 0, 376, 394,
            new Mark(31, 61, 303, 62, "绿色已经完成",
                "青队第一排已有两格变绿，还差三格。若凋灵骷髅头太难拿，先看看别的路线。"),
            new Mark(154, 184, 60, 58, "留一条备选线",
                "中心格同时属于四条线。图中要拿够 27 个，注意图标角上的数字。击杀、找结构和进度格要看具体条件。"),
            "默认按 Y 打开 Bingo 任务列表。改过按键时，在按键绑定里搜索 Bingo。"),
        new Page("复合目标", "八选四，还要收集几种？", "prismarine", 1536, 864, 280, 96, 884, 768,
            new Mark(610, 114, 281, 162, "悬停看候选",
                "把鼠标移到海晶石图标上。上方八个图标是候选物品，说明写着任选四种。若写着全部集齐，就要逐项完成。"),
            new Mark(615, 387, 242, 137, "进度 2 / 4",
                "楼梯和墙已打勾，再找两种不同的就行。多捡一面墙不会多算一种。列表很长时滚动滚轮。"),
            "可以先找海晶石，再试试用切石机做台阶。队友接棒时，已完成的种类仍然保留。"),
        new Page("随机维度", "先看方块，再看它长得像什么", "amber", 1536, 864, 350, 0, 1160, 635,
            new Mark(690, 497, 128, 70, "地表就是材料",
                "脚边能找到荧石，挖掉就能拿荧石粉。地面、树冠、建筑用料都会变，右侧的树冠下甚至有 TNT。"),
            new Mark(1227, 145, 275, 68, "从能做的开始",
                "先备原木、工作台和镐。需要精准采集时，在配方书里查本局的附魔书。配方随卡片变化，换维后仍可沿用。"),
            "路过好用的方块就带走。遇到允许飞行的维度，按进场提示起飞。"),
        new Page("交接", "把下一步留给队友", "south", 1536, 864, 910, 0, 626, 506,
            new Mark(1222, 12, 302, 77, "看右上角倒计时",
                "交接前把炉子、箱子里的物资收进背包。换棒时队友接手背包和进度，跟队进入新维度。单人队到点也会换维。"),
            new Mark(1203, 435, 321, 60, "先商量，再换维",
                "右侧列出双方进度。用 /tm 和队友沟通。默认每队至少一票通过 /relay vote，所有队伍换维不换人。至少三队时，/relay switch 可让本队单独换棒，每回合一次。"),
            "手动切换倒数 5 秒。「等待换维」表示落点还没准备好，等计时恢复再操作。"),
        new Page("速通辅助", "想不出下一步时，试试 /speedrun", "tasks", 1536, 888, 265, 162, 1006, 564,
            new Mark(418, 535, 72, 69, "双击锁定，右键停用",
                "这里选中了第 23 格。双击锁定后只跟踪它。右键暂停某格的推荐，再点恢复。用 /speedrun auto 回到自动推荐。"),
            new Mark(651, 298, 598, 55, "跟着材料走",
                "目标是楼梯，第一步却是收木板。看右边的数量与距离，再找金色高亮和边缘箭头。右上角设置可改声音和采集偏好。"),
            "需要服主开启速通、卡面公开且轮到你。受限模式只显示右上角的一条建议。"),
        new Page("浮岛练习场", "右键五个材料台，练一次交棒", "deck", 1536, 864, 0, 0, 1536, 864,
            new Mark(122, 338, 160, 97, "从最左边开始",
                "按 01 至 03 的顺序右键原木、木板和工作台。做出木镐后等 5 秒，你会换到下一棒的位置。"),
            new Mark(987, 339, 431, 101, "接上同一条线",
                "右键 04 的石头和 05 的熔炉，完成这一排。练习材料独立计数，正式局要自己挖掘和合成。"),
            "局外用 /tutorial 进入。/tutorial hint 看提示，/tutorial restart 重练，/tutorial leave 返回。")
    );
}
