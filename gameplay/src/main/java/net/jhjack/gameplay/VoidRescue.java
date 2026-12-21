package net.jhjack.gameplay;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.gameplay.relay.RelayBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 虚空救援（0.9.0）：玩家掉进虚空时，**只受一次虚空伤害**，然后被拉回最近的陆地。
 *
 * <h2>为什么需要</h2>
 *
 * <p>随机维度（{@code infinity:dim_*}）是「浮空岛 + 大虚空」结构，relay 换维后玩家常在半空落地。
 * 掉进虚空时原版会持续扣血直到死亡，对「接力赛」体验是灾难（整队白给）。
 * 这里改成：低于 {@code minY - voidDepth} 时，施加 **一次** 虚空伤害（默认 4.0 = 2 颗心，可配），
 * 然后传送回「最后一次站稳的位置」（没有就回该维度的世界出生点），并清空下落距离/速度。
 *
 * <h2>安全点怎么记</h2>
 *
 * <p>每 {@code checkIntervalTicks} tick 检查一次，玩家 {@code onGround()} 且
 * {@code y > minY + 8} 时记录双脚坐标和实际支撑块。救援时复核支撑与净空，避免卡在悬崖外侧反复掉落。
 *
 * <h2>生效范围</h2>
 *
 * <p>只在「relay 对局进行中」或「玩家位于 {@code infinity:} 命名空间的维度」时生效，
 * 避免影响原版维度里的正常玩法（例如末地虚空自杀）。
 */
public final class VoidRescue {
    static final int BLINDNESS_TICKS = 3 * 20;
    static final float SUMMON_PITCH = 1.6F;

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** UUID -> 最后一次站稳的位置。 */
    private static final Map<UUID, SafeSpot> SAFE_SPOTS = new HashMap<>();

    /** UUID -> 上次救援的游戏刻（避免同一瞬间反复传送）。 */
    private static final Map<UUID, Long> LAST_RESCUE_TICK = new HashMap<>();

    private static int tickCounter;
    private static int rescuedTotal;
    private static String lastRescue = "尚未触发";

    private VoidRescue() {}

    /** 一个安全点：维度 + 坐标。 */
    private record SafeSpot(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
            Vec3 feet, @Nullable BlockPos support) {}

    /** {@code END_SERVER_TICK} 调用。 */
    public static void tick(MinecraftServer server, GameplayConfig config) {
        GameplayConfig.VoidRescue settings = config.voidRescue;
        if (settings == null || !settings.enabled) {
            return;
        }
        if (++tickCounter % Math.max(1, settings.checkIntervalTicks) != 0) {
            return;
        }
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isDeadOrDying()) {
                continue;
            }
            ServerLevel level = player.level();
            if (!isActiveIn(level)) {
                continue;
            }
            double y = player.getY();
            int minY = level.getMinY();
            if (y > minY + settings.safeMargin) {
                // 站在陆地上：记录安全点（只在真正踩到地面时记，避免半空/下落中被记录）。
                if (player.onGround()) {
                    SAFE_SPOTS.put(player.getUUID(),
                            new SafeSpot(level.dimension(), player.position(), player.mainSupportingBlockPos.orElse(null)));
                }
                continue;
            }
            if (y < minY - settings.voidDepth) {
                Long last = LAST_RESCUE_TICK.get(player.getUUID());
                if (last != null && now - last < settings.cooldownTicks) {
                    continue;
                }
                rescue(player, level, settings, now, y, minY);
            }
        }
    }

    /** 只对「relay 对局进行中」或 {@code infinity:} 维度生效。 */
    private static boolean isActiveIn(ServerLevel level) {
        try {
            if (level.dimension().identifier().getNamespace().equals("infinity")) {
                return true;
            }
        } catch (Throwable ignored) {
            // 维度 id 读不到就当不是 infinity 维度
        }
        try {
            return RelayBridge.isAvailable() && RelayBridge.isRunning();
        } catch (Throwable t) {
            return false;
        }
    }

    // Recheck only on a fall. An onGround player can have the very edge of their
    // bounding box supported while their center is over the void (or the floor broke).
    private static boolean safe(ServerLevel level, ServerPlayer player, Vec3 feet) {
        double x = feet.x, y = feet.y, z = feet.z;
        BlockPos pos = BlockPos.containing(feet);
        if (y <= level.getMinY() || y + 1.8 > level.getMaxY() + 1
                || !level.getWorldBorder().isWithinBounds(pos)) return false;
        BlockPos floor = BlockPos.containing(x, y - .02, z);
        if (SpawnFinder.isHazard(level.getBlockState(floor))
                || SpawnFinder.isHazard(level.getBlockState(pos))
                || SpawnFinder.isHazard(level.getBlockState(pos.above()))
                || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) {
            return false;
        }
        double half = player.getBbWidth() / 2.0;
        AABB body = new AABB(x - half, y, z - half, x + half, y + Math.max(1.8, player.getBbHeight()), z + half);
        return !level.noBlockCollision(null, new AABB(x - .02, y - .03, z - .02, x + .02, y, z + .02))
                && level.noBlockCollision(null, body);
    }

    private static Vec3 fallback(ServerLevel level, ServerPlayer player) {
        var respawn = player.getRespawnConfig();
        BlockPos origin = respawn != null && respawn.forced()
                && level.dimension().equals(respawn.respawnData().dimension())
                ? respawn.respawnData().pos() : level.getRespawnData().pos();
        Vec3 landing = RescueLanding.find(Vec3.atBottomCenterOf(origin), null, pos -> safe(level, player, pos));
        if (landing != null) return landing;
        return Vec3.atBottomCenterOf(SpawnFinder.find(level, origin.getX(), origin.getZ()));
    }

    private static void rescue(ServerPlayer player, ServerLevel level,
            GameplayConfig.VoidRescue settings, long now, double y, int minY) {
        SafeSpot spot = SAFE_SPOTS.get(player.getUUID());
        Vec3 prior = spot != null && spot.dimension().equals(level.dimension())
                ? RescueLanding.find(spot.feet(), spot.support(), pos -> safe(level, player, pos)) : null;
        Vec3 landing = prior != null ? prior : fallback(level, player);
        double x = landing.x, targetY = landing.y, z = landing.z;
        // 先结算一次虚空伤害（默认 2 颗心），再拉回陆地。
        //
        // 细节：玩家掉到 y < minY-64 时，原版每个 tick 会自己打一次 out_of_world（4.0）。
        // 我们每 tick 检查、第一次检测到就立刻救援，所以原版通常已经打了一次；此时再调
        // hurtServer 会被原版的「伤害冷却」挡掉（返回 false），正好保证「只受一次虚空伤害」。
        // 如果玩家还没被原版打到（例如只掉到 minY-8 附近），hurtServer 会成功。
        // 极端情况下两者都没生效（被其它伤害冷却挡住）且玩家仍满血，就手动扣一次血兜底。
        float healthBefore = player.getHealth();
        float maxHealth = player.getMaxHealth();
        boolean hurt = false;
        try {
            hurt = player.hurtServer(level, player.damageSources().fellOutOfWorld(),
                    (float) settings.damage);
        } catch (Throwable t) {
            LOG.warn("[gameplay] 虚空救援：施加伤害失败（已忽略）: {}", t.toString());
        }
        boolean applied = hurt || player.getHealth() < healthBefore;
        if (!applied && healthBefore >= maxHealth && healthBefore > 1.0F) {
            // 兜底：确保「掉进虚空至少受一次伤害」，且不致死（至少留 1 点血）。
            player.setHealth(Math.max(1.0F, healthBefore - (float) settings.damage));
            applied = true;
        }
        LOG.info("[gameplay] 虚空救援伤害：minY={} y={} hurt={} applied={} hp {} -> {}",
                minY, String.format(java.util.Locale.ROOT, "%.1f", y), hurt, applied,
                healthBefore, player.getHealth());
        if (player.isDeadOrDying()) return;
        // The three-coordinate overload preserves client velocity via Relative.DELTA.
        // Reset it on both sides, so a rescued player cannot coast right off the edge.
        if (!player.teleportTo(level, x, targetY, z, Set.of(), player.getYRot(), player.getXRot(), false)) {
            LOG.warn("[gameplay] 虚空救援传送失败：{} -> {}", player.getName().getString(), landing);
            return;
        }
        player.resetFallDistance();
        player.setDeltaMovement(Vec3.ZERO);
        LAST_RESCUE_TICK.put(player.getUUID(), now);
        // Emit after the position update so the rescued player and nearby teammates
        // hear the cue at the landing, even if the void is outside audible distance.
        level.playSound(null, x, targetY, z, SoundEvents.EVOKER_PREPARE_SUMMON,
                SoundSource.PLAYERS, 1.0F, SUMMON_PITCH);
        player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLINDNESS_TICKS, 0, false, false, true));
        level.sendParticles(ParticleTypes.WITCH, x, targetY + 0.08D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        rescuedTotal++;
        lastRescue = player.getName().getString() + " @ " + level.dimension().identifier()
                + " -> (" + String.format(java.util.Locale.ROOT, "%.1f, %.1f, %.1f", x, targetY, z) + ")"
                + (prior != null ? "（上次站稳点附近）" : "（本维度重生点附近）");
        LOG.info("[gameplay] 虚空救援：{}", lastRescue);
    }

    /** 给 {@code /gameplay status} 的一行。 */
    public static String status(GameplayConfig config) {
        GameplayConfig.VoidRescue settings = config.voidRescue;
        if (settings == null || !settings.enabled) {
            return "虚空救援：关闭";
        }
        return "虚空救援：开启（低于 minY-" + settings.voidDepth + " 触发，伤害 "
                + String.format(java.util.Locale.ROOT, "%.1f", settings.damage)
                + "，已救援 " + rescuedTotal + " 次；上次：" + lastRescue + "）";
    }

    /** 服务器停止时清状态。 */
    public static void reset() {
        SAFE_SPOTS.clear();
        LAST_RESCUE_TICK.clear();
        tickCounter = 0;
    }

    /** 测试用：当前记录的安全点数量。 */
    static int trackedSpots() {
        return SAFE_SPOTS.size();
    }
}
