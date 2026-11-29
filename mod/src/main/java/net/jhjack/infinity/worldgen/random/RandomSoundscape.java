package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntFunction;
import net.jhjack.infinity.InfinityConfig;
import org.jspecify.annotations.Nullable;

/**
 * 20w14's random <b>biome audio</b>, rebuilt for 26.3 (M36.5: per biome, not per dimension).
 *
 * <h2>Why per biome</h2>
 * Minecraft audio is a <i>biome</i> attribute: {@code audio/ambient_sounds} carries the loop, the
 * mood and the one-shot additions, and every vanilla biome sets its own (cave ambience in caves,
 * the nether's own loops in the nether biomes, ...). The M34 implementation wrote the plan onto the
 * <b>dimension type</b> instead, so every random dimension sounded the same and every dimension had
 * audio. This class draws the plan from the <b>biome id</b> and only a minority of biomes get
 * anything at all.
 *
 * <h2>What is drawn</h2>
 * <pre>
 * audio?     1 in {@value #AUDIO_ONE_IN}         (~17% of biomes have any random audio)
 *   ambient  1 in {@value #AMBIENT_ONE_IN} of those (~8% of biomes)   // the common case
 *     loop     1 in 2   (nether biomes use the nether loops; others ambient.cave / underwater.loop)
 *     mood     1 in 2
 *     additions 0..2    (nether biomes: the nether additions; others: rarely any SoundEvent)
 *   music    1 in {@value #MUSIC_ONE_IN} of those (~6% of biomes)     // rarer than ambient
 *     default track          (always, when music is drawn)
 *     underwater track        1 in 3
 * </pre>
 *
 * <p>So ambient sounds are deliberately more likely than music, and the nether-biome ambience is
 * reused where it fits (20w14's hot biomes) instead of always drawing a random sound event.
 *
 * <h2>Determinism</h2>
 * Everything is derived from {@code oldBiomeId}; the biome NBT is rebuilt from that id on both sides
 * of a connection, so the client and the server agree without syncing the plan.
 *
 * <h2>Config</h2>
 * {@link InfinityConfig#randomSoundscape()} is the master switch (default {@code true}); when it is
 * {@code false} no plan is drawn at all and every generated biome keeps the vanilla inheritance.
 * {@link InfinityConfig#randomAmbientSoundPool()} selects whether the rare "any sound" addition is
 * drawn from the full 26.3 registry (default) or from the legacy 13-entry {@code ambient.*} list.
 */
public final class RandomSoundscape {

    /** Salt of the per-biome audio stream (ASCII {@code "BIOMEAUD"}). */
    public static final long SALT = 0x42494F4D45415544L;

    /** One biome in this many gets any random audio at all. */
    public static final int AUDIO_ONE_IN = 6;

    /** Of the audio biomes, one in this many gets an ambient plan (loop/mood/additions). */
    public static final int AMBIENT_ONE_IN = 2;

    /** Of the audio biomes, one in this many gets background music (rarer than ambient). */
    public static final int MUSIC_ONE_IN = 3;

    /** Of the ambient biomes, one in this many gets an endless loop. */
    public static final int LOOP_ONE_IN = 2;

    /** Of the ambient biomes, one in this many gets mood settings. */
    public static final int MOOD_ONE_IN = 2;

    /** Upper bound of the per-biome additions count. */
    public static final int ADDITIONS_MAX = 2;

    /** Of the ambient biomes, one in this many adds a "any 26.3 SoundEvent" addition. */
    public static final int ANY_SOUND_ONE_IN = 4;

    /** Of the music biomes, one in this many also sets the underwater track. */
    public static final int UNDERWATER_MUSIC_ONE_IN = 3;

    /** Temperature at or above which a generated biome is treated as nether-like for audio. */
    public static final float NETHER_TEMPERATURE = 1.8F;

    public static final int MOOD_TICK_DELAY_MIN = 6_000;
    public static final int MOOD_TICK_DELAY_MAX = 12_000;
    public static final int MOOD_BLOCK_SEARCH_MIN = 8;
    public static final int MOOD_BLOCK_SEARCH_MAX = 32;
    public static final double MOOD_OFFSET_MIN = 1.0;
    public static final double MOOD_OFFSET_MAX = 2.0;

    public static final double ADDITION_CHANCE_MIN = 0.0005;
    public static final double ADDITION_CHANCE_MAX = 0.02;

    public static final int MUSIC_MIN_DELAY_MIN = 6_000;
    public static final int MUSIC_MIN_DELAY_MAX = 18_000;
    public static final int MUSIC_DELAY_SPREAD_MIN = 6_000;
    public static final int MUSIC_DELAY_SPREAD_MAX = 12_000;

    /**
     * Vanilla nether ambience, by family. Used for nether-like (hot) biomes so the sound matches the
     * blocks instead of being a random event.
     */
    public static final List<String> NETHER_LOOPS = List.of(
            "minecraft:ambient.crimson_forest.loop",
            "minecraft:ambient.warped_forest.loop",
            "minecraft:ambient.soul_sand_valley.loop",
            "minecraft:ambient.nether_wastes.loop",
            "minecraft:ambient.basalt_deltas.loop");

    public static final List<String> NETHER_MOODS = List.of(
            "minecraft:ambient.crimson_forest.mood",
            "minecraft:ambient.warped_forest.mood",
            "minecraft:ambient.soul_sand_valley.mood",
            "minecraft:ambient.nether_wastes.mood",
            "minecraft:ambient.basalt_deltas.mood");

    public static final List<String> NETHER_ADDITIONS = List.of(
            "minecraft:ambient.crimson_forest.additions",
            "minecraft:ambient.warped_forest.additions",
            "minecraft:ambient.soul_sand_valley.additions",
            "minecraft:ambient.nether_wastes.additions",
            "minecraft:ambient.basalt_deltas.additions");

    /** Overworld-flavoured ambient loops: the cave ambience and the underwater loop. */
    public static final List<String> OVERWORLD_LOOPS = List.of(
            "minecraft:ambient.cave",
            "minecraft:ambient.underwater.loop");

    /** Overworld-flavoured mood sounds (cave mood only in 26.3). */
    public static final List<String> OVERWORLD_MOODS = List.of("minecraft:ambient.cave");

    /** The legacy 13-entry {@code ambient.*} list, used when the full-registry pool is disabled. */
    public static final List<String> LEGACY_AMBIENT = List.of(
            "minecraft:ambient.cave",
            "minecraft:ambient.crimson_forest.additions",
            "minecraft:ambient.crimson_forest.loop",
            "minecraft:ambient.crimson_forest.mood",
            "minecraft:ambient.nether_wastes.additions",
            "minecraft:ambient.nether_wastes.loop",
            "minecraft:ambient.nether_wastes.mood",
            "minecraft:ambient.soul_sand_valley.additions",
            "minecraft:ambient.soul_sand_valley.loop",
            "minecraft:ambient.soul_sand_valley.mood",
            "minecraft:ambient.warped_forest.additions",
            "minecraft:ambient.warped_forest.loop",
            "minecraft:ambient.warped_forest.mood");

    /** Which ambience family a generated biome uses. */
    public enum Kind {
        /** Hot / nether-like: vanilla nether loops, moods and additions. */
        NETHER,
        /** Everything else: cave ambience and the underwater loop. */
        NORMAL
    }

    /** {@code AmbientMoodSettings} with a resolved sound id. */
    public record Mood(String soundId, int tickDelay, int blockSearchExtent, double offset) {}

    /** {@code AmbientAdditionsSettings} with a resolved sound id. */
    public record Addition(String soundId, double tickChance) {}

    /** {@code Music} with a resolved sound id. */
    public record MusicTrack(String soundId, int minDelay, int maxDelay, boolean replaceCurrentMusic) {}

    /**
     * The audio plan of one generated biome.
     *
     * @param audio           {@code true} when this biome gets any random audio at all
     * @param kind            the ambience family, for diagnostics
     * @param loop            endless loop, or {@code null}
     * @param mood            mood settings, or {@code null}
     * @param additions       one-shot additions (possibly empty)
     * @param music           default background music, or {@code null}
     * @param underwaterMusic underwater background music, or {@code null}
     */
    public record Spec(boolean audio, Kind kind, @Nullable String loop, @Nullable Mood mood,
                       List<Addition> additions, @Nullable MusicTrack music,
                       @Nullable MusicTrack underwaterMusic) {

        public Spec {
            additions = List.copyOf(additions);
        }

        /** {@code true} when the plan has anything to write into the biome. */
        public boolean hasAmbient() {
            return this.loop != null || this.mood != null || !this.additions.isEmpty();
        }
    }

    private RandomSoundscape() {}

    /** The ambience family of a biome, from 20w14's own temperature. */
    public static Kind kindFor(float temperature) {
        return temperature >= NETHER_TEMPERATURE ? Kind.NETHER : Kind.NORMAL;
    }

    /** SplitMix64 stream of one biome's audio plan. */
    public static long seedFor(int oldBiomeId) {
        return Seeds.mix64(0x9E3779B97F4A7C15L * (oldBiomeId + 1L) + SALT);
    }

    /**
     * The pure audio plan of one generated biome.
     *
     * @param oldBiomeId  the 1.16 biome id (the seed of the biome's whole random content)
     * @param temperature the biome's drawn temperature ({@code nextFloat() * 3})
     * @param soundCount  size of the 26.3 sound-event registry ({@code > 0})
     * @param idAt        maps a registry index to a sound-event id
     */
    public static Spec plan(int oldBiomeId, float temperature, int soundCount,
                            IntFunction<String> idAt) {
        if (soundCount <= 0) {
            throw new IllegalArgumentException("soundCount must be positive: " + soundCount);
        }
        Kind kind = kindFor(temperature);
        Random random = new Random(seedFor(oldBiomeId));

        // 1. The "this biome has audio" coin: only ~1/6 of biomes get anything.
        if (random.nextInt(AUDIO_ONE_IN) != 0) {
            return new Spec(false, kind, null, null, List.of(), null, null);
        }

        // 2. Ambient (the common case) vs music (rarer).
        @Nullable String loop = null;
        @Nullable Mood mood = null;
        List<Addition> additions = List.of();
        if (random.nextInt(AMBIENT_ONE_IN) == 0) {
            if (random.nextInt(LOOP_ONE_IN) == 0) {
                loop = pickFamily(random, kind == Kind.NETHER ? NETHER_LOOPS : OVERWORLD_LOOPS,
                        soundCount, idAt);
            }
            if (random.nextInt(MOOD_ONE_IN) == 0) {
                String sound = pickFamily(random, kind == Kind.NETHER ? NETHER_MOODS : OVERWORLD_MOODS,
                        soundCount, idAt);
                int tickDelay = MOOD_TICK_DELAY_MIN
                        + random.nextInt(MOOD_TICK_DELAY_MAX - MOOD_TICK_DELAY_MIN + 1);
                int blockSearchExtent = MOOD_BLOCK_SEARCH_MIN
                        + random.nextInt(MOOD_BLOCK_SEARCH_MAX - MOOD_BLOCK_SEARCH_MIN + 1);
                double offset = MOOD_OFFSET_MIN
                        + random.nextDouble() * (MOOD_OFFSET_MAX - MOOD_OFFSET_MIN);
                mood = new Mood(sound, tickDelay, blockSearchExtent, offset);
            }
            int count = random.nextInt(ADDITIONS_MAX + 1);
            List<Addition> drawn = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                // Nether biomes reuse the vanilla nether additions; the others rarely get a fully
                // random event (the "any sound" flavour the user asked to keep).
                String sound;
                if (kind == Kind.NETHER) {
                    sound = pickFamily(random, NETHER_ADDITIONS, soundCount, idAt);
                } else if (random.nextInt(ANY_SOUND_ONE_IN) == 0) {
                    sound = InfinityConfig.randomAmbientSoundPool()
                            ? idAt.apply(random.nextInt(soundCount))
                            : LEGACY_AMBIENT.get(random.nextInt(LEGACY_AMBIENT.size()));
                } else {
                    sound = pickFamily(random, OVERWORLD_MOODS, soundCount, idAt);
                }
                double chance = ADDITION_CHANCE_MIN
                        + random.nextDouble() * (ADDITION_CHANCE_MAX - ADDITION_CHANCE_MIN);
                drawn.add(new Addition(sound, chance));
            }
            additions = drawn;
        }

        @Nullable MusicTrack music = null;
        @Nullable MusicTrack underwaterMusic = null;
        if (random.nextInt(MUSIC_ONE_IN) == 0) {
            music = musicTrack(random, soundCount, idAt);
            if (random.nextInt(UNDERWATER_MUSIC_ONE_IN) == 0) {
                underwaterMusic = musicTrack(random, soundCount, idAt);
            }
        }

        return new Spec(true, kind, loop, mood, additions, music, underwaterMusic);
    }

    /**
     * Picks an entry of a fixed vanilla family list (no registry index involved) but still consumes
     * exactly one draw, so a call with a different {@code soundCount} cannot shift the rest of the
     * stream.
     *
     * <p>The draw is kept even though the family lists are fixed, because the plan must stay stable
     * when the registry grows (M36 note: the full-registry picks are index based and therefore do
     * shift; the fixed families do not).
     */
    private static String pickFamily(Random random, List<String> family, int soundCount,
                                     IntFunction<String> idAt) {
        int draw = random.nextInt(soundCount);
        return family.get(Math.floorMod(draw, family.size()));
    }

    private static MusicTrack musicTrack(Random random, int soundCount, IntFunction<String> idAt) {
        String sound = idAt.apply(random.nextInt(soundCount));
        int minDelay = MUSIC_MIN_DELAY_MIN
                + random.nextInt(MUSIC_MIN_DELAY_MAX - MUSIC_MIN_DELAY_MIN + 1);
        int maxDelay = minDelay + MUSIC_DELAY_SPREAD_MIN
                + random.nextInt(MUSIC_DELAY_SPREAD_MAX - MUSIC_DELAY_SPREAD_MIN + 1);
        boolean replace = random.nextBoolean();
        return new MusicTrack(sound, minDelay, maxDelay, replace);
    }

    /** Human-readable summary for {@code /infinity info}. */
    public static String describe(@Nullable Spec spec) {
        if (spec == null || !spec.audio()) {
            return "none";
        }
        StringBuilder text = new StringBuilder();
        text.append(spec.kind()).append(' ');
        text.append("loop=").append(spec.loop() == null ? "none" : spec.loop());
        text.append(" mood=").append(spec.mood() == null ? "none" : spec.mood().soundId());
        text.append(" additions=").append(spec.additions().size());
        text.append(" music=").append(spec.music() == null ? "none" : spec.music().soundId());
        text.append(" underwater=")
                .append(spec.underwaterMusic() == null ? "none" : spec.underwaterMusic().soundId());
        return text.toString();
    }
}
