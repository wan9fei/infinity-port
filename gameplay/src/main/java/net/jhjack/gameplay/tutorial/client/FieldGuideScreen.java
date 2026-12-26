package net.jhjack.gameplay.tutorial.client;

import java.util.List;
import net.jhjack.gameplay.tutorial.GuidePacket;
import net.jhjack.gameplay.tutorial.client.GuidePages.Mark;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

/** Two linked callouts per screenshot. Click a picture to inspect the original HUD. */
public final class FieldGuideScreen extends Screen {
    private static final int TEAL = 0xFF68E9D2, GOLD = 0xFFFFD177, WHITE = 0xFFF2F7FD;
    private static final int BODY = 0xFFD4E1EF, MUTED = 0xFFA0B5CC, INK = 0xFF0C1925;
    private int page, left, top, span, tall;
    private int imageX, imageY, imageW, imageH;
    private boolean zoom;
    private Button back, next, enter;
    private int shown;
    private final @Nullable Screen parent;

    public FieldGuideScreen() { this(null); }

    public FieldGuideScreen(@Nullable Screen parent) {
        super(Component.literal("Relay × Bingo × Infinity 游玩指南"));
        this.parent = parent;
    }
    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        span = Math.min(584, width - 16);
        tall = Math.min(312, height - 12);
        top = (height - tall) / 2;
        left = (width - span) / 2;
        int row = top + tall - 28;
        int unit = (span - 32) / 5;
        back = button("上一页", left + 10, row, unit, () -> turn(-1));
        next = button("下一页", left + 14 + unit, row, unit, () -> turn(1));
        enter = button("进入练习场", left + 18 + 2 * unit, row, unit * 2, this::practice);
        button("关闭", left + 22 + 4 * unit, row, unit, this::onClose);
        update();
    }

    private Button button(String label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(x, y, w, 20).build());
    }

    private void update() {
        back.active = page > 0;
        next.active = page < GuidePages.ALL.size() - 1;
        shown = FieldGuideClient.stage();
        enter.active = shown != GuidePacket.BUSY && minecraft.getConnection() != null
                && minecraft.getConnection().getCommands().getRoot().getChild("tutorial") != null;
        if (!enter.active && shown != GuidePacket.BUSY) {
            enter.setMessage(Component.literal("需连接配套服务器"));
            return;
        }
        enter.setMessage(Component.literal(shown >= 0 ? "离开练习场" : switch (shown) {
            case GuidePacket.BUSY -> "局后可练习";
            case GuidePacket.WAITING -> "取消进入";
            default -> "进入练习场";
        }));
    }

    private void turn(int delta) {
        page = Math.clamp(page + delta, 0, GuidePages.ALL.size() - 1);
        update();
    }

    private void practice() {
        var conn = minecraft.getConnection();
        if (conn == null || shown == GuidePacket.BUSY) return;
        minecraft.gui.setScreen(null);
        conn.sendCommand(shown == GuidePacket.OUTSIDE ? "tutorial" : "tutorial leave");
    }

    @Override public void onClose() {
        if (zoom) zoom = false;
        else minecraft.gui.setScreen(parent);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_LEFT || event.key() == InputConstants.KEY_RIGHT) {
            turn(event.key() == InputConstants.KEY_LEFT ? -1 : 1);
            return true;
        }
        if (zoom) {
            zoom = false;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
        if (zoom || e.button() == InputConstants.MOUSE_BUTTON_LEFT && overPicture(e.x(), e.y())) {
            zoom = !zoom;
            return true;
        }
        return super.mouseClicked(e, doubled);
    }

    private boolean overPicture(double x, double y) {
        return x >= imageX && x < imageX + imageW && y >= imageY && y < imageY + imageH;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        var lesson = GuidePages.ALL.get(page);
        if (zoom) {
            g.fill(0, 0, width, height, 0xF509111B);
            picture(g, 6, 5, width - 12, height - 26, false);
            g.centeredText(font, lesson.chapter() + "   ·   点击返回    左右键翻页", width / 2, height - 14, WHITE);
            return;
        }
        if (shown != FieldGuideClient.stage()) update();
        int right = left + span, bottom = top + tall;
        boolean small = tall < 245 || span < 420;
        g.fill(left, top, right, bottom, 0xFB101D2B);
        g.fill(left, top, right, top + 2, TEAL);
        g.text(font, "Relay × Bingo × Infinity", left + 10, top + 9, TEAL, false);
        String counter = (span > 340 ? "约 3 分钟     " : "") + "0" + (page + 1) + " / 0" + GuidePages.ALL.size();
        g.text(font, counter, right - 10 - font.width(counter), top + 9, MUTED, false);
        int track = span - 20;
        for (int i = 0; i < GuidePages.ALL.size(); i++) {
            int a = left + 10 + i * track / GuidePages.ALL.size();
            int b = left + 10 + (i + 1) * track / GuidePages.ALL.size();
            g.fill(a, top + 23, b - 2, top + 25, i == page ? GOLD : i < page ? TEAL : 0xFF37485B);
        }
        String heading = lesson.chapter() + "   /   " + lesson.title();
        float scale = Math.min(small ? 1 : 1.32f, (span - 20f) / font.width(heading));
        g.pose().pushMatrix();
        g.pose().translate(left + 10, top + 32).scale(scale);
        g.text(font, heading, 0, 0, WHITE, true);
        g.pose().popMatrix();

        int y = top + (small ? 46 : 52);
        int pictureWidth = (int) ((span - 30) * (small ? 0.47 : 0.56));
        int copyX = left + 10 + pictureWidth + 10;
        var tip = GuidePages.wrap(lesson.tip(), span - 38, font::width);
        int tipHeight = tip.size() * 11 + 9;
        int tipY = bottom - 34 - tipHeight;
        int h = tipY - y - 6;
        g.fill(left + 10, y, left + 10 + pictureWidth, y + h, 0xFF08111D);
        int caption = h >= 120 ? 15 : 0;
        picture(g, left + 11, y + 1, pictureWidth - 2, h - 2 - caption, true);
        if (caption > 0) {
            g.centeredText(font, "实机画面   ·   点击放大", left + 10 + pictureWidth / 2, y + h - 12,
                    overPicture(mx, my) ? GOLD : MUTED);
        }
        notes(g, copyX, y, right - copyX - 10, h, lesson.first(), lesson.second());
        g.fill(left + 10, tipY, right - 10, tipY + tipHeight, 0xFF1A3241);
        g.fill(left + 10, tipY, left + 12, tipY + tipHeight, TEAL);
        int line = tipY + 5;
        for (var text : tip) {
            g.text(font, text, left + 19, line, 0xFFD7F7F4, false);
            line += 11;
        }
        super.extractRenderState(g, mx, my, partialTick);
    }

    private void notes(GuiGraphicsExtractor g, int x, int y, int w, int h, Mark a, Mark b) {
        float scale = 1;
        List<String> first, second;
        int needed;
        while (true) {
            int width = Math.max(50, (int) (w / scale) - 1);
            first = GuidePages.wrap(a.text(), width, font::width);
            second = GuidePages.wrap(b.text(), width, font::width);
            needed = 44 + 12 * (first.size() + second.size());
            if (needed * scale <= h || scale <= 0.55F) break;
            scale -= 0.05F;
        }
        scale = Math.min(scale, (float) h / needed);
        g.pose().pushMatrix();
        g.pose().translate(x, y + Math.max(1, (h - needed * scale) / 3)).scale(scale);
        note(g, a, first, 0, 1, TEAL);
        note(g, b, second, 26 + 12 * first.size(), 2, GOLD);
        g.pose().popMatrix();
    }

    private void note(GuiGraphicsExtractor g, Mark mark, List<String> lines, int y, int number, int color) {
        badge(g, 0, y, number, color);
        g.text(font, mark.label(), 18, y + 2, color, false);
        y += 17;
        for (var line : lines) {
            g.text(font, line, 0, y, BODY, false);
            y += 12;
        }
    }

    private void picture(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean annotate) {
        var p = GuidePages.ALL.get(page);
        float ratio = Math.min((float) w / p.w(), (float) h / p.h());
        imageW = Math.round(p.w() * ratio);
        imageH = Math.round(p.h() * ratio);
        imageX = x + (w - imageW) / 2;
        imageY = y + (h - imageH) / 2;
        g.blit(RenderPipelines.GUI_TEXTURED, p.texture(), imageX, imageY, p.u(), p.v(),
                imageW, imageH, p.w(), p.h(), p.width(), p.height());
        if (annotate) {
            g.nextStratum();
            mark(g, p.first(), ratio, 1, TEAL);
            mark(g, p.second(), ratio, 2, GOLD);
        }
    }

    private void mark(GuiGraphicsExtractor g, Mark mark, float ratio, int n, int color) {
        var lesson = GuidePages.ALL.get(page);
        int x = imageX + Math.round((mark.x() - lesson.u()) * ratio);
        int y = imageY + Math.round((mark.y() - lesson.v()) * ratio);
        int w = Math.max(5, Math.round(mark.w() * ratio));
        int h = Math.max(5, Math.round(mark.h() * ratio));
        g.outline(x - 1, y - 1, w + 2, h + 2, 0xBF071018);
        g.outline(x, y, w, h, color);
        int tagX = x + w + 12 < imageX + imageW ? x + w : Math.max(imageX, x - 12);
        badge(g, tagX, Math.min(y, imageY + imageH - 12), n, color);
    }

    private void badge(GuiGraphicsExtractor g, int x, int y, int n, int color) {
        g.fill(x, y, x + 12, y + 12, color);
        g.text(font, Integer.toString(n), x + 3, y + 2, INK, false);
    }
}
