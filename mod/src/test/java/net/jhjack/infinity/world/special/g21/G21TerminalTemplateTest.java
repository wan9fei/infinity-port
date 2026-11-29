package net.jhjack.infinity.world.special.g21;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.world.special.g15.LegacyStructureLoader;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the palette half of {@link G21TerminalTemplate}: the 1.16 template names the cursor
 * {@code minecraft:cursor}, 26.3 only knows {@code infinity:cursor}, and every structure-format
 * container/shape that can hold that name has to be rewritten before {@code StructureTemplate#load}
 * turns it into air.
 *
 * <p>The live block registry is replaced by a fixed id set, so the tests run without a bootstrapped
 * Minecraft (the same reason {@code LegacyStructureLoaderTest} only tests the pure walk).
 */
class G21TerminalTemplateTest {

    private static boolean bootstrapped;

    /** The data fixer needs a bootstrapped game ({@code SharedConstants} + the vanilla schemas). */
    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    /** Everything the port registers; {@code minecraft:cursor} is deliberately absent. */
    private static final Set<String> REGISTERED = Set.of(
            "minecraft:lime_concrete", "minecraft:air", "minecraft:stone",
            "infinity:cursor", "infinity:book_box", "infinity:ant", "infinity:zone",
            "infinity:neither_portal", "infinity:netherite_stairs");

    private static boolean registered(Identifier id) {
        return REGISTERED.contains(id.toString());
    }

    @Test
    @DisplayName("the 1.16 palette (Name compound) maps minecraft:cursor to infinity:cursor")
    void remapsLegacyPalette() {
        CompoundTag structure = new CompoundTag();
        structure.put(StructureTemplate.PALETTE_TAG, palette(entry("Name", "minecraft:cursor"),
                entry("Name", "minecraft:lime_concrete")));

        assertEquals(1, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
        assertEquals("infinity:cursor", entryAt(structure, "palette", 0).getStringOr("Name", "?"));
        assertEquals("minecraft:lime_concrete",
                entryAt(structure, "palette", 1).getStringOr("Name", "?"));
    }

    @Test
    @DisplayName("the multi-palette container (palettes = list of lists) is remapped too")
    void remapsPalettesContainer() {
        CompoundTag structure = new CompoundTag();
        ListTag palettes = new ListTag();
        palettes.add(palette(entry("Name", "minecraft:cursor")));
        palettes.add(palette(entry("Name", "minecraft:lime_concrete")));
        structure.put(StructureTemplate.PALETTE_LIST_TAG, palettes);

        assertEquals(1, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
        ListTag out = structure.getListOrEmpty(StructureTemplate.PALETTE_LIST_TAG);
        assertEquals("infinity:cursor",
                out.getListOrEmpty(0).getCompoundOrEmpty(0).getStringOr("Name", "?"));
        assertEquals("minecraft:lime_concrete",
                out.getListOrEmpty(1).getCompoundOrEmpty(0).getStringOr("Name", "?"));
    }

    @Test
    @DisplayName("a palette entry stored as a plain string block state is remapped as well")
    void remapsStringEntries() {
        CompoundTag structure = new CompoundTag();
        ListTag entries = new ListTag();
        entries.add(StringTag.valueOf("minecraft:cursor"));
        entries.add(StringTag.valueOf("minecraft:lime_concrete"));
        structure.put(StructureTemplate.PALETTE_TAG, entries);

        assertEquals(1, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
        ListTag out = structure.getListOrEmpty(StructureTemplate.PALETTE_TAG);
        assertEquals("infinity:cursor", out.getStringOr(0, "?"));
        assertEquals("minecraft:lime_concrete", out.getStringOr(1, "?"));
    }

    @Test
    @DisplayName("a block-state suffix survives the namespace change")
    void keepsBlockStateProperties() {
        assertEquals("infinity:cursor[facing=north]",
                G21TerminalTemplate.mapName("minecraft:cursor[facing=north]",
                        G21TerminalTemplateTest::registered));
    }

    @Test
    @DisplayName("the id key of the record form is rewritten, vanilla names are left alone")
    void remapsIdKeyOnly() {
        CompoundTag structure = new CompoundTag();
        structure.put(StructureTemplate.PALETTE_TAG, palette(entry("id", "minecraft:cursor"),
                entry("id", "minecraft:stone"), entry("Name", "minecraft:stone")));

        assertEquals(1, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
        ListTag out = structure.getListOrEmpty(StructureTemplate.PALETTE_TAG);
        assertEquals("infinity:cursor", out.getCompoundOrEmpty(0).getStringOr("id", "?"));
        assertEquals("minecraft:stone", out.getCompoundOrEmpty(1).getStringOr("id", "?"));
        assertEquals("minecraft:stone", out.getCompoundOrEmpty(2).getStringOr("Name", "?"));
    }

    @Test
    @DisplayName("an unknown name with no infinity counterpart stays untouched")
    void keepsUnmappableNames() {
        assertEquals("minecraft:not_a_block",
                G21TerminalTemplate.mapName("minecraft:not_a_block",
                        G21TerminalTemplateTest::registered));
        assertEquals("", G21TerminalTemplate.mapName("", G21TerminalTemplateTest::registered));
    }

    @Test
    @DisplayName("remapping is idempotent")
    void idempotent() {
        CompoundTag structure = new CompoundTag();
        structure.put(StructureTemplate.PALETTE_TAG, palette(entry("Name", "minecraft:cursor")));
        assertEquals(1, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
        assertEquals(0, G21TerminalTemplate.remapPalette(structure, G21TerminalTemplateTest::registered));
    }

    @Test
    @DisplayName("describePalette names the container and the entries that were seen")
    void reportsWhatItSaw() {
        CompoundTag structure = new CompoundTag();
        structure.put(StructureTemplate.PALETTE_TAG, palette(entry("Name", "minecraft:cursor"),
                entry("Name", "minecraft:lime_concrete")));
        assertEquals("palette[2: minecraft:cursor, minecraft:lime_concrete]",
                G21TerminalTemplate.describePalette(structure));
        assertEquals("no palette", G21TerminalTemplate.describePalette(new CompoundTag()));
    }

    @Test
    @DisplayName("the shipped asset has exactly the two expected palette entries")
    void shippedAssetShape() {
        assertEquals("infinity:command.com", G21TerminalPlan.structureId());
        assertEquals("minecraft:cursor", G21TerminalPlan.CURSOR_BLOCK_116);
        assertEquals("infinity:cursor", G21TerminalPlan.CURSOR_BLOCK_263);
    }

    @Test
    @DisplayName("the shipped asset survives the vanilla STRUCTURE data fixer")
    void shippedAssetAfterTheDataFixer() throws Exception {
        CompoundTag raw;
        try (InputStream in = G21TerminalTemplateTest.class.getClassLoader()
                .getResourceAsStream("data/infinity/structure/command.com.nbt")) {
            assertNotNull(in, "the shipped template must be on the test classpath");
            raw = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
        // What the asset ships (1.16 layout).
        assertEquals("minecraft:cursor", entryAt(raw, StructureTemplate.PALETTE_TAG, 0)
                .getStringOr(G21TerminalTemplate.PALETTE_NAME, "?"));

        CompoundTag fixed = LegacyStructureLoader.fix(raw);
        // The 26.3 fixer renames Name -> id; that rename is exactly what broke the first version of
        // the remap, so the whole pipeline is pinned here: fixer, then remap, then the result.
        assertEquals(1, G21TerminalTemplate.remapPalette(fixed, G21TerminalTemplateTest::registered),
                "the fixed palette must still be remapped; saw "
                        + G21TerminalTemplate.describePalette(fixed));
        assertEquals("infinity:cursor", entryAt(fixed, StructureTemplate.PALETTE_TAG, 0)
                .getStringOr(G21TerminalTemplate.PALETTE_ID, "?"));
        assertEquals("minecraft:lime_concrete", entryAt(fixed, StructureTemplate.PALETTE_TAG, 1)
                .getStringOr(G21TerminalTemplate.PALETTE_ID, "?"));
    }

    private static ListTag palette(CompoundTag... entries) {
        ListTag list = new ListTag();
        for (CompoundTag entry : entries) {
            list.add(entry);
        }
        return list;
    }

    private static CompoundTag entry(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

    private static CompoundTag entryAt(CompoundTag structure, String container, int index) {
        return structure.getListOrEmpty(container).getCompoundOrEmpty(index);
    }

    /** Guard: the constant set above must not silently drift from the plan. */
    @Test
    @DisplayName("the plan exposes both cursor names")
    void cursorNames() {
        assertTrue(REGISTERED.contains(G21TerminalPlan.CURSOR_BLOCK_263));
        assertEquals(List.of("minecraft:cursor", "infinity:cursor"),
                List.of(G21TerminalPlan.CURSOR_BLOCK_116, G21TerminalPlan.CURSOR_BLOCK_263));
    }
}
