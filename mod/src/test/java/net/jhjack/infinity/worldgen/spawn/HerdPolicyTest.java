package net.jhjack.infinity.worldgen.spawn;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class HerdPolicyTest {
    @Test void habitatIncludesNativeEntriesAndVariesByBiome() {
        var seen = new HashSet<Integer>();
        for (int biome = 0; biome < 200; biome++) {
            for (int nativeBits = 0; nativeBits < 32; nativeBits++) {
                int habitat = HerdPolicy.habitat(4567, biome, nativeBits);
                assertEquals(habitat, HerdPolicy.habitat(4567, biome, nativeBits));
                assertEquals(nativeBits, habitat & nativeBits);
                assertEquals(Math.max(3, Integer.bitCount(nativeBits)), Integer.bitCount(habitat));
                if (nativeBits == 0) seen.add(habitat);
            }
        }
        assertEquals(10, seen.size());
    }

    @Test void densityVariesByHabitatAndAccountsForOtherAnimals() {
        var seen = new HashSet<Integer>();
        for (int i = 0; i < 500; i++) {
            int cap = HerdPolicy.localLimit(71200, i, 0);
            assertTrue(cap >= 9 && cap <= HerdPolicy.LIMIT);
            assertTrue(HerdPolicy.localLimit(71200, i, 24) < cap);
            seen.add(cap);
        }
        assertEquals(8, seen.size());
    }

    @Test void herdsAreBoundedAndPreferUnseenAndNativeSpecies() {
        for (int i = 0; i < HerdPolicy.TYPES; i++) {
            assertEquals(0, HerdPolicy.weight(i, 0, 0, 0));
            assertEquals(0, HerdPolicy.weight(i, 31, 31, 6));
            assertTrue(HerdPolicy.weight(i, 31, 31, 0) > HerdPolicy.weight(i, 31, 31, 1));
            assertTrue(HerdPolicy.weight(i, 31, 31, 0) > HerdPolicy.weight(i, 31, 0, 0));
            assertEquals(1, HerdPolicy.group(i, 0, HerdPolicy.LIMIT - 1, true));
            assertEquals(0, HerdPolicy.group(i, 0, HerdPolicy.LIMIT, true));
            assertEquals(0, HerdPolicy.group(i, 6, 6, true));
        }
        assertEquals(0, HerdPolicy.weight(HerdPolicy.WOLF, 31, 31, 2));
        assertEquals(1, HerdPolicy.group(HerdPolicy.WOLF, 0, 0, true));
    }
}
