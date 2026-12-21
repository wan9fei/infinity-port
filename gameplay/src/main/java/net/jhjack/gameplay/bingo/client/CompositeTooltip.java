package net.jhjack.gameplay.bingo.client;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.gameplay.bingo.CompositeCardLore.SubItem;
import net.jhjack.gameplay.bingo.CompositeTooltipPaginator;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Vanilla tooltip placement and item models, with one aligned progress indicator per child. */
public record CompositeTooltip(List<ClientTooltipComponent> components) {
    private static final int ROW_HEIGHT = 18;
    private static final int TEXT_LEFT = 29;

    public static CompositeTooltip layout(String key, GuiGraphicsExtractor gui, Font font, List<Component> title,
            List<SubItem> rows, List<ItemStack> icons) {
        int width = Math.clamp(gui.guiWidth() - 32, 80, 246);
        var parts = new ArrayList<ClientTooltipComponent>();
        for (Component line : title) {
            if (font.width(line) <= width) parts.add(ClientTooltipComponent.create(line.getVisualOrderText()));
            else for (var part : font.split(line, width)) parts.add(ClientTooltipComponent.create(part));
        }
        int available = gui.guiHeight() - 34 - (font.lineHeight + 1) * parts.size();
        int rowHeight = ROW_HEIGHT;
        for (var row : rows) {
            if (font.width(row.name()) > width - TEXT_LEFT) {
                rowHeight = Math.max(rowHeight, font.split(row.name(), width - TEXT_LEFT).size() * font.lineHeight + 2);
            }
        }
        var page = CompositeTooltipPaginator.show(key, rows.size(), available / rowHeight);
        // YAMB already renders the required count. The candidate total can exceed it.
        if (page.end() - page.start() < rows.size()) {
            var header = Component.translatableWithFallback("infinity.bingo.targets", "Targets (%s)", rows.size())
                    .withStyle(ChatFormatting.AQUA)
                    .append(Component.translatableWithFallback("infinity.bingo.scroll", "   Scroll  %s-%s",
                            page.start() + 1, page.end()).withStyle(ChatFormatting.GRAY));
            parts.add(ClientTooltipComponent.create(header.getVisualOrderText()));
        }
        for (int i = page.start(); i < page.end(); i++) {
            var row = rows.get(i);
            parts.add(new Row(icon(row, icons), font.split(row.name(), width - TEXT_LEFT), row.achieved()));
        }
        return new CompositeTooltip(parts);
    }

    private static ItemStack icon(SubItem row, List<ItemStack> originals) {
        if (row.icon() == null) return ItemStack.EMPTY;
        for (var stack : originals) {
            if (stack != null && !stack.isEmpty() && row.icon().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                return stack;
            }
        }
        return BuiltInRegistries.ITEM.getOptional(row.icon()).map(i -> i.getDefaultInstance()).orElse(ItemStack.EMPTY);
    }

    public void draw(GuiGraphicsExtractor gui, Font font, int x, int y) {
        gui.tooltip(font, components, x, y, DefaultTooltipPositioner.INSTANCE, null, true);
    }

    private record Row(ItemStack stack, List<FormattedCharSequence> lines, boolean done)
            implements ClientTooltipComponent {
        @Override public int getHeight(Font font) {
            return Math.max(ROW_HEIGHT, lines.size() * font.lineHeight + 2);
        }

        @Override public int getWidth(Font font) {
            int width = 0;
            for (var line : lines) width = Math.max(width, font.width(line));
            return TEXT_LEFT + width;
        }

        @Override public void extractText(GuiGraphicsExtractor gui, Font font, int x, int y) {
            int top = y + (getHeight(font) - lines.size() * font.lineHeight) / 2;
            for (var line : lines) {
                gui.text(font, line, x + TEXT_LEFT, top, 0xFFFFFFFF, true);
                top += font.lineHeight;
            }
        }

        @Override public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor gui) {
            int middle = y + getHeight(font) / 2;
            gui.fill(x, middle - 3, x + 7, middle + 4, done ? 0xFF39A673 : 0xFF79788C);
            if (done) {
                for (int i = 0; i < 5; i++) {
                    int yy = middle + 2 - Math.abs(1 - i);
                    gui.fill(x + i + 1, yy - 1, x + i + 2, yy + 1, 0xFFFFFFFF);
                }
            } else gui.fill(x + 1, middle - 2, x + 6, middle + 3, 0xFF171527);
            if (!stack.isEmpty()) gui.fakeItem(stack, x + 10, middle - 8);
        }
    }
}
