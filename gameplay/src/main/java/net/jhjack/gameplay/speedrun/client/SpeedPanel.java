package net.jhjack.gameplay.speedrun.client;

import java.util.Objects;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** One cached body for both the Relay panel and the standalone guide. */
public final class SpeedPanel {
    public interface Anchor {
        void gameplay$attach(SpeedPanel panel);
        @Nullable SpeedPanel gameplay$panel();
    }

    public static final int WIDTH = 158, LINE = 11;
    private static final int TEXT = 0xFFF1F6FF, DETAIL = 0xFFB8C8DA;
    private final ItemStack icon;
    private final String number, first, second, detail;
    private final int indent, offset;
    private final boolean wideDetail;

    public SpeedPanel(Frame frame, Font font) {
        var step = Objects.requireNonNull(frame.current());
        icon = icon(frame, step);
        number = !icon.isEmpty() && hasQuantity(step) ? Integer.toString(step.count()) : "";
        // Vanilla places the count's right edge at itemX + 17. Allow larger
        // requirements to extend left without crossing the panel's padding.
        offset = Math.max(0, font.width(number) - 17);
        indent = icon.isEmpty() ? 0 : 26 + offset;
        int width = WIDTH - indent;
        String text = SpeedText.describe(step, frame.title(), true, !number.isEmpty());
        first = font.plainSubstrByWidth(text, width);
        String rest = text.substring(first.length()).stripLeading();
        second = fit(font, rest, width);
        String info = SpeedText.detail(step);
        wideDetail = !second.isEmpty() || font.width(info) > width;
        detail = fit(font, info, wideDetail ? WIDTH : width);
    }

    private static String fit(Font font, String value, int width) {
        if (font.width(value) <= width) return value;
        return font.plainSubstrByWidth(value, width - font.width("…")) + "…";
    }

    private static ItemStack icon(Frame frame, Step step) {
        String key = SpeedText.icon(step);
        var stack = SpeedText.stack(switch (key) {
            case "$log" -> "oak_log";
            case "$planks" -> "oak_planks";
            case "$xp" -> "iron_sword";
            case "$shear_or_silk" -> "shears";
            case "$active_conduit" -> "conduit";
            case "$pair_phantom" -> "phantom_spawn_egg";
            case "water" -> "water_bucket";
            case "lava" -> "lava_bucket";
            default -> key;
        });
        if (stack.isEmpty() && !step.product().equals(key)) stack = SpeedText.stack(step.product());
        if (stack.isEmpty()) stack = SpeedText.stack(frame.icon());
        if (stack.isEmpty()) stack = SpeedText.stack(step.target());
        return stack;
    }

    static boolean hasQuantity(Step step) {
        if (step.count() <= 0 || step.subject().equals("$xp") || step.product().equals("$xp")) return false;
        return switch (step.action()) {
            case MINE, COLLECT, PICK_UP, TAKE, KILL, CRAFT, CUT, SMITH, BREW, COOK, SMELTING, EXPLORE -> true;
            case FIND -> !step.subject().startsWith("^") && !step.subject().startsWith("!");
            default -> false;
        };
    }

    public int lines() { return wideDetail && !detail.isEmpty() ? 3 : 2; }

    public void draw(GuiGraphicsExtractor g, Font font, int x, int y) {
        if (!icon.isEmpty()) {
            int left = x + offset;
            g.fill(left, y, left + 21, y + 21, 0xE6374759);
            g.fill(left + 1, y + 1, left + 20, y + 20, 0xFF202D3C);
            g.fakeItem(icon, left + 2, y + 2);
            if (!number.isEmpty()) g.itemDecorations(font, icon, left + 2, y + 2, number);
        }
        int top = y + (second.isEmpty() && (wideDetail || detail.isEmpty()) ? 6 : 1);
        g.text(font, first, x + indent, top, TEXT, true);
        if (!second.isEmpty()) g.text(font, second, x + indent, top + LINE, TEXT, true);
        if (!detail.isEmpty())
            g.text(font, detail, wideDetail ? x : x + indent, y + (lines() - 1) * LINE + 1, DETAIL, true);
    }
}
