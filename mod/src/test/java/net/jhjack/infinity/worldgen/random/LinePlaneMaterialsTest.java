package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39 material-selection tests: the user asked for "several blocks out of a random pool, either
 * random per line/plane or random per region". {@link LinePlaneMaterials} owns the pure index
 * arithmetic (the Minecraft side - resolving pool names into {@code BlockState}s through
 * {@code BlockMapper}/{@code ShapeMaterial.solidFallback} - lives in {@code LinePlaneFeature}).
 *
 * <p>These tests pin: determinism, the per-family 1-2 colour granularity, the 4x4x4 region
 * granularity, the per-biome offset and the dyed-accent coin. They are bare-JVM tests.
 */
class LinePlaneMaterialsTest {

    private static final int PALETTE = 10;

    @Test
    @DisplayName("perFamily: a family owns 1-2 colours and every individual plane/line is single-coloured")
    void perFamilyKeepsOneOrTwoColoursAndSingleColouredObjects() {
        for (int id : List.of(52, 203, 229, 260, 283, 299)) {
            for (int family = 0; family < 6; family++) {
                int variants = LinePlaneMaterials.familyVariants(id, family);
                assertTrue(variants == 1 || variants == 2,
                        "a family owns 1-2 colours, was " + variants);
                Set<Integer> slots = new HashSet<>();
                // 64 individual planes/lines of the family: each is single-coloured (one slot per
                // objectKey) and the family only ever uses 1-2 distinct slots.
                for (long object = 0; object < 64; object++) {
                    slots.add(LinePlaneMaterials.slotForFamily(id, family, object, PALETTE, 0));
                }
                assertTrue(slots.size() <= variants,
                        "id " + id + " family " + family + " used " + slots.size()
                                + " colours but owns " + variants + ": " + slots);
                assertFalse(slots.isEmpty());
            }
        }
        // Different families of the same dimension do not all start on the same colour.
        Set<Integer> familyStarts = new HashSet<>();
        for (int family = 0; family < 8; family++) {
            familyStarts.add(LinePlaneMaterials.slotForFamily(52, family, 0L, PALETTE, 0));
        }
        assertTrue(familyStarts.size() >= 3,
                "8 families produced only " + familyStarts.size() + " distinct colours");
    }

    @Test
    @DisplayName("perRegion: one colour per 4x4x4 region and different regions differ")
    void perRegionIsConstantInsideARegion() {
        for (int id : List.of(52, 203)) {
            int base = LinePlaneMaterials.slotForRegion(id, 0, -64, 0, PALETTE, 0);
            for (int x = 0; x < 4; x++) {
                for (int y = -64; y < -60; y++) {
                    for (int z = 0; z < 4; z++) {
                        assertEquals(base,
                                LinePlaneMaterials.slotForRegion(id, x, y, z, PALETTE, 0),
                                "every block of region (0, -16, 0) must share one colour");
                    }
                }
            }
            // A neighbouring region is a different area: most of them pick a different colour.
            Set<Integer> regions = new HashSet<>();
            for (int region = 0; region < 8; region++) {
                regions.add(LinePlaneMaterials.slotForRegion(id, region * 4, region * 4,
                        region * 4, PALETTE, 0));
            }
            assertTrue(regions.size() >= 3,
                    "id " + id + ": 8 regions produced only " + regions.size() + " colours");
        }
    }

    @Test
    @DisplayName("the per-biome offset shifts the colour deterministically and is cacheable")
    void biomeOffsetIsDeterministic() {
        long biomeHash = "minecraft:plains".hashCode();
        for (int id : List.of(52, 203)) {
            int first = LinePlaneMaterials.biomeOffset(biomeHash, PALETTE);
            assertEquals(first, LinePlaneMaterials.biomeOffset(biomeHash, PALETTE));
            assertTrue(first >= 0 && first < PALETTE, "offset " + first);
            assertEquals(0, LinePlaneMaterials.biomeOffset(biomeHash, 1),
                    "a one-entry palette cannot be shifted");
        }
        // Different biomes must usually shift by different amounts, otherwise the feature would
        // not make the biome table visible.
        Set<Integer> offsets = new HashSet<>();
        for (String biome : List.of("minecraft:plains", "minecraft:desert", "minecraft:swamp",
                "minecraft:taiga", "minecraft:badlands", "minecraft:jungle")) {
            offsets.add(LinePlaneMaterials.biomeOffset(biome.hashCode(), PALETTE));
        }
        assertTrue(offsets.size() >= 3, "6 biomes produced only " + offsets.size() + " offsets");
    }

    @Test
    @DisplayName("the palette order is a deterministic permutation (the per-dimension shuffle)")
    void paletteOrderIsDeterministicAndAPermutation() {
        for (int id : List.of(52, 203, 229)) {
            int[] first = LinePlaneMaterials.order(id, 12);
            int[] second = LinePlaneMaterials.order(id, 12);
            assertEquals(first.length, second.length);
            Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < first.length; i++) {
                assertEquals(first[i], second[i], "order must be deterministic");
                assertTrue(seen.add(first[i]), "duplicate index " + first[i]);
                assertTrue(first[i] >= 0 && first[i] < 12);
            }
            assertEquals(12, seen.size(), "the order must cover every pool entry");
            // The shuffle really is per dimension: two ids do not start with the same entry.
            assertNotEquals(LinePlaneMaterials.order(52, 12)[0],
                    LinePlaneMaterials.order(203, 12)[0]);
        }
        assertEquals(0, LinePlaneMaterials.order(52, 0).length);
    }

    @Test
    @DisplayName("paletteSize, the accent coin and the dyed group are deterministic and bounded")
    void paletteSizeAccentAndDyedGroupAreDeterministic() {
        for (int id : List.of(52, 203, 229)) {
            int size = LinePlaneMaterials.paletteSize(id, 8, 12);
            assertEquals(size, LinePlaneMaterials.paletteSize(id, 8, 12));
            assertTrue(size >= 8 && size <= 12, "palette size " + size);
            assertEquals(1, LinePlaneMaterials.paletteSize(-7, 1, 1));
        }
        // The dyed-accent coin: 0 never, 1 always, and a 25 % chance fires for some ids only.
        assertFalse(LinePlaneMaterials.usesAccent(52L, 0.0D));
        assertTrue(LinePlaneMaterials.usesAccent(52L, 1.0D));
        int hits = 0;
        for (long seed = 0; seed < 256; seed++) {
            if (LinePlaneMaterials.usesAccent(seed, 0.25D)) {
                hits++;
            }
            assertEquals(LinePlaneMaterials.usesAccent(seed, 0.25D),
                    LinePlaneMaterials.usesAccent(seed, 0.25D), "the coin must be deterministic");
        }
        assertTrue(hits > 40 && hits < 90, "256 seeds at 25 % gave " + hits + " hits");
        for (long seed = -4; seed < 4; seed++) {
            int group = LinePlaneMaterials.dyedGroupIndex(seed);
            assertTrue(group >= 0 && group < 8, "dyed group " + group);
            assertEquals(group, LinePlaneMaterials.dyedGroupIndex(seed));
        }
    }

    @Test
    @DisplayName("mode/pool ids are parsed leniently (unknown values fall back to the defaults)")
    void modeAndPoolParsing() {
        assertEquals(LinePlaneMaterials.Mode.PER_FAMILY, LinePlaneMaterials.Mode.parse("perFamily"));
        assertEquals(LinePlaneMaterials.Mode.PER_REGION, LinePlaneMaterials.Mode.parse("perregion"));
        assertEquals(LinePlaneMaterials.Mode.SINGLE, LinePlaneMaterials.Mode.parse(" single "));
        assertEquals(LinePlaneMaterials.Mode.PER_FAMILY, LinePlaneMaterials.Mode.parse("bogus"));
        assertEquals(LinePlaneMaterials.Mode.PER_FAMILY, LinePlaneMaterials.Mode.parse(null));
        assertEquals(LinePlaneMaterials.Pool.GROUND, LinePlaneMaterials.Pool.parse("ground"));
        assertEquals(LinePlaneMaterials.Pool.SAFE, LinePlaneMaterials.Pool.parse("SAFE"));
        assertEquals(LinePlaneMaterials.Pool.DYED, LinePlaneMaterials.Pool.parse("dyed"));
        assertEquals(LinePlaneMaterials.Pool.GROUND, LinePlaneMaterials.Pool.parse("bogus"));
        assertEquals("perFamily", LinePlaneMaterials.Mode.PER_FAMILY.id());
        assertEquals("dyed", LinePlaneMaterials.Pool.DYED.id());
    }

    @Test
    @DisplayName("one block of one family is one colour (the same slot for every position of it)")
    void oneFamilyObjectIsOneColour() {
        int id = 52;
        long object = 7L;
        int slot = LinePlaneMaterials.slotForFamily(id, 0, object, PALETTE, 0);
        // The slot has no position input: two blocks of the same plane/line always agree.
        assertEquals(slot, LinePlaneMaterials.slotForFamily(id, 0, object, PALETTE, 0));
        // ... but different planes/lines of a family with two colours may differ.
        int variants = LinePlaneMaterials.familyVariants(id, 0);
        if (variants == 2) {
            Set<Integer> slots = new HashSet<>();
            for (long other = 0; other < 8; other++) {
                slots.add(LinePlaneMaterials.slotForFamily(id, 0, other, PALETTE, 0));
            }
            assertEquals(2, slots.size(), "a two-colour family must use both colours: " + slots);
        }
    }
}
