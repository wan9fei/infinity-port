package net.jhjack.infinity.mixin;

import java.util.stream.Stream;
import net.jhjack.infinity.server.SpawnCensus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * M41-A 生成普查：区块生成完成后进入世界的实体（结构模板实体等）。
 *
 * <p>26.3 的 {@code ServerLevel#addWorldGenChunkEntities(Stream<Entity>)} 是「生成期写进
 * {@code ProtoChunk} 的实体」在区块到达 FULL 状态时唯一的入口，由
 * {@code ChunkStatusTasks#postLoadProtoChunk} 调用。这里把参数流替换成一个旁路计数的流：
 * <ul>
 *   <li>区块生成初始自然生物在 {@code NaturalSpawner} 注入点已经计过（UUID 去重集合），跳过；</li>
 *   <li>其余实体记作 {@code STRUCTURE}（主要是结构模板实体）。</li>
 * </ul>
 * 之所以用 {@code @ModifyVariable} 而不是对 {@code StructureTemplate#placeEntities} 做
 * {@code @WrapOperation}：后者的 {@code addFreshEntityWithPassengers} 调用在 lambda 里，注入点扫
 * 不到，M41 第一次部署因此崩在一次区块加载上（见报告「风险」）。
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelWorldGenEntitiesCensusMixin {

    @ModifyVariable(method = "addWorldGenChunkEntities", at = @At("HEAD"), argsOnly = true)
    private Stream<Entity> infinity$spawnCensusWorldGenEntities(Stream<Entity> loaded) {
        return SpawnCensus.censusWorldGenEntities((ServerLevel) (Object) this, loaded);
    }
}
