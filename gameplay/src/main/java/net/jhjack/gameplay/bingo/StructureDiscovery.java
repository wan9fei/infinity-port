package net.jhjack.gameplay.bingo;

import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/** One local pass per runner, not one location predicate per structure on every player.
 * Only use FULL chunks that are already loaded. Never place tickets or perform a locate. */
final class StructureDiscovery {
    private StructureDiscovery() {}

    static void tick(MinecraftServer server) {
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || (server.getTickCount() + player.getId()) % 5 != 0
                    || !TeamAdvancementSync.canEarnTask(player)) continue;
            check(player, player.level(), player.blockPosition());
        }
    }

    private static Identifier goal(ServerLevel level, Structure structure) {
        if (structure instanceof UndergroundLandmark regional) {
            return BingoDistribution.structureGoal(regional.typeName());
        }
        if (structure instanceof BiomeWrapperStructure old) structure = old.delegate().value();
        var key = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getKey(structure);
        return key != null && key.getNamespace().equals("minecraft")
                ? BingoDistribution.structureGoal(key.getPath()) : null;
    }

    private static void check(ServerPlayer player, ServerLevel level, BlockPos pos) {
        var chunks = level.getChunkSource();
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        // Include neighboring pieces across chunk boundaries. Solid or buried pieces
        // (notably a buried treasure chest) cannot be entered like a building.
        for (int cx = (x - 2) >> 4; cx <= (x + 2) >> 4; cx++) {
            for (int cz = (z - 2) >> 4; cz <= (z + 2) >> 4; cz++) {
                var chunk = chunks.getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var ref : chunk.getAllReferences().entrySet()) {
                    Structure structure = ref.getKey();
                    Identifier id = goal(level, structure);
                    if (id == null) continue;
                    var task = level.getServer().getAdvancements().get(id);
                    if (task == null || player.getAdvancements().getOrStartProgress(task).isDone()) continue;
                    var it = ref.getValue().iterator();
                    while (it.hasNext()) {
                        long packed = it.nextLong();
                        var origin = chunks.getChunkNow(ChunkPos.getX(packed), ChunkPos.getZ(packed));
                        if (origin == null) continue;
                        var start = origin.getStartForStructure(structure);
                        if (start != null && start.isValid() && nearPiece(start, x, y, z)) {
                            player.getAdvancements().award(task, "event");
                            break;
                        }
                    }
                }
            }
        }
    }

    private static boolean nearPiece(StructureStart start, int x, int y, int z) {
        if (!start.getBoundingBox().intersects(x-2, y-2, z-2, x+2, y+2, z+2)) return false;
        for (var piece : start.getPieces()) {
            if (piece.getBoundingBox().intersects(x-2, y-2, z-2, x+2, y+2, z+2)) return true;
        }
        return false;
    }
}
