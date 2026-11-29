package net.jhjack.infinity.world.special;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.world.special.g14.G14Dimension;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the G-series framework: the 43-id table, the naming convention, the reflective bootstrap
 * and the first-wins registry.
 *
 * <p>These run without a Minecraft bootstrap on purpose: registration only creates plain objects, so
 * the framework can be validated in milliseconds. The server-level behaviour (G06's void world, G40's
 * holes) is covered by the in-game acceptance runs.
 */
class SpecialDimensionsTest {

    private static final ClassLoader LOADER = SpecialDimensions.class.getClassLoader();

    // ---------------------------------------------------------------------------------------
    // The 43-id table
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("IDS_TO_CLASSES covers all 43 ids with the fixed naming convention")
    void tableCoversAllFortyThreeIds() {
        assertEquals(43, SpecialDimensions.IDS_TO_CLASSES.size());
        assertEquals(43, SpecialDimensionIds.count());
        assertEquals(SpecialDimensionIds.namesTable().keySet(), SpecialDimensions.IDS_TO_CLASSES.keySet(),
                "the framework table and the id/name table must list exactly the same ids");
        assertEquals(43, SpecialDimensionIds.all().length);

        for (Map.Entry<Integer, String> entry : SpecialDimensions.IDS_TO_CLASSES.entrySet()) {
            String className = entry.getValue();
            assertTrue(className.matches(
                            "net\\.jhjack\\.infinity\\.world\\.special\\.(g\\d{2}\\.G\\d{2}Dimension"
                                    + "|lastpage\\.LastPageDimension)"),
                    "class name does not follow the convention: " + className + " (id " + entry.getKey() + ")");
            assertNotNull(SpecialDimensionIds.name(entry.getKey()),
                    "every table id must have a canonical name: " + entry.getKey());
        }

        // Spot checks: the class each convention-critical id must map to.
        assertEquals(SpecialDimensions.SPECIAL_PACKAGE + "g01.G01Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G01));
        assertEquals(SpecialDimensions.SPECIAL_PACKAGE + "g06.G06Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G06_SHAPES));
        assertEquals(SpecialDimensions.SPECIAL_PACKAGE + "g40.G40Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G40_HOLES));
        assertEquals(SpecialDimensions.SPECIAL_PACKAGE + "lastpage.LastPageDimension",
                SpecialDimensions.className(SpecialDimensionIds.LAST_PAGE));
        assertNull(SpecialDimensions.className(0));
    }

    @Test
    @DisplayName("G14's three ids point at the same class")
    void g14SharesOneClass() {
        String red = SpecialDimensions.className(SpecialDimensionIds.G14_RED);
        assertEquals(SpecialDimensions.SPECIAL_PACKAGE + "g14.G14Dimension", red);
        assertEquals(red, SpecialDimensions.className(SpecialDimensionIds.G14_GREEN));
        assertEquals(red, SpecialDimensions.className(SpecialDimensionIds.G14_BLUE));
        assertEquals("red", SpecialDimensionIds.name(SpecialDimensionIds.G14_RED));
        assertEquals("green", SpecialDimensionIds.name(SpecialDimensionIds.G14_GREEN));
        assertEquals("blue", SpecialDimensionIds.name(SpecialDimensionIds.G14_BLUE));
    }

    @Test
    @DisplayName("the ids match the research table (04-20w14-tables.json customs)")
    void idsMatchTheResearchTable() {
        assertEquals(741472677, SpecialDimensionIds.G01);
        assertEquals(236157810, SpecialDimensionIds.G02);
        assertEquals(1896587401, SpecialDimensionIds.G03);
        assertEquals(669175628, SpecialDimensionIds.G06_SHAPES);
        assertEquals(31674686, SpecialDimensionIds.G13);
        assertEquals(2114493792, SpecialDimensionIds.G14_RED);
        assertEquals(1143264807, SpecialDimensionIds.G14_GREEN);
        assertEquals(1049823113, SpecialDimensionIds.G14_BLUE);
        assertEquals(894945615, SpecialDimensionIds.G40_HOLES);
        assertEquals(1791460938, SpecialDimensionIds.LAST_PAGE);
        // Random dimension ids are not in the table.
        assertFalse(SpecialDimensionIds.isSpecial(0));
        assertFalse(SpecialDimensionIds.isSpecial(4242));
        assertFalse(SpecialDimensionIds.isSpecial(-1));
    }

    // ---------------------------------------------------------------------------------------
    // Bootstrap
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("bootstrap registers the three implemented dimensions and skips the rest")
    void bootstrapRegistersImplementedDimensions() {
        reset();
        assertFalse(SpecialDimensions.isBootstrapped());
        SpecialDimensions.bootstrap();
        assertTrue(SpecialDimensions.isBootstrapped());

        SpecialDimension g06 = SpecialDimensions.forId(SpecialDimensionIds.G06_SHAPES);
        assertNotNull(g06, "G06 must be registered");
        assertEquals("shapes", g06.name());
        assertEquals("shapes", SpecialDimensions.name(SpecialDimensionIds.G06_SHAPES));
        assertNotNull(g06.spawn(), "G06 has a fixed void spawn");
        assertTrue(g06.platformAtSpawn(), "G06 places a platform under its spawn");
        assertFalse(g06.usesGeneratedBiomes(), "G06 does not use the generated biome stream");

        SpecialDimension g40 = SpecialDimensions.forId(SpecialDimensionIds.G40_HOLES);
        assertNotNull(g40, "G40 must be registered");
        assertEquals("holes", g40.name());
        assertTrue(g40.holes(), "G40 is the holes dimension");
        assertNull(g40.spawn(), "G40 uses SpawnFinder");
        // Since the overworld-terrain pass G40 is a real NormalDimension: the vanilla multi-noise
        // generator brings its own biome source, so the id registers no _generated biomes. Its holes
        // are carved from the SpecialDimension#decorate hook (see G40DimensionTest).
        assertFalse(g40.usesGeneratedBiomes(), "G40 uses the real overworld generator's own biomes");

        // The three G14 colours all resolve, through one class.
        assertEquals("red", SpecialDimensions.name(SpecialDimensionIds.G14_RED));
        assertEquals("green", SpecialDimensions.name(SpecialDimensionIds.G14_GREEN));
        assertEquals("blue", SpecialDimensions.name(SpecialDimensionIds.G14_BLUE));
        assertEquals(SpecialDimensions.forId(SpecialDimensionIds.G14_RED).getClass(),
                SpecialDimensions.forId(SpecialDimensionIds.G14_GREEN).getClass());

        // Implemented so far: G06 + G40 + three colours. Later G batches register more, so the
        // assertions must not pin the exact count (they would make every batch look like a
        // regression before the merge).
        assertTrue(SpecialDimensionRegistry.size() >= 5, "at least G06/G40/G14");
        assertEquals(SpecialDimensionRegistry.size(), SpecialDimensions.all().size(),
                "registry and list must agree");

        // G01 may or may not have landed yet depending on which G batch is being merged. The
        // contract that must always hold is: the static table knows every id, and isSpecial/forId
        // agree with each other (both true once the class is written, both false before).
        assertTrue(SpecialDimensions.isKnown(SpecialDimensionIds.G01));
        assertTrue(SpecialDimensionIds.isSpecial(SpecialDimensionIds.G01));
        assertEquals(SpecialDimensions.isSpecial(SpecialDimensionIds.G01),
                SpecialDimensions.forId(SpecialDimensionIds.G01) != null,
                "isSpecial and forId must agree for G01");
        assertEquals("checkerboard", SpecialDimensions.name(SpecialDimensionIds.G01));

        // Non-special ids are unknown and unnamed.
        assertFalse(SpecialDimensions.isKnown(0));
        assertFalse(SpecialDimensions.isSpecial(0));
        assertNull(SpecialDimensions.forId(0));
        assertNull(SpecialDimensions.name(0));
        assertNull(SpecialDimensionIds.describe(0));
    }

    @Test
    @DisplayName("bootstrap is idempotent")
    void bootstrapIsIdempotent() {
        reset();
        SpecialDimensions.bootstrap();
        int size = SpecialDimensionRegistry.size();
        SpecialDimensions.bootstrap();
        assertEquals(size, SpecialDimensionRegistry.size(), "second bootstrap must not register again");
    }

    @Test
    @DisplayName("a missing class is skipped without throwing")
    void missingClassIsSkipped() {
        reset();
        int before = SpecialDimensionRegistry.size();
        // g99 is deliberately not one of the 43 ids: using a real id here would make the test fail
        // as soon as the corresponding batch lands (each G batch registers its own class).
        assertFalse(SpecialDimensions.bootstrapClass(
                        "net.jhjack.infinity.world.special.g99.G99Dimension", LOADER),
                "an id outside the table must be skipped");
        assertFalse(SpecialDimensions.bootstrapClass(
                        "net.example.DoesNotExist", LOADER),
                "a class that cannot even be named must be skipped");
        assertEquals(before, SpecialDimensionRegistry.size(), "skips must not register anything");
    }

    @Test
    @DisplayName("a class with a throwing or missing register() is reported, not propagated")
    void brokenClassIsReportedNotThrown() {
        reset();
        assertFalse(SpecialDimensions.bootstrapClass(ThrowingRegister.class.getName(), LOADER),
                "a throwing register() must be reported, not propagated");
        assertFalse(SpecialDimensions.bootstrapClass(NoRegisterMethod.class.getName(), LOADER),
                "a class without register() must be reported");
        // A working class still registers afterwards.
        assertTrue(SpecialDimensions.bootstrapClass(WorkingRegister.class.getName(), LOADER));
        assertNotNull(SpecialDimensionRegistry.forId(WorkingRegister.ID));
    }

    // ---------------------------------------------------------------------------------------
    // Registry semantics
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("duplicate registration keeps the first")
    void duplicateRegistrationKeepsTheFirst() {
        reset();
        FakeDimension first = new FakeDimension(SpecialDimensionIds.G01, "first");
        FakeDimension second = new FakeDimension(SpecialDimensionIds.G01, "second");
        assertTrue(SpecialDimensionRegistry.register(first));
        assertFalse(SpecialDimensionRegistry.register(second));
        assertSame(first, SpecialDimensionRegistry.forId(SpecialDimensionIds.G01));
        assertEquals("first", SpecialDimensionRegistry.name(SpecialDimensionIds.G01));
        assertEquals(1, SpecialDimensionRegistry.size());
    }

    @Test
    @DisplayName("ids outside the 43 are refused (typo protection)")
    void nonSpecialIdIsRefused() {
        reset();
        assertFalse(SpecialDimensionRegistry.register(new FakeDimension(4242, "not-special")));
        assertNull(SpecialDimensionRegistry.forId(4242));
        assertEquals(0, SpecialDimensionRegistry.size());
    }

    @Test
    @DisplayName("null registration is a programming error")
    void nullRegistrationIsRejected() {
        assertThrows(NullPointerException.class, () -> SpecialDimensionRegistry.register(null));
    }

    @Test
    @DisplayName("name/describe fall back to the static table for unimplemented ids")
    void nameFallsBackToTheTable() {
        reset();
        assertEquals("checkerboard", SpecialDimensionRegistry.name(SpecialDimensionIds.G01));
        assertEquals("shapes", SpecialDimensionRegistry.name(SpecialDimensionIds.G06_SHAPES));
        assertEquals("lastpage", SpecialDimensionRegistry.name(SpecialDimensionIds.LAST_PAGE));
        assertNull(SpecialDimensionRegistry.name(0));
        assertEquals("special=holes", SpecialDimensionIds.describe(SpecialDimensionIds.G40_HOLES));
    }

    @Test
    @DisplayName("the default interface methods are the generic behaviour")
    void defaultMethodsAreGeneric() {
        FakeDimension fake = new FakeDimension(SpecialDimensionIds.G01, "checkerboard");
        assertNull(fake.spawn());
        assertFalse(fake.platformAtSpawn());
        assertFalse(fake.holes());
        assertTrue(fake.usesGeneratedBiomes());
        assertEquals("checkerboard (741472677)", fake.describe());
    }

    @Test
    @DisplayName("G14 exposes the three channel filters")
    void g14TintsAreTheChannels() {
        assertArrayEquals(new float[] {1.0F, 0.0F, 0.0F}, G14Dimension.RED.tint(), 0.0F);
        assertArrayEquals(new float[] {0.0F, 1.0F, 0.0F}, G14Dimension.GREEN.tint(), 0.0F);
        assertArrayEquals(new float[] {0.0F, 0.0F, 1.0F}, G14Dimension.BLUE.tint(), 0.0F);
        assertSame(G14Dimension.RED, G14Dimension.forId(SpecialDimensionIds.G14_RED));
        assertSame(G14Dimension.GREEN, G14Dimension.forId(SpecialDimensionIds.G14_GREEN));
        assertSame(G14Dimension.BLUE, G14Dimension.forId(SpecialDimensionIds.G14_BLUE));
        assertNull(G14Dimension.forId(SpecialDimensionIds.G01));
        assertEquals("red", G14Dimension.RED.name());
        assertEquals(SpecialDimensionIds.G14_BLUE, G14Dimension.BLUE.id());
    }

    @Test
    @DisplayName("all() keeps the registration order for diagnostics")
    void allPreservesRegistrationOrder() {
        reset();
        SpecialDimensions.bootstrap();
        Set<String> names = new LinkedHashSet<>();
        for (SpecialDimension dimension : SpecialDimensions.all()) {
            names.add(dimension.name());
        }
        assertTrue(names.containsAll(Set.of("shapes", "holes", "red", "green", "blue")),
                "G06/G40/G14 must keep registering before/alongside later batches: " + names);
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static void reset() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    /** Minimal implementation: only the two abstract members. */
    static class FakeDimension implements SpecialDimension {
        private final int id;
        private final String name;

        FakeDimension(int id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public int id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }
    }

    /** A class reachable by reflection, used for the bootstrap success path. */
    public static final class WorkingRegister {
        static final int ID = SpecialDimensionIds.G02;

        public static void register() {
            SpecialDimensionRegistry.register(new FakeDimension(ID, "working"));
        }
    }

    /** A class whose register() throws: bootstrapClass must log and return false. */
    public static final class ThrowingRegister {
        public static void register() {
            throw new IllegalStateException("boom");
        }
    }

    /** A class without register(): bootstrapClass must log and return false. */
    public static final class NoRegisterMethod {
        private NoRegisterMethod() {}
    }
}
