package net.jhjack.infinity.world.special.g15;

import com.mojang.serialization.Dynamic;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.Nullable;

/**
 * Batch-D's loader for the 20w14 structure templates (G15 {@code desire}, G16 {@code library},
 * G18 {@code content}, G22 {@code house_of_bob}).
 *
 * <h2>Why not {@code StructureTemplateManager#getOrCreate}</h2>
 * The templates in {@code data/infinity/structure/} are the <b>1.16 snapshots copied verbatim</b>
 * (their {@code DataVersion} is 2519/2522) and use the 20w14 block/item ids:
 *
 * <ul>
 *   <li>blocks: {@code minecraft:book_box}, {@code minecraft:netherite_stairs} — in this port they
 *       are {@code infinity:book_box} / {@code infinity:netherite_stairs};</li>
 *   <li>items: {@code minecraft:footprint} (G15's chest), {@code minecraft:fine_item} (G22's item
 *       frame), {@code minecraft:book_box} (G18's chest) — all {@code infinity:*} here.</li>
 * </ul>
 *
 * <p>{@code StructureTemplate.load} turns an unknown block id into air with only an ERROR log, so
 * going through the vanilla manager would silently delete <b>every</b> book box of {@code library}
 * (896 per segment) and the whole point of G16/G22. The loader therefore reproduces what the manager
 * does — read the resource, run the vanilla {@code STRUCTURE} data fixer — and then remaps those four
 * ids before parsing. The data fixer handles everything else, including the renames the templates
 * need ({@code grass_path → dirt_path}, {@code grass → short_grass}), the 1.20.5 item stack layout
 * ({@code Count → count}, {@code tag → components}) and the 1.20 sign layout
 * ({@code Text1..4 → front_text/back_text}), so the chests ("Stabby McStabface"), the signs
 * ("GO AWAY!", "INGEN REKLAM TACK!", "This is not a sign") and the {@code NoAI} iron golems survive.
 *
 * <p><b>Placement note:</b> this class lives in the {@code g15} package because batch D may only add
 * {@code world/special/g<NN>/**} directories; it is batch-D shared code (used by G15, G16, G18 and
 * G22) and G15 is the first of the batch's dimensions. G17's {@code 9x9} template is pure vanilla
 * and therefore uses the normal {@code StructureTemplateManager}.
 */
public final class LegacyStructureLoader {

    /** Data-pack directory of the templates: {@code data/<namespace>/structure/<path>.nbt}. */
    public static final String DIRECTORY = "structure";

    /** The four 20w14 ids that have to move to the {@code infinity} namespace. */
    public static final Map<String, String> LEGACY_IDS = legacyIds();

    private LegacyStructureLoader() {}

    /**
     * Reads, fixes, remaps and parses one template.
     *
     * @param level the level whose block registry parses the palette (must be a live server level)
     * @param id    the template id inside the mod's data pack ({@code infinity:desire}, …)
     * @return the template, or an empty template (size 0) when the resource is missing/broken
     */
    public static StructureTemplate load(ServerLevel level, Identifier id) {
        CompoundTag raw = readRaw(level, id);
        if (raw == null) {
            return new StructureTemplate();
        }
        CompoundTag fixed = fix(raw);
        int remapped = remapLegacyIds(fixed);
        StructureTemplate template = new StructureTemplate();
        template.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), fixed);
        InfinityMod.LOGGER.info("[batchd] loaded template {} ({}x{}x{}, {} legacy id(s) remapped)",
                id, template.getSize().getX(), template.getSize().getY(), template.getSize().getZ(),
                remapped);
        return template;
    }

    /**
     * Reads the raw (gzip) NBT of a template from the server's resource manager.
     *
     * @return the tag, or {@code null} when the resource is missing or unreadable
     */
    @Nullable
    public static CompoundTag readRaw(ServerLevel level, Identifier id) {
        Identifier resource = Identifier.fromNamespaceAndPath(id.getNamespace(),
                DIRECTORY + "/" + id.getPath() + ".nbt");
        List<Resource> stack = level.getServer().getResourceManager().getResourceStack(resource);
        if (stack.isEmpty()) {
            InfinityMod.LOGGER.error("[batchd] structure template {} is missing (looked for {})",
                    id, resource);
            return null;
        }
        try (InputStream in = stack.get(0).open()) {
            return NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            InfinityMod.LOGGER.error("[batchd] could not read structure template {}: {}",
                    id, e.toString());
            return null;
        }
    }

    /**
     * Runs the vanilla {@code STRUCTURE} data fixer from the template's {@code DataVersion} to the
     * running version, exactly as {@code StructureTemplateManager} does.
     */
    public static CompoundTag fix(CompoundTag raw) {
        int version = NbtUtils.getDataVersion(raw, 500);
        int current = currentDataVersion();
        if (version >= current) {
            return raw;
        }
        Tag fixed = DataFixers.getDataFixer()
                .update(References.STRUCTURE, new Dynamic<>(NbtOps.INSTANCE, raw), version, current)
                .getValue();
        return fixed instanceof CompoundTag compound ? compound : raw;
    }

    /** The running game's data version. */
    public static int currentDataVersion() {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    /**
     * Rewrites the 20w14 block/item ids to the port's {@code infinity:*} ids, in place.
     *
     * <p>The walk is generic because the same id appears as a palette {@code id}, a block-entity
     * item {@code id} and an entity {@code Item.id}; the map only contains the four ids above, so
     * vanilla names, block-entity type ids ({@code minecraft:chest}) and entity ids
     * ({@code minecraft:wolf}) are untouched.
     *
     * @return how many strings were rewritten
     */
    public static int remapLegacyIds(CompoundTag tag) {
        int count = 0;
        for (String key : List.copyOf(tag.keySet())) {
            Tag value = tag.get(key);
            if (value instanceof CompoundTag compound) {
                count += remapLegacyIds(compound);
            } else if (value instanceof ListTag list) {
                count += remapLegacyIds(list);
            }
        }
        for (String key : new String[] {"id", "Name"}) {
            String current = tag.getStringOr(key, null);
            if (current != null && LEGACY_IDS.containsKey(current)) {
                tag.putString(key, LEGACY_IDS.get(current));
                count++;
            }
        }
        return count;
    }

    private static int remapLegacyIds(ListTag list) {
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            Tag element = list.get(i);
            if (element instanceof CompoundTag compound) {
                count += remapLegacyIds(compound);
            } else if (element instanceof ListTag nested) {
                count += remapLegacyIds(nested);
            }
        }
        return count;
    }

    /** {@code minecraft:<20w14 id>} → {@code infinity:<20w14 id>} for blocks and items alike. */
    private static Map<String, String> legacyIds() {
        Map<String, String> map = new LinkedHashMap<>();
        for (String id : List.of("book_box", "netherite_stairs", "footprint", "fine_item")) {
            map.put("minecraft:" + id, InfinityMod.MOD_ID + ":" + id);
        }
        return Map.copyOf(map);
    }

    /** True when {@code id} is one of the four ids the loader rewrites (diagnostics/tests). */
    public static boolean isLegacyId(@Nullable String id) {
        return id != null && LEGACY_IDS.containsKey(id);
    }

    @Override
    public String toString() {
        return "LegacyStructureLoader[remaps=" + LEGACY_IDS.size() + "]";
    }
}
