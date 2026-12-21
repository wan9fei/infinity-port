package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Optional;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.server.SpawnCensus;
import net.jhjack.infinity.server.SpawnCensusSource;
import net.jhjack.infinity.worldgen.RandomMobVariants;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 随机维度的自然生成生物变种（M34，M35 泛化为全生物数据驱动表）在 {@code NaturalSpawner} 的
 * <b>两条</b>放行点介入。
 *
 * <h2>为什么是这两处</h2>
 * 26.3 的 {@code NaturalSpawner} 只有两个地方把新生物真正加入世界：
 *
 * <ul>
 *   <li>{@code spawnCategoryForPosition(...)} —— 常驻自然刷怪
 *       （{@code ServerLevel.addFreshEntityWithPassengers}，{@code invokevirtual}）；</li>
 *   <li>{@code spawnMobsForChunkGeneration(...)} —— 区块生成时的初始生物
 *       （{@code ServerLevelAccessor.addFreshEntityWithPassengers}，{@code invokeinterface}，
 *       生成期 receiver 是 {@code WorldGenRegion}）。</li>
 * </ul>
 *
 * <p>两处都在 {@code finalizeSpawn} 之后、实体真正入世界之前，这是唯一「已经拿到
 * {@code Mob} 实例、还没有把基础实体发给客户端」的窗口。{@code /summon}、刷怪蛋、刷怪笼、
 * 结构模板生成都不经过 {@code NaturalSpawner}，所以天然不受影响。
 *
 * <h2>替换语义（M35）</h2>
 * {@link RandomMobVariants#applyNaturalSpawn} 返回的 {@code Outcome#entity()} 可能<b>不是</b>传入
 * 的实体：{@code entity_replace} 组（僵尸→尸壳/溺尸、骷髅→流浪者/沼骸/焦骸、骆驼→骆驼尸壳、
 * 鹦鹉螺→僵尸鹦鹉螺）会造一个新实体、复制位置与朝向并 {@code discard()} 原实体，此时这里把<b>新</b>
 * 实体交给 {@code original.call(...)}，原实体永远不会进入世界。数据变种 / baby / 旗标 / setter
 * 组则原地改同一个实例并返回它，行为与 M34 完全一致。
 *
 * <h2>为什么用 {@code @WrapOperation} 而不是 {@code @Inject + @Local}</h2>
 * 26.3 的 merged jar 被剥掉了调试信息（{@code javap -l} 既没有 {@code LineNumberTable} 也没有
 * {@code LocalVariableTable}），Mixin Extras 的 {@code @Local} 依赖局部变量表，在这里取不到
 * {@code Mob mob}。{@code @WrapOperation} 以调用参数（receiver + {@code Entity}）拿到对象，不依赖
 * 局部变量表；它还能把替换后的实体作为新的调用参数传给原版（{@code @Redirect} 做不到「换参数」），
 * 并且能与其它 mod 对同一调用点的包装共存（链式调用 {@code original}）。
 *
 * <p>{@code require} 取 mixin 配置的 {@code injectors.defaultRequire: 1}：26.3 是钉死版本，方法
 * 描述符一旦变化应当让启动失败，而不是安静地丢掉变种。
 */
@Mixin(NaturalSpawner.class)
public class NaturalSpawnerMixin {

    @Shadow
    private static WeightedList<MobSpawnSettings.SpawnerData> mobsAt(
            ServerLevel level, StructureManager structures, ChunkGenerator generator,
            MobCategory category, BlockPos pos) {
        throw new AssertionError();
    }

    // In 26.3 getRandomSpawnMobAt fetches the biome for every category, but only reads
    // it for REDUCED_WATER_AMBIENT_SPAWNS. Keep that branch entirely vanilla, including
    // its extra random draw. For the others use vanilla's fortress/structure/table
    // resolver and the same RNG, without a redundant 8-corner biome lookup.
    @Inject(method = "getRandomSpawnMobAt", at = @At("HEAD"), cancellable = true, require = 1)
    private static void infinity$skipUnusedBiomeLookup(ServerLevel level, StructureManager structures,
            ChunkGenerator generator, MobCategory category, RandomSource random, BlockPos pos,
            CallbackInfoReturnable<Optional<MobSpawnSettings.SpawnerData>> cir) {
        if (category != MobCategory.WATER_AMBIENT && generator instanceof RandomNoiseChunkGenerator terrain) {
            var table = mobsAt(level, structures, generator, category, pos);
            var drawn = table.getRandom(random);
            if (drawn.isPresent() && level.getServer().isSameThread()) {
                terrain.spawnChoice().remember(structures, level.getServer().getTickCount(), category, pos, table);
            }
            cir.setReturnValue(drawn);
        }
    }

    // The first candidate is checked at the identical mutable cursor immediately after selection.
    // Preserve the vanilla list.contains check, overrides, spawn rules and random sequence.
    @WrapOperation(method = "canSpawnMobAt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/NaturalSpawner;mobsAt(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/chunk/ChunkGenerator;"
                    + "Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/core/BlockPos;)"
                    + "Lnet/minecraft/util/random/WeightedList;"), require = 1)
    private static WeightedList<MobSpawnSettings.SpawnerData> infinity$reuseDrawnList(ServerLevel level,
            StructureManager structures, ChunkGenerator generator, MobCategory category, BlockPos pos,
            Operation<WeightedList<MobSpawnSettings.SpawnerData>> query) {
        if (generator instanceof RandomNoiseChunkGenerator terrain && level.getServer().isSameThread()) {
            var choice = terrain.spawnChoice().take(structures, level.getServer().getTickCount(), category, pos);
            if (choice != null) return choice;
        }
        return query.call(level, structures, generator, category, pos);
    }

    // A failed preliminary check can skip canSpawnMobAt altogether. End reuse at this candidate.
    @ModifyReturnValue(method = "isValidSpawnPostitionForType", at = @At("RETURN"), require = 1)
    private static boolean infinity$clearChoice(boolean valid, ServerLevel level, MobCategory category,
            StructureManager structures, ChunkGenerator generator) {
        if (generator instanceof RandomNoiseChunkGenerator terrain && level.getServer().isSameThread()) {
            terrain.spawnChoice().clear();
        }
        return valid;
    }

    /**
     * {@code spawnCategoryForPosition(MobCategory, ServerLevel, ChunkAccess, BlockPos,
     * SpawnPredicate, AfterSpawnCallback)} — the persistent-spawn path.
     */
    private static final String SPAWN_CATEGORY_FOR_POSITION =
            "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/chunk/ChunkAccess;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;"
                    + "Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V";

    /**
     * {@code spawnMobsForChunkGeneration(ServerLevelAccessor, BlockPos, ChunkPos, RandomSource)} —
     * the chunk-generation path.
     */
    private static final String SPAWN_MOBS_FOR_CHUNK_GENERATION =
            "spawnMobsForChunkGeneration(Lnet/minecraft/world/level/ServerLevelAccessor;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/ChunkPos;"
                    + "Lnet/minecraft/util/RandomSource;)V";

    /** {@code invokevirtual} flavour: the persistent-spawn path has a real {@link ServerLevel}. */
    private static final String ADD_FRESH_ENTITY_ON_SERVER_LEVEL =
            "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers("
                    + "Lnet/minecraft/world/entity/Entity;)V";

    /** {@code invokeinterface} flavour: the chunk-generation path has a {@link ServerLevelAccessor}. */
    private static final String ADD_FRESH_ENTITY_ON_ACCESSOR =
            "Lnet/minecraft/world/level/ServerLevelAccessor;addFreshEntityWithPassengers("
                    + "Lnet/minecraft/world/entity/Entity;)V";

    /**
     * Persistent natural spawn: apply the deterministic variant chain (if the dimension/level
     * qualifies) and then let the vanilla call run on the resulting entity — the same instance for
     * data variants, a replacement for {@code entity_replace}.
     */
    @WrapOperation(
            method = SPAWN_CATEGORY_FOR_POSITION,
            at = @At(value = "INVOKE", target = ADD_FRESH_ENTITY_ON_SERVER_LEVEL))
    private static void infinity$applyVariantOnNaturalSpawn(ServerLevel level, Entity entity,
                                                            Operation<Void> original) {
        Entity toAdd = resolveNaturalSpawnEntity(level, entity);
        // M41-A 生成普查：常驻自然刷怪。只打来源标签，计数由 ServerLevel#addEntity 漏斗完成。
        SpawnCensus.enterSource(SpawnCensusSource.NATURAL);
        try {
            original.call(level, toAdd);
        } finally {
            SpawnCensus.exitSource();
        }
    }

    /**
     * Chunk-generation initial mobs: same hook, but the receiver is the generation accessor
     * ({@code WorldGenRegion} during generation). {@link RandomMobVariants#applyNaturalSpawn(
     * ServerLevelAccessor, Entity)} unwraps it through {@code RandomDimensions}.
     */
    @WrapOperation(
            method = SPAWN_MOBS_FOR_CHUNK_GENERATION,
            at = @At(value = "INVOKE", target = ADD_FRESH_ENTITY_ON_ACCESSOR))
    private static void infinity$applyVariantOnChunkGeneration(ServerLevelAccessor level,
                                                                 Entity entity,
                                                                 Operation<Void> original) {
        Entity toAdd = resolveNaturalSpawnEntity(level, entity);
        // M41-A 生成普查：区块生成初始生物。这些实体随 ProtoChunk 进入世界，不经过
        // ServerLevel#addEntity 漏斗，所以在这里直接累计（UUID 去重防止极端情况下重复计数）。
        SpawnCensus.onChunkGeneration(level, toAdd);
        original.call(level, toAdd);
    }

    /**
     * Applies random-dimension natural spawn variants and clears forced persistence on naturally
     * spawned {@link ElderGuardian} instances so they count toward the monster mob cap and
     * despawn normally instead of accumulating unboundedly (#1).
     */
    private static Entity resolveNaturalSpawnEntity(ServerLevelAccessor level, Entity entity) {
        RandomMobVariants.Outcome outcome = RandomMobVariants.applyNaturalSpawn(level, entity);
        Entity toAdd = outcome == null || outcome.entity() == null ? entity : outcome.entity();
        if (toAdd instanceof ElderGuardian mob
                && RandomDimensions.isRandomDimension(level)
                && mob instanceof MobPersistenceAccessorMixin accessor) {
            accessor.infinity$setPersistenceRequired(false);
        }
        return toAdd;
    }
}
