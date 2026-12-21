package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class JeiRecipeSyncTest {
    private record Entry(String id, int generation) {}
    private static final Entry BOOK = new Entry("dynamic_silk_touch_book", 2);
    private static final Entry BOTTLE = new Entry("dynamic_experience_bottle", 2);
    private static final Entry OTHER = new Entry("other:dynamic_silk_touch_book", 1);
    private static final Entry STATIC = new Entry("infinity_bingo:poisonous_potato", 1);

    @Test void appendsBothFallbackRecipesWithoutMutatingTheSource() {
        var original = List.of(OTHER, STATIC);
        var result = JeiRecipeSync.replacePair(original, BOOK, BOTTLE, Entry::id);
        assertEquals(List.of(OTHER, STATIC, BOOK, BOTTLE), result);
        assertEquals(List.of(OTHER, STATIC), original);
    }

    @Test void stalePersistedHoldersAreReplacedAndRepeatedSyncIsIdempotent() {
        var original = List.of(new Entry(BOOK.id, 1), OTHER, new Entry(BOTTLE.id, 0), STATIC, new Entry(BOOK.id, 0));
        var result = JeiRecipeSync.replacePair(original, BOOK, BOTTLE, Entry::id);
        assertEquals(List.of(OTHER, STATIC, BOOK, BOTTLE), result);
        assertEquals(result, JeiRecipeSync.replacePair(result, BOOK, BOTTLE, Entry::id));
    }
}
