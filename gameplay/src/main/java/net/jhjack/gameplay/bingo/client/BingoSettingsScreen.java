package net.jhjack.gameplay.bingo.client;

import java.util.Arrays;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.jhjack.gameplay.bingo.BingoDistribution;
import net.jhjack.gameplay.bingo.BingoSettingsNetwork;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class BingoSettingsScreen extends Screen {
    private record Category(String code, String name, int color) {}
    private static final Category[] CATEGORIES = {
        new Category("S", "铜套装", 0xFFFF938D),
        new Category("A", "随机复合", 0xFFFFC17F),
        new Category("B", "固定复合", 0xFFEBDD85),
        new Category("C1", "击杀", 0xFFA2E98B),
        new Category("C2", "寻找结构", 0xFF70E8D0),
        new Category("C3", "其他进度", 0xFFD6ACFF),
        new Category("D", "物品收集", 0xFF91CAFF)
    };
    private static final int TEXT = 0xFFEAF2FF, MUTED = 0xFFA8B8CC, AQUA = 0xFF78E3DD, BAD = 0xFFFFA18A;
    private static final int STEPPER = 80;

    private final Screen parent;
    private BingoSettingsDraft draft;
    private String original;
    private String response = "";
    private boolean failed;
    private boolean pending;
    private long previewSeed = System.nanoTime();
    private int[] preview = new int[0];
    private int left, top, span, panelH, rowStep, firstY, boardX, boardW, modeW;
    private Button save, resample;

    BingoSettingsScreen(Screen parent, BingoSettingsDraft draft) {
        super(Component.literal("Bingo 任务"));
        this.parent = parent;
        this.draft = draft;
        this.original = draft.json();
    }

    @Override
    protected void init() {
        span = Math.min(410, width - 28);
        panelH = Math.min(286, height - 8);
        top = (height - panelH) / 2;
        left = (width - span) / 2;
        firstY = top + 44;
        int boundsY = top + panelH - 66;
        rowStep = (boundsY - firstY - 3) / CATEGORIES.length;
        boardW = Math.min(124, span / 3);
        boardX = left + span - boardW;
        modeW = Math.min(91, (span - 95) / 2);
        for (int i = 0; i <= 1; i++) {
            boolean probability = i == 1;
            Button tab = button(probability ? "逐格概率" : "固定格数",
                    left + span - modeW - (1 - i) * (modeW + 4), top + 6, modeW, 18, () -> {
                        draft.probabilityMode = probability;
                        response = "";
                        rebuildWidgets();
                    });
            tab.active = !pending && draft.probabilityMode != probability;
            tab.setTooltip(Tooltip.create(Component.literal(probability
                    ? "25 格各自独立抽取，每张卡的实际格数会变化"
                    : "按七类任务分配整张卡的 25 格")));
        }
        for (int i = 0; i < CATEGORIES.length; i++) {
            int index = i;
            stepper(CATEGORIES[i].name, boardX - STEPPER - 24, firstY + i * rowStep, draft.selected()[i],
                    0, draft.probabilityMode ? 100 : 25, value -> draft.selected()[index] = value);
        }
        stepper("全部集齐最少种类", left + span - STEPPER * 2 - 22, boundsY, draft.allOfMinKinds,
                1, 16, value -> draft.allOfMinKinds = value);
        stepper("全部集齐最多种类", left + span - STEPPER, boundsY, draft.allOfMaxKinds,
                1, 16, value -> draft.allOfMaxKinds = value);
        resample = button("换个示例", boardX + 5, boundsY - 23, boardW - 10, 16, () -> {
            previewSeed++;
            refresh();
        });
        resample.setTooltip(Tooltip.create(Component.literal("仅预览任务分布，不改变服务端卡面")));
        int third = (span - 10) / 3;
        int bottom = top + panelH - 25;
        button("恢复默认", left, bottom, third, 19, () -> {
            int limit = draft.advancementLimit;
            draft = BingoSettingsDraft.defaults(draft.revision);
            draft.advancementLimit = limit;
            response = "";
            rebuildWidgets();
        });
        button(parent == null ? "取消" : "返回接力", left + third + 5, bottom, third, 19, this::onClose)
                .active = true;
        save = button("保存任务", left + 2 * (third + 5), bottom, span - 2 * (third + 5), 19, this::submit);
        save.setTooltip(Tooltip.create(Component.literal("保存七类任务的格数、概率和集齐范围，重新生成准备中的卡面")));
        refresh();
    }

    private Button button(String label, int x, int y, int w, int h, Runnable action) {
        Button button = Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, h).build();
        button.active = !pending;
        return addRenderableWidget(button);
    }

    private void stepper(String label, int x, int y, int value, int min, int max, IntConsumer setter) {
        int h = Math.min(19, rowStep - 2);
        EditBox box = new EditBox(font, x + 21, y, STEPPER - 42, h, Component.literal(label)) {
            @Override public void insertText(String text) {
                if (text.chars().allMatch(c -> c >= '0' && c <= '9')) super.insertText(text);
            }
        };
        box.setMaxLength(3);
        box.setCentered(true);
        box.setValue(value < 0 ? "" : Integer.toString(value));
        box.setTextColor(value >= min && value <= max ? TEXT : BAD);
        box.setEditable(!pending);
        box.setResponder(s -> {
            int n = s.isEmpty() ? -1 : Integer.parseInt(s);
            setter.accept(n);
            box.setTextColor(n >= min && n <= max ? TEXT : BAD);
            response = "";
            refresh();
        });
        button("-", x, y, 18, h, () -> step(box, -1, min, max));
        addRenderableWidget(box);
        button("+", x + STEPPER - 18, y, 18, h, () -> step(box, 1, min, max));
    }

    private static void step(EditBox box, int delta, int min, int max) {
        String text = box.getValue();
        int next = text.isEmpty() ? min : Math.clamp(Integer.parseInt(text) + delta, min, max);
        box.setValue(Integer.toString(next));
    }

    private void refresh() {
        preview = draft.preview(previewSeed);
        resample.active = !pending && preview.length > 0;
        save.active = !pending && draft.problem().isEmpty() && !original.equals(draft.json());
    }

    private void submit() {
        if (!save.active || pending || !draft.problem().isEmpty()) return;
        pending = true;
        response = "正在保存…";
        failed = false;
        rebuildWidgets();
        ClientPlayNetworking.send(new BingoSettingsNetwork.Apply(draft.json()));
    }

    void saved(BingoSettingsNetwork.State result) {
        if (!pending) return;
        pending = false;
        failed = !result.error().isEmpty();
        if (failed) response = result.error();
        else {
            draft = BingoSettingsDraft.parse(result.json());
            original = draft.json();
            response = "任务设置已保存";
        }
        rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int right = left + span;
        g.fill(left - 9, top - 1, right + 9, top + panelH + 1, 0xFF384955);
        g.fill(left - 8, top, right + 8, top + panelH, 0xF3111923);
        g.fill(left - 8, top, right + 8, top + 1, AQUA);
        g.text(font, title, left, top + 11, TEXT, true);
        int tabX = right - modeW - (draft.probabilityMode ? 0 : modeW + 4);
        g.fill(tabX, top + 24, tabX + modeW, top + 26, AQUA);
        int total = Arrays.stream(draft.selected()).map(n -> Math.max(0, n)).sum();
        int target = draft.probabilityMode ? 100 : 25;
        String unit = draft.probabilityMode ? "%" : "格";
        String heading = "合计  " + total + " / " + target + unit;
        String progress = "C 类共 " + draft.progressTotal() + unit;
        g.text(font, heading, left, top + 31, total == target ? AQUA : BAD, false);
        g.text(font, progress, boardX - 8 - font.width(progress), top + 31, MUTED, false);
        g.centeredText(font, "卡面示例", boardX + boardW / 2, top + 31, MUTED);
        for (int i = 0; i < CATEGORIES.length; i++) {
            Category category = CATEGORIES[i];
            int y = firstY + i * rowStep;
            int h = Math.min(19, rowStep - 2);
            int textY = y + (h - 8) / 2;
            g.fill(left, y, boardX - 8, y + h, 0x99263341);
            g.fill(left, y, left + 2, y + h, category.color);
            g.text(font, category.code, left + 7, textY, category.color, false);
            g.text(font, category.name, left + 26, textY, TEXT, false);
            g.text(font, unit, boardX - 20, textY, MUTED, false);
        }
        int boundsY = top + panelH - 66;
        int cell = Math.min(boardW, boundsY - firstY - 25) / 5;
        int gridX = boardX + (boardW - cell * 5) / 2;
        for (int i = 0; i < 25; i++) {
            int x = gridX + (i % 5) * cell;
            int y = firstY + (i / 5) * cell;
            int tier = preview.length == 0 ? -1 : preview[i];
            int color = tier < 0 ? MUTED : CATEGORIES[tier].color;
            g.fill(x, y, x + cell - 1, y + cell - 1, 0x44000000 | (color & 0xFFFFFF));
            String letter = tier < 0 ? "?" : CATEGORIES[tier].code;
            g.centeredText(font, letter, x + cell / 2, y + (cell - 9) / 2, color);
        }
        g.fill(left, boundsY - 4, right, boundsY - 3, 0xFF384955);
        g.text(font, "A  全部集齐（种）", left + 4, boundsY + 5, CATEGORIES[1].color, false);
        g.centeredText(font, "至", right - STEPPER - 11, boundsY + 5, MUTED);
        String problem = draft.problem();
        String status = !problem.isEmpty() ? problem : !response.isEmpty() ? response : hint();
        int statusColor = !problem.isEmpty() || failed && !response.isEmpty() ? BAD : response.isEmpty() ? MUTED : AQUA;
        g.text(font, font.plainSubstrByWidth(status, span), left, top + panelH - 40, statusColor, false);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private String hint() {
        if (draft.advancementLimit < 25 && draft.progressTotal() > 0) {
            return "缺少条件包，C 类改用原版进度，超过 " + draft.advancementLimit + " 格转为物品";
        }
        if (draft.selected()[4] > (draft.probabilityMode ? 0 : BingoDistribution.STRUCTURE_LIMIT)) {
            return "寻找结构最多 " + BingoDistribution.STRUCTURE_LIMIT + " 格，超出部分转为物品";
        }
        return "准备时保存将重抽卡面，结算后保存于下局生效";
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
