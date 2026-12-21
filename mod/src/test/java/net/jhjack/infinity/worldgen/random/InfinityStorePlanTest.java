package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.InfinityStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * M39 {@link InfinityStore} v3: the persisted {@link ResolvedPlan} layer.
 *
 * <p>Covers the three compatibility rules of the report §4.2.4: a v3 file round-trips every plan; a
 * v1/v2 file still loads (and is marked as a legacy file, so the dimension manager can migrate its
 * visited ids with the pre-M39 defaults); a damaged plan entry is dropped without losing the
 * visited set. Also pins {@code recordPlan}'s CAS semantics: the first recorded plan wins, a config
 * change can never silently overwrite it.
 */
class InfinityStorePlanTest {

    /**
     * The legacy resolver reaches {@code ModernFeatures}/{@code Blocks}, so the vanilla registries
     * have to be bootstrapped for a standalone run of this class too (the full suite happens to
     * bootstrap through other tests first; running this class alone would otherwise fail with a
     * {@code SoundEvents} static-init error).
     */
    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @TempDir
    Path dir;

    private InfinityStore store() {
        return new InfinityStore(dir.resolve("infinity").resolve("dimensions.json"));
    }

    private static ResolvedPlan planFor(int id) {
        return ResolvedPlanResolver.legacy(DimensionSpec.from(id));
    }

    @Test
    void optionalTerrainSurvivesSavingAndRestoringThePlan() throws Exception {
        var writer = store();
        var inverted = planFor(97).withTerrain(SampleDimensions.INVERTED, -64, 384);
        var giant = planFor(4242).withTerrain(SampleDimensions.MEGASTRUCTURE, -64, 384);
        assertTrue(writer.recordPlan(97, inverted));
        assertTrue(writer.recordPlan(4242, giant));
        var random = planFor(8501).withTerrain(SampleDimensions.MEGASTRUCTURE, -64, 1024, true);
        assertTrue(writer.recordPlan(8501, random));
        writer.save();
        var reader = store();
        reader.load();
        assertEquals(inverted, reader.planOf(97));
        assertEquals(giant, reader.planOf(4242));
        assertTrue(reader.planOf(4242).megastructure());
        assertFalse(reader.planOf(4242).randomizedDistricts());
        assertEquals(random, reader.planOf(8501));
        assertTrue(reader.planOf(8501).randomizedDistricts());
        assertTrue(random.withContentSwitches(false, false).withDropToMinY(true).randomizedDistricts());
        assertTrue(reader.planOf(97).inverted());
    }

    @Test
    void plansRoundTripThroughTheV3File() throws Exception {
        InfinityStore writer = store();
        writer.markVisitedAndSave(7);
        writer.markVisitedAndSave(4242);
        ResolvedPlan first = planFor(7);
        ResolvedPlan second = planFor(4242);
        assertTrue(writer.recordPlan(7, first));
        assertTrue(writer.recordPlan(4242, second));
        writer.save();

        String json = writer.toJson();
        assertEquals(3, InfinityStore.FORMAT_VERSION);
        assertTrue(json.contains("\"version\":3"), json);
        assertTrue(json.contains("\"plans\":["), json);
        assertTrue(json.contains("\"id\":7"), json);

        InfinityStore reader = store();
        reader.load();
        assertEquals(3, reader.loadedVersion());
        assertFalse(reader.legacyFile(), "a v3 file must not trigger the pre-M39 migration");
        assertEquals(first, reader.planOf(7), "plan 7 must round-trip field for field");
        assertEquals(second, reader.planOf(4242));
        assertTrue(reader.hasPlan(7));
        assertFalse(reader.hasPlan(99));
        assertNull(reader.planOf(99));
        assertEquals(2, reader.plans().size());
        // The visited/recency layer is untouched by the plan array.
        assertEquals(List.of(7, 4242), reader.visited());
        assertEquals(List.of(4242, 7), reader.recent(8));
    }

    @Test
    void versionTwoFileLoadsAndIsMarkedForMigration() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":2,\"visited\":[7,31,4242],"
                + "\"lastSeen\":[31,7,4242]}", StandardCharsets.UTF_8);

        InfinityStore store = store();
        store.load();
        assertEquals(2, store.loadedVersion());
        assertTrue(store.legacyFile(), "a v2 file has no plans: visited ids need legacy migration");
        assertEquals(List.of(7, 31, 4242), store.visited());
        assertTrue(store.plans().isEmpty(), "a v2 file cannot contain plans");
    }

    @Test
    void versionOneFileLoadsAndIsMarkedForMigration() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":1,\"visited\":[7,31,4242]}",
                StandardCharsets.UTF_8);
        InfinityStore store = store();
        store.load();
        assertEquals(1, store.loadedVersion());
        assertTrue(store.legacyFile());
        assertEquals(List.of(4242, 31, 7), store.recent(8));
    }

    @Test
    void aDamagedPlanEntryIsDroppedWithoutLosingTheVisitedSet() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"version\":3,\"visited\":[7,31],\"lastSeen\":[31,7],"
                + "\"plans\":[{\"id\":7,\"v\":1,\"gen\":1},{\"broken\":true},{\"id\":31}]}",
                StandardCharsets.UTF_8);
        InfinityStore store = store();
        store.load();
        assertEquals(List.of(7, 31), store.visited());
        ResolvedPlan plan = store.planOf(7);
        assertNotNull(plan, "the well-formed entry must still load");
        assertEquals(1, plan.generatorType());
        // Entry 31 has no parsable payload but a valid id; it is accepted with identity defaults.
        assertNotNull(store.planOf(31));
        // The invalid entry is dropped, not fatal.
        assertTrue(store.plans().size() <= 2);
    }

    @Test
    void recordPlanNeverOverwritesAnExistingPlan() {
        InfinityStore store = store();
        ResolvedPlan first = planFor(7);
        ResolvedPlan second = planFor(4242);
        assertTrue(store.recordPlan(7, first));
        assertFalse(store.recordPlan(7, second), "a second plan for the same id must be refused");
        assertEquals(first, store.planOf(7), "the first recorded plan is the authority");
        // The explicit escape hatch (plan.forceRerollExisting) replaces it.
        store.forceRecordPlan(7, second);
        assertEquals(second, store.planOf(7));
    }

    @Test
    void savingPreservesPlansEvenWithoutANewVisit() {
        InfinityStore store = store();
        ResolvedPlan plan = planFor(31);
        store.recordPlan(31, plan);
        store.save();
        InfinityStore reader = store();
        reader.load();
        assertEquals(plan, reader.planOf(31));
    }

    @Test
    void aStoreWithoutAFileHasNoPlansAndIsNotLegacy() {
        InfinityStore store = store();
        store.load();
        assertEquals(0, store.loadedVersion());
        assertFalse(store.legacyFile(), "a fresh world must resolve new ids with the current config");
        assertTrue(store.plans().isEmpty());
        assertFalse(store.hasPlan(7));
    }

    // ---------------------------------------------------------------------------------------
    // M40: the packed-void fields of a plan (FORMAT_VERSION stays 3)
    // ---------------------------------------------------------------------------------------

    /** A plan with the two M40 packed fields set, built through the full record constructor. */
    private static ResolvedPlan packedPlan() {
        ResolvedPlan base = planFor(7);
        return new ResolvedPlan(base.planVersion(), DimensionSpec.GENERATOR_SURFACE, false, false,
                true, false, false, base.lush(), base.singleBiome(), false, true, 128,
                base.minY(), base.height(), base.logicalHeight(), -1, base.dropToMinY(),
                base.biomeSizeBlocks(), base.featureCount(), false, false,
                base.modernFeatures(), base.modernBiomes(), false, true, "trial_chambers");
    }

    @Test
    void packedFieldsRoundTripThroughTheV3File() {
        ResolvedPlan packed = packedPlan();
        InfinityStore writer = store();
        assertTrue(writer.recordPlan(7, packed));
        writer.save();
        String json = writer.toJson();
        assertTrue(json.contains("\"packed\":true"), json);
        assertTrue(json.contains("\"packedStructure\":\"trial_chambers\""), json);
        assertTrue(json.contains("\"version\":3"), json);
        assertEquals(3, InfinityStore.FORMAT_VERSION, "FORMAT_VERSION must stay 3 (M40 is additive)");

        InfinityStore reader = store();
        reader.load();
        assertEquals(3, reader.loadedVersion());
        assertEquals(packed, reader.planOf(7), "the packed plan must round-trip field for field");
    }

    @Test
    void v3FileWithoutPackedFieldsLoadsAsUnpacked() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        // An M39-era entry: no "packed"/"packedStructure" key.
        Files.writeString(file, "{\"version\":3,\"visited\":[7],\"lastSeen\":[7],"
                + "\"plans\":[{\"id\":7,\"v\":1,\"gen\":0,\"noodleSurface\":true}]}",
                StandardCharsets.UTF_8);
        InfinityStore store = store();
        store.load();
        ResolvedPlan plan = store.planOf(7);
        assertNotNull(plan);
        assertFalse(plan.packedVoid(), "an old plan must never load as packed");
        assertEquals("", plan.packedStructureId());
        assertTrue(plan.noodleRandomSurface(), "the M40 noodle field is unaffected");
    }

    @Test
    void packedStructureIdWithUnknownTokenFallsBack() throws Exception {
        Path file = store().file();
        Files.createDirectories(file.getParent());
        // A hand-trimmed file: "" is a legal value, a number and a missing key must be tolerated.
        Files.writeString(file, "{\"version\":3,\"visited\":[7,31,89],\"lastSeen\":[7,31,89],"
                + "\"plans\":[{\"id\":7,\"packed\":true,\"packedStructure\":\"\"},"
                + "{\"id\":31,\"packed\":true,\"packedStructure\":123},"
                + "{\"id\":89,\"packed\":true}]}",
                StandardCharsets.UTF_8);
        InfinityStore store = store();
        store.load();
        assertEquals("", store.planOf(7).packedStructureId());
        assertTrue(store.planOf(31).packedVoid(), "a malformed structure value must not drop the plan");
        assertEquals("", store.planOf(31).packedStructureId());
        assertTrue(store.planOf(89).packedVoid());
        assertEquals("", store.planOf(89).packedStructureId());
    }

    @Test
    void storeFormatVersionStaysThree() {
        assertEquals(3, InfinityStore.FORMAT_VERSION,
                "M40 adds optional fields only; a version bump would complicate the migration for no"
                        + " benefit and churn every existing file");
    }

    @Test
    void escapedPackedStructureIdRoundTrips() {
        // The hand-rolled JSON writer must escape the id and the reader must unescape it, even though
        // the shipped pool is plain ASCII (the parser stays total).
        InfinityStore store = store();
        ResolvedPlan base = planFor(7);
        ResolvedPlan quoted = new ResolvedPlan(base.planVersion(), base.generatorType(),
                base.noodle(), base.linePlane(), base.voidPreset(), base.flatPreset(),
                base.amplified(), base.lush(), base.singleBiome(), base.skyIslands(),
                base.overworldShape(), base.caveCeiling(), base.minY(), base.height(),
                base.logicalHeight(), base.surfaceSeaLevel(), base.dropToMinY(),
                base.biomeSizeBlocks(), base.featureCount(), base.linePlaneDecoration(),
                base.linePlaneBiomeMaterials(), base.modernFeatures(), base.modernBiomes(),
                base.noodleRandomSurface(), true, "a\"b\\c");
        store.recordPlan(7, quoted);
        store.save();
        InfinityStore reader = store();
        reader.load();
        assertEquals(quoted, reader.planOf(7), reader.toJson());
    }
}
