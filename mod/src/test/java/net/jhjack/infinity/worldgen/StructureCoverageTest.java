package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.mojang.serialization.Lifecycle;
import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.jhjack.infinity.worldgen.structure.StrongholdEyeTag;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.FrequencyReductionMethod;
import org.junit.jupiter.api.Test;

/**
 * Structure <b>coverage</b>: can every one of 20w14's 17 structure types actually generate in a
 * generated-biome-only dimension, and can the game still be completed?
 *
 * <p>This is the successor of {@code StructureDensityTest}: that one pins the 1.16 <i>density</i> of
 * the five types the port re-derives, this one pins that <i>no</i> type is silently unreachable.
 * The audit behind it is {@code docs/research/32-structure-coverage.md}; the important findings are:
 *
 * <ul>
 *   <li><b>stronghold</b> used to copy the vanilla {@code ConcentricRingsStructurePlacement}, whose
 *       {@code preferred_biomes} tag ({@code #minecraft:stronghold_biased_to}) can never match a
 *       generated biome, so ring positions fall back to nominal points and the End portal room could
 *       be unreachable. It now has an explicit random spread ({@link #strongholdUsesARandomSpread}).</li>
 *   <li><b>ocean monument</b> is the one delegate whose own {@code findGenerationPoint} hard-rejects
 *       non-ocean biomes (biome tag {@code #minecraft:required_ocean_monument_surrounding}); the
 *       wrapper replaces that one method. {@link #theWrapperReplacesTheMonumentBiomeTagCheck} asserts
 *       the replacement is compiled in.</li>
 *   <li>everything else generates as soon as it is drawn; {@code end_city} additionally needs
 *       terrain at y ≥ 60, which is a height condition, not a biome rejection.</li>
 * </ul>
 *
 * <h2>Why no registry is built here</h2>
 * Every assertion is made against the <i>pure</i> parts — the placement parameter records, the
 * mapping tables, the biome gate holder set — because 26.3's {@code Structure}/
 * {@code StructurePlacement} static initialisers build codecs against {@code BuiltInRegistries} and a
 * plain JUnit JVM never runs the game bootstrap (see {@code GeneratedStructureRegistry.SpreadPlacement}).
 * The portal room evidence is read from the merged jar's class files, which the test classpath has.
 */
class StructureCoverageTest {

    /** The 17 drawn ids, in 1.16 index order, with 20w14's {@code ship} mapped to the port's id. */
    private static final Set<String> EXPECTED_IDS = Set.of(
            "mineshaft", "pillager_outpost", "fortress", "stronghold", "jungle_pyramid",
            "ocean_ruin_cold", "desert_pyramid", "igloo", "swamp_hut", "monument", "end_city",
            "mansion", "buried_treasure", "shipwreck", "village_plains", "nether_fossil",
            RandomStructureSelection.SHIP_MODERN_ID);

    /** The six types with port-supplied placement parameters. */
    private static final Set<String> EXPLICIT_IDS = Set.of(
            "mineshaft", "buried_treasure", "nether_fossil", "fortress",
            GeneratedStructureRegistry.STRONGHOLD_MODERN_ID, RandomStructureSelection.SHIP_MODERN_ID);

    /** The eleven types that copy the vanilla set's placement. */
    private static final Set<String> VANILLA_SET_IDS = Set.of(
            "pillager_outpost", "jungle_pyramid", "ocean_ruin_cold", "desert_pyramid", "igloo",
            "swamp_hut", "monument", "end_city", "mansion", "shipwreck", "village_plains");

    /** Every salt a vanilla 26.3 structure set uses (merged jar {@code data/.../structure_set/*}). */
    private static final Set<Integer> VANILLA_SALTS = Set.of(
            0, 10387312, 10387313, 10387319, 10387320,
            14357617, 14357618, 14357619, 14357620, 14357621, 14357921,
            165745295, 165745296);

    // -------------------------------------------------------------------------------------
    // Coverage: every drawn type has a placement source
    // -------------------------------------------------------------------------------------

    @Test
    void allSeventeenTypesHaveAPlacementSource() {
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < RandomStructureSelection.STRUCTURE_COUNT; index++) {
            String modern = RandomStructureSelection.modernOrPortId(index);
            assertNotNull(modern, "1.16 type " + RandomStructureSelection.oldName(index) + " has no id");
            assertNotEquals(GeneratedStructureRegistry.PlacementSource.NONE,
                    GeneratedStructureRegistry.placementSource(modern),
                    "no placement rule for " + modern + " (1.16 "
                            + RandomStructureSelection.oldName(index) + ")");
            seen.add(modern);
        }
        assertEquals(EXPECTED_IDS, seen, "the 17 types must map to exactly these ids");
        assertEquals(RandomStructureSelection.STRUCTURE_COUNT, seen.size());
    }

    @Test
    void thePlacementSourcesPartitionTheSeventeenTypes() {
        Set<String> explicit = new HashSet<>();
        Set<String> copied = new HashSet<>();
        for (int index = 0; index < RandomStructureSelection.STRUCTURE_COUNT; index++) {
            String modern = RandomStructureSelection.modernOrPortId(index);
            boolean hasExplicitSpread = GeneratedStructureRegistry.explicitSpread(0, modern) != null;
            GeneratedStructureRegistry.PlacementSource source =
                    GeneratedStructureRegistry.placementSource(modern);
            if (hasExplicitSpread) {
                assertEquals(GeneratedStructureRegistry.PlacementSource.EXPLICIT, source,
                        modern + " returns a SpreadPlacement but is not reported as EXPLICIT");
                explicit.add(modern);
            } else {
                assertEquals(GeneratedStructureRegistry.PlacementSource.VANILLA_SET, source,
                        modern + " must copy the vanilla set's placement");
                copied.add(modern);
            }
        }
        assertEquals(EXPLICIT_IDS, explicit);
        assertEquals(VANILLA_SET_IDS, copied);
        assertEquals(EXPECTED_IDS.size(), explicit.size() + copied.size());
    }

    // -------------------------------------------------------------------------------------
    // stronghold: placement + density
    // -------------------------------------------------------------------------------------

    @Test
    void strongholdUsesARandomSpread() {
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(0,
                        GeneratedStructureRegistry.STRONGHOLD_MODERN_ID);
        assertNotNull(spread, "stronghold must not copy the vanilla concentric-rings placement: its "
                + "preferred_biomes tag can never match a generated biome");
        assertEquals(GeneratedStructureRegistry.PlacementSource.EXPLICIT,
                GeneratedStructureRegistry.placementSource("stronghold"));

        // Sane spread: a 32x32-chunk region with the candidate in its inner 24x24 chunks.
        assertEquals(32, spread.spacing());
        assertEquals(8, spread.separation());
        assertTrue(spread.spacing() > spread.separation(), "spacing must exceed separation");
        assertEquals(1.0F, spread.frequency(), "every candidate chunk of a region is a stronghold");
        assertEquals(FrequencyReductionMethod.DEFAULT, spread.frequencyReductionMethod(),
                "a stronghold has no 1.16 legacy probability reducer");
        assertEquals(Vec3i.ZERO, spread.locateOffset());

        // Density: one candidate per 1024 chunks. Dense next to vanilla's 128 ring strongholds, but
        // sparse next to this port's mineshafts (1/4 of drawn chunks) and nether fossils (1/4).
        double perChunk = 1.0 / (spread.spacing() * (double) spread.spacing());
        assertEquals(1.0 / 1024.0, perChunk, 0.0);
        assertTrue(perChunk >= 1.0 / 4096.0 && perChunk <= 1.0 / 256.0,
                "stronghold density out of the sane range: " + perChunk);

        assertFalse(VANILLA_SALTS.contains(spread.salt()),
                "the stronghold salt must not share a candidate lattice with a vanilla set");
    }

    @Test
    void strongholdPlacementIsTheSameForEveryBiomeThatDrawsIt() {
        GeneratedStructureRegistry.SpreadPlacement expected = GeneratedStructureRegistry.explicitSpread(
                0, GeneratedStructureRegistry.STRONGHOLD_MODERN_ID);
        int drawn = 0;
        for (int id = 0; id < 300; id++) {
            if (GeneratedStructureRegistry.modernStructureIds(id).contains("stronghold")) {
                drawn++;
                assertEquals(expected,
                        GeneratedStructureRegistry.explicitSpread(id, "stronghold"),
                        "biome " + id + " must use the shared stronghold spread");
            }
        }
        assertTrue(drawn > 20, "only " + drawn + " of 300 biome ids drew a stronghold; fixture drift?");
    }

    // -------------------------------------------------------------------------------------
    // The wrapper's biome gate
    // -------------------------------------------------------------------------------------

    @Test
    void theWrapperBiomeGateAcceptsItsBiomeAndNothingElse() {
        HolderOwner<Biome> owner = new HolderOwner<Biome>() {};
        Holder.Reference<Biome> biome =
                Holder.Reference.createStandAlone(owner, RandomBiomeRegistry.keyFor(123));
        Holder.Reference<Biome> other =
                Holder.Reference.createStandAlone(owner, RandomBiomeRegistry.keyFor(456));

        HolderSet<Biome> gate = GeneratedStructureRegistry.biomeGate(biome);
        assertTrue(gate.isBound(), "a direct holder set is always bound");
        assertEquals(1, gate.size(), "a wrapper is restricted to exactly one biome");
        assertTrue(gate.contains(biome), "the generated biome must pass its own wrapper's gate");
        assertFalse(gate.contains(other), "another generated biome must not pass it");
        assertEquals("_generated:123", biome.key().identifier().toString());
    }

    // -------------------------------------------------------------------------------------
    // The findings: monument bypass, eye-of-ender tag, stronghold portal room
    // -------------------------------------------------------------------------------------

    @Test
    void theWrapperReplacesTheMonumentBiomeTagCheck() throws Exception {
        String constantPool = new String(readClassBytes(BiomeWrapperStructure.class),
                StandardCharsets.ISO_8859_1);
        assertTrue(constantPool.contains("OceanMonumentStructure"),
                "the wrapper must special-case the ocean monument delegate");
        assertTrue(constantPool.contains("OceanMonumentPieces$MonumentBuilding"),
                "the replacement generation point must place the vanilla monument piece");
        assertTrue(constantPool.contains("OCEAN_FLOOR_WG"),
                "the replacement must use the vanilla OCEAN_FLOOR_WG height map");
        assertFalse(constantPool.contains("REQUIRED_OCEAN_MONUMENT_SURROUNDING"),
                "the wrapper must not run the vanilla monument biome-tag check, which no generated "
                        + "biome can pass");
    }

    @Test
    void theEyeTagInjectionMakesAWrapperLocatable() {
        // Real MappedRegistry, dummy values: no Structure can be instantiated in a plain JVM
        // (Structure.<clinit> builds codecs against BuiltInRegistries and throws), but the tag
        // machinery only ever compares holder identity and never touches the value, so this
        // exercises the exact production path (unfreeze -> bindTags -> refreeze -> read back).
        MappedRegistry<Structure> registry = newStructureRegistry();
        Holder.Reference<Structure> vanilla = registerDummy(registry, "minecraft:stronghold");
        Holder.Reference<Structure> wrapper = registerDummy(registry, "infinity:gen_123_stronghold");
        // Mirror the shipped data (only minecraft:stronghold is listed) before anything is injected.
        registry.bindTags(Map.of(StructureTags.EYE_OF_ENDER_LOCATED, List.of(vanilla)));
        registry.freeze();
        assertEquals(Set.of("minecraft:stronghold"), tagNames(registry));

        assertTrue(StrongholdEyeTag.add(registry, wrapper), "the tag injection must succeed");
        assertEquals(Set.of("minecraft:stronghold", "infinity:gen_123_stronghold"),
                tagNames(registry), "both the vanilla stronghold and the wrapper must be listed");

        assertTrue(StrongholdEyeTag.add(registry, wrapper), "adding the same wrapper twice is a no-op");
        assertEquals(2, tagNames(registry).size());
    }

    @Test
    void theStrongholdDelegateReallyContainsAnEndPortalRoom() throws Exception {
        ClassLoader loader = StructureCoverageTest.class.getClassLoader();

        Class<?> portalRoom = Class.forName(
                "net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces$PortalRoom",
                false, loader);
        assertTrue(StructurePiece.class.isAssignableFrom(portalRoom),
                "PortalRoom must be a StructurePiece so StrongholdStructure can place it");

        // StrongholdStructure.generatePieces loops until StartPiece.portalRoomPiece is non-null
        // (javap -c -l: do { ... } while (builder.isEmpty() || startRoom.portalRoomPiece == null)),
        // so the field's existence and type is the guarantee.
        Class<?> startPiece = Class.forName(
                "net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces$StartPiece",
                false, loader);
        Field portalRoomPiece = startPiece.getField("portalRoomPiece");
        assertEquals(portalRoom, portalRoomPiece.getType(),
                "StartPiece.portalRoomPiece is 26.3's retry condition");

        // The portal room is built in code (there is no stronghold/portal_room template): its
        // postProcess places 12 END_PORTAL_FRAME blocks plus the END_PORTAL block once every frame
        // has an eye, and a SILVERFISH spawner. A class file keeps its referenced names in the
        // constant pool, so this is direct evidence that the room is completable.
        String constantPool = new String(readClassBytes(portalRoom), StandardCharsets.ISO_8859_1);
        assertTrue(constantPool.contains("END_PORTAL_FRAME"),
                "the portal room must place end portal frames");
        assertTrue(constantPool.contains("END_PORTAL"),
                "the portal room must place (or be able to place) the end portal block");
        assertTrue(constantPool.contains("SILVERFISH"),
                "the vanilla portal room also holds the silverfish spawner");
    }

    /** {@code /a/b/C.class} bytes from the class' own class loader (the merged jar in tests). */
    private static byte[] readClassBytes(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            assertNotNull(in, "class file " + resource + " is not on the test classpath");
            return in.readAllBytes();
        }
    }

    /** A real, but value-less, structure registry (no game bootstrap needed for the registry itself). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static MappedRegistry<Structure> newStructureRegistry() {
        return new MappedRegistry(Registries.STRUCTURE, Lifecycle.stable());
    }

    /**
     * Registers a placeholder value under {@code id}. The value is never inspected by the tag code
     * (it only compares {@code Holder} identity), and generic casts are erased, so no
     * {@code Structure} instance — which this JVM cannot create — is needed.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Holder.Reference<Structure> registerDummy(MappedRegistry<Structure> registry,
                                                             String id) {
        MappedRegistry raw = registry;
        return (Holder.Reference<Structure>) raw.register(
                ResourceKey.create(Registries.STRUCTURE, Identifier.parse(id)),
                new Object(),
                RegistrationInfo.BUILT_IN);
    }

    /** The identifiers currently listed in {@code #minecraft:eye_of_ender_located}. */
    private static Set<String> tagNames(Registry<Structure> registry) {
        Set<String> names = new HashSet<>();
        for (Holder<Structure> holder : registry.getTagOrEmpty(StructureTags.EYE_OF_ENDER_LOCATED)) {
            names.add(holder.unwrapKey().map(key -> key.identifier().toString()).orElse("?"));
        }
        return names;
    }
}
