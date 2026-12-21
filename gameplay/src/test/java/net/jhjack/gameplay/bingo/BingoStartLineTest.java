package net.jhjack.gameplay.bingo;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BingoStartLineTest {
    private final Component bar = Component.literal("┄".repeat(60));
    private final Component title = Component.literal("BINGO!");
    private final Component rule = Component.translatableWithFallback("infinity.test.rule", "mode");
    private final Component goal = Component.literal("goal");

    @Test void retainsStyledRulesOnHoverAndDoesNotChangeLines() {
        var lines = List.of(bar, title, rule, goal, bar.copy());
        Component line = BingoStartLine.compact(lines, List.of(title), List.of(rule, goal));
        assertNotNull(line);
        assertEquals("BINGO! [规则]", line.getString());
        var hover = assertInstanceOf(HoverEvent.ShowText.class, line.getSiblings().getLast().getStyle().getHoverEvent());
        assertEquals("mode\ngoal", hover.value().getString());
        assertEquals(rule, hover.value().getSiblings().getFirst());
        assertEquals("BINGO!", title.getString());
    }

    @Test void customWordingAndExtraLinesPassThrough() {
        assertNull(BingoStartLine.compact(List.of(bar, goal, rule, bar), List.of(title), List.of(rule)));
        assertNull(BingoStartLine.compact(List.of(bar, title, goal, rule, bar), List.of(title), List.of(rule)));
        assertNull(BingoStartLine.compact(List.of(bar, title, rule, goal), List.of(title), List.of(rule)));
        assertNull(BingoStartLine.compact(List.of(), List.of(), List.of()));
    }
}
