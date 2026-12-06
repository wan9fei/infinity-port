package net.jhjack.gameplay.relay.vote;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.relay.RelayBridge;
import net.jhjack.gameplay.relay.RelayDimensionManager;
import net.jhjack.gameplay.relay.RelayTeamState;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code /relay vote} 投票跳过当前维度（0.9.26）。
 *
 * <p><b>玩法语义</b>：任意 relay 对局中，所有队伍都至少有
 * {@code relay.voteSkipVotesPerTeam}（默认 1）名在线队员投票后，<b>只把全体队伍换到新的随机
 * infinity 维度</b>——不结束本回合、不换接力者、不改 relay 的回合计时；之后接力者正常轮换时仍照旧
 * 走 {@code RelayDimensionManager} 的交接跳维。投票在以下时机清空：换回合（接力者变化）、任意
 * 一次跳维、队伍集合变化、对局结束、玩家掉线/换队（该玩家的票失效）。
 *
 * <p><b>命令挂载</b>：{@code /relay} 根由 relay-survival 注册且带 op 权限门，普通玩家无法使用。
 * 本类在 {@code SERVER_STARTED} 时（此时所有 mod 的 {@code CommandRegistrationCallback} 都已跑完）
 * 用 {@code dispatcher.register(Commands.literal("relay").then(vote 子树))} 合并进 relay 的命令树，
 * 再交给 {@link RelayCommandPermissionSurgeon} 做「权限手术」：{@code /relay vote} 对所有在线玩家开放，
 * relay 原命令仍仅 op。反射失败时自动降级为「/relay vote 仅 op 可用」，并打 WARN 日志。
 *
 * <p><b>为什么不在 {@code CommandRegistrationCallback} 里直接注册 {@code /relay} 根</b>：
 * Brigadier 的 {@code CommandNode#addChild} 在合并同名节点时<b>不会</b>合并 requirement，
 * 如果我们先注册 {@code /relay} 根，relay 后注册时它的 op requirement 会被丢弃（变成所有人可用的 relay
 * 命令树），反而需要依赖反射失败前的手术来补救。等 relay 的命令树稳定后再合并，最坏情况只是
 * {@code /relay vote} 回退为 op-only，<b>不会</b>把 relay 原命令放开。命令注册回调里只做「如果
 * relay 根已经存在就提前合并」的防御性尝试（正常加载顺序下根还不存在 → 留到 SERVER_STARTED）。
 *
 * <p><b>跳维入口</b>：通过 {@link RelayDimensionManager#voteSkipNow()} 把队伍排进既有的 hopQueue，
 * 复用 {@code runPendingHops} 的传送/重试/日志路径，不改 {@code lastRunner}/{@code firstHopDone}
 * 映射，因此之后接力者轮换时 {@code detectHandovers} 照常触发正常跳维。
 *
 * <p><b>线程</b>：命令回调与 tick 都在服务器线程；纯聚合逻辑放在 {@link VoteTally} /
 * {@link VoteSkipPolicy}（不依赖 MC，单测覆盖）。
 */
public final class RelayVoteManager {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** relay 的命令根字面量。 */
    private static final String RELAY_ROOT = "relay";

    /** 子命令名。 */
    private static final String VOTE = "vote";
    private static final String SWITCH = "switch";
    private static final String STATUS = "status";
    private static final String CANCEL = "cancel";

    /** 命令树丢失/权限状态复查间隔（tick）。 */
    private static final int COMMAND_CHECK_INTERVAL_TICKS = 20;

    /** 回合/跳维/在线状态复查间隔（tick，1 秒）。 */
    private static final int LIFECYCLE_CHECK_INTERVAL_TICKS = 20;

    /** 纯投票聚合（服务器线程独占）。 */
    private static final VoteTally TALLY = new VoteTally();

    private static MinecraftServer server;

    /** 自本局服务器启动以来经过的 tick（命令回调与冷却用；每 END_SERVER_TICK +1）。 */
    private static long voteTick;

    /** 投票跳维冷却结束 tick；{@code voteTick < cooldownUntilTick} 时不能再次投票跳维。 */
    private static long cooldownUntilTick = -1;

    /** 最近一次同步到的 {@link RelayDimensionManager#hopEpoch()}；换维后清票。 */
    private static int lastHopEpoch = -1;

    /** 上次看到的队伍集合签名；变化即清票。 */
    private static String lastTeamSignature = "";

    /** 队伍 → 上次看到的接力者；变化即新回合，清票。 */
    private static final Map<Integer, UUID> lastRunners = new HashMap<>();

    private static int commandCheckTick;
    private static int lifecycleCheckTick;

    /**
     * 命令树是否刚被重建（Fabric {@code CommandRegistrationCallback} 重新触发，例如 /reload 或 Bingo
     * 资源重载）。置位后<b>下一个 tick 立即</b>复查注入/权限手术，把「重建后 op 门短暂丢失」的窗口
     * 从最多 20 tick 缩短到 1 tick。tick 与命令注册回调可能不同线程，因此 volatile。
     */
    private static volatile boolean commandTreeDirty;

    private RelayVoteManager() {}

    // ------------------------------------------------------------------------------------
    // 初始化 / 生命周期
    // ------------------------------------------------------------------------------------

    /** 由 {@code GameplayMod#onInitialize} 调用；可在无 relay-survival 时安全空转。 */
    public static void init() {
        // 防御性：如果 relay 的命令根已经在本次注册流程里出现（取决于 mod 加载顺序），就先合并
        // vote 子树；否则留到 SERVER_STARTED 统一注入（见类注释）。
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            // 命令树被重建（/reload / Bingo 资源重载）：让下一个服务器 tick 立即复查注入 + 权限手术，
            // 缩短「relay 原命令 op 门暂时丢失」的窗口（实测 Bingo 开局时 dispatcher 会重建）。
            commandTreeDirty = true;
            try {
                if (dispatcher.getRoot().getChild(RELAY_ROOT) != null) {
                    dispatcher.register(buildVoteCommandTree());
                    LOG.info("[gameplay] /relay vote 已在命令注册阶段提前合并进 relay 命令树");
                }
            } catch (Throwable t) {
                LOG.warn("[gameplay] /relay vote 命令注册阶段合并失败（将在 SERVER_STARTED 重试）: {}", t.toString());
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(RelayVoteManager::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(currentServer -> onServerStopping());
        ServerTickEvents.END_SERVER_TICK.register(RelayVoteManager::onEndServerTick);
        LOG.info("[gameplay] /relay vote 投票跳维已初始化（命令注入时机=SERVER_STARTED，票聚合逻辑=纯函数）");
    }

    private static void onServerStarted(MinecraftServer startedServer) {
        server = startedServer;
        resetRuntimeState();
        RelayCommandPermissionSurgeon.resetLogState();
        try {
            injectCommands(startedServer);
            RelayCommandPermissionSurgeon.SurgeryOutcome outcome =
                    RelayCommandPermissionSurgeon.applyRequirementSurgery(startedServer);
            LOG.info("[gameplay] /relay vote 权限状态：{}", RelayCommandPermissionSurgeon.describe(startedServer));
            if (outcome == RelayCommandPermissionSurgeon.SurgeryOutcome.VOTE_NODE_MISSING) {
                LOG.warn("[gameplay] /relay vote 未成功挂进 relay 命令树：/relay 根或 relay 原命令树不存在，"
                        + "普通玩家将无法使用 /relay vote（详见上一行 WARN）");
            }
            resendCommandTrees(startedServer);
        } catch (Throwable t) {
            LOG.error("[gameplay] /relay vote 初始化异常（已降级，不影响对局）", t);
        }
        GameplayConfig config = config();
        if (config != null && config.relay != null) {
            LOG.info("[gameplay] /relay vote 就绪：enabled={}，每队至少 {} 票，跳维冷却 {} 秒（仅 relay 对局中生效）",
                    config.relay.voteSkipEnabled,
                    VoteSkipPolicy.effectiveVotesPerTeam(config.relay.voteSkipVotesPerTeam),
                    Math.max(0, config.relay.voteSkipCooldownSeconds));
        }
    }

    private static void onServerStopping() {
        resetRuntimeState();
        server = null;
        RelayCommandPermissionSurgeon.resetLogState();
        LOG.info("[gameplay] /relay vote 已停止（服务器关闭）");
    }

    /** {@code END_SERVER_TICK}：推进冷却时钟、定期复查命令树与回合状态。 */
    private static void onEndServerTick(MinecraftServer currentServer) {
        try {
            if (currentServer == null) {
                return;
            }
            server = currentServer;
            voteTick++;
            if (!RelayBridge.isAvailable()) {
                // relay 未安装：投票没有意义，清票并空转（不触碰任何 relay 类）。
                if (!TALLY.isEmpty()) {
                    LOG.info("[gameplay] /relay vote：未检测到 relay-survival，清空 {} 张残留票", TALLY.size());
                    TALLY.clear();
                }
                resetRoundTracking();
                return;
            }
            ensureCommands(currentServer, commandTreeDirty);
            commandTreeDirty = false;
            lifecycleCheckTick++;
            if (lifecycleCheckTick % LIFECYCLE_CHECK_INTERVAL_TICKS == 0) {
                refreshLifecycle();
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote tick 处理异常（已忽略本 tick）: {}", t.toString());
        }
    }

    private static void resetRuntimeState() {
        TALLY.clear();
        voteTick = 0;
        cooldownUntilTick = -1;
        commandCheckTick = 0;
        lifecycleCheckTick = 0;
        commandTreeDirty = false;
        resetRoundTracking();
    }

    private static void resetRoundTracking() {
        lastTeamSignature = "";
        lastRunners.clear();
        lastHopEpoch = -1;
    }

    // ------------------------------------------------------------------------------------
    // 命令注入 / 权限手术复查
    // ------------------------------------------------------------------------------------

    private static boolean injectCommands(MinecraftServer currentServer) {
        try {
            CommandDispatcher<CommandSourceStack> dispatcher = currentServer.getCommands().getDispatcher();
            dispatcher.register(buildVoteCommandTree());
            CommandNode<CommandSourceStack> relayRoot = dispatcher.getRoot().getChild(RELAY_ROOT);
            if (relayRoot == null) {
                LOG.error("[gameplay] /relay vote 注入失败：/relay 根节点不存在");
                return false;
            }
            boolean votePresent = RelayCommandPermissionSurgeon.isOurSubtreeNode(relayRoot.getChild(VOTE));
            boolean switchPresent = RelayCommandPermissionSurgeon.isOurSubtreeNode(relayRoot.getChild(SWITCH));
            boolean relayTreePresent = false;
            for (CommandNode<CommandSourceStack> child : relayRoot.getChildren()) {
                if (!RelayCommandPermissionSurgeon.isOurSubtreeNode(child)) {
                    relayTreePresent = true;
                    break;
                }
            }
            if (!votePresent || !switchPresent) {
                LOG.error("[gameplay] /relay 子命令注入失败：vote={} switch={}", votePresent, switchPresent);
                return false;
            }
            LOG.info("[gameplay] /relay vote & /relay switch 已挂载：relay 根{}，/relay 子命令共 {} 个",
                    relayTreePresent ? "来自 relay-survival" : "由 gameplay 创建（未检测到 relay 原命令树）",
                    relayRoot.getChildren().size());
            return true;
        } catch (Throwable t) {
            LOG.error("[gameplay] /relay vote 注入异常（已降级，不影响游戏）", t);
            return false;
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildVoteCommandTree() {
        LiteralArgumentBuilder<CommandSourceStack> vote = Commands.literal(VOTE)
                // 用标记 requirement 标识「这是本模组注入的子树」，权限手术会跳过它不做 op 包裹。
                .requires(RelayCommandPermissionSurgeon.VOTE_SUBTREE_MARKER)
                .executes(RelayVoteManager::executeVote)
                .then(Commands.literal(STATUS).executes(RelayVoteManager::executeStatus))
                .then(Commands.literal(CANCEL).executes(RelayVoteManager::executeCancel));
        LiteralArgumentBuilder<CommandSourceStack> soloSwitch = Commands.literal(SWITCH)
                .requires(RelayCommandPermissionSurgeon.VOTE_SUBTREE_MARKER)
                .executes(RelayVoteManager::executeSwitch);
        return Commands.literal(RELAY_ROOT).then(vote).then(soloSwitch);
    }

    private static void ensureCommands(MinecraftServer currentServer, boolean force) {
        commandCheckTick++;
        if (!force && commandCheckTick % COMMAND_CHECK_INTERVAL_TICKS != 0) {
            return;
        }
        try {
            CommandDispatcher<CommandSourceStack> dispatcher = currentServer.getCommands().getDispatcher();
            CommandNode<CommandSourceStack> relayRoot = dispatcher.getRoot().getChild(RELAY_ROOT);
            boolean injectedPresent = relayRoot != null
                    && RelayCommandPermissionSurgeon.isOurSubtreeNode(relayRoot.getChild(VOTE))
                    && RelayCommandPermissionSurgeon.isOurSubtreeNode(relayRoot.getChild(SWITCH));
            if (!injectedPresent) {
                LOG.warn("[gameplay] /relay vote 命令节点丢失（dispatcher 可能被重建），重新注入");
                injectCommands(currentServer);
                resendCommandTrees(currentServer);
            }
            RelayCommandPermissionSurgeon.SurgeryOutcome outcome =
                    RelayCommandPermissionSurgeon.applyRequirementSurgery(currentServer);
            if (outcome == RelayCommandPermissionSurgeon.SurgeryOutcome.APPLIED) {
                // relay 命令树被重建/新增子命令：刷新在线玩家的命令树，保证客户端 suggestions 正确。
                resendCommandTrees(currentServer);
            }
        } catch (Throwable t) {
            LOG.debug("[gameplay] /relay vote 命令状态复查失败: {}", t.toString());
        }
    }

    /** 把当前命令树重新发给在线玩家（正常 SERVER_STARTED 时没有玩家，属于防御性处理）。 */
    private static void resendCommandTrees(MinecraftServer currentServer) {
        try {
            if (currentServer == null || currentServer.getPlayerList() == null) {
                return;
            }
            if (currentServer.getPlayerList().getPlayers().isEmpty()) {
                return;
            }
            for (ServerPlayer player : currentServer.getPlayerList().getPlayers()) {
                try {
                    currentServer.getCommands().sendCommands(player);
                } catch (Throwable t) {
                    LOG.warn("[gameplay] 刷新 {} 的命令树失败: {}", player.getScoreboardName(), t.toString());
                }
            }
        } catch (Throwable t) {
            LOG.debug("[gameplay] 刷新在线玩家命令树失败: {}", t.toString());
        }
    }

    // ------------------------------------------------------------------------------------
    // 回合 / 票生命周期
    // ------------------------------------------------------------------------------------

    /** 定期复查：对局结束、队伍集合变化、接力者轮换、跳维、玩家掉线 → 清空/修剪投票。 */
    private static void refreshLifecycle() {
        try {
            if (!RelayBridge.isAvailable()) {
                return;
            }
            boolean running = RelayBridge.isRunning();
            List<RelayTeamState> teams = RelayBridge.snapshot();
            if (teams.isEmpty() || !running) {
                clearVotes("relay 未在对局中/对局已结束");
                resetRoundTracking();
                return;
            }
            syncRound(teams);
            int pruned = TALLY.prune(teamInfos(teams));
            if (pruned > 0) {
                LOG.info("[gameplay] /relay vote：{} 张票因玩家掉线/换队失效", pruned);
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote 回合复查异常: {}", t.toString());
        }
    }

    /**
     * 同步「当前回合」状态：队伍集合变化、接力者轮换（= 新回合）、任意一次成功跳维 → 清空全部票。
     *
     * <p>只读取 {@link RelayBridge} 快照与 {@link RelayDimensionManager#hopEpoch()}，<b>不修改</b> relay 的
     * 接力者/回合计时，也不改动 {@code RelayDimensionManager} 的 {@code lastRunner}/{@code firstHopDone}。
     *
     * @return 本次是否检测到回合变化
     */
    private static boolean syncRound(List<RelayTeamState> teams) {
        boolean changed = false;
        String signature = buildTeamSignature(teams);
        if (lastTeamSignature.isEmpty()) {
            lastTeamSignature = signature;
        } else if (!signature.equals(lastTeamSignature)) {
            LOG.info("[gameplay] /relay vote：队伍集合变化（{} → {}），清空投票", lastTeamSignature, signature);
            lastTeamSignature = signature;
            lastRunners.clear();
            clearVotes("队伍集合变化");
            changed = true;
        }

        Set<Integer> alive = teams.stream().map(team -> team.teamIndex).collect(Collectors.toSet());
        for (RelayTeamState team : teams) {
            UUID current = team.runnerId;
            if (current == null) {
                continue;
            }
            UUID previous = lastRunners.get(team.teamIndex);
            if (previous != null && !previous.equals(current)) {
                LOG.info("[gameplay] /relay vote：队伍 {}（{}）接力者轮换（{} → {}），新回合清空投票",
                        team.teamIndex, team.teamName, previous, current);
                clearVotes("接力者轮换（新回合）");
                changed = true;
            }
            lastRunners.put(team.teamIndex, current);
        }
        lastRunners.keySet().removeIf(teamIndex -> !alive.contains(teamIndex));

        int epoch = RelayDimensionManager.get().hopEpoch();
        if (lastHopEpoch >= 0 && epoch != lastHopEpoch) {
            LOG.info("[gameplay] /relay vote：检测到跳维（epoch {} → {}），清空投票", lastHopEpoch, epoch);
            clearVotes("已跳维（新维度）");
            changed = true;
        }
        lastHopEpoch = epoch;
        return changed;
    }

    private static String buildTeamSignature(List<RelayTeamState> teams) {
        StringBuilder sb = new StringBuilder();
        for (RelayTeamState team : teams) {
            if (sb.length() > 0) {
                sb.append('|');
            }
            sb.append(team.teamIndex).append(':').append(team.teamName);
        }
        return sb.toString();
    }

    private static void clearVotes(String reason) {
        if (TALLY.isEmpty()) {
            return;
        }
        LOG.info("[gameplay] /relay vote：清空 {} 张票（原因：{}）", TALLY.size(), reason);
        TALLY.clear();
    }

    private static List<VoteTally.TeamInfo> teamInfos(List<RelayTeamState> teams) {
        List<VoteTally.TeamInfo> infos = new ArrayList<>(teams.size());
        for (RelayTeamState team : teams) {
            List<UUID> members = new ArrayList<>(team.members.size());
            for (ServerPlayer member : team.members) {
                if (member != null) {
                    members.add(member.getUUID());
                }
            }
            infos.add(new VoteTally.TeamInfo(team.teamIndex, team.teamName, members));
        }
        return infos;
    }

    private static VoteTally.TeamInfo findTeamInfo(List<VoteTally.TeamInfo> infos, int teamIndex) {
        for (VoteTally.TeamInfo info : infos) {
            if (info.teamIndex() == teamIndex) {
                return info;
            }
        }
        return null;
    }

    private static RelayTeamState findTeamState(List<RelayTeamState> teams, int teamIndex) {
        for (RelayTeamState team : teams) {
            if (team.teamIndex == teamIndex) {
                return team;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------
    // 命令：/relay vote
    // ------------------------------------------------------------------------------------

    /** {@code /relay vote}：投出本票；全票通过时触发「只换维度、不结束回合」的跳维。 */
    private static int executeVote(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            ServerPlayer player = source.getPlayer();
            if (player == null) {
                fail(source, "只有在线玩家可以投票（控制台/RCON 可用 /relay vote status 查看票数）。");
                return 0;
            }
            VoteGate gate = voteGate();
            if (!gate.allowed()) {
                fail(source, gate.message());
                return 0;
            }
            VoteTally.TeamInfo team = VoteTally.findTeamOf(gate.infos(), player.getUUID());
            if (team == null) {
                fail(source, "你不在任何接力队伍中（旁观者/未分队玩家不能投票）。");
                return 0;
            }
            int cooldown = VoteSkipPolicy.remainingCooldownSeconds(voteTick, cooldownUntilTick);
            if (VoteSkipPolicy.cooldownActive(voteTick, cooldownUntilTick)) {
                fail(source, "上一次投票跳维刚执行，冷却还剩 " + cooldown + " 秒，请稍后再投。");
                return 0;
            }

            boolean added = TALLY.cast(player.getUUID(), team.teamIndex());
            if (!added) {
                reply(source, "你已经投过票了（队伍 " + team.teamName() + "），等待其它队伍投票。");
            } else {
                String text = "[接力投票] " + player.getScoreboardName() + "（队伍 " + team.teamName()
                        + "）投票跳过当前维度。";
                broadcast(source.getServer(), text, ChatFormatting.YELLOW);
                LOG.info("[gameplay] /relay vote：{}（队伍 #{} {}）投了一票，当前共 {} 票",
                        player.getScoreboardName(), team.teamIndex(), team.teamName(), TALLY.size());
            }

            VoteTally.Evaluation evaluation =
                    TALLY.evaluate(gate.infos(), gate.config().relay.voteSkipVotesPerTeam);
            if (evaluation.passed()) {
                triggerVoteSkip(source, gate, evaluation);
            } else {
                replyProgress(source, team, evaluation);
            }
            return 1;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote 处理异常（已忽略本次操作）: {}", t.toString());
            fail(source, "投票处理异常，已忽略本次操作（详情见服务器日志）。");
            return 0;
        }
    }

    /** {@code /relay switch}：队伍数 &gt; 2 时，每队每轮可使用一次的本队单独切维。 */
    private static int executeSwitch(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            RelayDimensionManager.SoloSwitchResult result = RelayDimensionManager.get().soloSwitchNow(source);
            if (!result.accepted()) {
                fail(source, result.message());
                return 0;
            }
            reply(source, result.message());
            ServerPlayer player = source.getPlayer();
            String actor = player == null ? "管理员" : player.getScoreboardName();
            broadcast(source.getServer(), "[单独切维] " + actor + "（队伍 #" + (result.teamIndex() + 1)
                    + " " + result.teamName() + "）使用了本轮单独切维机会，即将进入新的随机维度。",
                    ChatFormatting.YELLOW);
            return 1;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay switch 处理异常: {}", t.toString());
            fail(source, "单独切维处理异常，已忽略本次操作（详情见服务器日志）。");
            return 0;
        }
    }

    /** {@code /relay vote status}：打印各队票数 / 阈值 / 在线人数 / 谁投了票 / 冷却。 */
    private static int executeStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            if (!RelayBridge.isAvailable()) {
                fail(source, "未检测到 relay-survival，/relay vote 不可用。");
                return 0;
            }
            GameplayConfig config = config();
            if (config == null || config.relay == null) {
                fail(source, "配置尚未初始化（服务器还没启动完）。");
                return 0;
            }
            if (!config.relay.voteSkipEnabled) {
                reply(source, "投票跳维已关闭（配置 relay.voteSkipEnabled=false）。");
                return 0;
            }
            List<RelayTeamState> teams = RelayBridge.snapshot();
            if (teams.isEmpty() || !RelayBridge.isRunning()) {
                reply(source, "relay 没有在对局中，当前没有投票。");
                return 0;
            }
            syncRound(teams);
            List<VoteTally.TeamInfo> infos = teamInfos(teams);
            TALLY.prune(infos);
            VoteTally.Evaluation evaluation =
                    TALLY.evaluate(infos, config.relay.voteSkipVotesPerTeam);
            for (String line : statusLines(teams, infos, config, evaluation)) {
                reply(source, line);
            }
            return 1;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote status 处理异常: {}", t.toString());
            fail(source, "读取投票状态失败（详情见服务器日志）。");
            return 0;
        }
    }

    /** {@code /relay vote cancel}：撤回本票。 */
    private static int executeCancel(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            ServerPlayer player = source.getPlayer();
            if (player == null) {
                fail(source, "只有在线玩家可以撤回投票。");
                return 0;
            }
            if (!RelayBridge.isAvailable()) {
                fail(source, "未检测到 relay-survival，/relay vote 不可用。");
                return 0;
            }
            GameplayConfig config = config();
            if (config == null || config.relay == null) {
                fail(source, "配置尚未初始化（服务器还没启动完）。");
                return 0;
            }
            if (!config.relay.voteSkipEnabled) {
                fail(source, "投票跳维已关闭（配置 relay.voteSkipEnabled=false）。");
                return 0;
            }
            Integer voteTeam = TALLY.teamOf(player.getUUID());
            if (voteTeam == null) {
                reply(source, "你当前没有投票（可能已被换回合/跳维清空）。");
                return 0;
            }
            TALLY.cancel(player.getUUID());
            String teamName = "队伍#" + voteTeam;
            List<RelayTeamState> teams = RelayBridge.snapshot();
            VoteTally.TeamInfo info = VoteTally.findTeamOf(teamInfos(teams), player.getUUID());
            if (info != null) {
                teamName = "队伍 " + info.teamName();
            }
            LOG.info("[gameplay] /relay vote：{} 撤回了投给{}的票", player.getScoreboardName(), teamName);
            reply(source, "已撤回你的投票（" + teamName + "）。");
            return 1;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote cancel 处理异常: {}", t.toString());
            fail(source, "撤回投票失败（详情见服务器日志）。");
            return 0;
        }
    }

    // ------------------------------------------------------------------------------------
    // 投票通过 → 跳维
    // ------------------------------------------------------------------------------------

    private static void triggerVoteSkip(CommandSourceStack source, VoteGate gate,
            VoteTally.Evaluation evaluation) {
        MinecraftServer currentServer = source.getServer();
        RelayDimensionManager.VoteSkipResult result = RelayDimensionManager.get().voteSkipNow();
        if (!result.accepted()) {
            LOG.warn("[gameplay] /relay vote 全票通过但跳维入口拒绝：{}", result.message());
            fail(source, "投票已通过，但跳维未能执行：" + result.message());
            return;
        }
        TALLY.clear();
        cooldownUntilTick = voteTick + VoteSkipPolicy.cooldownTicks(gate.config().relay.voteSkipCooldownSeconds);
        String teamNames = describeTeamNames(evaluation.teams());
        LOG.info("[gameplay] /relay vote 全票通过（{}）：{} 支队伍已排队立即跳维；冷却 {} 秒；"
                        + "本回合接力者与回合计时保持不变",
                teamNames, result.queuedTeams(), Math.max(0, gate.config().relay.voteSkipCooldownSeconds));
        broadcast(currentServer, "[接力投票] 全票通过（" + teamNames
                + "）：跳过当前维度 → 全体队伍将在本 tick 结束时进入新的随机维度"
                + "（本回合接力者与回合计时不变）。", ChatFormatting.GREEN);
    }

    private static String describeTeamNames(List<VoteTally.TeamResult> results) {
        List<String> names = new ArrayList<>(results.size());
        for (VoteTally.TeamResult result : results) {
            names.add("#" + result.teamIndex() + " " + result.teamName());
        }
        return String.join("、", names);
    }

    // ------------------------------------------------------------------------------------
    // 状态 / 反馈
    // ------------------------------------------------------------------------------------

    private static List<String> statusLines(List<RelayTeamState> teams, List<VoteTally.TeamInfo> infos,
            GameplayConfig config, VoteTally.Evaluation evaluation) {
        List<String> lines = new ArrayList<>();
        int cooldown = VoteSkipPolicy.remainingCooldownSeconds(voteTick, cooldownUntilTick);
        StringBuilder head = new StringBuilder();
        head.append("投票跳维状态：每队至少 ")
                .append(VoteSkipPolicy.effectiveVotesPerTeam(config.relay.voteSkipVotesPerTeam))
                .append(" 票（单队在线人数不足时取在线人数）；目前 ")
                .append(evaluation.satisfiedTeams()).append('/').append(evaluation.totalTeams())
                .append(" 支队伍已同意，共 ").append(evaluation.totalVotes()).append(" 票");
        if (cooldown > 0) {
            head.append("；跳维冷却剩余 ").append(cooldown).append(" 秒");
        }
        lines.add(head.toString());

        for (VoteTally.TeamResult result : evaluation.teams()) {
            StringBuilder line = new StringBuilder();
            line.append('#').append(result.teamIndex()).append(' ').append(result.teamName()).append("：")
                    .append(result.votesText()).append(" 票（在线 ").append(result.onlineMembers()).append(" 人）");
            if (result.offlineBlocked()) {
                line.append(" —— 没有在线队员，无法同意");
            } else if (result.satisfied()) {
                line.append(" —— 已同意");
            } else {
                line.append(" —— 未满足");
            }
            List<String> voters = new ArrayList<>();
            RelayTeamState team = findTeamState(teams, result.teamIndex());
            if (team != null) {
                for (ServerPlayer member : team.members) {
                    if (member != null && TALLY.isVoted(member.getUUID())) {
                        voters.add(member.getScoreboardName());
                    }
                }
            }
            line.append("；投票者：").append(voters.isEmpty() ? "无" : String.join("、", voters));
            lines.add(line.toString());
        }

        if (evaluation.passed()) {
            lines.add("全部队伍已同意：等待跳维（本 tick 结束时执行，仅换维度、不结束回合）。");
        } else {
            lines.add("尚未全票通过：" + evaluation.summary() + "。");
        }
        lines.add("用法：/relay vote 投票；/relay vote status 查看；/relay vote cancel 撤回本票。"
                + "旁观者/未分队玩家不能投票。");
        return lines;
    }

    private static void replyProgress(CommandSourceStack source, VoteTally.TeamInfo team,
            VoteTally.Evaluation evaluation) {
        VoteTally.TeamResult own = null;
        for (VoteTally.TeamResult result : evaluation.teams()) {
            if (result.teamIndex() == team.teamIndex()) {
                own = result;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("投票成功。当前 ").append(evaluation.satisfiedTeams()).append('/')
                .append(evaluation.totalTeams()).append(" 支队伍已同意（共 ")
                .append(evaluation.totalVotes()).append(" 票）");
        if (own != null) {
            sb.append("；你所在队伍 ").append(own.teamName()).append("：")
                    .append(own.votesText()).append(" 票");
        }
        sb.append("。");
        reply(source, sb.toString());
        List<String> offline = evaluation.offlineTeamNames();
        if (!offline.isEmpty()) {
            reply(source, "以下队伍没有在线队员，暂时无法通过：" + String.join("、", offline) + "。");
        }
    }

    /** 投票前置条件（配置 / relay 对局 / 队伍快照）。返回 {@code allowed=false} 时带着中文原因。 */
    private static VoteGate voteGate() {
        GameplayConfig config = config();
        if (config == null || config.relay == null) {
            return VoteGate.deny("配置尚未初始化（服务器还没启动完）。");
        }
        // 0.9.26 审查 P2-1：relay.enabled=false 时本模组完全不接管换维，投票必然无法执行；
        // 在投票入口就明确拒绝（否则会出现「投票通过后被跳维逻辑拒绝、票不清、无冷却」的不一致状态）。
        if (!config.relay.enabled) {
            return VoteGate.deny("配置 relay.enabled=false，本模组不接管换维，投票跳维不可用。");
        }
        if (!config.relay.voteSkipEnabled) {
            return VoteGate.deny("投票跳维已在配置中关闭（relay.voteSkipEnabled=false）。");
        }
        if (!RelayBridge.isAvailable()) {
            return VoteGate.deny("未检测到 relay-survival，/relay vote 不可用。");
        }
        if (!RelayBridge.isRunning()) {
            return VoteGate.deny("relay 没有在对局中，先 /relay bingo 或 /relay start。");
        }
        if (config.relay.bingoOnly && !RelayBridge.isBingo()) {
            return VoteGate.deny("当前不是 relay Bingo 模式（relay.bingoOnly=true 时本模组不接管换维）。");
        }
        List<RelayTeamState> teams = RelayBridge.snapshot();
        if (teams.isEmpty()) {
            return VoteGate.deny("当前没有接力队伍，无法投票。");
        }
        // 投新票前先把「已结束回合/已跳维」的旧票清掉，避免上一回合的票把本回合直接凑满。
        syncRound(teams);
        List<VoteTally.TeamInfo> infos = teamInfos(teams);
        TALLY.prune(infos);
        return new VoteGate(true, null, teams, infos, config);
    }

    /** 投票前置条件检查结果。 */
    private record VoteGate(boolean allowed, String message, List<RelayTeamState> teams,
            List<VoteTally.TeamInfo> infos, GameplayConfig config) {

        private static VoteGate deny(String message) {
            return new VoteGate(false, message, List.of(), List.of(), null);
        }
    }

    // ------------------------------------------------------------------------------------
    // 聊天 / 工具
    // ------------------------------------------------------------------------------------

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal("[接力投票] " + text).withStyle(ChatFormatting.GREEN), false);
    }

    private static void fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal("[接力投票] " + text));
    }

    private static void broadcast(MinecraftServer currentServer, String text, ChatFormatting color) {
        if (currentServer == null) {
            return;
        }
        try {
            currentServer.getPlayerList().broadcastSystemMessage(
                    Component.literal(text).withStyle(color), false);
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay vote 广播失败: {}", t.toString());
        }
    }

    private static GameplayConfig config() {
        try {
            return GameplayManager.get().config();
        } catch (Throwable t) {
            LOG.debug("[gameplay] /relay vote 读取配置失败: {}", t.toString());
            return null;
        }
    }
}
