package net.jhjack.gameplay.tutorial;

import java.util.List;

/** One private, simulated row. The clock counts game ticks, as in Relay. */
public final class Practice {
    public static final List<String> GOALS = List.of("原木 ×3", "工作台", "木镐", "圆石 ×8", "熔炉");
    private static final List<String> STEPS = List.of(
            "走到最左边的 01 号牌前，右键原木。先备齐 3 根，够做一套工具。",
            "向右走一站，右键木板。3 根原木拆成 12 块木板，用 4 块做工作台。",
            "右键工作台。用 2 块木板做 4 根木棍，再用 3 块木板和 2 根木棍做木镐。",
            "你接棒了！右键石头，用上棒留下的木镐取 8 块圆石。正式局要自己挖。",
            "右键熔炉。正式局在工作台里用 8 块圆石围一圈，中间留空。",
            "五格连线！正式局看左上角整张卡。输入 /tutorial leave 回到来处。");
    public static final List<String> STOCK = List.of("空手出发", "原木 ×3", "工作台 · 木板 ×8",
            "木镐 · 工作台 · 木板 ×3 · 木棍 ×2", "圆石 ×8 · 木镐 · 工作台", "熔炉 · 木镐 · 工作台");
    private int stage;
    private int clock;

    public static int station(int x, int z) {
        if (z != 0 || x < -8 || x > 8 || x % 4 != 0) return -1;
        return (x + 8) / 4;
    }

    public boolean tap(int index) {
        if (stage == GOALS.size() || clock > 0 || index != stage) return false;
        if (++stage == 3) clock = 100;
        return true;
    }

    public boolean tick() { return clock > 0 && --clock == 0; }
    public int stage() { return stage; }
    public int seconds() { return (clock + 19) / 20; }
    public String hint() {
        return clock > 0 ? "交棒演练 · 还有 " + seconds() + " 秒。告诉队友「木镐做好了，下一步挖 8 个圆石」。"
                : STEPS.get(stage);
    }
}
