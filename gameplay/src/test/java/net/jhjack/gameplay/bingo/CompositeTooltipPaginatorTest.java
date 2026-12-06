package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

class CompositeTooltipPaginatorTest {

    @Test
    void windowsLargeCompositeListsAndClampsOffsets() {
        CompositeTooltipPaginator.resetForTest();
        List<CompositeCardLore.SubItem> items = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            items.add(new CompositeCardLore.SubItem(Component.literal("Item-" + i), i <= 4));
        }

        List<String> lines = new ArrayList<>();
        lines.add("Title");
        lines.add("Progress: 4 / 6");
        for (var c : CompositeCardLore.buildDetailComponents(items)) {
            lines.add(c.getString());
        }

        List<String> page0 = CompositeTooltipPaginator.paginate(
                lines, 0, s -> s, Component::getString);
        assertTrue(page0.stream().anyMatch(s -> s.contains("1-8 / 共 12 项")));
        assertTrue(page0.stream().anyMatch(s -> s.contains("Item-1")));
        assertFalse(page0.stream().anyMatch(s -> s.contains("Item-9")));
        assertTrue(page0.stream().anyMatch(s -> s.contains("滚轮向下 (4 项)")));

        List<String> pageTail = CompositeTooltipPaginator.paginate(
                lines, 99, s -> s, Component::getString);
        assertTrue(pageTail.stream().anyMatch(s -> s.contains("5-12 / 共 12 项")));
        assertFalse(pageTail.stream().anyMatch(s -> s.contains("Item-4")));
        assertTrue(pageTail.stream().anyMatch(s -> s.contains("Item-12")));
        assertEquals(12, CompositeTooltipPaginator.countCompositeItems(lines, s -> s));
    }
}
