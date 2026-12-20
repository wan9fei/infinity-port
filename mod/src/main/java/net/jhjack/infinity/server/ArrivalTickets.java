package net.jhjack.infinity.server;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Protect a landing during transfer. Once the vanilla portal ticket expires, player
 * tracking alone determines whether the area stays loaded. Never touches /forceload. */
public final class ArrivalTickets {
    private ArrivalTickets() {}

    public static void hold(ServerLevel level, BlockPos feet) {
        level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(feet), 3);
    }
}
