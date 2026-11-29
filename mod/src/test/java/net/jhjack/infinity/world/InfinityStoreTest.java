package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for the M2b recency bookkeeping in {@link InfinityStore}.
 *
 * <p>{@code DimensionManager#restoreRecentLevels} builds its pre-build set from
 * {@link InfinityStore#recent(int)}, so the ordering, the clamping and the on-disk round trip are
 * the parts that decide whether a returning player finds their dimension at login.
 */
class InfinityStoreTest {

    @TempDir
    Path dir;

    private InfinityStore store() {
        return new InfinityStore(dir.resolve("infinity").resolve("dimensions.json"));
    }

    @Test
    void freshStoreHasNoRecentIds() {
        InfinityStore store = store();
        assertTrue(store.isEmpty());
        assertEquals(List.of(), store.visited());
        assertEquals(List.of(), store.recent(8));
        assertEquals(List.of(), store.recent(0));
        assertEquals(-1L, store.lastSeenOf(7));
        assertFalse(Files.exists(store.file()));
    }

    @Test
    void recentFollowsAccessOrderNewestFirst() {
        InfinityStore store = store();
        store.markVisitedAndSave(7);
        store.markVisitedAndSave(4242);
        store.markVisitedAndSave(100000);

        assertEquals(List.of(100000, 4242, 7), store.recent(8));
        assertEquals(List.of(100000), store.recent(1));

        // Re-visiting an old id must move it to the front, without removing it from "visited".
        store.markVisitedAndSave(7);
        assertEquals(List.of(7, 100000, 4242), store.recent(8));
        assertEquals(List.of(7, 4242, 100000), store.visited(), "visited keeps the first-visit order");
        assertEquals(4L, store.lastSeenOf(7));
    }

    @Test
    void recentClampsToAvailableIds() {
        InfinityStore store = store();
        store.markVisitedAndSave(7);
        store.markVisitedAndSave(4242);

        assertEquals(List.of(4242, 7), store.recent(99));
        assertEquals(List.of(4242, 7), store.recent(2));
        assertEquals(List.of(), store.recent(0));
        assertEquals(List.of(), store.recent(-3));
    }

    @Test
    void markVisitedDoesNotRefreshRecency() {
        // The boot-time pre-build uses markVisited (not markVisitedAndSave) on purpose: otherwise
        // every restart would rotate the recent set it just restored.
        InfinityStore store = store();
        store.markVisited(7);
        store.markVisited(4242);
        assertEquals(List.of(4242, 7), store.recent(8));

        store.markVisited(7);
        assertEquals(List.of(4242, 7), store.recent(8));
    }

    @Test
    void recencySurvivesSaveAndLoad() {
        InfinityStore writer = store();
        writer.markVisitedAndSave(7);
        writer.markVisitedAndSave(4242);
        writer.markVisitedAndSave(7);           // 7 is the most recent again
        writer.markVisitedAndSave(31);

        InfinityStore reader = store();
        reader.load();
        assertEquals(List.of(7, 4242, 31), reader.visited());
        assertEquals(List.of(31, 7, 4242), reader.recent(8));
        assertEquals(List.of(31, 7), reader.recent(2));
        assertEquals(List.of(31), reader.recent(1));
    }

    @Test
    void versionOneFileStillLoadsAndUsesVisitedOrder() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":1,\"visited\":[7,31,4242]}", StandardCharsets.UTF_8);

        InfinityStore store = store();
        store.load();

        assertEquals(List.of(7, 31, 4242), store.visited());
        assertEquals(List.of(4242, 31, 7), store.recent(8),
                "a legacy file has no recency data; the visit order is the best guess");
        assertEquals(List.of(4242), store.recent(1));
    }

    @Test
    void jsonCarriesBothArraysAndKeepsRecency() {
        InfinityStore store = store();
        store.markVisitedAndSave(7);
        store.markVisitedAndSave(4242);
        store.markVisitedAndSave(7);

        String json = store.toJson();
        // M39: the format version moved to 3 (it adds the "plans" array; v1/v2 still load).
        assertTrue(json.contains("\"version\":3"), json);
        assertTrue(json.contains("\"visited\":[7,4242]"), json);
        assertTrue(json.contains("\"lastSeen\":[4242,7]"), json);
        assertTrue(json.contains("\"plans\":["), json);
    }

    @Test
    void malformedEntriesAreIgnored() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file,
                "{\"version\":2,\"visited\":[7,\"oops\"],\"lastSeen\":[7,\"oops\"]}",
                StandardCharsets.UTF_8);

        InfinityStore store = store();
        store.load();

        assertEquals(List.of(7), store.visited());
        assertEquals(List.of(7), store.recent(8));
    }

    @Test
    void documentWithoutVisitedArrayIsEmpty() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":2}", StandardCharsets.UTF_8);

        InfinityStore store = store();
        store.load();

        assertTrue(store.isEmpty());
        assertEquals(List.of(), store.recent(8));
    }
}
