package net.jhjack.infinity.world.special.g03;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The {@code fleet_orders} book contents, ported from {@code AddBookContents.ContentProvider.ORDERS}.
 *
 * <p>{@code AddBookContents#run} writes the book as
 * {@code pages = [verb[nextInt(12)] + " " + OBFUSCATED + object[nextInt(14)]]},
 * {@code author = OBFUSCATED + "Deepest Lore"}, {@code title = "Orders"} — those three strings are
 * what this test pins down, not the item (which needs the game registries).
 */
class FleetOrdersTest {

    @Test
    @DisplayName("the ORDERS tables are 12 verbs and 14 objects, in source order")
    void tables() {
        assertEquals(12, FleetOrders.VERBS.size());
        assertEquals(14, FleetOrders.OBJECTS.size());
        assertEquals("capture", FleetOrders.VERBS.get(0));
        assertEquals("deliver", FleetOrders.VERBS.get(11));
        assertEquals("cheese", FleetOrders.OBJECTS.get(0));
        assertEquals("quasi-connectivity", FleetOrders.OBJECTS.get(13));
        assertEquals("destroy", FleetOrders.VERBS.get(1));
        assertEquals("minecraft 3d: lost floppies".toUpperCase(),
                FleetOrders.OBJECTS.get(7).toUpperCase());
        // No duplicates: the original indexes the arrays directly.
        assertEquals(12, new HashSet<>(FleetOrders.VERBS).size());
        assertEquals(14, new HashSet<>(FleetOrders.OBJECTS).size());
    }

    @Test
    @DisplayName("title Orders, author §kDeepest Lore, obfuscated object")
    void titleAndAuthor() {
        assertEquals("Orders", FleetOrders.TITLE);
        assertEquals("\u00a7kDeepest Lore", FleetOrders.AUTHOR);
        assertEquals("\u00a7k", FleetOrders.OBFUSCATED);
        assertEquals("capture \u00a7kcheese", FleetOrders.page(0, 0));
        assertEquals("deliver \u00a7kquasi-connectivity", FleetOrders.page(11, 13));
        assertEquals("cut \u00a7kmy canoe", FleetOrders.page(2, 6));
    }

    @Test
    @DisplayName("the RNG draws the verb first, then the object")
    void drawOrder() {
        RandomSource random = RandomSource.create(1234L);
        RandomSource expected = RandomSource.create(1234L);
        int verb = expected.nextInt(FleetOrders.VERBS.size());
        int object = expected.nextInt(FleetOrders.OBJECTS.size());
        assertEquals(FleetOrders.VERBS.get(verb) + " " + FleetOrders.OBFUSCATED
                + FleetOrders.OBJECTS.get(object), FleetOrders.page(random));
    }

    @Test
    @DisplayName("a seeded page is deterministic and always '<verb> §k<object>'")
    void pagesAreWellFormed() {
        Set<String> pages = new HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            String page = FleetOrders.page(RandomSource.create(seed));
            assertEquals(page, FleetOrders.page(RandomSource.create(seed)));
            String[] parts = page.split(" ", 2);
            assertTrue(FleetOrders.VERBS.contains(parts[0]), "verb of " + page);
            assertTrue(parts[1].startsWith(FleetOrders.OBFUSCATED), "object of " + page);
            assertTrue(FleetOrders.OBJECTS.contains(parts[1].substring(2)), "object of " + page);
            pages.add(page);
        }
        assertTrue(pages.size() > 20, "the page space must actually vary: " + pages.size());
        assertNotEquals(FleetOrders.page(RandomSource.create(0L)),
                FleetOrders.page(RandomSource.create(7L)));
    }

    @Test
    @DisplayName("every verb and every object can be drawn")
    void everyEntryIsReachable() {
        Set<String> verbs = new HashSet<>();
        Set<String> objects = new HashSet<>();
        for (long seed = 0; seed < 5000; seed++) {
            String page = FleetOrders.page(RandomSource.create(seed));
            String[] parts = page.split(" ", 2);
            verbs.add(parts[0]);
            objects.add(parts[1].substring(2));
        }
        assertEquals(new HashSet<>(FleetOrders.VERBS), verbs);
        assertEquals(new HashSet<>(FleetOrders.OBJECTS), objects);
    }

    @Test
    @DisplayName("the component is one resolved page and the constant title/author")
    void component() {
        var content = FleetOrders.content("capture \u00a7kcheese");
        assertEquals(FleetOrders.TITLE, content.title().get(false));
        assertEquals(FleetOrders.AUTHOR, content.author());
        assertEquals(1, content.pages().size());
        assertEquals("capture \u00a7kcheese", content.pages().get(0).get(false).getString());
        assertTrue(content.resolved());
        assertFalse(content.pages().isEmpty());
    }
}
