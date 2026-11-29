package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.SpawnCensus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M41-A 生成普查的<b>唯一权威计数漏斗</b>。
 *
 * <p>26.3 里所有「把实体加进一个活着的 {@link ServerLevel}」的路径最终都走
 * {@code ServerLevel#addEntity(Entity)}：{@code addFreshEntity}（{@code /summon}、繁殖、僵尸增援/
 * 转换、投射物、掉落物）、{@code addFreshEntityWithPassengers}（自然刷怪、结构模板实体、
 * 刷怪笼调用的 {@code tryAddFreshEntityWithPassengers} 也落到这里）。所以在它的 {@code RETURN}
 * 处计数即在每个实体上只计一次；只在返回 {@code true}（实体真的被 entity manager 接受）时计数，
 * 避免把「已标记 removed」或 UUID 冲突的失败尝试算进去。
 *
 * <p>区块生成初始生物不经过这里（它们由 {@code PersistentEntitySectionManager#addWorldGenChunkEntities}
 * 进入世界），由 {@link NaturalSpawnerMixin} 的区块生成注入点单独计数，见
 * {@link SpawnCensus#onChunkGeneration}。
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelCensusMixin {

    @Inject(method = "addEntity", at = @At("RETURN"))
    private void infinity$spawnCensus(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return;
        }
        SpawnCensus.onEntityAdded((ServerLevel) (Object) this, entity);
    }
}
