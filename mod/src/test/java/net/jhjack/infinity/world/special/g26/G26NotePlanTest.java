package net.jhjack.infinity.world.special.g26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G26NotePlan}: the tone/instrument mapping of the layer and the random sequence
 * of the 20w14 {@code NoteBlock} performance (1/10 starts, 4/5 chain, 1–6 tick delay).
 *
 * <p>The random sequence is exercised with the game's own {@link RandomSource} (a plain
 * {@code LegacyRandomSource}, no registry involved), so the assertions are about the <b>rules</b>
 * (ranges, rates) and not about a specific JVM's draw order.
 */
class G26NotePlanTest {

    private static final int INSTRUMENTS = 16;
    private static final int DRAWS = 20_000;

    @Test
    @DisplayName("the tone noise maps onto note 0..24, with 0 at the noise floor and 24 at the ceiling")
    void noteMapping() {
        assertEquals(0, G26NotePlan.noteFor(-1.0));
        assertEquals(12, G26NotePlan.noteFor(0.0));
        assertEquals(24, G26NotePlan.noteFor(1.0));
        assertEquals(G26NotePlan.MAX_NOTE, G26NotePlan.noteFor(1.0));
        assertEquals(18, G26NotePlan.noteFor(0.5));
        assertEquals(6, G26NotePlan.noteFor(-0.5));
        // Out-of-range samples are clamped into the property's range instead of throwing.
        assertEquals(0, G26NotePlan.noteFor(-9.0));
        assertEquals(24, G26NotePlan.noteFor(9.0));
    }

    @Test
    @DisplayName("the instrument noise maps onto a valid instrument index")
    void instrumentMapping() {
        assertEquals(0, G26NotePlan.instrumentIndexFor(-1.0, INSTRUMENTS));
        assertEquals(8, G26NotePlan.instrumentIndexFor(0.0, INSTRUMENTS));
        assertEquals(15, G26NotePlan.instrumentIndexFor(1.0, INSTRUMENTS));
        assertEquals(12, G26NotePlan.instrumentIndexFor(0.5, INSTRUMENTS));
        assertEquals(15, G26NotePlan.instrumentIndexFor(9.0, INSTRUMENTS), "clamped, never == length");
        assertEquals(0, G26NotePlan.instrumentIndexFor(-9.0, INSTRUMENTS));
        assertEquals(0, G26NotePlan.instrumentIndexFor(0.0, 0), "no instrument -> index 0");
        assertEquals(0, G26NotePlan.instrumentIndexFor(0.5, 1));
    }

    @Test
    @DisplayName("the pitch follows vanilla: 2^((note - 12) / 12), i.e. 0.5 .. 2.0")
    void pitchFormula() {
        assertEquals(1.0F, G26NotePlan.pitchFor(12), 1.0e-6F);
        assertEquals(0.5F, G26NotePlan.pitchFor(0), 1.0e-6F);
        assertEquals(2.0F, G26NotePlan.pitchFor(24), 1.0e-6F);
        assertEquals((float) Math.pow(2.0, 6.0 / 12.0), G26NotePlan.pitchFor(18), 1.0e-6F);
        for (int note = 0; note <= G26NotePlan.MAX_NOTE; note++) {
            assertEquals((float) Math.pow(2.0, (note - 12) / 12.0), G26NotePlan.pitchFor(note),
                    1.0e-6F);
        }
    }

    @Test
    @DisplayName("a chain starts on about one tick in ten")
    void chainStartRate() {
        RandomSource random = RandomSource.create(0x5EEDL);
        int starts = 0;
        for (int draw = 0; draw < DRAWS; draw++) {
            if (G26NotePlan.startsChain(random)) {
                starts++;
            }
        }
        double rate = starts / (double) DRAWS;
        assertTrue(rate > 0.08 && rate < 0.12, "start rate " + rate + " is not ~1/10");
    }

    @Test
    @DisplayName("a started chain continues four times out of five and waits 1..6 ticks")
    void chainRateAndDelay() {
        RandomSource random = RandomSource.create(0xC4A1BEEFL);
        int continues = 0;
        for (int draw = 0; draw < DRAWS; draw++) {
            if (G26NotePlan.chainContinues(random)) {
                continues++;
            }
        }
        double rate = continues / (double) DRAWS;
        assertTrue(rate > 0.78 && rate < 0.82, "chain rate " + rate + " is not ~4/5");

        boolean[] seen = new boolean[G26NotePlan.CHAIN_DELAY_BOUND + 1];
        for (int draw = 0; draw < DRAWS; draw++) {
            int delay = G26NotePlan.chainDelay(random);
            assertTrue(delay >= 1 && delay <= G26NotePlan.CHAIN_DELAY_BOUND,
                    "delay " + delay + " outside 1..6");
            seen[delay] = true;
        }
        for (int delay = 1; delay <= G26NotePlan.CHAIN_DELAY_BOUND; delay++) {
            assertTrue(seen[delay], "delay " + delay + " never drawn");
        }
    }

    @Test
    @DisplayName("the chain walks horizontally only, one of the four neighbours in the original order")
    void chainDirections() {
        List<int[]> offsets = G26NotePlan.chainOffsets();
        assertEquals(4, offsets.size());
        assertEquals(0, offsets.get(0)[1], "no vertical movement");
        assertEquals(-1, offsets.get(0)[2], "north first");
        assertEquals(1, offsets.get(1)[2], "then south");
        assertEquals(1, offsets.get(2)[0], "then east");
        assertEquals(-1, offsets.get(3)[0], "then west");
        for (int direction = 0; direction < G26NotePlan.CHAIN_DIRECTIONS; direction++) {
            assertEquals(offsets.get(direction)[0], G26NotePlan.directionX(direction));
            assertEquals(offsets.get(direction)[2], G26NotePlan.directionZ(direction));
        }
        // Out-of-range directions wrap instead of throwing.
        assertEquals(G26NotePlan.directionX(0), G26NotePlan.directionX(4));
        assertEquals(G26NotePlan.directionZ(1), G26NotePlan.directionZ(5));
    }

    @Test
    @DisplayName("listener offsets stay inside the configured radius")
    void listenerOffsets() {
        RandomSource random = RandomSource.create(42L);
        for (int draw = 0; draw < DRAWS; draw++) {
            int offset = G26NotePlan.randomOffset(random, G26NotePlan.LISTENER_RADIUS);
            assertTrue(offset >= -G26NotePlan.LISTENER_RADIUS
                    && offset <= G26NotePlan.LISTENER_RADIUS, "offset " + offset);
        }
        assertEquals(0, G26NotePlan.randomOffset(RandomSource.create(1L), 0));
    }

    @Test
    @DisplayName("the layer is one block at y = 0 and the arrival is y = 1")
    void layerGeometry() {
        assertEquals(0, G26NotePlan.NOTE_Y);
        assertEquals(1, G26NotePlan.SPAWN_Y);
        assertEquals(30, G26NotePlan.SPAWN_HEIGHT);
        assertEquals(0.25, G26NotePlan.INSTRUMENT_FREQUENCY);
        G26NotePlan.Column column = G26NotePlan.column(0.0, 0.0, INSTRUMENTS);
        assertEquals(12, column.note());
        assertEquals(8, column.instrumentIndex());
    }
}
