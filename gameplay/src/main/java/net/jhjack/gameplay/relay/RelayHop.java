package net.jhjack.gameplay.relay;

import java.util.Deque;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplaySupport;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.ArrivalTickets;
import net.jhjack.infinity.server.PerformanceGuard;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 「把一支接力队送进一个新的随机 infinity 维度」的一次性动作。
 *
 * <p>流程（全部在服务器线程、{@code END_SERVER_TICK} 里调用）：
 *
 * <ol>
 *   <li>挑一个 31-bit 随机 id：跳过硬编码 G 维度、本队最近用过的、其他队当前占用的、已访问过的；</li>
 *   <li>定时换维复用已准备的世界，紧急换维保留同步创建路径；</li>
 *   <li>{@code PerformanceGuard.ensurePublished} 保证维度已发布，使用临时传送票保护实际落点；</li>
 *   <li>{@code spawnFor(id)} 取安全落点；主模组契约（两格可通过 + 下方可站立）成立时
 *       {@link GameplaySupport#ensureFooting} <b>不动任何方块</b>，只有落点真的不可站时才清理/兜底；</li>
 *   <li>传送接力者 + 同队旁观者（保持旁观模式）；</li>
 *   <li>{@code RelayRuntime.recordRespawnPoint} 记住该维度（relay 的队伍重生点；个人重生点由主模组
 *       {@code PlayerRespawnPoints} 管理，本模组不写玩家个人重生点）；</li>
 *   <li>由调用方汇总同一批次的换维公告。</li>
 * </ol>
 */
public final class RelayHop {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 选 id 的最大尝试次数（21 亿空间 + 少量排除条件，正常几次就中）。 */
    private static final int PICK_ATTEMPTS = 128;

    private RelayHop() {}

    /** 一次跳维的结果。 */
    public record Result(int dimensionId, BlockPos spawn, int movedPlayers, int skippedPlayers) {}

    /**
     * 给一支队伍分配并传送进一个新的随机维度。
     *
     * @param id 已预热的目标（紧急切维则由调用方直接挑选），不得在这里重新抽取
     * @param recent    本队最近用过的维度（会被追加本次结果；调用方负责裁剪长度）
     */
    public static Result hopTeam(MinecraftServer server, RelayTeamState team, int id,
            Deque<Integer> recent, GameplayConfig.Relay cfg) {
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            LOG.error("[gameplay] relay 跳维失败：主模组 DimensionManager 不可用");
            return null;
        }
        if (team == null || !team.hasRunner()) {
            LOG.info("[gameplay] relay 队伍 {} 还没有在线接力者，跳过跳维", team == null ? "?" : team.teamName);
            return null;
        }
        ServerPlayer runner = team.member(team.runnerId);

        LOG.info("[gameplay] relay 队伍 {}（{}）选定新维度 id={}（{}），接力者 {}",
                team.teamIndex, team.teamName, id, DimensionManager.dimensionName(id), runner.getScoreboardName());

        ServerLevel level;
        BlockPos spawn;
        try {
            level = manager.getOrCreateNow(id);
            PerformanceGuard.ensurePublished(server, level);
            spawn = manager.spawnFor(id);
            if (spawn == null) {
                spawn = fallbackSpawn(level);
            }
            if (spawn == null) {
                LOG.error("[gameplay] relay 维度 {} 找不到安全落点，本队保持原维度", id);
                return null;
            }
            ArrivalTickets.hold(level, spawn);
            spawn = GameplaySupport.ensureFooting(level, spawn);
        } catch (Throwable t) {
            LOG.error("[gameplay] relay 准备维度 {} 落点失败，本队保持原维度", id, t);
            return null;
        }

        // Commit the assignment only once the runner has arrived. Leave spectators and the
        // respawn anchor untouched if a third-party teleport hook refuses the transfer.
        if (runner.isRemoved() || !teleport(runner, level, spawn, "接力换维")) return null;
        int moved = 1;
        int skipped = 0;
        for (ServerPlayer member : team.members) { // immutable RelayTeamState snapshot
            if (member == null || member.isRemoved()) {
                continue;
            }
            if (member.getUUID().equals(team.runnerId)) continue;
            if (!cfg.moveSpectators) {
                skipped++;
                continue;
            }
            if (member.gameMode() != GameType.SPECTATOR) {
                // 同队但不是接力者、也不是旁观（等待中的队友）：不动，交给 relay 自己管理。
                skipped++;
                continue;
            }
            if (teleport(member, level, spawn, "队友随行（旁观）")) {
                moved++;
            }
        }

        // 死亡重生点：relay 会读这个点，保证重生仍在当前随机维度。
        boolean recorded = RelayBridge.recordRespawnPoint(team.teamIndex, level.dimension(),
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5));
        if (!recorded) {
            LOG.warn("[gameplay] relay 队伍 {} 的重生点写入失败（runtime 可能刚被清空）", team.teamIndex);
        }

        recent.addLast(id);
        while (recent.size() > Math.max(0, cfg.avoidRecentPerTeam)) {
            recent.removeFirst();
        }

        String name = GameplaySupport.displayName(id);
        LOG.info("[gameplay] relay 跳维完成：队伍 {}（{}）-> {}（{}），落点 ({}, {}, {})，传送 {} 人，跳过 {} 人",
                team.teamIndex, team.teamName, DimensionManager.dimensionName(id), name,
                spawn.getX(), spawn.getY(), spawn.getZ(), moved, skipped);
        return new Result(id, spawn, moved, skipped);
    }

    /**
     * 挑一个「新鲜」的维度 id。
     *
     * <p>排除：硬编码 G 维度（可配）、本队最近用过的、其他队当前占用的、主模组已注册/已建好的
     * （= 本次服务器会话里已经访问过的）。兜底：128 次都失败时放宽到「只排除 special 与其他队占用」。
     */
    static int pickDimensionId(DimensionManager manager, int teamIndex, Set<Integer> forbidden,
            Deque<Integer> recent, GameplayConfig.Relay cfg) {
        for (int attempt = 0; attempt < PICK_ATTEMPTS; attempt++) {
            int candidate = ThreadLocalRandom.current().nextInt() & 0x7FFFFFFF;
            if (cfg.avoidSpecialDimensions && SpecialDimensionIds.isSpecial(candidate)) {
                continue;
            }
            if (forbidden != null && forbidden.contains(candidate)) {
                continue;
            }
            if (recent != null && recent.contains(candidate)) {
                continue;
            }
            if (manager.isRegistered(candidate) || manager.isLevelBuilt(candidate)) {
                continue;
            }
            return candidate;
        }
        LOG.warn("[gameplay] relay 队伍 {} 连续 {} 次没挑到全新维度，放宽条件（仍避开 special 与其他队）",
                teamIndex, PICK_ATTEMPTS);
        for (int attempt = 0; attempt < PICK_ATTEMPTS; attempt++) {
            int candidate = ThreadLocalRandom.current().nextInt() & 0x7FFFFFFF;
            if (cfg.avoidSpecialDimensions && SpecialDimensionIds.isSpecial(candidate)) {
                continue;
            }
            if (forbidden != null && forbidden.contains(candidate)) {
                continue;
            }
            return candidate;
        }
        throw new IllegalStateException("Could not reserve a distinct dimension for team " + teamIndex);
    }

    /** 主模组没有缓存落点时的兜底（正常路径不会走到这里）。 */
    private static BlockPos fallbackSpawn(ServerLevel level) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
        if (y <= level.getMinY()) {
            y = 100;
        }
        int clamped = Math.max(level.getMinY() + 2, Math.min(level.getMaxY() - 3, y));
        BlockPos pos = new BlockPos(0, clamped, 0);
        LOG.warn("[gameplay] relay 使用兜底落点 ({}, {}, {})", pos.getX(), pos.getY(), pos.getZ());
        return pos;
    }

    /** 传送单个玩家到指定维度的落点（维度约束拉回等场景的外部入口）。 */
    public static boolean teleportTo(ServerPlayer player, ServerLevel level, BlockPos spawn, String reason) {
        try {
            ArrivalTickets.hold(level, spawn);
        } catch (RuntimeException e) {
            LOG.error("[gameplay] 拉回接力者时加载落点 {} 失败", spawn, e);
            return false;
        }
        return teleport(player, level, spawn, reason);
    }

    /** 传送单个玩家到指定维度的落点。 */
    private static boolean teleport(ServerPlayer player, ServerLevel level, BlockPos spawn, String reason) {
        Vec3 target = new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        TeleportTransition transition = new TeleportTransition(level, target, Vec3.ZERO,
                player.getYRot(), player.getXRot(), TeleportTransition.PLAY_PORTAL_SOUND);
        try {
            ServerPlayer moved = player.teleport(transition);
            if (moved == null) {
                LOG.warn("[gameplay] relay 传送 {} 到 {} 返回 null（{}）",
                        player.getScoreboardName(), level.dimension().identifier(), reason);
                return false;
            }
            // Vanilla has sent respawn, position and cache center and registered
            // the tracking view. Flush its nearest-first batch in this tick if
            // the central chunk is pending. Respect the client's batch credit.
            // A transport failure must never roll back an already committed move.
            try {
                var sender = moved.connection.chunkSender;
                if (moved.level() == level && sender.isPending(moved.chunkPosition().pack())) {
                    sender.sendNextChunks(moved);
                }
            } catch (RuntimeException ex) {
                LOG.warn("[gameplay] 首批区块交给常规发送队列继续处理", ex);
            }
            LOG.info("[gameplay] relay 传送 {} -> {} @ ({}, {}, {})（{}）",
                    player.getScoreboardName(), level.dimension().identifier(),
                    spawn.getX(), spawn.getY(), spawn.getZ(), reason);
            return true;
        } catch (Throwable t) {
            LOG.error("[gameplay] relay 传送 {} 到 {} 失败（{}）",
                    player.getScoreboardName(), level.dimension().identifier(), reason, t);
            return false;
        }
    }
}
