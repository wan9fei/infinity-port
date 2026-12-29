package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.function.BooleanSupplier;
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
    private static final int SWITCH_WIDTH = 64;
    private record Toggle(String title, String description, BooleanSupplier enabled, Predicate<Boolean> save) {}
    private static final List<Toggle> TOGGLES = List.of(
            new Toggle("声音提示", "按声音寻找目标，切换或完成任务时提醒",
                    ClientPreferences::sounds, ClientPreferences::setSounds),
            new Toggle("优先升级装备", "优先升级采集工具，空闲时补齐装备",
                    ClientPreferences::upgrades, ClientPreferences::setUpgrades),
            new Toggle("整格可合成时优先合成", "材料已齐且可直接完成整格时，先提示合成",
                    () -> !ClientPreferences.collectFirst(), on -> ClientPreferences.setCollectFirst(!on)),
            new Toggle("材料够整格再合成", "开启后，缺料时暂不提示合成中间材料和成品",
                    ClientPreferences::fullCraft, ClientPreferences::setFullCraft));

    record Layout(int top, int rowHeight, int bottom) {
        static Layout fit(int height, int rows) {
            int fixed = 24 + 4 * (rows - 1) + 52;
            int h = Math.clamp((height - fixed - 16) / rows, 24, 48);
            int body = fixed + rows * h;
            int top = (height - body) / 2;
            return new Layout(top, h, top + body);
        }

        int rowY(int row) { return top + 24 + row * (rowHeight + 4); }
        int switchY(int row) { return rowY(row) + (rowHeight - 20) / 2; }
    }

    private final @Nullable Screen parent;
    private int left, span;
    private Layout layout;
    private boolean saveFailed;

    public SpeedSettingsScreen(@Nullable Screen parent) {
        super(Component.literal("速通偏好设置"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        span = Math.min(332, width - 28);
        left = (width - span) / 2;
        layout = Layout.fit(height, TOGGLES.size());
        int switchX = left + span - SWITCH_WIDTH - 8;
        for (int i = 0; i < TOGGLES.size(); ++i) {
            Toggle toggle = TOGGLES.get(i);
            addRenderableWidget(Button.builder(state(toggle.enabled.getAsBoolean()), b -> {
                saveFailed = !toggle.save.test(!toggle.enabled.getAsBoolean());
                b.setMessage(state(toggle.enabled.getAsBoolean()));
            }).bounds(switchX, layout.switchY(i), SWITCH_WIDTH, 20).build());
        }
        int bottom = layout.bottom();
        addRenderableWidget(Button.builder(Component.literal(parent instanceof SpeedScreen ? "返回任务" : "完成"),
                b -> onClose()).bounds(left + span / 2 + 2, bottom - 22, span - span / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("游玩指南"), b -> minecraft.gui.setScreen(
                new net.jhjack.gameplay.tutorial.client.FieldGuideScreen(this)))
                .bounds(left, bottom - 22, span / 2 - 2, 20).build());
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
        if (connection != null && minecraft.player != null && !frame.restricted()
                && (frame.current() != null || frame.disabled() != 0 || !frame.tiles().isEmpty()))
            connection.sendCommand("speedrun");
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int right = left + span;
        int top = layout.top(), bottom = layout.bottom();
        g.fill(left - 8, top - 5, right + 8, bottom + 4, 0xF5101823);
        g.fill(left - 8, top - 5, right + 8, top - 3, AQUA);
        g.text(font, title, left, top + 5, TEXT, true);
        String hint = saveFailed ? "保存失败" : "自动保存到本机";
        g.text(font, hint, right - font.width(hint), top + 5, saveFailed ? WARNING : AQUA, false);
        for (int i = 0; i < TOGGLES.size(); ++i) row(g, layout.rowY(i), TOGGLES.get(i));

        String note = "锁定任务后，优先跟踪所选目标";
        int color = MUTED;
        if (saveFailed) {
            note = "请检查客户端配置目录是否可写";
            color = WARNING;
        } else if (ClientPreferences.connected() && !ClientPreferences.serverSupportsFullCraft()) {
            note = !ClientPreferences.serverSupportsUpgrades() ? "当前服务器不支持装备、收集与合成偏好，仍可保存"
                    : !ClientPreferences.serverSupportsCollectFirst() ? "当前服务器不支持收集与合成偏好，仍可保存"
                    : "当前服务器不支持整格合成偏好，仍可保存";
            color = WARNING;
        } else if (SpeedClient.frame().restricted()) {
            note = "受限模式下声音提示暂停，仍可保存设置";
            color = WARNING;
        }
        g.text(font, note, left, bottom - 40, color, false);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void row(GuiGraphicsExtractor g, int y, Toggle toggle) {
        int rowHeight = layout.rowHeight();
        boolean enabled = toggle.enabled.getAsBoolean();
        g.fill(left, y, left + span, y + rowHeight, 0xFF1B2A3C);
        g.fill(left, y, left + 2, y + rowHeight, enabled ? ACTIVE : 0xFF6688AB);
        int center = y + rowHeight / 2;
        g.text(font, toggle.title, left + 10, center - 11, TEXT, true);
        g.text(font, font.plainSubstrByWidth(toggle.description, span - SWITCH_WIDTH - 24),
                left + 10, center + 3, MUTED, false);
    }
}
