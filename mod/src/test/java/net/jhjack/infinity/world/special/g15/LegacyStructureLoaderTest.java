package net.jhjack.infinity.world.special.g15;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the id remapping half of {@link LegacyStructureLoader}.
 *
 * <p>The loader exists because the 1.16 templates use 20w14 ids that do not exist under the
 * {@code minecraft} namespace in 26.3 ({@code minecraft:book_box}, {@code minecraft:netherite_stairs},
 * {@code minecraft:footprint}, {@code minecraft:fine_item}); {@code StructureTemplate.load} would turn
 * them into air. These tests build a small structure-shaped tag by hand and check that the walk
 * rewrites exactly those ids — palette entries, block-entity item stacks and entity items alike — and
 * leaves every vanilla id alone.
 */
class LegacyStructureLoaderTest {

    @Test
    @DisplayName("the four 20w14 ids map to the infinity namespace")
    void legacyIdTable() {
        assertEquals(4, LegacyStructureLoader.LEGACY_IDS.size());
        assertEquals("infinity:book_box",
                LegacyStructureLoader.LEGACY_IDS.get("minecraft:book_box"));
        assertEquals("infinity:netherite_stairs",
                LegacyStructureLoader.LEGACY_IDS.get("minecraft:netherite_stairs"));
        assertEquals("infinity:footprint",
                LegacyStructureLoader.LEGACY_IDS.get("minecraft:footprint"));
        assertEquals("infinity:fine_item",
                LegacyStructureLoader.LEGACY_IDS.get("minecraft:fine_item"));
        assertTrue(LegacyStructureLoader.isLegacyId("minecraft:book_box"));
        assertFalse(LegacyStructureLoader.isLegacyId("minecraft:stone"));
        assertFalse(LegacyStructureLoader.isLegacyId(null));
        assertNull(LegacyStructureLoader.LEGACY_IDS.get("minecraft:stone"));
    }

    @Test
    @DisplayName("remap rewrites the palette, the chest items and the entity item, nothing else")
    void remapStructureShapedTag() {
        CompoundTag root = new CompoundTag();

        // palette: [air, book_box(facing=south), netherite_stairs]
        ListTag palette = new ListTag();
        palette.add(compound("id", "minecraft:air"));
        CompoundTag bookBox = compound("id", "minecraft:book_box");
        bookBox.putString("properties", "facing=south");
        palette.add(bookBox);
        palette.add(compound("id", "minecraft:netherite_stairs"));
        root.put("palette", palette);

        // one block entity: a chest with a footprint and a vanilla item
        CompoundTag chest = compound("id", "minecraft:chest");
        ListTag items = new ListTag();
        items.add(compound("id", "minecraft:footprint"));
        items.add(compound("id", "minecraft:bone"));
        chest.put("Items", items);
        ListTag blocks = new ListTag();
        CompoundTag block = new CompoundTag();
        block.put("nbt", chest);
        blocks.add(block);
        root.put("blocks", blocks);

        // one entity: an item frame whose Item is the fine item
        CompoundTag frame = compound("id", "minecraft:item_frame");
        frame.put("Item", compound("id", "minecraft:fine_item"));
        ListTag entities = new ListTag();
        CompoundTag entity = new CompoundTag();
        entity.put("nbt", frame);
        entities.add(entity);
        root.put("entities", entities);

        int remapped = LegacyStructureLoader.remapLegacyIds(root);
        assertEquals(4, remapped, "book_box, netherite_stairs, footprint and fine_item");

        ListTag outPalette = root.getListOrEmpty("palette");
        assertEquals("minecraft:air", outPalette.getCompoundOrEmpty(0).getStringOr("id", "?"));
        assertEquals("infinity:book_box",
                outPalette.getCompoundOrEmpty(1).getStringOr("id", "?"));
        assertEquals("infinity:netherite_stairs",
                outPalette.getCompoundOrEmpty(2).getStringOr("id", "?"));

        CompoundTag outChest = root.getListOrEmpty("blocks").getCompoundOrEmpty(0)
                .getCompoundOrEmpty("nbt");
        assertEquals("minecraft:chest", outChest.getStringOr("id", "?"));
        assertEquals("infinity:footprint",
                outChest.getListOrEmpty("Items").getCompoundOrEmpty(0).getStringOr("id", "?"));
        assertEquals("minecraft:bone",
                outChest.getListOrEmpty("Items").getCompoundOrEmpty(1).getStringOr("id", "?"));

        CompoundTag outFrame = root.getListOrEmpty("entities").getCompoundOrEmpty(0)
                .getCompoundOrEmpty("nbt");
        assertEquals("minecraft:item_frame", outFrame.getStringOr("id", "?"));
        assertEquals("infinity:fine_item",
                outFrame.getCompoundOrEmpty("Item").getStringOr("id", "?"));
    }

    @Test
    @DisplayName("remap is idempotent and accepts an already-modded tag")
    void remapIsIdempotent() {
        CompoundTag root = new CompoundTag();
        ListTag palette = new ListTag();
        palette.add(compound("id", "minecraft:book_box"));
        root.put("palette", palette);

        assertEquals(1, LegacyStructureLoader.remapLegacyIds(root));
        assertEquals(0, LegacyStructureLoader.remapLegacyIds(root),
                "a second pass must find nothing to rewrite");
        assertEquals("infinity:book_box",
                root.getListOrEmpty("palette").getCompoundOrEmpty(0).getStringOr("id", "?"));
    }

    @Test
    @DisplayName("the Name key of the pre-1.20.5 palette format is rewritten too")
    void remapLegacyNameKey() {
        CompoundTag root = new CompoundTag();
        ListTag palette = new ListTag();
        palette.add(compound("Name", "minecraft:netherite_stairs"));
        root.put("palette", palette);

        assertEquals(1, LegacyStructureLoader.remapLegacyIds(root));
        assertEquals("infinity:netherite_stairs",
                root.getListOrEmpty("palette").getCompoundOrEmpty(0).getStringOr("Name", "?"));
    }

    @Test
    @DisplayName("the remap table only touches the four ids")
    void remapIgnoresVanillaIds() {
        CompoundTag root = new CompoundTag();
        ListTag palette = new ListTag();
        for (String id : List.of("minecraft:stone", "minecraft:chest", "minecraft:sign",
                "minecraft:wolf", "minecraft:grass_path", "minecraft:short_grass")) {
            palette.add(compound("id", id));
        }
        root.put("palette", palette);
        assertEquals(0, LegacyStructureLoader.remapLegacyIds(root));
    }

    private static CompoundTag compound(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }
}
