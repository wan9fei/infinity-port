package net.jhjack.infinity.mixin;

import java.util.List;
import net.jhjack.infinity.server.GravityTickContainer;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Exposes the pending tick list of a {@code LevelChunkTicks} so a chunk that starts ticking in a
 * random dimension can drop the gravity-block ticks it brought with it (M36.8).
 *
 * <h2>What is in the pending list</h2>
 *
 * <p>{@code LevelChunkTicks} keeps the ticks that existed before the chunk became block-ticking in a
 * private {@code pendingTicks} list, and {@code unpack(long currentTick)} converts them into live
 * scheduled ticks. Two writers fill it:
 *
 * <ul>
 *   <li>{@code ProtoChunk#unpackBlockTicks()} - ticks a feature explicitly scheduled during
 *       generation, moved into the {@code LevelChunk} when the chunk reaches {@code FULL};</li>
 *   <li>{@code SerializableChunkData} - the {@code block_ticks} persisted in the chunk NBT. A sand
 *       dimension generated before M36.8 can therefore come back with tens of thousands of pending
 *       falling-block ticks (the M36.7 incident measured 60,075 block ticks firing when the player
 *       arrived).</li>
 * </ul>
 *
 * <p>Neither is a player action, so {@code LevelChunkLoadedGravityTicksMixin} drops them before
 * {@code unpack} turns them into physics. This mixin only adds the accessor; the decision (random
 * dimension + switch) lives in {@code GravityTickGuard#dropLoadedTicks}.
 *
 * <h2>Replacing the list</h2>
 *
 * <p>M36.8 tried to remove entries in place, but the list is supplied by the caller and a loaded
 * chunk's list is immutable, so {@code Iterator#remove()} threw inside {@code unpackTicks} and the
 * chunk failed to load (2026-11-23 live evidence: ten {@code Chunk load failure} reports). The field
 * is <b>not final</b>, so the fixed version swaps in a filtered copy instead of mutating. The
 * package-visible {@link GravityTickContainer#filter(List)} keeps the filter testable on a plain
 * {@link SavedTick} list without a world.
 *
 * <h2>Generic shadow</h2>
 *
 * <p>The target is a generic class ({@code LevelChunkTicks<T>}); a shadow field must match the
 * <b>erased</b> descriptor, so the shadow is declared raw ({@code List}).
 */
@Mixin(LevelChunkTicks.class)
public abstract class LevelChunkTicksPendingMixin implements GravityTickContainer {

    @SuppressWarnings("rawtypes")
    @Shadow
    @Nullable
    private List pendingTicks;

    @Override
    public int infinity$dropPendingFallables() {
        GravityTickContainer.Filtered filtered = GravityTickContainer.filter(this.pendingTicks);
        if (filtered.changed()) {
            // The list is private but not final; swapping it is the only safe way to drop entries
            // when the previous owner handed us an immutable list (see the class javadoc).
            this.pendingTicks = filtered.kept();
        }
        return filtered.dropped();
    }
}
