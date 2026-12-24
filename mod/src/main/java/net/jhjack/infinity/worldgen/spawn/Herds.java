package net.jhjack.infinity.worldgen.spawn;

import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.server.SpawnCensus;
import net.jhjack.infinity.server.SpawnCensusSource;
import net.jhjack.infinity.worldgen.RandomMobVariants;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import org.jspecify.annotations.Nullable;

/** Local, bounded grazing groups for random terrain. Never request a chunk or modify vanilla caps. */
public final class Herds {
    private static final List<EntityType<? extends Animal>> TYPES =
            List.of(EntityTypes.COW, EntityTypes.PIG, EntityTypes.SHEEP, EntityTypes.CHICKEN, EntityTypes.WOLF);

    private Herds() {}

    public static boolean common(EntityType<?> type) { return TYPES.contains(type); }

    public static boolean enabled(LevelAccessor world, EntitySpawnReason reason) {
        return (reason == EntitySpawnReason.NATURAL || reason == EntitySpawnReason.CHUNK_GENERATION)
                && InfinityConfig.animalsAnyGround() && RandomDimensions.isRandomDimension(world);
    }

    public static boolean safeFloor(LevelAccessor world, BlockPos feet) {
        BlockPos below = feet.below();
        var state = world.getBlockState(below);
        return state.getFluidState().isEmpty() && !state.is(Blocks.MAGMA_BLOCK)
                && !state.is(Blocks.CACTUS) && !state.is(Blocks.WITHER_ROSE)
                && state.isCollisionShapeFullBlock(world, below);
    }

    public static boolean underRoof(LevelAccessor world, BlockPos feet) {
        if (!(world instanceof ServerLevelAccessor accessor)) return false;
        var level = accessor.getLevel();
        var terrain = (RandomNoiseChunkGenerator) level.getChunkSource().getGenerator();
        return feet.getY() < terrain.herdCeiling();
    }

    public static void tick(ServerLevel level) {
        if (level.players().isEmpty() || !InfinityConfig.animalsAnyGround()
                || !RandomDimensions.isRandomDimension(level)
                || !level.getGameRules().get(GameRules.SPAWN_MOBS)) return;
        var terrain = (RandomNoiseChunkGenerator) level.getChunkSource().getGenerator();
        if (terrain.packedVoid() || terrain.inverted()) return;
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator()
                    || Math.floorMod(level.getServer().getTickCount() + player.getId(), HerdPolicy.INTERVAL) != 0) continue;
            replenish(level, terrain, player);
        }
    }

    private static void replenish(ServerLevel level, RandomNoiseChunkGenerator terrain, ServerPlayer player) {
        int[] counts = new int[TYPES.size()];
        int total = 0, other = 0;
        for (var animal : level.getEntitiesOfClass(Animal.class,
                player.getBoundingBox().inflate(HerdPolicy.RADIUS, 48, HerdPolicy.RADIUS))) {
            int i = TYPES.indexOf(animal.getType());
            if (i >= 0) {
                counts[i]++;
                if (++total >= HerdPolicy.LIMIT) return;
            } else other++;
        }
        RandomSource rng = level.getRandom();
        var origin = player.blockPosition();
        int biome = level.getBiome(origin).unwrapKey().map(key -> key.identifier().hashCode()).orElse(0);
        int limit = HerdPolicy.localLimit(terrain.seed(), biome, other);
        if (total >= limit) return;
        for (int attempt = 0; attempt < 16; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2;
            int range = 28 + rng.nextInt(38);
            BlockPos start = floor(level, terrain, origin.offset((int) (Math.cos(angle) * range), 0,
                    (int) (Math.sin(angle) * range)), 24);
            if (start == null) continue;
            int species = select(level, terrain, start, counts, rng);
            if (species < 0) continue;
            var type = TYPES.get(species);
            int size = Math.min(limit - total, HerdPolicy.group(species, counts[species], total, rng.nextBoolean()));
            int made = 0;
            SpawnGroupData group = null;
            for (int i = 0; made < size && i < 10; i++) {
                var pos = i == 0 ? start : floor(level, terrain,
                        start.offset(rng.nextInt(11) - 5, 0, rng.nextInt(11) - 5), 4);
                if (pos == null || !level.getWorldBorder().isWithinBounds(pos)
                        || !SpawnPlacements.isSpawnPositionOk(type, level, pos)
                        || !SpawnPlacements.checkSpawnRules(type, level, EntitySpawnReason.NATURAL, pos, rng)
                        || !level.noCollision(type.getSpawnAABB(pos.getX() + .5, pos.getY(), pos.getZ() + .5))) continue;
                var mob = type.create(level, EntitySpawnReason.NATURAL);
                if (mob == null) continue;
                mob.snapTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, rng.nextFloat() * 360, 0);
                if (!mob.checkSpawnRules(level, EntitySpawnReason.NATURAL) || !mob.checkSpawnObstruction(level)) continue;
                group = mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.NATURAL, group);
                var variant = RandomMobVariants.applyNaturalSpawn(level, mob);
                SpawnCensus.enterSource(SpawnCensusSource.NATURAL);
                try {
                    if (level.addFreshEntity(variant == null || variant.entity() == null ? mob : variant.entity())) made++;
                } finally {
                    SpawnCensus.exitSource();
                }
            }
            if (made > 0) return;
        }
    }

    private static int select(ServerLevel level, RandomNoiseChunkGenerator terrain, BlockPos pos,
                              int[] counts, RandomSource rng) {
        int listed = 0;
        var table = level.environmentAttributes().getValue(EnvironmentAttributes.NATURAL_MOB_SPAWNS, pos);
        for (var entry : table.getMobsToSpawn(MobCategory.CREATURE).unwrap()) {
            int i = TYPES.indexOf(entry.value().type());
            if (i >= 0) listed |= 1 << i;
        }
        int biome = level.getBiome(pos).unwrapKey().map(key -> key.identifier().hashCode()).orElse(0);
        int habitat = HerdPolicy.habitat(terrain.seed(), biome, listed);
        int pick = -1, sum = 0;
        for (int i = 0; i < TYPES.size(); i++) {
            int weight = HerdPolicy.weight(i, habitat, listed, counts[i]);
            if (weight > 0 && rng.nextInt(sum += weight) < weight) pick = i;
        }
        return pick;
    }

    // Stay on the player's cave layer instead of asking for a surface height at the top of the world.
    private static @Nullable BlockPos floor(ServerLevel level, RandomNoiseChunkGenerator terrain,
                                             BlockPos center, int reach) {
        if (!level.isPositionEntityTicking(center)) return null;
        var chunk = level.getChunkSource().getChunkNow(center.getX() >> 4, center.getZ() >> 4);
        if (chunk == null || !level.canSpawnEntitiesInChunk(chunk.getPos())) return null;
        var cursor = center.mutable();
        for (int i = 0; i <= 2 * reach; i++) {
            int y = center.getY() + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2);
            if (y <= level.getMinY() || y >= level.getMaxY() || y >= terrain.herdCeiling()) continue;
            cursor.setY(y);
            if (!chunk.getBlockState(cursor).isAir() || !chunk.getBlockState(cursor.above()).isAir()
                    || !safeFloor(level, cursor)) continue;
            if (level.getNearestPlayer(center.getX() + .5, y, center.getZ() + .5, 24.0, false) != null) continue;
            return cursor.immutable();
        }
        return null;
    }
}
