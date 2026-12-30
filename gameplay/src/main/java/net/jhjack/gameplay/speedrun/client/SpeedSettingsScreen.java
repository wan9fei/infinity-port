package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Local preferences can also be edited outside a running game. */
public final class SpeedSettingsScreen extends Screen {
    private static final int TEXT = 0xFFF1F6FF, MUTED = 0xFFB4C6DB, AQUA = 0xFF78E3DD,
            ACTIVE = 0xFF84E7AD, WARNING = 0xFFFFD46B;
    private static final int SWITCH_WIDTH = 64, TAB = 66, STEPPER = 88;
    private record Toggle(String title, String description, BooleanSupplier enabled, Predicate<Boolean> save) {}
    private static final List<Toggle> TOGGLES = List.of(
            new Toggle("声音提示", "换任务时从目标方向发声，完成时提醒",
                    ClientPreferences::sounds, ClientPreferences::setSounds),
            new Toggle("优先升级装备", "优先升级采集工具，空闲时补齐装备",
                    ClientPreferences::upgrades, ClientPreferences::setUpgrades),
            new Toggle("整格可合成时优先合成", "能做完整格时，优先合成再采集",
                    () -> !ClientPreferences.collectFirst(), on -> ClientPreferences.setCollectFirst(!on)),
            new Toggle("材料够整格再合成", "缺料时暂不提示合成中间材料和成品",
                    ClientPreferences::fullCraft, ClientPreferences::setFullCraft));

    private record Adjustment(String name, String hint, int min, int max, int step,
                              IntSupplier read, IntPredicate save) {}
    private static final List<Adjustment> ADJUSTMENTS = List.of(
            new Adjustment("顺路高亮", "额外标记沿途方块、掉落物和生物", 0, 3, 1,
                    ClientPreferences::nearbyLimit, ClientPreferences::setNearbyLimit),
            new Adjustment("视野外箭头", "调整屏幕边缘的方向箭头", 50, 200, 25,
                    ClientPreferences::arrowSize, ClientPreferences::setArrowSize),
            new Adjustment("视野内黄点", "调整目标中心的标记", 50, 200, 25,
                    ClientPreferences::dotSize, ClientPreferences::setDotSize),
            new Adjustment("方块边框", "顺路方块的线宽为主目标的一半", 50, 200, 25,
                    ClientPreferences::outlineWidth, ClientPreferences::setOutlineWidth));

    record Layout(int top, int rowHeight, int bottom) {
        static Layout fit(int height, int rows) {
            int fixed = 28 + 4 * (rows - 1) + 48;
            int h = Math.clamp((height - fixed - 12) / rows, 20, 48);
            int body = fixed + rows * h;
            int top = (height - body) / 2;
            return new Layout(top, h, top + body);
        }

        int rowY(int row) { return top + 28 + row * (rowHeight + 4); }
        int switchY(int row) { return rowY(row) + (rowHeight - 20) / 2; }
    }

    private final @Nullable Screen parent;
    private int left, span;
    private Layout layout;
    private boolean saveFailed, highlights;

    public SpeedSettingsScreen(@Nullable Screen parent) {
        super(Component.literal("速通偏好设置"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        span = Math.min(364, width - 28);
        left = (width - span) / 2;
        layout = Layout.fit(height, highlights ? ADJUSTMENTS.size() : TOGGLES.size());
        int right = left + span;
        for (int page = 0; page < 2; page++) {
            boolean display = page == 1;
            addRenderableWidget(Button.builder(Component.literal(display ? "目标高亮" : "任务偏好"), b -> {
                highlights = display;
                rebuildWidgets();
            }).bounds(right - TAB - (1 - page) * (TAB + 4), layout.top(), TAB, 20).build()).active = highlights != display;
        }
        int switchX = left + span - SWITCH_WIDTH - 8;
        if (highlights) {
            for (int i = 0; i < ADJUSTMENTS.size(); i++) adjust(ADJUSTMENTS.get(i), layout.switchY(i));
        } else for (int i = 0; i < TOGGLES.size(); ++i) {
            Toggle toggle = TOGGLES.get(i);
            addRenderableWidget(Button.builder(state(toggle.enabled.getAsBoolean()), b -> {
                saveFailed = !toggle.save.test(!toggle.enabled.getAsBoolean());
                b.setMessage(state(toggle.enabled.getAsBoolean()));
            }).bounds(switchX, layout.switchY(i), SWITCH_WIDTH, 20).build());
        }
        int bottom = layout.bottom();
        addRenderableWidget(Button.builder(Component.literal(parent instanceof SpeedScreen ? "返回任务" : "完成"),
                b -> onClose()).bounds(left + span / 2 + 2, bottom - 22, span - span / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal(highlights ? "重置高亮" : "游玩指南"), b -> {
            if (highlights) {
                saveFailed = !ClientPreferences.resetHighlights();
                rebuildWidgets();
            } else minecraft.gui.setScreen(new net.jhjack.gameplay.tutorial.client.FieldGuideScreen(this));
        })
                .bounds(left, bottom - 22, span / 2 - 2, 20).build());
    }

    private void adjust(Adjustment option, int y) {
        int x = left + span - 8 - STEPPER;
        for (int sign : new int[]{-1, 1}) {
            int value = option.read.getAsInt();
            var button = Button.builder(Component.literal(sign < 0 ? "-" : "+"), b -> {
                saveFailed = !option.save.test(value + sign * option.step);
                rebuildWidgets();
            }).bounds(x + (sign < 0 ? 0 : STEPPER - 20), y, 20, 20).build();
            button.active = sign < 0 ? value > option.min : value < option.max;
            addRenderableWidget(button);
        }
    }

    private static Component state(boolean enabled) {
        return Component.literal(enabled ? "已开启" : "已关闭");
    }

    @Override public void onClose() {
        if (!(parent instanceof SpeedScreen)) {
            minecraft.gui.setScreen(parent);
            return;
        }
        // SpeedScreen.removed() released the old snapshot. A handoff or even the
        // end of the round may have happened while the user was editing settings.
        minecraft.gui.setScreen(null);
        var frame = SpeedClient.frame();
        var connection = minecraft.getConnection();
        if (connection != null && minecraft.player != null && !frame.restricted() && !frame.watching()
                && (frame.current() != null || frame.disabled() != 0 || !frame.tiles().isEmpty()))
            connection.sendCommand("speedrun");
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int right = left + span;
        int top = layout.top(), bottom = layout.bottom();
        g.fill(left - 8, top - 5, right + 8, bottom + 4, 0xF5101823);
        g.fill(left - 8, top - 5, right + 8, top - 3, AQUA);
        g.text(font, title, left, top + 5, TEXT, true);
        int tab = right - TAB - (highlights ? 0 : TAB + 4);
        g.fill(tab, top + 20, tab + TAB, top + 22, AQUA);
        if (highlights) {
            for (int i = 0; i < ADJUSTMENTS.size(); i++) displayRow(g, layout.rowY(i), i);
        } else for (int i = 0; i < TOGGLES.size(); ++i) row(g, layout.rowY(i), TOGGLES.get(i));

        String note = highlights ? "自动保存到本机 · 繁殖配对不计入顺路数量" : "自动保存到本机 · 锁定后优先跟踪所选目标";
        int color = MUTED;
        if (saveFailed) {
            note = "保存失败，请检查客户端配置目录是否可写";
            color = WARNING;
        } else if (!highlights && ClientPreferences.connected() && !ClientPreferences.serverSupportsFullCraft()) {
            note = !ClientPreferences.serverSupportsUpgrades() ? "当前服务器不支持装备、收集与合成偏好，仍可保存"
                    : !ClientPreferences.serverSupportsCollectFirst() ? "当前服务器不支持收集与合成偏好，仍可保存"
                    : "当前服务器不支持整格合成偏好，仍可保存";
            color = WARNING;
        } else if (SpeedClient.frame().restricted()) {
            note = "受限模式下高亮和声音暂停，仍可保存设置";
            color = WARNING;
        }
        g.text(font, font.plainSubstrByWidth(note, span), left, bottom - 40, color, false);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void row(GuiGraphicsExtractor g, int y, Toggle toggle) {
        int rowHeight = layout.rowHeight();
        boolean enabled = toggle.enabled.getAsBoolean();
        g.fill(left, y, left + span, y + rowHeight, 0xFF1B2A3C);
        g.fill(left, y, left + 2, y + rowHeight, enabled ? ACTIVE : 0xFF6688AB);
        int center = y + rowHeight / 2;
        label(g, center, toggle.title, toggle.description, span - SWITCH_WIDTH - 24);
    }

    private void label(GuiGraphicsExtractor g, int center, String name, String hint, int space) {
        boolean compact = layout.rowHeight() < 24;
        g.text(font, name, left + 10, center - (compact ? 4 : 10), TEXT, true);
        if (!compact) g.text(font, font.plainSubstrByWidth(hint, space), left + 10, center + 2, MUTED, false);
    }

    private void displayRow(GuiGraphicsExtractor g, int y, int index) {
        var option = ADJUSTMENTS.get(index);
        int n = option.read.getAsInt();
        int center = y + layout.rowHeight() / 2, x = left + span - 8 - STEPPER;
        int sample = x - 20;
        g.fill(left, y, left + span, y + layout.rowHeight(), 0xFF1B2A3C);
        g.fill(left, y, left + 2, y + layout.rowHeight(), n == 0 ? 0xFF6688AB : AQUA);
        label(g, center, option.name, option.hint, sample - left - 28);
        String value = index == 0 ? (n == 0 ? "关闭" : n + " 个") : n + "%";
        g.text(font, value, x + (STEPPER - font.width(value)) / 2, center - 4, n == 0 ? MUTED : TEXT, true);
        switch (index) {
            case 0 -> {
                for (int i = 0; i < 3; i++) {
                    int a = sample - 12 + i * 9;
                    g.outline(a, center - 3, 7, 7, i < n ? CollectionHighlight.GOLD : 0xFF435872);
                }
            }
            case 1, 2 -> GuideArrow.preview(g, sample, center, index == 1);
            case 3 -> {
                int thickness = Math.max(1, Math.round(3f * n / 100));
                for (int i = 0; i < thickness; ++i)
                    g.outline(sample - 8 + i, center - 8 + i, 16 - 2 * i, 16 - 2 * i, CollectionHighlight.GOLD);
            }
        }
    }
}
