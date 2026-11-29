package net.jhjack.infinity.world.special.g21;

import java.util.List;
import java.util.function.Predicate;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.special.g15.LegacyStructureLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.Nullable;

/**
 * Loads the shipped {@code data/infinity/structure/command.com.nbt} for {@code G21 terminal}.
 *
 * <h2>Reuse of batch D's loader</h2>
 * The template is a 1.16 snapshot copied verbatim, so the heavy lifting is delegated to
 * {@link LegacyStructureLoader} (batch D, verified against real templates): resource-manager read of
 * the gzip NBT ({@link LegacyStructureLoader#readRaw}), the vanilla {@code STRUCTURE} data fixer
 * ({@link LegacyStructureLoader#fix}) and the remap of the 20w14 block ids
 * ({@link LegacyStructureLoader#remapLegacyIds}). Nothing of that is duplicated here.
 *
 * <h2>Why one extra pass</h2>
 * {@code command.com.nbt} is a 32×1×12 slice whose palette is <b>only</b> two entries:
 * {@code minecraft:lime_concrete} (spells {@code C:\}) and <b>{@code minecraft:cursor}</b> (the
 * blinking {@code _}, 16 blocks at {@code x = 0..7, z = 0..1}). {@code cursor} is one of the three
 * blocks 20w14 registered on top of 1.16 — the port registers it as {@code infinity:cursor} — but it
 * is <i>not</i> in {@link LegacyStructureLoader#LEGACY_IDS} (that map covers {@code book_box},
 * {@code netherite_stairs}, {@code footprint}, {@code fine_item}). Left alone,
 * {@code StructureTemplate#load} would silently turn every cursor block into air and the terminal
 * would lose its cursor, so {@link #remapPalette(CompoundTag)} rewrites the remaining mod-only
 * palette names with the generic rule "the {@code minecraft:} id does not exist in 26.3, but the
 * {@code infinity:} id does".
 *
 * <h2>Why the first version of this class did nothing (fixed 2026-11-12)</h2>
 * The 1.16 asset writes its palette entries as {@code {Name:"minecraft:cursor"}}. 26.3's vanilla
 * {@code STRUCTURE} data fixer <b>renames that key to {@code id}</b> — measured on the shipped
 * {@code command.com.nbt} with {@code tools/FixProbe.java}:
 *
 * <pre>
 * raw   : palette[2] {Name:"minecraft:cursor"} {Name:"minecraft:lime_concrete"}
 * fixed : palette[2] {id:"minecraft:cursor"}   {id:"minecraft:lime_concrete"}
 * </pre>
 *
 * The first version of {@link #remapPalette(CompoundTag)} only read {@code Name}, so it saw two
 * empty names, logged {@code 0 palette entr(y|ies) remapped}, and left {@code minecraft:cursor} in
 * the palette; {@code StructureTemplate#load} then resolved it to air and the terminal lost its
 * blinking {@code _}. {@link #remapPalette(CompoundTag)} now visits <b>both</b> structure-format
 * containers, accepts entries as compounds ({@code Name} <i>and</i> {@code id}), as nested lists and
 * as bare strings, and the load logs what it actually saw, so the next format change is visible
 * immediately instead of silently painting the cursor with air.
 */
final class G21TerminalTemplate {

    /** The template id inside the mod's data pack. */
    static final Identifier ID = Identifier.fromNamespaceAndPath(
            G21TerminalPlan.STRUCTURE_NAMESPACE, G21TerminalPlan.STRUCTURE_PATH);

    /** NBT key of a palette entry's block id (same constant {@link StructureTemplate} reads). */
    static final String PALETTE_NAME = "Name";

    /** NBT key of the block-state record form some 26.3 code paths emit. */
    static final String PALETTE_ID = "id";

    /** Single-palette container of a structure template ({@code palette}). */
    static final String PALETTE_TAG = StructureTemplate.PALETTE_TAG;

    /** Multi-palette container of a structure template ({@code palettes}). */
    static final String PALETTE_LIST_TAG = StructureTemplate.PALETTE_LIST_TAG;

    private G21TerminalTemplate() {}

    /**
     * Reads, fixes, remaps and parses the terminal.
     *
     * @param level a live server level (its resource manager holds the template, its block registry
     *              parses the palette)
     * @return the template, or {@code null} when the resource is missing/broken (the terminal then
     *         degrades to bare black concrete plus a logged error, never to a failed chunk)
     */
    @Nullable
    static StructureTemplate load(ServerLevel level) {
        CompoundTag raw = LegacyStructureLoader.readRaw(level, ID);
        if (raw == null) {
            return null;
        }
        CompoundTag fixed = LegacyStructureLoader.fix(raw);
        int legacy = LegacyStructureLoader.remapLegacyIds(fixed);
        String seen = describePalette(fixed);
        int palette = remapPalette(fixed);
        StructureTemplate template = new StructureTemplate();
        template.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), fixed);
        InfinityMod.LOGGER.info("[g21] loaded {} ({}x{}x{}, {} legacy id(s); saw {}, {} name(s) "
                        + "remapped to the infinity namespace, {} {} block(s) in the template)",
                ID, template.getSize().getX(), template.getSize().getY(), template.getSize().getZ(),
                legacy, seen, palette, countBlocks(template, G21TerminalPlan.CURSOR_BLOCK_263),
                G21TerminalPlan.CURSOR_BLOCK_263);
        return template;
    }

    /**
     * Rewrites palette names that only exist in the mod's namespace.
     *
     * @return how many entries were changed
     */
    static int remapPalette(CompoundTag structure) {
        return remapPalette(structure, G21TerminalTemplate::registered);
    }

    /**
     * Same as {@link #remapPalette(CompoundTag)}, with the block registry replaced by a predicate so
     * the mapping rule can be unit tested without a bootstrapped Minecraft.
     *
     * <p>Both structure-format containers are visited and every element shape is accepted:
     *
     * <ul>
     *   <li>{@code palette} → a list of entries;</li>
     *   <li>{@code palettes} → a list of palettes (a list of lists);</li>
     *   <li>an entry as a {@link CompoundTag} with a {@code Name} and/or {@code id} key;</li>
     *   <li>an entry as a {@link StringTag} block state ({@code minecraft:cursor[...]}).</li>
     * </ul>
     *
     * @param registered tells whether a block id exists in the running game
     * @return how many entries were changed
     */
    static int remapPalette(CompoundTag structure, Predicate<Identifier> registered) {
        int rewritten = 0;
        rewritten += remapContainer(structure.getListOrEmpty(PALETTE_TAG), registered);
        rewritten += remapContainer(structure.getListOrEmpty(PALETTE_LIST_TAG), registered);
        return rewritten;
    }

    /** Rewrites one {@code palette} list or one {@code palettes} entry (recursive for the latter). */
    private static int remapContainer(ListTag entries, Predicate<Identifier> registered) {
        int rewritten = 0;
        for (int index = 0; index < entries.size(); index++) {
            Tag element = entries.get(index);
            if (element instanceof CompoundTag entry) {
                rewritten += remapEntry(entry, registered);
            } else if (element instanceof ListTag nested) {
                rewritten += remapContainer(nested, registered);
            } else if (element instanceof StringTag string) {
                String mapped = mapName(string.value(), registered);
                if (!mapped.equals(string.value())) {
                    entries.set(index, StringTag.valueOf(mapped));
                    rewritten++;
                }
            }
        }
        return rewritten;
    }

    /** Rewrites the {@code Name}/{@code id} keys of one compound palette entry. */
    private static int remapEntry(CompoundTag entry, Predicate<Identifier> registered) {
        int rewritten = 0;
        for (String key : List.of(PALETTE_NAME, PALETTE_ID)) {
            String name = entry.getStringOr(key, null);
            if (name == null) {
                continue;
            }
            String mapped = mapName(name, registered);
            if (!mapped.equals(name)) {
                entry.putString(key, mapped);
                rewritten++;
            }
        }
        return rewritten;
    }

    /**
     * The 26.3 id of a palette name, resolved against the live block registry.
     */
    static String mapName(String name) {
        return mapName(name, G21TerminalTemplate::registered);
    }

    /**
     * The 26.3 id of a palette name.
     *
     * <p>A name that already exists is returned unchanged; a {@code minecraft:} name that does not
     * exist but whose path is registered under {@code infinity:} is rewritten to that block
     * ({@code cursor}, {@code ant}, {@code book_box}, {@code neither_portal}, {@code zone}, ...). A
     * block-state suffix ({@code [facing=north]}) is preserved.
     */
    static String mapName(String name, Predicate<Identifier> registered) {
        int bracket = name.indexOf('[');
        String id = bracket < 0 ? name : name.substring(0, bracket);
        String suffix = bracket < 0 ? "" : name.substring(bracket);
        Identifier original = Identifier.tryParse(id);
        if (original == null || registered.test(original)) {
            return name;
        }
        Identifier modded = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, original.getPath());
        return registered.test(modded) ? modded + suffix : name;
    }

    /** {@code BuiltInRegistries.BLOCK} membership, the block registry of the running game. */
    static boolean registered(Identifier id) {
        return BuiltInRegistries.BLOCK.getOptional(id).isPresent();
    }

    /**
     * What the loaded tag actually carries, for the load log: {@code palette[2: a, b]},
     * {@code palettes[1][2: a, b]} (both when the tag has both) or {@code no palette}.
     *
     * <p>Cheap and side-effect free; it is the diagnostic that makes a structure-format change
     * visible, which is exactly what the first version of the remap was missing.
     */
    static String describePalette(CompoundTag structure) {
        StringBuilder text = new StringBuilder();
        appendContainer(text, PALETTE_TAG, structure.getListOrEmpty(PALETTE_TAG));
        appendContainer(text, PALETTE_LIST_TAG, structure.getListOrEmpty(PALETTE_LIST_TAG));
        return text.length() == 0 ? "no palette" : text.toString();
    }

    private static void appendContainer(StringBuilder text, String key, ListTag entries) {
        if (entries.isEmpty()) {
            return;
        }
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(key).append('[');
        if (PALETTE_LIST_TAG.equals(key)) {
            text.append(entries.size()).append(" palette(s)]");
            return;
        }
        text.append(entries.size()).append(": ");
        for (int index = 0; index < entries.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            Tag element = entries.get(index);
            if (element instanceof CompoundTag entry) {
                text.append(entry.getStringOr(PALETTE_NAME, entry.getStringOr(PALETTE_ID, "?")));
            } else if (element instanceof StringTag string) {
                text.append(string.value());
            } else {
                text.append(element.getType().getName()).append('?');
            }
        }
        text.append(']');
    }

    /**
     * How many blocks of {@code id} the parsed template holds ({@code -1} when the id is unknown).
     *
     * <p>This is the post-parse half of the check: a palette that lost {@code cursor} to air shows up
     * here as {@code 0} even before the template is placed.
     */
    static int countBlocks(StructureTemplate template, String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null) {
            return -1;
        }
        Block block = BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
        if (block == null) {
            return -1;
        }
        try {
            return template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), block).size();
        } catch (RuntimeException e) {
            InfinityMod.LOGGER.warn("[g21] could not count {} in the template: {}", id, e.toString());
            return -1;
        }
    }
}
