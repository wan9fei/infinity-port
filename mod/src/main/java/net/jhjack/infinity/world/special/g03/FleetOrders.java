package net.jhjack.infinity.world.special.g03;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

/**
 * The {@code fleet_orders} written book of 20w14inf's fleet ({@code G03}).
 *
 * <h2>Original</h2>
 * The ship chests get the loot table {@code minecraft:chests/fleet_orders}, a single-pool table with
 * one {@code written_book} whose contents come from {@code AddBookContents} with the {@code ORDERS}
 * provider:
 *
 * <pre>
 * pages  = [ "&lt;verb&gt; §k&lt;object&gt;" ]
 * author = "§kDeepest Lore"           (ChatFormatting.OBFUSCATED + "Deepest Lore")
 * title  = "Orders"
 * </pre>
 *
 * <p>{@code verb} is one of 12 entries and {@code object} one of 14, both picked with
 * {@code Random#nextInt}. 26.3 has no custom loot function, so the port writes the finished book into
 * the chest's block entity instead of setting a loot table — the resulting item is identical.
 */
public final class FleetOrders {

    /** {@code compoundtag.putString("title", "Orders")}. */
    public static final String TITLE = "Orders";
    /** {@code ChatFormatting.OBFUSCATED + "Deepest Lore"}. */
    public static final String AUTHOR = "\u00a7kDeepest Lore";
    /** {@code ChatFormatting.OBFUSCATED}, the prefix of the object of the order. */
    public static final String OBFUSCATED = "\u00a7k";

    /** {@code AddBookContents.ContentProvider.ORDERS#verb}, in source order. */
    public static final List<String> VERBS = List.of(
            "capture", "destroy", "cut", "find", "obliterate", "discover",
            "observe", "reinforce", "build", "deploy", "restore", "deliver");

    /** {@code AddBookContents.ContentProvider.ORDERS#object}, in source order. */
    public static final List<String> OBJECTS = List.of(
            "cheese",
            "footprints",
            "bananas",
            "toeshoes",
            "mah brewskis",
            "bicycle build for two",
            "my canoe",
            "Minecraft 3D: Lost Floppies",
            "content",
            "those pesky modders",
            "license-free mappings",
            "those VHS",
            "pre-mixed coctails",
            "quasi-connectivity");

    private FleetOrders() {}

    /** One page: {@code verb + " " + "§k" + object}. */
    public static String page(int verb, int object) {
        return VERBS.get(verb) + " " + OBFUSCATED + OBJECTS.get(object);
    }

    /**
     * {@code AddBookContents.ORDERS.apply}: {@code verb[nextInt(12)] + " §k" + object[nextInt(14)]}.
     *
     * <p>Draw order matters: the verb is drawn first, then the object.
     */
    public static String page(RandomSource random) {
        return page(random.nextInt(VERBS.size()), random.nextInt(OBJECTS.size()));
    }

    /** The single page of a book, as the 26.3 {@code written_book_content} component expects it. */
    public static List<Filterable<Component>> pages(String page) {
        List<Filterable<Component>> pages = new ArrayList<>(1);
        pages.add(Filterable.passThrough(Component.literal(page)));
        return List.copyOf(pages);
    }

    /** The component of one book: resolved, generation 0, single page. */
    public static WrittenBookContent content(String page) {
        return new WrittenBookContent(Filterable.passThrough(TITLE), AUTHOR, 0, pages(page), true);
    }

    /** The finished {@code minecraft:written_book} item stack. */
    public static ItemStack book(String page) {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, content(page));
        return stack;
    }

    /** The finished book for one random order (verb then object, exactly like the original). */
    public static ItemStack book(RandomSource random) {
        return book(page(random));
    }
}
