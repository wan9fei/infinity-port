package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The per-biome audio plan (M36.5).
 *
 * <p>M34 wrote random audio onto the <b>dimension type</b>, so every random dimension sounded the
 * same and every dimension had audio. M36.5 moved the plan to the <b>biome</b>
 * ({@code audio/ambient_sounds} / {@code audio/background_music}) and made it rare: one biome in
 * {@value RandomSoundscape#AUDIO_ONE_IN} gets anything at all, ambient is more likely than music, and
 * nether-like biomes reuse the vanilla nether ambience instead of a random event.
 */
class RandomSoundscapeTest {

    /** A synthetic registry: {@code sound0..soundN}. */
    private static final IntFunction<String> POOL = index -> "sound" + index;

    private static final int SOUND_COUNT = 64;

    @Test
    @DisplayName("the plan is a pure function of the biome id")
    void planIsDeterministic() {
        for (int id = 0; id < 500; id++) {
            RandomSoundscape.Spec first = RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL);
            assertEquals(first, RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL),
                    "biome " + id + " must always get the same plan");
        }
    }

    @Test
    @DisplayName("only a minority of biomes get any audio at all")
    void audioIsRare() {
        int audio = 0;
        int total = 4000;
        for (int id = 0; id < total; id++) {
            if (RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL).audio()) {
                audio++;
            }
        }
        double share = audio / (double) total;
        double expected = 1.0 / RandomSoundscape.AUDIO_ONE_IN;
        assertTrue(Math.abs(share - expected) < 0.03,
                "audio share should be ~1/" + RandomSoundscape.AUDIO_ONE_IN + ", was " + share);
    }

    @Test
    @DisplayName("ambient is more likely than music")
    void ambientIsMoreLikelyThanMusic() {
        int ambient = 0;
        int music = 0;
        int total = 6000;
        for (int id = 0; id < total; id++) {
            RandomSoundscape.Spec spec = RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL);
            if (spec.hasAmbient()) {
                ambient++;
            }
            if (spec.music() != null) {
                music++;
            }
        }
        assertTrue(ambient > music,
                "ambient (" + ambient + ") must be more common than music (" + music + ")");
        assertTrue(ambient > 0 && music > 0, "both categories must occur");
    }

    @Test
    @DisplayName("nether-like biomes use the vanilla nether ambience, others the overworld one")
    void kindSelectsThePalette() {
        RandomSoundscape.Kind nether = RandomSoundscape.kindFor(
                RandomSoundscape.NETHER_TEMPERATURE + 0.1F);
        assertEquals(RandomSoundscape.Kind.NETHER, nether);
        assertEquals(RandomSoundscape.Kind.NORMAL, RandomSoundscape.kindFor(0.5F));

        Set<String> netherLoops = new HashSet<>();
        Set<String> normalLoops = new HashSet<>();
        for (int id = 0; id < 8000; id++) {
            RandomSoundscape.Spec hot = RandomSoundscape.plan(id, 2.5F, SOUND_COUNT, POOL);
            if (hot.loop() != null) {
                netherLoops.add(hot.loop());
            }
            RandomSoundscape.Spec cold = RandomSoundscape.plan(id, 0.5F, SOUND_COUNT, POOL);
            if (cold.loop() != null) {
                normalLoops.add(cold.loop());
            }
        }
        assertFalse(netherLoops.isEmpty());
        assertFalse(normalLoops.isEmpty());
        assertTrue(RandomSoundscape.NETHER_LOOPS.containsAll(netherLoops),
                "nether biomes must only use nether loops: " + netherLoops);
        assertTrue(RandomSoundscape.OVERWORLD_LOOPS.containsAll(normalLoops),
                "normal biomes must only use overworld loops: " + normalLoops);
    }

    @Test
    @DisplayName("every drawn value is inside its documented range")
    void valuesAreInRange() {
        for (int id = 0; id < 4000; id++) {
            RandomSoundscape.Spec spec = RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL);
            assertTrue(spec.additions().size() <= RandomSoundscape.ADDITIONS_MAX);
            for (RandomSoundscape.Addition addition : spec.additions()) {
                assertTrue(addition.tickChance() >= RandomSoundscape.ADDITION_CHANCE_MIN
                        && addition.tickChance() <= RandomSoundscape.ADDITION_CHANCE_MAX,
                        "addition chance out of range: " + addition.tickChance());
            }
            if (spec.mood() != null) {
                assertTrue(spec.mood().tickDelay() >= RandomSoundscape.MOOD_TICK_DELAY_MIN
                        && spec.mood().tickDelay() <= RandomSoundscape.MOOD_TICK_DELAY_MAX);
                assertTrue(spec.mood().blockSearchExtent()
                        >= RandomSoundscape.MOOD_BLOCK_SEARCH_MIN
                        && spec.mood().blockSearchExtent()
                        <= RandomSoundscape.MOOD_BLOCK_SEARCH_MAX);
                assertTrue(spec.mood().offset() >= RandomSoundscape.MOOD_OFFSET_MIN
                        && spec.mood().offset() <= RandomSoundscape.MOOD_OFFSET_MAX);
            }
            if (spec.music() != null) {
                assertTrue(spec.music().minDelay() >= RandomSoundscape.MUSIC_MIN_DELAY_MIN);
                assertTrue(spec.music().maxDelay() > spec.music().minDelay());
            }
        }
    }

    @Test
    @DisplayName("a non-audio plan has nothing to write")
    void silentPlanIsEmpty() {
        RandomSoundscape.Spec spec = null;
        for (int id = 0; id < 1000 && spec == null; id++) {
            RandomSoundscape.Spec candidate = RandomSoundscape.plan(id, 1.0F, SOUND_COUNT, POOL);
            if (!candidate.audio()) {
                spec = candidate;
            }
        }
        assertNotNull(spec, "at least one silent biome must exist");
        assertFalse(spec.hasAmbient());
        assertNull(spec.loop());
        assertNull(spec.mood());
        assertNull(spec.music());
        assertNull(spec.underwaterMusic());
        assertTrue(spec.additions().isEmpty());
    }

    @Test
    @DisplayName("describe() is null-safe and compact")
    void describeIsNullSafe() {
        assertEquals("none", RandomSoundscape.describe(null));
        RandomSoundscape.Spec silent = new RandomSoundscape.Spec(false,
                RandomSoundscape.Kind.NORMAL, null, null, List.of(), null, null);
        assertEquals("none", RandomSoundscape.describe(silent));
        RandomSoundscape.Spec audio = new RandomSoundscape.Spec(true,
                RandomSoundscape.Kind.NETHER, "minecraft:ambient.nether_wastes.loop", null,
                List.of(new RandomSoundscape.Addition("minecraft:ambient.cave", 0.01)), null, null);
        String text = RandomSoundscape.describe(audio);
        assertTrue(text.contains("NETHER"), text);
        assertTrue(text.contains("additions=1"), text);
    }

    @Test
    @DisplayName("the plan rejects an empty registry")
    void rejectsEmptyRegistry() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> RandomSoundscape.plan(1, 1.0F, 0, POOL));
    }
}
