package net.jhjack.gameplay.speedrun.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.BitSet;
import java.util.List;
import net.jhjack.gameplay.speedrun.RecipeTree.Node;
import net.jhjack.gameplay.speedrun.Routes.Action;
import org.junit.jupiter.api.Test;

class RecipePanelTest {
    private static Node item(int parent) {
        return new Node("test", 1, 0, parent, Action.FIND, "", 0, 0, false, 0);
    }

    @Test void branchesCollapseOnlyTheirOwnDescendants() {
        var nodes = List.of(item(-1), item(0), item(1), item(2), item(0), item(4));
        var folded = new BitSet();
        folded.set(1);
        var visible = RecipePanel.rows(nodes, folded);
        assertEquals(List.of(0,1,4,5), visible.stream().map(RecipePanel.Row::index).toList());
        assertEquals(List.of(0,1,1,2), visible.stream().map(RecipePanel.Row::depth).toList());
        assertTrue(visible.get(1).branch());
        folded.set(0);
        assertEquals(1, RecipePanel.rows(nodes, folded).size());
        assertThrows(IllegalArgumentException.class, () -> RecipePanel.rows(List.of(item(-1), item(2)), new BitSet()));
    }

    @Test void hoverRowsAlignOnNarrowAndWideWindows() {
        for (var size : List.of(new int[]{320, 180}, new int[]{480, 300}, new int[]{960, 540}))
            for (boolean sidebar : List.of(false, true)) {
                var l = RecipePanel.Layout.fit(size[0], size[1], sidebar);
                assertTrue(l.left() >= 0 && l.right() <= size[0] && l.top() >= 0 && l.bottom() <= size[1]);
                assertTrue(l.right() - l.split() >= 200);
                assertEquals(-1, l.row(l.top()+50));
                assertEquals(0, l.row(l.top()+51));
                assertEquals(l.rows()-1, l.row(l.top()+50+l.rows()*26));
                assertEquals(-1, l.row(l.bottom()-5));
            }
    }
}
