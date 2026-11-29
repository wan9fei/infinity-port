package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.ticks.SavedTick;

/**
 * The bridge that lets {@code LevelChunk} drop the gravity-block ticks a chunk brought with it when
 * it started ticking.
 *
 * <p>Implemented by {@code LevelChunkTicksPendingMixin}. The pending tick list of a
 * {@code LevelChunkTicks} is private and can hold both kinds of "tick that existed before this chunk
 * ever ticked": the ticks a proto chunk scheduled during generation ({@code ProtoChunk#unpackBlockTicks}
 * copies them into the container's pending list) and the {@code block_ticks} persisted in a saved
 * chunk. Both are generation/persistence artefacts, not player actions, so a random dimension freezes
 * them (see {@link GravityTickGuard}).
 *
 * <h2>Why the list is replaced, not mutated</h2>
 *
 * <p>{@code LevelChunkTicks}' constructor owns the list the caller passed and the deserialiser hands
 * it an immutable one. M36.8's implementation filtered it in place with
 * {@link java.util.Iterator#remove()}, which threw
 * {@code UnsupportedOperationException: ImmutableCollections.ListItr.remove} the moment a loaded chunk
 * in a random dimension had a pending gravity tick. The exception happened inside
 * {@code LevelChunk#unpackTicks}, i.e. <b>while the chunk was being activated</b>: 26.3 then wrote a
 * {@code Minecraft Chunk IO Error Report} ("Chunk load failure") and the chunk failed to load
 * (observed on the live server on 2026-11-23 00:32-00:54, ten reports). The fix therefore returns a
 * new filtered list and lets the mixin swap the field, so no mutable-list assumption is made.
 */
public interface GravityTickContainer {

    /**
     * The result of a pending-tick filter.
     *
     * @param kept    the entries that survive, in their original order (never {@code null})
     * @param dropped how many pending ticks were {@link Fallable} gravity ticks
     */
    record Filtered(List<SavedTick<?>> kept, int dropped) {

        /** Whether anything was removed (the caller only replaces the list then). */
        public boolean changed() {
            return this.dropped > 0;
        }
    }

    /**
     * Removes every pending tick whose scheduled type is a {@link Fallable} gravity block by replacing
     * the chunk's pending list with {@link Filtered#kept()}.
     *
     * @return how many ticks were removed
     */
    int infinity$dropPendingFallables();

    /**
     * The pure filter, used by the {@code LevelChunkTicks} mixin and by the unit test.
     *
     * <p>Deliberately <b>non-mutating</b>: the input list may be {@code List.of(...)} /
     * {@code List.copyOf(...)} and is left untouched. A {@code null} or empty list yields an empty
     * {@link Filtered result}.
     */
    static Filtered filter(List<?> pendingTicks) {
        if (pendingTicks == null || pendingTicks.isEmpty()) {
            return new Filtered(List.of(), 0);
        }
        List<SavedTick<?>> kept = new ArrayList<>(pendingTicks.size());
        int dropped = 0;
        for (Object entry : pendingTicks) {
            if (entry instanceof SavedTick<?> savedTick && savedTick.type() instanceof Fallable) {
                dropped++;
            } else if (entry instanceof SavedTick<?> savedTick) {
                kept.add(savedTick);
            } else {
                // Not expected: a pending list only holds SavedTick<?>. Keep the entry so a future
                // vanilla change never silently drops a tick that is not ours.
                throw new IllegalStateException("pending tick list held " + entry);
            }
        }
        return new Filtered(kept, dropped);
    }
}
