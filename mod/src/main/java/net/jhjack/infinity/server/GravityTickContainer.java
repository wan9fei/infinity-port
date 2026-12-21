package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.ticks.SavedTick;
import org.jspecify.annotations.Nullable;

/**
 * Read-only access to the pending tick list supplied by ProtoChunk or saved chunk data.
 * Never mutate the original, which can be immutable. Replacing only the list would leave
 * the schedule's per-position deduplication index stale in both vanilla and Lithium.
 */
public interface GravityTickContainer {
    @Nullable List<SavedTick<?>> infinity$pendingTicks();

    record Filtered(List<SavedTick<?>> kept, int dropped) {
        public boolean changed() {
            return dropped > 0;
        }
    }

    static Filtered filter(@Nullable List<? extends SavedTick<?>> source) {
        if (source == null || source.isEmpty()) return new Filtered(List.of(), 0);
        List<SavedTick<?>> kept = new ArrayList<>(source.size());
        for (SavedTick<?> tick : source) {
            if (!(tick.type() instanceof Fallable)) kept.add(tick);
        }
        return new Filtered(kept, source.size() - kept.size());
    }
}
