package net.jhjack.gameplay.speedrun.client;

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
    private final @Nullable Screen parent;
    private int left, top, span, rowHeight, bottom;
    private boolean saveFailed;

    public SpeedSettingsScreen(@Nullable Screen parent) {
        super(Component.literal("速通偏好设置"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        span = Math.min(332, width - 28);
        left = (width - span) / 2;
        rowHeight = Math.clamp((height - 100) / 3, 26, 48);
        int body = rowHeight * 3 + 84;
        top = (height - body) / 2;
        bottom = top + body;
        int switchX = left + span - SWITCH_WIDTH - 8;
        int switchY = top + 24 + (rowHeight - 20) / 2;
        addRenderableWidget(Button.builder(state(ClientPreferences.sounds()), b -> {
            saveFailed = !ClientPreferences.setSounds(!ClientPreferences.sounds());
            b.setMessage(state(ClientPreferences.sounds()));
        }).bounds(switchX, switchY, SWITCH_WIDTH, 20).build());
        addRenderableWidget(Button.builder(state(ClientPreferences.upgrades()), b -> {
            saveFailed = !ClientPreferences.setUpgrades(!ClientPreferences.upgrades());
            b.setMessage(state(ClientPreferences.upgrades()));
        }).bounds(switchX, switchY + rowHeight + 4, SWITCH_WIDTH, 20).build());
        addRenderableWidget(Button.builder(state(ClientPreferences.collectFirst()), b -> {
            saveFailed = !ClientPreferences.setCollectFirst(!ClientPreferences.collectFirst());
            b.setMessage(state(ClientPreferences.collectFirst()));
        }).bounds(switchX, switchY + 2 * (rowHeight + 4), SWITCH_WIDTH, 20).build());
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
        g.fill(left - 8, top - 5, right + 8, bottom + 4, 0xF5101823);
        g.fill(left - 8, top - 5, right + 8, top - 3, AQUA);
        g.text(font, title, left, top + 5, TEXT, true);
        String hint = saveFailed ? "保存失败" : "自动保存到本机";
        g.text(font, hint, right - font.width(hint), top + 5, saveFailed ? WARNING : AQUA, false);
        row(g, top + 24, "声音提示", "按声音寻找目标，切换或完成任务时提醒", ClientPreferences.sounds());
        row(g, top + 28 + rowHeight, "优先升级装备", "优先升级采集工具，空闲时补齐装备", ClientPreferences.upgrades());
        row(g, top + 32 + 2 * rowHeight, "优先收集新物品", "关闭后，背包材料足够完成目标才优先合成", ClientPreferences.collectFirst());

        String note = "锁定任务后，优先跟踪所选目标";
        int color = MUTED;
        if (saveFailed) {
            note = "请检查客户端配置目录是否可写";
            color = WARNING;
        } else if (ClientPreferences.connected() && !ClientPreferences.serverSupportsCollectFirst()) {
            note = ClientPreferences.serverSupportsUpgrades()
                    ? "当前服务器不支持收集偏好，仍可保存设置"
                    : "当前服务器不支持装备和收集偏好，仍可保存设置";
            color = WARNING;
        } else if (SpeedClient.frame().restricted()) {
            note = "受限模式下声音提示暂停，仍可保存设置";
            color = WARNING;
        }
        g.text(font, note, left, bottom - 40, color, false);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void row(GuiGraphicsExtractor g, int y, String label, String description, boolean enabled) {
        g.fill(left, y, left + span, y + rowHeight, 0xFF1B2A3C);
        g.fill(left, y, left + 2, y + rowHeight, enabled ? ACTIVE : 0xFF6688AB);
        int center = y + rowHeight / 2;
        g.text(font, label, left + 10, center - 11, TEXT, true);
        g.text(font, description, left + 10, center + 3, MUTED, false);
    }
}
