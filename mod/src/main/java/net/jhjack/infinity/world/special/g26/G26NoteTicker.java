package net.jhjack.infinity.world.special.g26;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;

/**
 * The self-playing note layer of 20w14inf's {@code G26} ({@code /warp notes}).
 *
 * <h2>What the original does</h2>
 * Nothing in {@code G26.java}: the performance comes from 20w14's patched vanilla
 * {@code NoteBlock}, whose {@code randomTick} starts a tune and whose {@code tick} passes it to a
 * neighbouring note block 1–6 ticks later on four out of five attempts. See
 * {@link G26NotePlan} for the deobfuscated body and the constants.
 *
 * <h2>Why this class instead of a {@code NoteBlock} mixin</h2>
 * Patching vanilla {@code NoteBlock} would make <b>every</b> note block of every dimension of the
 * server play by itself, which is a much wider change than one dimension asks for (and impossible to
 * review from a batch package). This ticker reproduces the audible result with the original's numbers
 * and keeps it scoped:
 *
 * <ul>
 *   <li>a chain starts with probability 1/10 per tick ({@link G26NotePlan#startsChain});</li>
 *   <li>it starts at a random note block within {@link G26NotePlan#LISTENER_RADIUS} blocks of a random
 *       non-spectator player in the dimension — the original's random tick also needs a loaded chunk,
 *       i.e. a player;</li>
 *   <li>each note then walks to a neighbouring note block 1–6 ticks later, with probability 4/5
 *       ({@link G26NotePlan#chainContinues}, {@link G26NotePlan#chainDelay});</li>
 *   <li>the note is played with the vanilla formula — instrument from the block state, pitch from
 *       {@code NoteBlock#getPitchFromNote}, volume {@code 3.0}, {@code SoundSource.RECORDS}.</li>
 * </ul>
 *
 * <p><b>Spectator mode:</b> the audience is {@code level.getPlayers(player -> !player.isSpectator())}.
 * With no such player the queue is dropped and nothing plays, which is the observed 20w14 behaviour
 * ("spectator mode stops it").
 *
 * <p>Registered once from {@link G26Dimension#register()} through
 * {@code ServerTickEvents.END_LEVEL_TICK} (the per-level tick of Fabric API 4.x).
 */
public final class G26NoteTicker {

    /** Upper bound of the chain queue, so a stuck chain can never grow without limit. */
    public static final int MAX_SCHEDULED = 256;

    /** Upper bound of notes played per tick (a long chain may be several notes deep). */
    public static final int MAX_NOTES_PER_TICK = 8;

    /** The queue ordered by the tick a note is due. */
    private static final PriorityQueue<Scheduled> QUEUE =
            new PriorityQueue<>(Comparator.comparingLong(Scheduled::tick));

    /** Guards the single {@code END_WORLD_TICK} registration. */
    private static boolean registered;

    private G26NoteTicker() {}

    /** A note block that is due at {@code tick}. */
    public record Scheduled(long tick, BlockPos pos) {}

    /** Registers the end-of-level-tick hook exactly once. */
    public static void register() {
        if (registered) {
            return;
        }
        try {
            ServerTickEvents.END_LEVEL_TICK.register(G26NoteTicker::onEndLevelTick);
            registered = true;
            InfinityMod.LOGGER.info("[g26] note performance clock registered (END_LEVEL_TICK, {})",
                    G26NotePlan.describe());
        } catch (Throwable t) {
            // A missing event API must not take the whole dimension down (bootstrap catches per class,
            // but then the dimension itself would not register).
            InfinityMod.LOGGER.warn("[g26] could not register the note performance clock: {}",
                    t.toString());
        }
    }

    /** True once {@link #register()} ran (tests / diagnostics). */
    public static boolean isRegistered() {
        return registered;
    }

    /**
     * The Fabric hook: only the {@code notes} dimension ticks the performance.
     *
     * <p>The dimension id is decoded through {@link DimensionManager#idFromKey}, the same parser the
     * rest of the mod uses, so a renamed or foreign level is ignored instead of guessed.
     */
    static void onEndLevelTick(ServerLevel level) {
        if (DimensionManager.idFromKey(level.dimension()) != SpecialDimensionIds.G26) {
            return;
        }
        tick(level);
    }

    /**
     * One tick of the performance.
     *
     * <p>Package-visible and level-injected so it can be reasoned about (and unit tested with a mock
     * level) without a running server.
     */
    static void tick(ServerLevel level) {
        List<ServerPlayer> audience = new ArrayList<>(
                level.getPlayers(player -> !player.isSpectator()));
        if (audience.isEmpty()) {
            // Nothing to play for: 20w14 stops as soon as the last player watches in spectator mode.
            if (!QUEUE.isEmpty()) {
                QUEUE.clear();
                InfinityMod.LOGGER.debug("[g26] no non-spectator player left; the tune stops");
            }
            return;
        }

        long now = level.getGameTime();
        RandomSource random = level.getRandom();

        // 1. The original's random tick: 1/10 of the ticks start a new chain.
        if (G26NotePlan.startsChain(random)) {
            ServerPlayer listener = audience.get(random.nextInt(audience.size()));
            startChain(level, listener, random, now);
        }

        // 2. Play everything that is due, in tick order.
        int played = 0;
        while (played < MAX_NOTES_PER_TICK) {
            Scheduled due = QUEUE.peek();
            if (due == null || due.tick() > now) {
                break;
            }
            QUEUE.poll();
            played += play(level, due, random);
        }
    }

    /** Schedules a random note block around {@code listener} as the start of a chain. */
    private static void startChain(ServerLevel level, ServerPlayer listener, RandomSource random,
                                   long now) {
        BlockPos listenerPos = listener.blockPosition();
        BlockPos pos = new BlockPos(
                listenerPos.getX() + G26NotePlan.randomOffset(random, G26NotePlan.LISTENER_RADIUS),
                G26NotePlan.NOTE_Y,
                listenerPos.getZ() + G26NotePlan.randomOffset(random, G26NotePlan.LISTENER_RADIUS));
        if (!isNoteBlock(level, pos)) {
            return;
        }
        schedule(now, pos);
    }

    /**
     * Plays one scheduled note and, on four out of five attempts, schedules a neighbouring note block.
     *
     * @return 1 when a sound was played, 0 when the position is gone (unloaded / no longer a note
     *         block / blocked above, the original's {@code playNote} rule)
     */
    private static int play(ServerLevel level, Scheduled due, RandomSource random) {
        BlockPos pos = due.pos();
        if (!isNoteBlock(level, pos)) {
            return 0;
        }
        BlockState state = level.getBlockState(pos);
        // 20w14's playNote: only a note block with air above is audible.
        if (!level.getBlockState(pos.above()).isAir()) {
            return 0;
        }
        NoteBlockInstrument instrument = state.getValue(NoteBlock.INSTRUMENT);
        int note = state.getValue(NoteBlock.NOTE);
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                instrument.getSoundEvent(), SoundSource.RECORDS, G26NotePlan.VOLUME,
                NoteBlock.getPitchFromNote(note));

        // The chain: 4/5, one of the four horizontal neighbours that is a note block, 1..6 ticks later.
        if (G26NotePlan.chainContinues(random)) {
            int first = G26NotePlan.chainDirection(random);
            for (int offset = 0; offset < G26NotePlan.CHAIN_DIRECTIONS; offset++) {
                int direction = (first + offset) % G26NotePlan.CHAIN_DIRECTIONS;
                BlockPos next = pos.offset(G26NotePlan.directionX(direction), 0,
                        G26NotePlan.directionZ(direction));
                if (isNoteBlock(level, next)) {
                    schedule(due.tick() + G26NotePlan.chainDelay(random), next);
                    break;
                }
            }
        }
        return 1;
    }

    /** True when the chunk is loaded and the position holds a note block. */
    private static boolean isNoteBlock(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() == Blocks.NOTE_BLOCK;
    }

    /** Adds a note to the queue unless it is full. */
    private static void schedule(long tick, BlockPos pos) {
        if (QUEUE.size() >= MAX_SCHEDULED) {
            InfinityMod.LOGGER.debug("[g26] chain queue full ({}); dropping {}", MAX_SCHEDULED, pos);
            return;
        }
        QUEUE.add(new Scheduled(tick, pos.immutable()));
    }

    /** The number of notes waiting to be played (tests / diagnostics). */
    public static int queued() {
        return QUEUE.size();
    }

    /** Drops the queue (tests / shutdown). */
    public static void clear() {
        QUEUE.clear();
    }
}
