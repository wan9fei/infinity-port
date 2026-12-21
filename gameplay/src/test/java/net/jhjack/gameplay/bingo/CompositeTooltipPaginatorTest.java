package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class CompositeTooltipPaginatorTest {
    @Test void windowsLargeCompositeListsAndClampsOffsets() {
        CompositeTooltipPaginator.clearHover();
        var first = CompositeTooltipPaginator.show("a", 12, 20);
        assertEquals(0, first.start());
        assertEquals(8, first.end());
        for (int i = 0; i < 30; i++) assertTrue(CompositeTooltipPaginator.consumeScroll(-1));
        var tail = CompositeTooltipPaginator.show("a", 12, 8);
        assertEquals(4, tail.start());
        assertEquals(12, tail.end());
        assertTrue(CompositeTooltipPaginator.consumeScroll(1));
        assertEquals(3, CompositeTooltipPaginator.show("a", 12, 8).start());
        assertEquals(0, CompositeTooltipPaginator.show("b", 12, 4).start());
        assertEquals(4, CompositeTooltipPaginator.show("b", 12, 4).end());
        assertEquals(2, CompositeTooltipPaginator.show("b", 2, 4).end());
        assertFalse(CompositeTooltipPaginator.consumeScroll(-1));
        CompositeTooltipPaginator.clearHover();
        assertFalse(CompositeTooltipPaginator.consumeScroll(-1));
    }

    @Test void realBingoJsonCodecKeepsTranslationAndItemWithoutSpecialCharacters() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var id = Identifier.parse("minecraft:iron_ingot");
        var name = Component.translatable("item.minecraft.iron_ingot");
        var detail = CompositeCardLore.buildDetailComponents(List.of(
                new CompositeCardLore.SubItem(name, id, true),
                new CompositeCardLore.SubItem(Component.translatable("block.minecraft.furnace"), null, false)));
        assertTrue(CompositeCardLore.isHeader(roundTrip(detail.getFirst())));
        var row = CompositeCardLore.decode(roundTrip(detail.get(1)));
        assertTrue(row.achieved());
        assertEquals(id, row.icon());
        var translation = assertInstanceOf(TranslatableContents.class, row.name().getContents());
        assertEquals("item.minecraft.iron_ingot", translation.getKey());
        assertEquals(name.getString(), row.name().getString());
        var other = CompositeCardLore.decode(roundTrip(detail.get(2)));
        assertFalse(other.achieved());
        assertNull(other.icon());
        assertNull(CompositeCardLore.decode(name));
        assertNull(CompositeCardLore.decode(Component.literal("test").withStyle(
                s -> s.withInsertion("infinity:composite/9/minecraft:diamond"))));
    }

    @Test void categoryNamesPreserveDistinctLocalizedSubtypes() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(net.minecraft.data.registries.VanillaRegistries.createWorldLookup())
                .forEach(components -> components.apply());
        var cat = Items.MUSIC_DISC_CAT.getDefaultInstance();
        var thirteen = Items.MUSIC_DISC_13.getDefaultInstance();
        String song = roundTrip(CompositeCardLore.itemName(cat)).getString();
        assertTrue(song.contains("C418") && song.contains("cat"), song);
        assertNotEquals(song, roundTrip(CompositeCardLore.itemName(thirteen)).getString());
        assertTrue(roundTrip(CompositeCardLore.itemName(Items.SNOUT_ARMOR_TRIM_SMITHING_TEMPLATE
                .getDefaultInstance())).getString().contains("Snout"));
        assertTrue(roundTrip(CompositeCardLore.itemName(Items.CREEPER_BANNER_PATTERN
                .getDefaultInstance())).getString().contains("Creeper"));
        var other = Items.FIELD_MASONED_BANNER_PATTERN.getDefaultInstance();
        assertEquals(other.getHoverName().getString(), CompositeCardLore.itemName(other).getString());
        cat.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("My song"));
        assertEquals("My song", CompositeCardLore.itemName(cat).getString());
    }

    private static Component roundTrip(Component text) {
        var json = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, text).getOrThrow();
        return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }
}
