package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.jhjack.infinity.server.SpawnCensus;
import net.jhjack.infinity.server.SpawnCensusSource;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BaseSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * M41-A：把刷怪笼（{@code BaseSpawner}，普通刷怪笼 + 试炼刷怪笼共用的底层）生成的实体在普查里
 * 标成 {@link SpawnCensusSource#MOB_SPAWNER}。
 *
 * <p>只打标签、不计数：真正的计数发生在 {@code ServerLevel#addEntity} 漏斗
 * （{@link ServerLevelCensusMixin}）。{@code BaseSpawner#serverTick} 里对
 * {@code ServerLevel#tryAddFreshEntityWithPassengers} 的调用是 26.3 唯一把刷怪笼实体放出来的
 * 出口。
 */
@Mixin(BaseSpawner.class)
public abstract class BaseSpawnerCensusMixin {

    private static final String TRY_ADD_FRESH_ENTITY_WITH_PASSENGERS =
            "Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers("
                    + "Lnet/minecraft/world/entity/Entity;)Z";

    @WrapOperation(
            method = "serverTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE", target = TRY_ADD_FRESH_ENTITY_WITH_PASSENGERS))
    private boolean infinity$spawnCensusSpawner(ServerLevel level, Entity entity,
                                                Operation<Boolean> original) {
        SpawnCensus.enterSource(SpawnCensusSource.MOB_SPAWNER);
        try {
            return original.call(level, entity);
        } finally {
            SpawnCensus.exitSource();
        }
    }
}
