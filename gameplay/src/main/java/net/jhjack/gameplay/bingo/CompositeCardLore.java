package net.jhjack.gameplay.bingo;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Keep the text translatable until the client resolves it. Style metadata never renders as glyphs. */
public final class CompositeCardLore {
    private static final String HEADER = "infinity:composite";
    private static final String ROW = HEADER + "/";
    private CompositeCardLore() {}

    public record SubItem(Component name, Identifier icon, boolean achieved) {}

    /** A disc's base label alone, for example, is identical for every song. */
    public static Component itemName(ItemStack stack) {
        Component name = stack.getHoverName();
        if (stack.has(DataComponents.CUSTOM_NAME)) return name;
        var playable = stack.get(DataComponents.JUKEBOX_PLAYABLE);
        if (playable != null && playable.song().isBound()) {
            return name.copy().append(" · ").append(playable.song().value().description());
        }
        // 26.3 maps banner patterns and templates to their specific names in deprecated.json.
        // Referencing the raw ".new" keys would show untranslated IDs at runtime.
        return name;
    }

    public static boolean isHeader(Component text) {
        return text != null && HEADER.equals(text.getStyle().getInsertion());
    }

    public static SubItem decode(Component line) {
        if (line == null) return null;
        String tag = line.getStyle().getInsertion();
        if (tag == null || !tag.startsWith(ROW) || tag.length() < ROW.length() + 2
                || tag.charAt(ROW.length() + 1) != '/') return null;
        char status = tag.charAt(ROW.length());
        if (status != '0' && status != '1') return null;
        String id = tag.substring(ROW.length() + 2);
        Identifier icon = id.isEmpty() ? null : Identifier.tryParse(id);
        return new SubItem(line, icon, status == '1');
    }

    public static List<MutableComponent> buildDetailComponents(List<SubItem> items) {
        if (items == null || items.isEmpty()) return List.of();
        List<MutableComponent> out = new ArrayList<>(items.size() + 1);
        out.add(Component.translatableWithFallback("infinity.bingo.targets", "Targets (%s)", items.size())
                .withStyle(s -> s.withColor(ChatFormatting.AQUA).withInsertion(HEADER)));
        for (SubItem item : items) {
            String tag = ROW + (item.achieved() ? "1/" : "0/") + (item.icon() == null ? "" : item.icon());
            ChatFormatting color = item.achieved() ? ChatFormatting.GREEN : ChatFormatting.GRAY;
            out.add(item.name().copy().withStyle(s -> s.withColor(color).withInsertion(tag)));
        }
        return out;
    }
}
