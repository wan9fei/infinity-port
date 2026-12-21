package net.jhjack.infinity.worldgen.random;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MobCategory;
import org.jspecify.annotations.Nullable;

/** One server-thread draw. The first membership check can use the list the mob was drawn from. */
public final class SpawnChoice<T> {
    private Object manager;
    private int tick;
    private MobCategory category;
    private BlockPos cursor;
    private long packed;
    private T value;

    public void remember(Object manager, int tick, MobCategory category, BlockPos pos, T value) {
        this.manager = manager;
        this.tick = tick;
        this.category = category;
        this.cursor = pos;
        this.packed = pos.asLong();
        this.value = value;
    }

    public @Nullable T take(Object manager, int tick, MobCategory category, BlockPos pos) {
        T found = this.manager == manager && this.tick == tick && this.category == category
                && this.cursor == pos && this.packed == pos.asLong() ? value : null;
        clear();
        return found;
    }

    public void clear() {
        manager = null;
        cursor = null;
        value = null;
    }
}
