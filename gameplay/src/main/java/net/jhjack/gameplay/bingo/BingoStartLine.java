package net.jhjack.gameplay.bingo;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.jspecify.annotations.Nullable;

/** Recognise YAMB's stock framed start message. Leave custom templates untouched. */
public final class BingoStartLine {
    private BingoStartLine() {}

    public static @Nullable Component compact(List<Component> lines, List<Component> title, List<Component> rules) {
        if (title.size() != 1 || rules.isEmpty() || lines.size() != rules.size() + 3) return null;
        Component border = lines.getFirst();
        String text = border.getString();
        if (text.length() < 8 || !text.chars().allMatch(ch -> ch == '┄')
                || !border.equals(lines.getLast()) || !title.getFirst().equals(lines.get(1))
                || !lines.subList(2, lines.size() - 1).equals(rules)) return null;
        var details = Component.empty();
        for (int i = 0; i < rules.size(); i++) {
            if (i > 0) details.append("\n");
            details.append(rules.get(i));
        }
        return Component.empty().append(title.getFirst()).append(
                Component.literal(" [规则]").withStyle(ChatFormatting.AQUA)
                        .withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(details))));
    }
}
