package net.jhjack.gameplay.bingo.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.gameplay.bingo.CompositeCardLore;
import net.jhjack.gameplay.bingo.CompositeCardLore.SubItem;
import net.jhjack.gameplay.speedrun.SpeedWire.Need;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BingoHoverTargetsTest {
    @Test void compositeUsesTheRealChildrenAndKeepsCompletedEntriesLast() {
        var lines = new ArrayList<Component>();
        lines.add(Component.literal("任意 2 种"));
        lines.addAll(CompositeCardLore.buildDetailComponents(List.of(
                new SubItem(Component.literal("蓝色潜影盒"), Identifier.parse("minecraft:blue_shulker_box"), true),
                new SubItem(Component.literal("线 × 12"), Identifier.parse("minecraft:string"), false),
                new SubItem(Component.literal("图标不明"), null, false),
                new SubItem(Component.literal("青色羊毛台阶 × 62"), Identifier.parse("another:cyan_wool_slab"), false))));
        assertEquals(List.of(new Need("string", 12, 0), new Need("another:cyan_wool_slab", 62, 0),
                new Need("blue_shulker_box", 1, 0)), BingoHoverTargets.children(lines));
    }

    @Test void malformedOrMissingTaggedIconsDoNotProduceAContainerObjective() {
        assertTrue(BingoHoverTargets.children(List.of(Component.literal("潜影盒"),
                Component.literal("箱子").withStyle(style -> style.withInsertion("infinity:composite/0/INVALID")))).isEmpty());
        assertEquals(1, BingoHoverTargets.quantity("3 × 3 的格子"));
        assertEquals(1, BingoHoverTargets.quantity("物品 × -7"));
        assertEquals(1, BingoHoverTargets.quantity("普通石英"));
    }
}
