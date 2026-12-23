package net.jhjack.infinity.server;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** A terrain palette can write these blocks straight into a chunk, without creating a POI. */
public final class TerrainPoi {
    private TerrainPoi() {}

    static boolean inTerrainPool(BlockState state) {
        return state.is(Blocks.LODESTONE) || state.is(Blocks.CARTOGRAPHY_TABLE)
                || state.is(Blocks.FLETCHING_TABLE) || state.is(Blocks.LOOM) || state.is(Blocks.SMITHING_TABLE);
    }

    /** Keep the vanilla removal for normal worlds and POIs outside the terrain palette. */
    public static boolean queueRemoval(ServerLevel level, BlockPos pos, BlockState oldState,
            Optional<Holder<PoiType>> previous) {
        if (previous.isEmpty() || !inTerrainPool(oldState) || !RandomDimensions.isRandomDimension(level)) {
            return false;
        }

        // A village can replace part of a raw roof. Read the index on the server thread,
        // in the same queue position as vanilla's removal, before any replacement is added.
        var at = pos.immutable();
        level.getServer().execute(() -> {
            var pois = level.getPoiManager();
            if (previous.equals(pois.getType(at))) {
                pois.remove(at);
                level.debugSynchronizers().dropPoi(at);
            }
        });
        return true;
    }
}
