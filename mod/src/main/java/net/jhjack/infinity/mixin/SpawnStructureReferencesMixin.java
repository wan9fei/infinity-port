package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Map;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Natural spawning asks repeatedly for the same chunk in one tick. The vanilla method
 * returns a live read-only view of its structure references, independent of Y, category
 * and exact position. Keep just that view. All spawn overrides and position-dependent
 * environment queries are still evaluated by vanilla on every call.
 */
@Mixin(ChunkGenerator.class)
abstract class SpawnStructureReferencesMixin {
    @Unique private Map<Structure, LongSet> infinity$references;
    @Unique private StructureManager infinity$lastManager;
    @Unique private int infinity$lastTick;
    @Unique private int infinity$lastChunkX;
    @Unique private int infinity$lastChunkZ;

    @WrapOperation(method = "getMobsAt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/StructureManager;getAllStructuresAt(Lnet/minecraft/core/BlockPos;)Ljava/util/Map;"))
    private Map<Structure, LongSet> infinity$references(StructureManager manager, BlockPos pos,
            Operation<Map<Structure, LongSet>> query, Level level) {
        if (!((Object) this instanceof RandomNoiseChunkGenerator) || !(level instanceof ServerLevel serverLevel)
                || !serverLevel.getServer().isSameThread() || manager != serverLevel.structureManager()) {
            return query.call(manager, pos);
        }
        int tick = serverLevel.getServer().getTickCount();
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        if (infinity$lastManager == manager && infinity$lastTick == tick
                && infinity$lastChunkX == x && infinity$lastChunkZ == z) return infinity$references;
        var map = query.call(manager, pos);
        infinity$lastManager = manager;
        infinity$lastTick = tick;
        infinity$lastChunkX = x;
        infinity$lastChunkZ = z;
        infinity$references = map;
        return map;
    }
}
