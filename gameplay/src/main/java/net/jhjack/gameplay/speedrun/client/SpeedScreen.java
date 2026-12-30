package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.jhjack.gameplay.speedrun.SpeedWire;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.jhjack.gameplay.speedrun.SpeedWire.Tile;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A board snapshot, numbered in Bingo's reading order. Picking an action never runs it. */
public final class SpeedScreen extends Screen {
    private static final int TEXT = 0xFFF1F6FF, MUTED = 0xFFB4C6DB, AQUA = 0xFF78E3DD,
            GREEN = 0xFF84E7AD, GOLD = 0xFFFFD46B;
    private Frame frame;
    private boolean sent;
    private Button lock;
    private final Tile[] tiles = new Tile[26];
    private final Map<String, ItemStack> icons = new HashMap<>();
    private final Map<Integer, List<CompositeIcons>> previews = new HashMap<>();
    private int selected, scroll, needScroll;
    private int columns, needRows;
    private static final int ICON_CELL = 20, SETTINGS_WIDTH = 48;
    private int left, top, span, body, cell, gridY, listX, listW, listY, rowHeight, rows;

    public SpeedScreen(Frame frame) {
        super(Component.literal("速通任务"));
        refresh(frame);
    }

    void refresh(Frame frame) {
        this.frame = frame;
        java.util.Arrays.fill(tiles, null);
        previews.clear();
        for (var tile : frame.tiles()) if (tile.slot() > 0 && tile.slot() <= 25) {
            tiles[tile.slot()] = tile;
            if (tile.preview() != SpeedWire.Preview.ITEM)
                previews.put(tile.slot(), CompositeIcons.layout(tile,
                        key -> !icons.computeIfAbsent(key, SpeedText::stack).isEmpty()));
        }
        if (tiles[selected] == null) {
            int current = frame.focus() == 0 && frame.current() != null ? frame.current().slot() : frame.focus();
            selected = current > 0 && current <= 25 && tiles[current] != null ? current
                    : frame.tiles().stream().filter(t -> !t.steps().isEmpty()).findFirst()
                            .orElse(frame.tiles().getFirst()).slot();
            scroll = needScroll = 0;
        }
        if (cell > 0) layoutRows();
        if (lock != null) lock.active = !frame.disabled(selected);
    }

    @Override public void removed() {
        if (!sent && minecraft.getConnection() != null && ClientPlayNetworking.canSend(SpeedWire.Pick.TYPE))
            ClientPlayNetworking.send(new SpeedWire.Pick(frame.revision(), -1, -1));
        super.removed();
    }

    @Override protected void init() {
        span = Math.min(482, width - 28);
        body = Math.min(268, height - 24);
        left = (width - span) / 2;
        top = (height - body) / 2;
        gridY = top + 44;
        cell = Math.clamp(Math.min((body - 91) / 5, (span - 162) / 5), 19, 34);
        listX = left + cell * 5 + 12;
        listW = left + span - listX;
        layoutRows();
        int y = top + body - 22;
        int gap = 5, buttonWidth = (span - gap * 2) / 3;
        int stride = buttonWidth + gap;
        addRenderableWidget(Button.builder(Component.literal("自动推荐"), b -> pick(0, -1))
                .bounds(left, y, buttonWidth, 20).build());
        lock = addRenderableWidget(Button.builder(Component.literal("锁定此格"), b -> pick(selected, -1))
                .bounds(left + stride, y, buttonWidth, 20).build());
        lock.active = !frame.disabled(selected);
        addRenderableWidget(Button.builder(Component.literal("设置"),
                b -> minecraft.gui.setScreen(new SpeedSettingsScreen(this)))
                .bounds(left + span - SETTINGS_WIDTH, top, SETTINGS_WIDTH, 18).build());
        addRenderableWidget(Button.builder(Component.literal("返回"), b -> onClose())
                .bounds(left + stride * 2, y, span - stride * 2, 20).build());
    }

    @Override public boolean isPauseScreen() { return false; }

    private void pick(int slot, int index) {
        if (frame.disabled(slot)) return;
        sent = true;
        if (minecraft.getConnection() != null && ClientPlayNetworking.canSend(SpeedWire.Pick.TYPE))
            ClientPlayNetworking.send(new SpeedWire.Pick(frame.revision(), slot, index));
        onClose();
    }

    private void layoutRows() {
        int choices = frame.disabled(selected) ? 0 : tiles[selected].needs().size();
        columns = Math.max(1, listW / ICON_CELL);
        needRows = choices <= 1 ? 0 : Math.min(2, Math.ceilDiv(choices, columns));
        needScroll = Math.min(needScroll, maxNeedScroll());
        listY = gridY + 18 + needRows * ICON_CELL + (needRows == 0 ? 0 : 4);
        rowHeight = body >= 251 ? 28 : 25;
        rows = Math.clamp((top + body - listY - 37) / rowHeight, 1, 6);
        scroll = Math.min(scroll, maxScroll());
    }

    private int maxNeedScroll() {
        if (needRows == 0) return 0;
        return Math.max(0, Math.ceilDiv(tiles[selected].needs().size(), columns) - needRows);
    }

    private int needAt(double x, double y) {
        int start = gridY + 18;
        if (needRows == 0 || x < listX || x >= listX + columns * ICON_CELL
                || y < start || y >= start + needRows * ICON_CELL) return -1;
        int index = (needScroll + (int) (y - start) / ICON_CELL) * columns + (int) (x - listX) / ICON_CELL;
        return index < tiles[selected].needs().size() ? index : -1;
    }

    private int maxScroll() { return Math.max(0, tiles[selected].steps().size() - rows); }

    private int cellAt(double x, double y) {
        if (x < left || y < gridY || x >= left + cell * 5 || y >= gridY + cell * 5) return 0;
        return 1 + (int) ((x - left) / cell) + 5 * (int) ((y - gridY) / cell);
    }

    private int actionAt(double x, double y) {
        if (x < listX || x >= listX + listW || y < listY || y >= listY + rows * rowHeight) return -1;
        int index = scroll + (int) ((y - listY) / rowHeight);
        return index < tiles[selected].steps().size() ? index : -1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            int slot = cellAt(event.x(), event.y());
            if (tiles[slot] != null && !frame.restricted() && frame.enhanced()) {
                selected = slot;
                scroll = needScroll = 0;
                layoutRows();
                lock.active = !frame.disabled(slot);
                ClientPlayNetworking.send(new SpeedWire.Pick(frame.revision(), slot, SpeedWire.Pick.TOGGLE));
                return true;
            }
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            int slot = cellAt(event.x(), event.y());
            if (tiles[slot] != null) {
                selected = slot;
                scroll = needScroll = 0;
                layoutRows();
                lock.active = !frame.disabled(selected);
                if (doubled) pick(slot, -1);
                return true;
            }
            int need = needAt(event.x(), event.y());
            if (need >= 0) {
                pick(selected, SpeedWire.Pick.need(need));
                return true;
            }
            int index = actionAt(event.x(), event.y());
            if (index >= 0) {
                pick(selected, index);
                return true;
            }
        }
        return super.mouseClicked(event, doubled);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0 && maxNeedScroll() > 0 && x >= listX && x < listX + listW && y >= gridY + 18 && y < listY) {
            needScroll = Math.clamp(needScroll - (int) Math.signum(dy), 0, maxNeedScroll());
            return true;
        }
        if (dy != 0 && maxScroll() > 0) {
            scroll = Math.clamp(scroll - (int) Math.signum(dy), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    private String fit(String value, int length) {
        if (font.width(value) <= length) return value;
        return font.plainSubstrByWidth(value, Math.max(0, length - font.width("…"))) + "…";
    }

    private void icon(GuiGraphicsExtractor g, String key, int x, int y) {
        var item = icons.computeIfAbsent(key, SpeedText::stack);
        if (!item.isEmpty()) g.fakeItem(item, x, y);
        else g.text(font, "?", x + 5, y + 4, MUTED, true);
    }

    private void cardIcon(GuiGraphicsExtractor g, Tile tile, int x, int y) {
        var preview = previews.get(tile.slot());
        if (preview == null || preview.size() < 2) {
            String key = preview == null || preview.isEmpty() ? tile.icon() : preview.getFirst().key();
            icon(g, key, x + (cell - 18) / 2, y + (cell - 18) / 2);
            return;
        }
        int side = Math.clamp(cell - 6, 16, 26);
        int pad = (cell - 2 - side) / 2;
        float unit = side / 16f;
        for (var part : preview) {
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + pad + part.x() * unit, y + pad + part.y() * unit);
            pose.scale(unit * part.size() / 16f);
            g.fakeItem(icons.get(part.key()), 0, 0);
            pose.popMatrix();
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int right = left + span;
        g.fill(left - 8, top - 5, right + 8, top + body + 4, 0xF5101823);
        g.fill(left - 8, top - 5, right + 8, top - 3, AQUA);
        g.text(font, title, left, top + 5, TEXT, true);
        String status = frame.focus() == 0 ? "自动推荐" : "已锁定 #" + frame.focus();
        g.text(font, status, right - SETTINGS_WIDTH - 8 - font.width(status), top + 5,
                frame.focus() == 0 ? AQUA : GOLD, false);
        g.fill(left, top + 20, right, top + 21, 0xFF33445A);
        g.text(font, "未完成  " + frame.tiles().size() + " / 25", left, top + 28, MUTED, false);
        int hovered = cellAt(mouseX, mouseY);
        for (int slot = 1; slot <= 25; slot++) {
            int x = left + (slot - 1) % 5 * cell;
            int y = gridY + (slot - 1) / 5 * cell;
            Tile tile = tiles[slot];
            boolean active = selected == slot;
            boolean muted = frame.disabled(slot);
            g.fill(x, y, x + cell - 2, y + cell - 2,
                    muted ? 0xFF382B34 : active ? 0xFF205057 : hovered == slot ? 0xFF354D68 : tile == null ? 0xFF172F32 : 0xFF223247);
            if (tile == null) {
                g.text(font, "✔", x + (cell - font.width("✔")) / 2 - 1, y + (cell - 9) / 2, GREEN, false);
                continue;
            }
            if (active || frame.focus() == slot) g.outline(x, y, cell - 2, cell - 2, active ? AQUA : GOLD);
            if (SpeedClient.highlightsSlot(slot)) CardCorners.draw(g, x, y, cell - 2, cell - 2, false);
            cardIcon(g, tile, x, y);
            if (muted) {
                g.fill(x + 1, y + 1, x + cell - 3, y + cell - 3, 0xA31A1422);
                g.fill(x + cell - 14, y + 4, x + cell - 5, y + 6, 0xFFFF9292);
                continue;
            }
            if (tile.steps().stream().anyMatch(Step::located))
                g.fill(x + cell - 6, y + 2, x + cell - 3, y + 5, GREEN);
            if (tile.needs().size() == 1 && tile.needs().getFirst().wanted() > 1) {
                String number = Integer.toString(tile.needs().getFirst().wanted());
                g.text(font, number, x + cell - 3 - font.width(number), y + cell - 11, TEXT, true);
            }
        }
        var tile = tiles[selected];
        g.text(font, fit("#" + selected + "  " + SpeedText.label(tile), listW), listX, top + 28, AQUA, false);
        String count = tile.needs().size() > 1 ? "还差 " + tile.remaining() + " 项" : "可选步骤";
        if (tile.needs().size() == 1) {
            var target = tile.needs().getFirst();
            if (target.key().startsWith("!")) count = "还需击杀 " + target.wanted() + " 只";
            else if (!target.key().startsWith("^"))
                count = "持有 " + target.held() + " / " + target.wanted();
        }
        String detail = maxScroll() > 0 ? (scroll + 1) + "–" + (scroll + rows) + " / " + tile.steps().size()
                : tile.steps().isEmpty() ? "" : "点击跟踪";
        g.text(font, fit(count, listW - 6 - font.width(detail)), listX, gridY + 2, MUTED, false);
        g.text(font, detail, right - font.width(detail), gridY + 2, MUTED, false);
        int hoverNeed = needAt(mouseX, mouseY);
        for (int i = 0; i < needRows * columns; i++) {
            int index = i + needScroll * columns;
            if (index >= tile.needs().size()) break;
            var need = tile.needs().get(index);
            int x = listX + (i % columns) * ICON_CELL;
            int y = gridY + 18 + (i / columns) * ICON_CELL;
            boolean located = tile.steps().stream().anyMatch(step -> step.target().equals(need.key()) && step.located());
            boolean tracking = frame.focus() == selected && frame.current() != null && frame.current().target().equals(need.key());
            g.fill(x, y, x + 18, y + 18, hoverNeed == index ? 0xFF354D68 : located ? 0xFF205057 : 0xFF223247);
            icon(g, need.key(), x + 1, y + 1);
            if (tracking || hoverNeed == index) g.outline(x, y, 18, 18, tracking ? GOLD : AQUA);
        }
        int hoverAction = actionAt(mouseX, mouseY);
        if (tile.steps().isEmpty()) {
            g.text(font, fit(frame.disabled(selected) ? "已停用此格的推荐" : "暂未发现可执行步骤", listW), listX, listY + 7, TEXT, false);
            g.text(font, fit(frame.disabled(selected) ? "右键此格恢复，Bingo 仍正常计分" : "锁定后，移动或拾取时自动重查", listW), listX, listY + 21, MUTED, false);
        }
        for (int i = scroll; i < Math.min(tile.steps().size(), scroll + rows); i++) {
            int y = listY + (i - scroll) * rowHeight;
            var step = tile.steps().get(i);
            g.fill(listX, y, right, y + rowHeight - 2, hoverAction == i ? 0xFF354D68 : 0xFF1B2A3C);
            g.fill(listX, y, listX + 2, y + rowHeight - 2, step.located() ? GREEN : 0xFF6688AB);
            icon(g, step.action() == net.jhjack.gameplay.speedrun.Routes.Action.PROGRESS
                    ? tile.icon() : SpeedText.icon(step), listX + 5, y + (rowHeight - 18) / 2);
            String dist = SpeedText.distance(step);
            String action = SpeedText.describe(step, tile.title());
            g.text(font, fit(action, listW - 34 - font.width(dist)), listX + 25, y + 3, TEXT, false);
            g.text(font, dist, right - font.width(dist) - 4, y + 3, GREEN, false);
            String sub = SpeedText.detail(step);
            if (sub.isEmpty()) sub = "用于" + SpeedText.name(step.target());
            g.text(font, fit(sub, listW - 30), listX + 25, y + 14, MUTED, false);
        }
        String guide = needRows > 0 ? (maxNeedScroll() > 0
                ? "滚动候选物品查看更多 · 点击图标锁定单项" : "点击物品锁定单项 · 双击左侧格子跟踪整格")
                : maxScroll() > 0 ? "绿点表示附近有来源 · 滚轮查看更多步骤" : "绿点表示附近有来源 · 双击格子可锁定目标";
        if (frame.enhanced()) guide = "右键停用或恢复此格 · " + guide;
        g.text(font, fit(guide, span), left, top + body - 35, MUTED, false);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        if (ItemDetails.open()) return;
        if (hovered > 0) {
            String text = tiles[hovered] == null ? "已完成" : SpeedText.label(tiles[hovered]);
            var hoveredTile = tiles[hovered];
            if (hoveredTile != null)
                ItemDetails.hoverCard(hovered, SpeedText.label(hoveredTile), hoveredTile.needs());
            if (hoveredTile != null && hoveredTile.needs().size() == 1) {
                var n = hoveredTile.needs().getFirst();
                if (!n.key().startsWith("^") && !n.key().startsWith("!"))
                    text += "   " + n.held() + " / " + n.wanted();
            }
            if (hoveredTile != null && frame.enhanced()) text += frame.disabled(hovered) ? " · 右键恢复推荐" : " · 右键停用推荐";
            g.setTooltipForNextFrame(Component.literal("#" + hovered + "  " + text), mouseX, mouseY);
        } else if (hoverNeed >= 0) {
            var need = tile.needs().get(hoverNeed);
            ItemDetails.hoverCard(selected, SpeedText.label(tile), java.util.List.of(need));
            g.setComponentTooltipForNextFrame(font, java.util.List.of(
                    Component.literal(SpeedText.name(need.key()) + "   " + need.held() + " / " + need.wanted()),
                    Component.literal("点击锁定此项，达成后继续本格")), mouseX, mouseY);
        } else if (hoverAction >= 0) {
            Step step = tile.steps().get(hoverAction);
            String text = SpeedText.describe(step, tile.title());
            String target = step.target().startsWith("^") ? tile.title() : SpeedText.name(step.target());
            g.setComponentTooltipForNextFrame(font, java.util.List.of(Component.literal(text),
                    Component.literal("目标 · " + target), Component.literal("点击跟踪，条件变化后自动更新")), mouseX, mouseY);
        }
    }
}
