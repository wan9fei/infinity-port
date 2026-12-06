package net.jhjack.gameplay.relay.vote;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code /relay} 命令树的「权限手术」（0.9.26）。
 *
 * <p><b>为什么要手术</b>：relay-survival 的 {@code /relay} 根字面量带
 * {@code .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))}，
 * 普通玩家连根节点都过不去（Brigadier 解析时每一层节点都做 {@code canUse} 检查），
 * 所以直接把 {@code vote} 子命令挂上去，非 op 玩家仍然不可用。
 *
 * <p><b>手术做法</b>（只反射 Brigadier {@code CommandNode} 的私有 final 字段 {@code requirement}）：
 * <ol>
 *   <li>把 relay 原有每个直接子命令的 requirement 包成
 *       {@code 原 requirement && COMMANDS_GAMEMASTER}（{@link OpGated}），relay 原命令仍然仅 op；</li>
 *   <li>最后把 relay 根节点的 requirement 换成恒真（{@link AllPass}），让 {@code /relay}
 *       这一层对所有在线玩家放行；</li>
 *   <li>本模组注入的 {@code /relay vote} 子树用 {@link #VOTE_SUBTREE_MARKER} 标记 requirement，
 *       手术时靠这个标记识别「哪些节点是我们的、不要包 op」。</li>
 * </ol>
 *
 * <p><b>顺序很重要</b>：先包子节点、再放开根节点。若中途反射失败，根节点的原 op 门还在，
 * 原命令仍然是安全的；最坏情况只是 {@code /relay vote} 回退成「仅 op 可用」（日志 WARN，见
 * {@link SurgeryOutcome#REFLECTION_UNAVAILABLE}）。<b>不会出现「relay 原命令被放开给所有人」</b>。
 *
 * <p><b>幂等</b>：{@link OpGated} / {@link AllPass} 都是本类里的标记类型，重复执行手术只做两次检查，
 * 不会叠成 {@code ((orig && op) && op)}；relay 若在后续 tick/重载里重建了命令树（新节点实例），
 * 下一次手术会把新节点重新包住。{@code /relay vote} 命令节点本身靠
 * {@link #VOTE_SUBTREE_MARKER} 的<b>对象同一性</b>识别，重复 {@code dispatcher.register} 合并时
 * requirement 不会被替换，因此可以安全重入。
 *
 * <p><b>回退</b>：反射不可用（{@link #REQUIREMENT_FIELD} 为 null）时不做任何改动——
 * {@code /relay vote} 保持挂在 relay 的 op 门后面，只有 op 能用；日志会明确说明。
 * 详见 {@code docs/0.9.26-relay-vote.md}。
 */
public final class RelayCommandPermissionSurgeon {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** relay 的命令根字面量。 */
    static final String ROOT_NAME = "relay";

    /** 本模组要挂进 relay 树的子命令名。 */
    static final String VOTE_NAME = "vote";
    static final String SWITCH_NAME = "switch";

    /** 手术结果，供调用方决定日志/降级提示。 */
    public enum SurgeryOutcome {
        /** 本次真的做了包裹/放开（首次或命令树变化后）。 */
        APPLIED,
        /** 已经处理过，无需再动（幂等空转）。 */
        ALREADY_APPLIED,
        /** relay 根下只有 /relay vote（relay 未安装或尚未注册命令），不需要手术。 */
        NO_RELAY_TREE,
        /** /relay vote 节点不存在或不是本模组注入的（不做手术，避免误开别人命令的权限）。 */
        VOTE_NODE_MISSING,
        /** 反射不可用：放弃手术，/relay vote 回退为仅 op 可用。 */
        REFLECTION_UNAVAILABLE,
        /** 反射执行失败：已尽可能保持 relay 原 op 限制，/relay vote 回退为仅 op 可用。 */
        FAILED
    }

    /** relay 根的全放行标记（对象同一性用于幂等判断）。 */
    private static final class AllPass implements Predicate<CommandSourceStack> {
        @Override
        public boolean test(CommandSourceStack source) {
            return true;
        }
    }

    private static final AllPass ALL_PASS = new AllPass();

    /** {@code /relay vote} 子树的放行标记；命令注册时用 {@code .requires(VOTE_SUBTREE_MARKER)}。 */
    private static final class VoteSubtreeMarker implements Predicate<CommandSourceStack> {
        @Override
        public boolean test(CommandSourceStack source) {
            return true;
        }
    }

    /** 对外暴露给 {@code RelayVoteManager} 挂在 vote 字面量上（同时充当「这是我们的节点」的身份标记）。 */
    public static final Predicate<CommandSourceStack> VOTE_SUBTREE_MARKER = new VoteSubtreeMarker();

    /** 把 relay 原 requirement 包一层 op 门的标记类型（重复手术时靠类型判断跳过）。 */
    private static final class OpGated implements Predicate<CommandSourceStack> {

        private final Predicate<CommandSourceStack> original;

        private OpGated(Predicate<CommandSourceStack> original) {
            this.original = original;
        }

        @Override
        public boolean test(CommandSourceStack source) {
            try {
                if (source == null) {
                    return false;
                }
                if (!source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                    return false;
                }
                return original == null || original.test(source);
            } catch (Throwable t) {
                // 权限检查出异常时一律拒绝（安全默认值）。
                return false;
            }
        }
    }

    /** Brigadier {@code CommandNode#requirement} 字段；反射失败时为 {@code null}（回退模式）。 */
    private static final Field REQUIREMENT_FIELD = locateRequirementField();

    /** 只在「同一个根节点」上打一次失败 WARN，避免每 40 tick 刷屏。 */
    private static CommandNode<?> lastFailureRoot;

    private RelayCommandPermissionSurgeon() {}

    private static Field locateRequirementField() {
        try {
            Field field = CommandNode.class.getDeclaredField("requirement");
            field.setAccessible(true);
            return field;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay 权限手术不可用：读取 Brigadier CommandNode#requirement 失败（{}）。"
                    + "回退为「/relay vote 仅 op 可用」，relay 原命令保持 op 限制；如需普通玩家投票请升级"
                    + " Brigadier 或改用其它权限方案。", t.toString());
            return null;
        }
    }

    /** 该节点是否是本模组注入的 {@code /relay vote} 或 {@code /relay switch} 子树（靠 requirement 的对象同一性识别）。 */
    public static boolean isOurVoteNode(CommandNode<?> node) {
        return node != null && node.getRequirement() == VOTE_SUBTREE_MARKER;
    }

    /** 同 {@link #isOurVoteNode}，语义更通用。 */
    public static boolean isOurSubtreeNode(CommandNode<?> node) {
        return isOurVoteNode(node);
    }

    /** 服务器重启（SERVER_STOPPING）时复位「已警告」状态，让下一局仍能再打一次失败日志。 */
    public static void resetLogState() {
        lastFailureRoot = null;
    }

    /**
     * 执行/复查权限手术。可在 SERVER_STARTED 与之后的 tick 周期里反复调用（幂等）。
     *
     * @return 本次手术结果（见 {@link SurgeryOutcome}）
     */
    public static SurgeryOutcome applyRequirementSurgery(MinecraftServer server) {
        try {
            if (server == null) {
                return SurgeryOutcome.FAILED;
            }
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            CommandNode<CommandSourceStack> relayRoot = dispatcher.getRoot().getChild(ROOT_NAME);
            if (relayRoot == null) {
                return SurgeryOutcome.VOTE_NODE_MISSING;
            }
            CommandNode<CommandSourceStack> voteNode = relayRoot.getChild(VOTE_NAME);
            CommandNode<CommandSourceStack> switchNode = relayRoot.getChild(SWITCH_NAME);
            if (!isOurSubtreeNode(voteNode) && !isOurSubtreeNode(switchNode)) {
                // 重要：如果 /relay vote/switch 都不是我们注入的（例如 relay 未来自己加了同名命令），
                // 绝不做「放开根节点」手术，否则会把别人的命令一起放开。
                if (lastFailureRoot != relayRoot) {
                    lastFailureRoot = relayRoot;
                    LOG.warn("[gameplay] /relay 权限手术跳过：/relay vote/switch 节点不存在或不是本模组注入的"
                                    + "（relay 根下 {} 个子命令）。回退为仅 op 可用。",
                            relayRoot.getChildren().size());
                }
                return SurgeryOutcome.VOTE_NODE_MISSING;
            }
            boolean hasRelayChildren = false;
            for (CommandNode<CommandSourceStack> child : relayRoot.getChildren()) {
                if (!isOurSubtreeNode(child)) {
                    hasRelayChildren = true;
                    break;
                }
            }
            if (!hasRelayChildren) {
                // relay 未安装（/relay 根是我们自己注册的，只有本模组子节点）：无需手术。
                return SurgeryOutcome.NO_RELAY_TREE;
            }
            if (REQUIREMENT_FIELD == null) {
                return SurgeryOutcome.REFLECTION_UNAVAILABLE;
            }

            // 第一步：先把 relay 原有的每个直接子命令包成「原 requirement && op」。
            // 万一后面放开根节点失败，原命令仍然是 op-only（安全回退）。
            int wrapped = 0;
            for (CommandNode<CommandSourceStack> child : new ArrayList<>(relayRoot.getChildren())) {
                if (isOurSubtreeNode(child)) {
                    continue;
                }
                if (child.getRequirement() instanceof OpGated) {
                    continue;
                }
                if (!setRequirement(child, new OpGated(child.getRequirement()))) {
                    lastFailureRoot = relayRoot;
                    LOG.warn("[gameplay] /relay 权限手术失败：无法包裹 relay 子命令 /{} 的权限门，"
                            + "保持 relay 原 op 限制（/relay vote 回退为仅 op 可用）", child.getName());
                    return SurgeryOutcome.FAILED;
                }
                wrapped++;
            }

            // 第二步：再放开 relay 根节点（恒真），让 /relay 这一层对所有在线玩家可见。
            boolean rootWasOpen = relayRoot.getRequirement() instanceof AllPass;
            if (!rootWasOpen) {
                if (!setRequirement(relayRoot, ALL_PASS)) {
                    lastFailureRoot = relayRoot;
                    LOG.warn("[gameplay] /relay 权限手术失败：无法放开 /relay 根节点（/relay vote 回退为仅 op 可用；"
                            + "relay 原命令仍仅 op）");
                    return SurgeryOutcome.FAILED;
                }
            }
            if (wrapped > 0 || !rootWasOpen) {
                LOG.info("[gameplay] /relay 权限手术完成：/relay vote 与 /relay switch 对所有在线玩家开放；relay 原命令仍仅 op"
                        + "（本次包裹 {} 个子命令，合计 {} 个子命令）", wrapped, relayRoot.getChildren().size());
                return SurgeryOutcome.APPLIED;
            }
            return SurgeryOutcome.ALREADY_APPLIED;
        } catch (Throwable t) {
            lastFailureRoot = null;
            LOG.warn("[gameplay] /relay 权限手术异常，回退为仅 op 可用 /relay vote: {}", t.toString());
            return SurgeryOutcome.FAILED;
        }
    }

    /**
     * 给启动日志与 e2e 日志断言用的状态行（只读，不改命令树）。
     *
     * <p>格式约定（docs/0.9.26-relay-vote.md 的验证步骤会 grep 这两个关键字）：
     * 根节点「已对所有玩家开放」= 手术成功；「仍为 relay 原始权限」= 回退模式。
     */
    public static String describe(MinecraftServer server) {
        try {
            if (server == null) {
                return "服务器未就绪";
            }
            CommandNode<CommandSourceStack> relayRoot = server.getCommands().getDispatcher().getRoot()
                    .getChild(ROOT_NAME);
            if (relayRoot == null) {
                return "未注入（/relay 根不存在）";
            }
            if (!isOurSubtreeNode(relayRoot.getChild(VOTE_NAME))) {
                return "未注入（/relay vote 不存在或不属于本模组）";
            }
            boolean rootOpen = relayRoot.getRequirement() instanceof AllPass;
            int gated = 0;
            int relayTotal = 0;
            for (CommandNode<CommandSourceStack> child : relayRoot.getChildren()) {
                if (!isOurSubtreeNode(child)) {
                    relayTotal++;
                    if (child.getRequirement() instanceof OpGated) {
                        gated++;
                    }
                }
            }
            return "根节点" + (rootOpen ? "已对所有玩家开放" : "仍为 relay 原始权限（回退：/relay vote 仅 op 可用）")
                    + "；relay 原命令 op 门已包裹 " + gated + "/" + relayTotal
                    + " 个";
        } catch (Throwable t) {
            return "状态读取异常：" + t;
        }
    }

    /** 反射写入 requirement 字段；失败返回 false（调用方按回退处理）。 */
    private static boolean setRequirement(CommandNode<CommandSourceStack> node,
            Predicate<CommandSourceStack> requirement) {
        Field field = REQUIREMENT_FIELD;
        if (field == null) {
            return false;
        }
        try {
            field.set(node, requirement);
            return true;
        } catch (Throwable t) {
            LOG.warn("[gameplay] /relay 权限手术写入 {} 的 requirement 失败: {}", node.getName(), t.toString());
            return false;
        }
    }
}
