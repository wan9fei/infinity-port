package net.jhjack.infinity.world.special.g26;

import java.util.List;
import net.minecraft.util.RandomSource;

/**
 * The registry-free rules of 20w14inf's {@code G26} ({@code /warp notes}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G26.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     private final PerlinSimplexNoise toneNoise;        // 6 octaves, rangeClosed(-4, 1)
 *     private final PerlinSimplexNoise instrumentNoise;  // 8 octaves, rangeClosed(-5, 2)
 *
 *     void fillFromNoise(..) {
 *         for (int i = 0; i &lt; 16; i++)
 *           for (int j = 0; j &lt; 16; j++) {
 *             int k = (int) ((toneNoise.getValue(x, z, false) + 1.0) / 2.0 * 24.0);
 *             int l = (int) ((instrumentNoise.getValue(x / 4.0F, z / 4.0F, false) + 1.0) / 2.0
 *                            * NoteBlockInstrument.values().length);
 *             setBlockState((i, 0, j), NOTE_BLOCK[instrument = values()[l], note = k]);
 *           }
 *     }
 *     int getSpawnHeight() { return 30; }
 * }
 * </pre>
 *
 * <h2>Why the layer plays by itself</h2>
 * Not in {@code G26.java}: 20w14 also patched vanilla {@code NoteBlock}, which is what makes the layer
 * a self-playing instrument. The deobfuscated body is
 *
 * <pre>
 * void randomTick(state, level, pos, random) { if (random.nextInt(10) == 0) this.tick(state, level, pos, random); }
 *
 * void tick(state, level, pos, random) {
 *     this.playNote(level, pos);                       // only if the block above is air
 *     if (random.nextInt(5) != 0) {                    // 4/5: pass the tune to a neighbour
 *         List&lt;Direction&gt; dirs = shuffled(NORTH, SOUTH, EAST, WEST);
 *         for (Direction dir : dirs) {
 *             BlockPos next = pos.relative(dir);
 *             if (level.isEmptyBlock(next) &amp;&amp; level.getBlockState(next).is(this)) {
 *                 level.getBlockTicks().schedule(next, this, 1 + random.nextInt(6));
 *                 break;
 *             }
 *         }
 *     }
 * }
 * </pre>
 *
 * so a random tick starts a <b>chain</b> that walks across the layer, one note every 1–6 ticks. The port
 * reproduces the chain in {@link G26NoteTicker} instead of patching vanilla {@code NoteBlock} (a
 * vanilla-wide behaviour change would leak into every other dimension), with the same numbers:
 * {@link #STARTS_PER_TICK_ROLL} (1/10), {@link #CHAIN_CHANCE_IN_FIVE} (4/5) and
 * {@link #CHAIN_DELAY_BOUND} (1..6).
 *
 * <p>The note block above-air rule of the original ({@code playNote} returns early when the block above
 * is solid) is kept: the layer is at {@code y = 0} with air above, so it always plays.
 */
public final class G26NotePlan {

    /** The single layer of note blocks of the original ({@code blockpos$mutableblockpos.set(i, 0, j)}). */
    public static final int NOTE_Y = 0;

    /** {@code NoteBlock.NOTE} accepts 0..24: the original multiplies the tone noise by {@code 24.0}. */
    public static final int MAX_NOTE = 24;

    /** The original divides the tone noise by "24.0": {@code (noise + 1) / 2 * 24}. */
    public static final int TONE_STEPS = 24;

    /** The instrument noise is sampled at a quarter of the resolution ({@code x / 4.0F}). */
    public static final double INSTRUMENT_FREQUENCY = 0.25;

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;

    /** The arrival y: standing on the note layer. */
    public static final int SPAWN_Y = NOTE_Y + 1;

    /** {@code random.nextInt(10) == 0} of the original's {@code randomTick}. */
    public static final int STARTS_PER_TICK_ROLL = 10;

    /** {@code random.nextInt(5) != 0}: four times out of five the tune passes to a neighbour. */
    public static final int CHAIN_CHANCE_IN_FIVE = 5;

    /** {@code 1 + random.nextInt(6)}: the chain's delay to the next note block. */
    public static final int CHAIN_DELAY_BOUND = 6;

    /** The four horizontal neighbours the chain may walk to ({@code NORTH, SOUTH, EAST, WEST}). */
    public static final int CHAIN_DIRECTIONS = 4;

    /** Radius (in blocks) around a listener in which the ticker looks for note blocks. */
    public static final int LISTENER_RADIUS = 16;

    /** Vanilla {@code NoteBlock} volume ({@code level.playSound(..., 3.0F, pitch)}). */
    public static final float VOLUME = 3.0F;

    /** {@code (note - 12) / 12.0}: the pitch exponent of {@code NoteBlock#getPitchFromNote}. */
    public static final int PITCH_PIVOT = 12;
    public static final double PITCH_STEP = 12.0;

    private G26NotePlan() {}

    /**
     * {@code (int) ((noise + 1.0) / 2.0 * 24.0)} of the original, clamped to the property's range.
     *
     * <p>The cast truncates towards zero, exactly like the original; the clamp is the port's addition,
     * because a 26.3 noise sample can reach {@code 1.0} and the original's {@code (int)} would then be
     * 24 (valid) or 25 (invalid state, {@code setValue} would throw).
     */
    public static int noteFor(double toneNoise) {
        int note = (int) ((toneNoise + 1.0) / 2.0 * TONE_STEPS);
        return Math.max(0, Math.min(MAX_NOTE, note));
    }

    /**
     * {@code (int) ((noise + 1.0) / 2.0 * instruments.length)} of the original, clamped to a valid
     * index.
     */
    public static int instrumentIndexFor(double instrumentNoise, int instruments) {
        if (instruments <= 0) {
            return 0;
        }
        int index = (int) ((instrumentNoise + 1.0) / 2.0 * instruments);
        return Math.max(0, Math.min(instruments - 1, index));
    }

    /**
     * The pitch vanilla plays for a note: {@code (float) Math.pow(2.0, (note - 12) / 12.0)}.
     *
     * <p>Same formula as 20w14's {@code NoteBlock#triggerEvent} and as 26.3's
     * {@code NoteBlock#getPitchFromNote}; kept here so it can be unit tested without a block.
     */
    public static float pitchFor(int note) {
        return (float) Math.pow(2.0, (note - PITCH_PIVOT) / PITCH_STEP);
    }

    /** True when a note block may start a chain on this tick ({@code random.nextInt(10) == 0}). */
    public static boolean startsChain(RandomSource random) {
        return random.nextInt(STARTS_PER_TICK_ROLL) == 0;
    }

    /** True when the chain continues to a neighbour ({@code random.nextInt(5) != 0}, i.e. 4/5). */
    public static boolean chainContinues(RandomSource random) {
        return random.nextInt(CHAIN_CHANCE_IN_FIVE) != 0;
    }

    /** The delay to the next note block: {@code 1 + random.nextInt(6)}. */
    public static int chainDelay(RandomSource random) {
        return 1 + random.nextInt(CHAIN_DELAY_BOUND);
    }

    /**
     * The horizontal direction of the next note block ({@code NORTH, SOUTH, EAST, WEST}).
     *
     * <p>The original shuffles the four directions and takes the first neighbour that is a note block;
     * the ticker asks this method for the candidates in order and takes the first one that exists, so
     * the caller gets the whole list.
     */
    public static int chainDirection(RandomSource random) {
        return random.nextInt(CHAIN_DIRECTIONS);
    }

    /** The {@code dx} of a chain direction: {@code 0, 0, +1, -1}. */
    public static int directionX(int direction) {
        return switch (Math.floorMod(direction, CHAIN_DIRECTIONS)) {
            case 2 -> 1;
            case 3 -> -1;
            default -> 0;
        };
    }

    /** The {@code dz} of a chain direction: {@code -1, +1, 0, 0}. */
    public static int directionZ(int direction) {
        return switch (Math.floorMod(direction, CHAIN_DIRECTIONS)) {
            case 0 -> -1;
            case 1 -> 1;
            default -> 0;
        };
    }

    /** A uniform offset in {@code [-radius, radius]}, for picking a listener's note block. */
    public static int randomOffset(RandomSource random, int radius) {
        return random.nextInt(2 * radius + 1) - radius;
    }

    /** The note/instrument pair of one column, as the generator writes it. */
    public record Column(int instrumentIndex, int note) {}

    /**
     * The column state of one block position: both noises, in the original's order and scaling.
     *
     * @param toneNoise       {@code toneNoise.getValue(x, z, false)}
     * @param instrumentNoise {@code instrumentNoise.getValue(x/4, z/4, false)}
     * @param instruments     {@code NoteBlockInstrument.values().length}
     */
    public static Column column(double toneNoise, double instrumentNoise, int instruments) {
        return new Column(instrumentIndexFor(instrumentNoise, instruments), noteFor(toneNoise));
    }

    /** The four chain candidates of a position, in the original's direction order. */
    public static List<int[]> chainOffsets() {
        return List.of(
                new int[] {0, 0, -1},
                new int[] {0, 0, 1},
                new int[] {1, 0, 0},
                new int[] {-1, 0, 0});
    }

    /** {@code notes(y=0, starts 1/10, chain 4/5 every 1..6 ticks)} as a one-liner. */
    public static String describe() {
        return "notes(y=" + NOTE_Y + ", start=1/" + STARTS_PER_TICK_ROLL + ", chain=4/"
                + CHAIN_CHANCE_IN_FIVE + ", delay=1.." + CHAIN_DELAY_BOUND + ")";
    }
}
