package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.InfinityStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * M40: the persisted {@link ResolvedPlan#noodleRandomSurface()} field of {@link InfinityStore} v3.
 *
 * <p>The compatibility rule is the important part: a {@code dimensions.json} written before M40 has
 * no {@code noodleSurface} field for any plan, and it must parse as {@code false} (the noodle
 * pack's fixed overworld material rule) so an already generated noodle dimension keeps its
 * grass/stone surface. A M40+ file writes the recorded value and round-trips it field for field.
 */
class NoodleSurfaceStoreTest {

    @TempDir
    Path dir;

    private InfinityStore store() {
        return new InfinityStore(dir.resolve("infinity").resolve("dimensions.json"));
    }

    @Test
    @DisplayName("a pre-M40 v3 plan (no noodleSurface field) loads as false, i.e. the old overworld look")
    void preM40PlanParsesAsFalse() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        // The M39-era JSON for a visited noodle dimension: no "noodleSurface" key anywhere.
        Files.writeString(file, "{\"version\":3,\"visited\":[89],\"lastSeen\":[89],"
                + "\"plans\":[{\"id\":89,\"v\":1,\"gen\":0,\"noodle\":true,\"minY\":-64,"
                + "\"height\":384,\"modern\":[],\"modernBiomes\":[]}]}", StandardCharsets.UTF_8);

        InfinityStore store = store();
        store.load();
        assertEquals(3, store.loadedVersion());
        assertFalse(store.legacyFile(), "a v3 file never triggers the pre-M39 migration");
        ResolvedPlan plan = store.planOf(89);
        assertNotNull(plan);
        assertTrue(plan.noodle(), "the parsed plan must still be the noodle kind");
        assertFalse(plan.noodleRandomSurface(),
                "a plan written before M40 must keep the pack's overworld material rule");
        assertEquals("overworld", RandomWorldPlan.noodleSurfaceMode(plan));
    }

    @Test
    @DisplayName("a M40 plan round-trips noodleSurface=true and the JSON carries it explicitly")
    void newPlanRoundTripsTheField() {
        ResolvedPlan randomSurface = new ResolvedPlan(1, DimensionSpec.GENERATOR_SURFACE, true,
                false, false, false, false, false, false, false, true, 128, -64, 384, 384, -1,
                true, 1024, 32, true, true, List.of(), List.of(), true);
        InfinityStore writer = store();
        assertTrue(writer.recordPlan(89, randomSurface));
        writer.save();
        String json = writer.toJson();
        assertTrue(json.contains("\"noodleSurface\":true"), json);
        assertEquals(3, InfinityStore.FORMAT_VERSION);

        InfinityStore reader = store();
        reader.load();
        assertEquals(randomSurface, reader.planOf(89), "plan must round-trip field for field");
        assertTrue(reader.planOf(89).noodleRandomSurface());
        assertEquals("random", RandomWorldPlan.noodleSurfaceMode(reader.planOf(89)));
    }

    @Test
    @DisplayName("the historical 23-arg plan is written as noodleSurface=false and reads back false")
    void historicalPlanSerialisesAsFalse() {
        // The 23-argument compatibility constructor is what a pre-M40-shaped plan looks like; the
        // store must write the explicit false instead of omitting the field (so a downgrade
        // cannot misinterpret it, and the file stays self-describing).
        ResolvedPlan oldLook = new ResolvedPlan(1, DimensionSpec.GENERATOR_SURFACE, true, false,
                false, false, false, false, false, false, true, 128, -64, 384, 384, -1, true, 1024,
                32, true, true, List.of(), List.of());
        assertFalse(oldLook.noodleRandomSurface());
        InfinityStore writer = store();
        assertTrue(writer.recordPlan(89, oldLook));
        writer.save();
        assertTrue(writer.toJson().contains("\"noodleSurface\":false"), writer.toJson());

        InfinityStore reader = store();
        reader.load();
        assertEquals(oldLook, reader.planOf(89));
        assertFalse(reader.planOf(89).noodleRandomSurface());
        assertEquals("overworld", RandomWorldPlan.noodleSurfaceMode(reader.planOf(89)));
    }

    @Test
    @DisplayName("a hand-trimmed plan missing every M40 key still parses (identity defaults)")
    void trimmedPlanEntryToleratesTheMissingField() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":3,\"visited\":[7],\"lastSeen\":[7],"
                + "\"plans\":[{\"id\":7}]}", StandardCharsets.UTF_8);
        InfinityStore store = store();
        store.load();
        ResolvedPlan plan = store.planOf(7);
        assertNotNull(plan, "an id-only plan entry keeps the identity defaults");
        assertFalse(plan.noodleRandomSurface());
    }
}
