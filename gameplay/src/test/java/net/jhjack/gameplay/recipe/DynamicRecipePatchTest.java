package net.jhjack.gameplay.recipe;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.recipe.DynamicRecipePatch.Index;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DynamicRecipePatchTest {
    private record Entry(String name) {}

    private final Entry book = new Entry("book");
    private final Entry bottle = new Entry("bottle");
    private final Entry vanilla = new Entry("vanilla");
    private final Entry otherMod = new Entry("other");
    private final Index<String, Entry> live = new Index<>(List.of(vanilla, book, otherMod, bottle), Map.of(
            "book", List.of(book), "bottle", List.of(bottle), "other", List.of(vanilla, otherMod)));

    @Test void bothDirectionsKeepTheirSlotsAcrossRoundsWithoutChangingOtherRecipes() {
        var current = live;
        for (int i = 0; i < 30; i++) {
            var next = current.copy();
            Entry newBook = new Entry("book " + i);
            Entry newBottle = new Entry("bottle " + i);
            next.replace("book", 1, current.all().get(1), newBook);
            next.replace("bottle", 3, current.all().get(3), newBottle);
            assertEquals(4, next.all().size());
            assertSame(newBook, next.all().get(1));
            assertSame(newBook, next.byKey().get("book").getFirst());
            assertSame(newBottle, next.all().get(3));
            assertSame(newBottle, next.byKey().get("bottle").getFirst());
            assertSame(vanilla, next.all().get(0));
            assertSame(otherMod, next.all().get(2));
            assertSame(live.byKey().get("other"), next.byKey().get("other"));
            current = next;
        }
        assertSame(book, live.all().get(1));
        assertSame(bottle, live.byKey().get("bottle").getFirst());
    }

    @Test void badSecondRecipeLeavesOriginalPairIntact() {
        var staged = live.copy();
        staged.replace("book", 1, book, new Entry("updated"));
        assertThrows(IllegalStateException.class, () -> staged.replace("bottle", 1, bottle, new Entry("bad")));
        assertSame(book, live.all().get(1));
        assertSame(book, live.byKey().get("book").getFirst());
        assertSame(bottle, live.all().get(3));
        assertSame(bottle, live.byKey().get("bottle").getFirst());
    }

    @Test void ambiguousMissingOutOfRangeAndStaleDisplaysAreRejected() {
        var next = live.copy();
        var entry = new Entry("new");
        assertThrows(IllegalStateException.class, () -> next.replace("other", 0, vanilla, entry));
        assertThrows(IllegalStateException.class, () -> next.replace("missing", 1, book, entry));
        assertThrows(IllegalStateException.class, () -> next.replace("book", -1, book, entry));
        assertThrows(IllegalStateException.class, () -> next.replace("book", 4, book, entry));
        assertThrows(IllegalStateException.class, () -> next.replace("book", 1, new Entry("book"), entry));
        assertEquals(live, next);
    }
}
