package net.jhjack.gameplay.bingo.client;

import java.util.Arrays;
import net.jhjack.gameplay.bingo.BingoDistribution;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BingoSettingsDraftTest {
    @Test void editsRemainIndependentAndSignedRevisionsRoundTrip() {
        for (int revision : new int[] {Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE}) {
            var draft = BingoSettingsDraft.defaults(revision);
            assertArrayEquals(new int[]{1, 5, 0, 1, 1, 2, 15}, draft.selected());
            assertEquals(4, draft.progressTotal());
            draft.selected()[3]--;
            draft.selected()[4]++;
            draft.probabilityMode = true;
            assertArrayEquals(new int[]{4, 20, 0, 4, 4, 8, 60}, draft.selected());
            assertEquals(16, draft.progressTotal());
            draft.selected()[4]--;
            draft.selected()[5]++;
            var parsed = BingoSettingsDraft.parse(draft.json());
            assertTrue(parsed.probabilityMode);
            assertArrayEquals(new int[]{1, 5, 0, 0, 2, 2, 15}, parsed.itemDistribution);
            assertArrayEquals(new int[]{4, 20, 0, 4, 3, 9, 60}, parsed.slotWeights);
            assertEquals(revision, parsed.revision);
            assertEquals(3, parsed.allOfMinKinds);
            assertEquals(5, parsed.allOfMaxKinds);
        }
    }

    @Test void invalidOrIncompleteDraftCannotBeSavedOrSampled() {
        var draft = BingoSettingsDraft.defaults(123);
        draft.itemDistribution[5] = -1;
        assertEquals(2, draft.progressTotal());
        assertFalse(draft.problem().isEmpty());
        assertEquals(0, draft.preview(0).length);
        draft.probabilityMode = true;
        assertFalse(draft.problem().isEmpty());
        draft.itemDistribution[5] = 2;
        draft.slotWeights[4] = 0;
        assertFalse(draft.problem().isEmpty());
        assertEquals(0, draft.preview(1).length);
        draft.slotWeights[4] = 4;
        draft.allOfMinKinds = 6;
        assertFalse(draft.problem().isEmpty());
        draft.allOfMinKinds = 1;
        draft.allOfMaxKinds = 16;
        assertEquals("", draft.problem());
        draft.allOfMaxKinds = 17;
        assertThrows(IllegalArgumentException.class, () -> BingoSettingsDraft.parse(draft.json()));
    }

    @Test void withoutConditionPackAllProgressUsesTheSharedVanillaLimit() {
        var draft = BingoSettingsDraft.defaults(0);
        draft.advancementLimit = 12;
        draft.itemDistribution = new int[]{0,0,0,8,10,7,0};
        draft.slotWeights = new int[]{0,0,0,32,40,28,0};
        for (boolean probability : new boolean[]{false, true}) {
            draft.probabilityMode = probability;
            int[] board = BingoSettingsDraft.parse(draft.json()).preview(123);
            assertEquals(12, Arrays.stream(board).filter(i -> i == 5).count());
            assertEquals(13, Arrays.stream(board).filter(i -> i == 6).count());
        }
    }

    @Test void onlyExcessStructureDrawsBecomeItems() {
        for (int category = 3; category <= 5; category++) {
            var draft = BingoSettingsDraft.defaults(0);
            draft.itemDistribution = new int[7];
            draft.slotWeights = new int[7];
            draft.itemDistribution[category] = 25;
            draft.slotWeights[category] = 100;
            for (boolean probability : new boolean[]{false, true}) {
                draft.probabilityMode = probability;
                String before = draft.json();
                int[] expected = new int[7];
                expected[category] = category == 4 ? 22 : 25;
                expected[6] = 25 - expected[category];
                int[] totals = new int[7];
                for (int tile : draft.preview(42)) totals[tile]++;
                assertArrayEquals(expected, totals);
                assertEquals(before, draft.json());
            }
        }
    }

    @Test void previewUsesConfiguredDistributionWithoutMutatingTheDraft() {
        var draft = BingoSettingsDraft.defaults(-45);
        for (boolean probability : new boolean[]{false, true}) {
            draft.probabilityMode = probability;
            String before = draft.json();
            for (long seed = 0; seed < 80; seed++) {
                int[] board = draft.preview(seed);
                assertEquals(25, board.length);
                assertTrue(Arrays.stream(board).noneMatch(x -> x == 2));
                int[] totals = new int[7];
                for (int tier : board) totals[tier]++;
                assertArrayEquals(probability ? BingoDistribution.sample(seed, draft.slotWeights)
                        : draft.itemDistribution, totals);
            }
            assertEquals(before, draft.json());
        }
    }
}
