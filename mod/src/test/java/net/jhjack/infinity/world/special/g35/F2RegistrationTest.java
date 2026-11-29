package net.jhjack.infinity.world.special.g35;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.jhjack.infinity.world.special.g37.G37Dimension;
import net.jhjack.infinity.world.special.g37.G37Pillars;
import net.jhjack.infinity.world.special.g38.G38Dimension;
import net.jhjack.infinity.world.special.g39.G39Dimension;
import net.jhjack.infinity.world.special.lastpage.LastPageDimension;
import net.jhjack.infinity.world.special.lastpage.LastPageMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Registration and interface-behaviour tests for batch F2's five dimensions:
 * G35 rooms, G37 pillars, G38 decay, G39 zones and LastPage.
 *
 * <p>The terrain/decoration themselves are exercised on a real server (see
 * {@code BATCH-F2-REPORT.md}); these tests pin what the framework and {@code DimensionManager} rely
 * on: the id → instance mapping, the canonical names, and the spawn/platform/void flags each
 * dimension exposes.
 */
class F2RegistrationTest {

    @BeforeEach
    void reset() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @AfterEach
    void clear() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @Test
    @DisplayName("bootstrap registers the five F2 dimensions under their canonical names")
    void bootstrapRegistersAllFive() {
        SpecialDimensions.bootstrap();

        assertRegistered(SpecialDimensionIds.G35, "rooms", G35Dimension.instance());
        assertRegistered(SpecialDimensionIds.G37, "pillars", G37Dimension.instance());
        assertRegistered(SpecialDimensionIds.G38, "decay", G38Dimension.instance());
        assertRegistered(SpecialDimensionIds.G39, "zones", G39Dimension.instance());
        assertRegistered(SpecialDimensionIds.LAST_PAGE, "lastpage", LastPageDimension.instance());

        // The ids themselves are the ones the research table pins down.
        assertEquals(985130845, G35Dimension.instance().id());
        assertEquals(251137100, G37Dimension.instance().id());
        assertEquals(1537997313, G38Dimension.instance().id());
        assertEquals(1916276638, G39Dimension.instance().id());
        assertEquals(1791460938, LastPageDimension.instance().id());
    }

    @Test
    @DisplayName("G35 is the overworld-shaped rooms dimension with a brick pad at spawn")
    void g35Rooms() {
        G35Dimension rooms = G35Dimension.instance();
        assertEquals("rooms (985130845)", rooms.describe());
        assertFalse(rooms.usesGeneratedBiomes(),
                "the real overworld generator brings its own multi-noise biomes");
        assertFalse(rooms.holes(), "rooms is not the holes dimension");

        // Spawn: the centre of room (0,0), i.e. (32, ?, 32) with a platform under it. The platform
        // material (bricks) needs the block registry, so it is only asserted on the server.
        assertNotNull(rooms.spawn());
        assertEquals(32, rooms.spawn().getX());
        assertEquals(32, rooms.spawn().getZ());
        assertTrue(rooms.platformAtSpawn());
        assertEquals(G35Grid.roomCenter(0, 0).getX(), rooms.spawn().getX());
        assertOverridesDecorate(G35Dimension.class);
    }

    @Test
    @DisplayName("G37 is the overworld-shaped pillars dimension, spawning in chunk (0,0)'s centre")
    void g37Pillars() {
        G37Dimension pillars = G37Dimension.instance();
        assertEquals("pillars (251137100)", pillars.describe());
        assertFalse(pillars.usesGeneratedBiomes(),
                "the real overworld generator brings its own multi-noise biomes");
        assertFalse(pillars.holes());

        assertNotNull(pillars.spawn());
        assertEquals(8, pillars.spawn().getX(), "chunk (0,0) centre x");
        assertEquals(8, pillars.spawn().getZ(), "chunk (0,0) centre z");
        // A pad only when a pillar of the spawn chunk or its east/south neighbours can have cleared it.
        assertEquals(!G37Pillars.chunkCentreIsClear(0, 0), pillars.platformAtSpawn());
        assertOverridesDecorate(G37Dimension.class);
    }

    @Test
    @DisplayName("G38 and G39 are overworld-shaped with a SpawnFinder arrival")
    void g38AndG39() {
        for (SpecialDimension dimension : new SpecialDimension[] {
                G38Dimension.instance(), G39Dimension.instance()}) {
            assertFalse(dimension.usesGeneratedBiomes(), dimension.name());
            assertFalse(dimension.holes(), dimension.name());
            assertNull(dimension.spawn(), dimension.name() + " uses SpawnFinder");
            assertFalse(dimension.platformAtSpawn(), dimension.name());
            assertOverridesDecorate(dimension.getClass());
        }
        assertEquals("decay (1537997313)", G38Dimension.instance().describe());
        assertEquals("zones (1916276638)", G39Dimension.instance().describe());
    }

    @Test
    @DisplayName("LastPage is a void dimension arriving on the first grass block of the message")
    void lastPage() {
        LastPageDimension lastPage = LastPageDimension.instance();
        assertEquals("lastpage (1791460938)", lastPage.describe());
        assertFalse(lastPage.usesGeneratedBiomes(), "void world with a fixed the_void biome");
        assertFalse(lastPage.holes());

        assertNotNull(lastPage.spawn());
        assertEquals(LastPageMessage.spawnPoint(), lastPage.spawn());
        assertEquals(LastPageMessage.TEXT_Y + 1, lastPage.spawn().getY());
        assertFalse(lastPage.platformAtSpawn(), "the message itself is the floor");

        // 1.16 shape and the SpecialDimensionBase ambient light argument.
        assertEquals(0, LastPageDimension.MIN_Y);
        assertEquals(256, LastPageDimension.HEIGHT);
        assertEquals(1.0F, LastPageDimension.AMBIENT_LIGHT);
    }

    @Test
    @DisplayName("the registry keeps the first registration of an id (bootstrap is idempotent)")
    void firstWins() {
        assertTrue(SpecialDimensionRegistry.register(G35Dimension.instance()));
        assertFalse(SpecialDimensionRegistry.register(G35Dimension.instance()));
        assertSame(G35Dimension.instance(), SpecialDimensionRegistry.forId(SpecialDimensionIds.G35));

        SpecialDimensions.bootstrap();
        assertSame(G35Dimension.instance(), SpecialDimensions.forId(SpecialDimensionIds.G35));
    }

    private static void assertRegistered(int id, String name, SpecialDimension expected) {
        SpecialDimension dimension = SpecialDimensions.forId(id);
        assertNotNull(dimension, "id " + id + " is not registered");
        assertSame(expected, dimension, "id " + id + " must map to the batch's singleton");
        assertEquals(name, dimension.name());
        assertEquals(name + " (" + id + ")", dimension.describe());
        assertEquals(name, SpecialDimensionRegistry.name(id));
    }

    /** True when the class itself (not the {@code SpecialDimension} default) implements decorate(). */
    private static void assertOverridesDecorate(Class<?> dimensionClass) {
        for (java.lang.reflect.Method method : dimensionClass.getDeclaredMethods()) {
            if (method.getName().equals("decorate") && method.getParameterCount() == 2) {
                return;
            }
        }
        fail(dimensionClass.getName() + " does not override decorate(WorldGenLevel, ChunkAccess)");
    }
}
