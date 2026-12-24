package net.jhjack.gameplay.speedrun;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

/** A placed workstation may be used, but should not turn into a recommendation to dismantle it. */
public final class PlacedBlocks {
    private static final Map<ServerLevel, PlacedBlocks> LEVELS = new IdentityHashMap<>();
    private final Long2ObjectLinkedOpenHashMap<Block> recent = new Long2ObjectLinkedOpenHashMap<>();

    private PlacedBlocks() {}

    static void register() {
        ServerLevelEvents.UNLOAD.register((server, level) -> LEVELS.remove(level));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            var placed = LEVELS.get(level);
            if (placed != null) placed.recent.remove(pos.asLong());
        });
    }

    static void clear() { LEVELS.clear(); }

    static PlacedBlocks in(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new PlacedBlocks());
    }

    public static void remember(ServerLevel level, BlockPos pos, Block block) {
        if (!Speedrun.tracking()) return;
        var recent = in(level).recent;
        recent.putAndMoveToLast(pos.asLong(), block);
        if (recent.size() > 4096) recent.removeFirst();
    }

    boolean contains(BlockPos pos, Block block) {
        if (recent.isEmpty()) return false;
        var placed = recent.get(pos.asLong());
        if (placed == block) return true;
        // A new product (waxed copper, stripped log, concrete) may now be harvested.
        if (placed != null) recent.remove(pos.asLong());
        return false;
    }
}

