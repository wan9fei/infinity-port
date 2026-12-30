package net.jhjack.gameplay.speedrun.client;

import static com.mojang.blaze3d.platform.InputConstants.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.RecipeTree;
import net.jhjack.gameplay.speedrun.RecipeTree.Node;
import net.jhjack.gameplay.speedrun.Routes;
import net.jhjack.gameplay.speedrun.client.ItemDetails.Page;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** Two independent scroll regions. All hit tests use the same GUI coordinates as the renderer. */
final class RecipePanel {
    private static final int TEXT = 0xFFF1F6FF, MUTED = 0xFFABBDD2, GREEN = 0xFF93E8AB,
            AQUA = 0xFF76E2D7, GOLD = 0xFFFFDB75, LINE = 0xFF375066;
    private static final int ROW = 26;
    private final List<Page> pages;
    private final Map<String, ItemStack> icons = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();
    private final ArrayDeque<Page> history = new ArrayDeque<>();
    private final String title;
    private final Font font;
    private int selected, pageStart, scroll;
    private RecipeTree tree;
    private List<Row> visible = List.of();
    private final BitSet collapsed = new BitSet();
    private Layout layout;
    private long sent;
    final Screen owner;
    int serial;
    String message;

    record Row(int index, int depth, boolean branch) {}
    record Layout(int left, int right, int top, int bottom, int split, int rows) {
        static Layout fit(int width, int height, boolean tabs) {
            int span = Math.min(500, width - 18);
            int left = (width - span) / 2;
            int rows = Math.clamp((height - 114) / ROW, 1, 9);
            int body = 98 + rows * ROW;
            int top = (height - body) / 2;
            return new Layout(left, left + span, top, top + body, left + (tabs ? Math.min(144, span / 3) : 0), rows);
        }

        int row(int y) {
            int n = y - top - 51;
            return n < 0 || n >= rows * ROW ? -1 : n / ROW;
        }
    }

    RecipePanel(Screen owner, String title, List<Page> pages) {
        this.owner = owner;
        this.title = title;
        this.pages = List.copyOf(pages);
        this.font = owner.getFont();
        layout = Layout.fit(owner.width, owner.height, pages.size() > 1);
    }

    static List<Row> rows(List<Node> nodes, BitSet collapsed) {
        var out = new ArrayList<Row>();
        int[] depths = new int[nodes.size()];
        var hidden = new BitSet();
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            int p = node.parent();
            if (p >= i || p < -1 || (i == 0) != (p == -1) || node.key() == null || node.action() == null
                    || node.station() == null || node.count() <= 0) throw new IllegalArgumentException("invalid recipe tree");
            if (p >= 0) {
                depths[i] = depths[p] + 1;
                if (hidden.get(p) || collapsed.get(p)) hidden.set(i);
            }
            if (!hidden.get(i)) out.add(new Row(i, depths[i], i + 1 < nodes.size() && nodes.get(i + 1).parent() == i));
        }
        return List.copyOf(out);
    }

    boolean accept(RecipeTree result) {
        if (result == null || result.nodes().isEmpty() || result.nodes().size() > 96 || result.choices() < 1
                || result.choice() < 0 || result.choice() >= result.choices()) return false;
        visible = rows(result.nodes(), collapsed);
        tree = result;
        message = "";
        return true;
    }

    private Page current() { return history.isEmpty() ? pages.get(selected) : history.getLast(); }

    void select(int index, int choice) {
        selected = Math.floorMod(index, pages.size());
        pageStart = Math.clamp(pageStart, Math.max(0, selected + 1 - layout.rows), selected);
        scroll = 0;
        collapsed.clear();
        tree = null;
        visible = List.of();
        sent = System.nanoTime();
        message = "正在读取本局配方…";
        ItemDetails.query(current(), choice);
    }

    private void tab(int index) {
        history.clear();
        select(index, 0);
    }

    private void alternative(int offset) {
        if (tree != null && tree.choices() > 1)
            select(selected, Math.floorMod(tree.choice() + offset, tree.choices()));
    }

    private void back() {
        if (!history.isEmpty()) { history.removeLast(); select(selected, 0); }
    }

    void key(int code) {
        switch (code) {
            case KEY_LEFT -> alternative(-1);
            case KEY_RIGHT -> alternative(1);
            case KEY_UP -> tab(selected - 1);
            case KEY_DOWN, KEY_TAB -> tab(selected + 1);
            case KEY_PAGEUP -> scroll(layout.split, layout.rows);
            case KEY_PAGEDOWN -> scroll(layout.split, -layout.rows);
            case KEY_BACKSPACE -> back();
        }
    }

    void scroll(int x, double delta) {
        if (delta == 0) return;
        int change = (int) Math.copySign(Math.ceil(Math.abs(delta)), -delta);
        if (x < layout.split) pageStart = Math.clamp(pageStart + change, 0, Math.max(0, pages.size() - layout.rows));
        else scroll = Math.clamp(scroll + change, 0, Math.max(0, visible.size() - layout.rows));
    }

    void click(int x, int y, int button) {
        var l = layout;
        if (x < l.left || x >= l.right || y < l.top || y >= l.bottom) return;
        if (y < l.top + 25) {
            if (x >= l.right - 44) ItemDetails.close();
            else if (x >= l.right - 93) back();
            return;
        }
        int r = l.row(y);
        if (r < 0) {
            if (y >= l.top + 28 && y < l.top + 49 && x >= l.right - 85) {
                if (x < l.right - 60) alternative(-1);
                if (x >= l.right - 25) alternative(1);
            }
            return;
        }
        if (x < l.split) {
            if (pageStart + r < pages.size()) tab(pageStart + r);
            return;
        }
        if (tree == null || scroll + r >= visible.size()) return;
        Row row = visible.get(scroll + r);
        var node = tree.nodes().get(row.index);
        if (button == MOUSE_BUTTON_RIGHT && history.size() < 12 && !node.key().startsWith("^")
                && (row.index != 0 || current().reason() != null)) {
            history.addLast(Page.item(node.key(), node.count()));
            select(selected, 0);
        } else if (button == MOUSE_BUTTON_LEFT && row.branch) {
            collapsed.flip(row.index);
            visible = rows(tree.nodes(), collapsed);
            scroll = Math.min(scroll, Math.max(0, visible.size() - l.rows));
        }
    }

    private String name(String key) { return labels.computeIfAbsent(key, SpeedText::name); }
    private String fit(String s, int width) {
        return font.width(s) <= width ? s : font.plainSubstrByWidth(s, Math.max(0, width - font.width("…"))) + "…";
    }

    private void right(GuiGraphicsExtractor g, String text, int edge, int y, int color) {
        g.text(font, text, edge - font.width(text), y, color, false);
    }

    private void button(GuiGraphicsExtractor g, String caption, int x, int y, int w, int mx, int my) {
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + 17;
        g.fill(x, y, x + w, y + 17, hot ? 0xFF345568 : 0xFF25384C);
        g.text(font, caption, x + (w - font.width(caption)) / 2, y + 4, hot ? AQUA : TEXT, false);
    }

    private void icon(GuiGraphicsExtractor g, String key, int count, int x, int y) {
        var stack = icons.computeIfAbsent(key, k -> SpeedText.stack(switch (k) {
            case "$log" -> "oak_log";
            case "$planks" -> "oak_planks";
            case "water" -> "water_bucket";
            case "lava" -> "lava_bucket";
            case "$xp" -> "experience_bottle";
            default -> k;
        }));
        if (stack.isEmpty()) {
            g.text(font, "◆", x + 3, y + 4, GOLD, true);
            return;
        }
        g.fakeItem(stack, x, y);
        if (count > 0 && count <= 999) g.itemDecorations(font, stack, x, y, String.valueOf(count));
    }

    private static String action(Node node) {
        return switch (node.action()) {
            case CRAFT -> node.station().equals("crafting_table") ? "工作台" : "合成";
            case COOK -> "烧炼";
            case CUT -> "切石";
            case SMITH -> "锻造";
            case BREW -> "酿造";
            case GROW -> "催熟";
            case STRIP -> "去皮";
            case WAX -> "涂蜡";
            case SCRAPE -> "刮除";
            case SHEAR -> "剪取";
            case FILL -> "装取";
            case ENCHANT -> "附魔";
            case USE -> "交互";
            case PROGRESS -> "进度";
            case PREPARE -> "准备";
            default -> node.reusable() ? "工具" : node.key().startsWith("!") ? "击杀" : "收集";
        };
    }

    private String line(Node node) {
        String label = node.key().startsWith("^") ? current().name() : name(node.key());
        String work = node.station().isEmpty() ? action(node) : name(node.station());
        String yield = node.batches() > 0 && node.action() != Routes.Action.PROGRESS
                ? " · " + work + " " + node.batches() + " 次，每次 " + node.yield() + " 个" : "";
        return label + " ×" + node.count() + yield + (node.reusable() ? " · 可复用" : "")
                + (node.alternatives() > 0 ? " · 另有 " + node.alternatives() + " 种可替换" : "");
    }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        var l = layout = Layout.fit(owner.width, owner.height, pages.size() > 1);
        int left = l.left, right = l.right, split = l.split, top = l.top, bottom = l.bottom;
        int bodyY = top + 51;
        g.nextStratum();
        g.fill(0, 0, owner.width, owner.height, 0xC0070C13);
        g.fill(left, top, right, bottom, 0xFF101823);
        g.outline(left, top, right - left, bottom - top, LINE);
        g.fill(left, top, right, top + 2, AQUA);
        g.text(font, "合成树", left + 9, top + 10, AQUA, true);
        g.text(font, fit(title, right - left - 149), left + 50, top + 10, TEXT, true);
        if (!history.isEmpty()) button(g, "上一级", right - 90, top + 6, 43, mx, my);
        button(g, "关闭", right - 43, top + 6, 36, mx, my);
        g.fill(left + 1, top + 27, right - 1, top + 48, 0xFF172537);
        String guide = "";
        if (split > left) {
            String label = pages.getFirst().index() < 0 && pages.get(1).reason() != null ? "本体与用途" : "目标物品";
            g.text(font, label, left + 7, top + 33, MUTED, false);
            right(g, (selected + 1) + "/" + pages.size(), split - 6, top + 33, MUTED);
            g.fill(split - 1, top + 27, split, bottom - 44, LINE);
            for (int i = 0; i < l.rows && i + pageStart < pages.size(); i++) {
                int n = i + pageStart;
                var p = pages.get(n);
                int y = bodyY + i * ROW;
                boolean hot = mx >= left && mx < split && l.row(my) == i;
                g.fill(left + 3, y, split - 3, y + ROW - 2, n == selected ? 0xFF205057 : hot ? 0xFF304560 : 0xFF1B2A3C);
                if (n == selected) g.fill(left + 3, y, left + 5, y + ROW - 2, AQUA);
                icon(g, p.icon(), p.count(), left + 8, y + 4);
                String prefix = p.reason() == null ? "" : p.reason().slot() == 0 ? "工具 " : "#" + p.reason().slot() + " ";
                g.text(font, fit(prefix + p.name(), split - left - 35), left + 29, y + 8, n == selected ? AQUA : TEXT, false);
                if (hot) guide = prefix + p.name() + " ×" + p.count();
            }
        }
        int w = right - split;
        String subject = current().name();
        boolean choices = tree != null && tree.choices() > 1;
        g.text(font, fit(subject, w - (choices ? 101 : 89)), split + 9, top + 33, GOLD, true);
        if (choices) {
            button(g, "<", right - 84, top + 29, 19, mx, my);
            String fraction = (tree.choice() + 1) + "/" + tree.choices();
            g.text(font, fraction, right - 45 - font.width(fraction) / 2, top + 33, TEXT, false);
            button(g, ">", right - 25, top + 29, 19, mx, my);
        } else right(g, "持有 / 需要", right - 10, top + 33, MUTED);
        if (tree == null) {
            if (System.nanoTime() - sent > 5_000_000_000L && message.startsWith("正在")) message = "等待超时，请重新查看";
            g.text(font, fit(message, w - 18), split + 9, bodyY + 10, MUTED, false);
        } else {
            int stride = Math.clamp((w - 150) / 9, 5, 13);
            for (int i = 0; i < l.rows && i + scroll < visible.size(); i++) {
                Row row = visible.get(i + scroll);
                Node n = tree.nodes().get(row.index);
                int y = bodyY + i * ROW;
                boolean hot = mx >= split && mx < right && l.row(my) == i;
                boolean featured = current().reason() != null && current().key().equals(n.key());
                g.fill(split + 4, y, right - 7, y + ROW - 2, hot ? 0xFF304965 : featured ? 0xFF423C27
                        : row.depth == 0 ? 0xFF21374A : 0xFF1A2839);
                int x = split + 10 + Math.min(row.depth * stride, Math.max(0, w - 150));
                if (row.depth > 0) {
                    int bx = x - stride + 2;
                    g.fill(bx, y - 2, bx + 1, y + 13, 0xFF578098);
                    g.fill(bx, y + 12, x, y + 13, 0xFF578098);
                }
                if (row.branch) g.text(font, collapsed.get(row.index) ? "+" : "−", x, y + 8, AQUA, false);
                icon(g, n.key().startsWith("^") ? current().icon() : n.key(), n.count(), x + 10, y + 4);
                String stock = n.held() + " / " + n.count();
                int remain = right - 12 - font.width(stock) - (x + 34);
                String label = n.key().startsWith("^") ? current().name() : name(n.key());
                g.text(font, fit(label, remain), x + 31, y + 3, featured ? GOLD : TEXT, false);
                String operation = action(n) + (n.reusable() ? " · 可复用" : n.batches() > 1 ? " ×" + n.batches() : "");
                g.text(font, fit(operation, remain), x + 31, y + 14, MUTED, false);
                right(g, stock, right - 12, y + 8, n.held() >= n.count() ? GREEN : MUTED);
                if (hot) guide = line(n);
            }
            if (visible.size() > l.rows) {
                int h = l.rows * ROW;
                int a = bodyY + scroll * h / visible.size();
                g.fill(right - 5, a, right - 3, a + Math.max(4, h * l.rows / visible.size()), AQUA);
            }
            if (guide.isEmpty()) guide = tree.truncated() ? "树较大，已限制展开深度。右键材料可单独查看"
                    : tree.nodes().size() == 1 ? "本局未索引到可展开的制作配方" : line(tree.nodes().getFirst());
        }
        g.fill(left + 7, bottom - 43, right - 7, bottom - 42, LINE);
        g.text(font, fit(guide, right - left - 18), left + 9, bottom - 35, GOLD, false);
        String help = "左键折叠 · 右键查看材料 · 滚轮浏览" + (choices ? " · ← → 切换配方" : "") + " · Esc 关闭";
        g.text(font, fit(help, right - left - 18), left + 9, bottom - 18, MUTED, false);
    }
}
