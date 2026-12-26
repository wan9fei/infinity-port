package net.jhjack.gameplay.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.bingo.BingoCardProbe;
import net.jhjack.gameplay.bingo.BingoPoolGuard;
import net.jhjack.gameplay.defaults.GameplayDefaultsService;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.jhjack.gameplay.recipe.GameStartRecipeUnlock;
import net.jhjack.gameplay.relay.RelayDimensionManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/**
 * {@code /gameplay} 命令树（0.4.0，权限 LEVEL_GAMEMASTERS = op 2）。
 *
 * <p>本版只有诊断/手动操作命令；真正的玩法由 relay 的 {@code /relay bingo} 驱动：
 *
 * <ul>
 *   <li>{@code status} —— relay 状态 + 各队维度 + Bingo 卡池守卫 + 动态配方摘要；</li>
 *   <li>{@code dims} —— 各队当前分配的 infinity 维度；</li>
 *   <li>{@code hop} —— 强制所有队立刻换维（调试/救场）；</li>
 *   <li>{@code switch [team]} —— 切换当前维度（无参数默认切本队维度，传队伍名/颜色/序号或 {@code all} 切指定队）；</li>
 *   <li>{@code reload} —— 重读 {@code config/infinity-gameplay.json}；</li>
 *   <li>{@code bingo status} —— Bingo 安装/状态/filter/难度分布套用情况；</li>
 *   <li>{@code bingo filter} —— 立刻按顺序执行一次 {@code /bingo filter} + {@code /bingo difficulty}；</li>
 *   <li>{@code bingo card} —— 只读打印当前 Bingo 卡面 25 格（目标 id / 档位 / 是否已达成）；</li>
 *   <li>{@code recipe} —— 打印本局两个动态配方（精准采集附魔书 / 附魔之瓶）的确切材料 + 原版配方书解锁状态；</li>
 *   <li>{@code recipe refresh} —— 立即重新读卡（或兜底）种子并重算，然后打印材料；</li>
 *   <li>{@code recipe test} —— 构造期望输入调用 {@code RecipeManager} 查询，自检两个动态配方能命中、
 *       产物与附魔正确（mixin 是否生效也能借此确认）；</li>
 *   <li>{@code recipe verify} —— 校验本轮新增的 11 个静态配方（e2e 用）；</li>
 *   <li>{@code recipe resync} —— 强制重写动态配方数据包 + 热重载 + 重新解锁原版配方书。</li>
 *   <li>{@code recipe all} —— 立即对全部在线玩家解锁全部可学习配方（等价 {@code /recipe give @a *}；
 *       正常由开局/JOIN 自动完成，本子命令用于诊断与手动补救）。</li>
 *   <li>{@code defaults} —— 0.9.34：一次性把 gamerule / relay / 本模组 / Bingo / server.properties
 *       设成 gameplay 需求默认值（26.3 服务器推荐配置为基线，回合 5 分钟、死亡不掉落、火势蔓延关闭）；
 *       {@code defaults dry-run} 只计算差异不写文件。</li>
 * </ul>
 *
 * <p>0.9.30 起动态配方由服务器<b>自动</b>解锁进在线玩家的原版配方书
 * （{@code ServerPlayer#awardRecipesByKey}），普通玩家无需（也不能）执行 {@code /recipe give}；
 * 本命令树的 {@code recipe} 子命令是管理员诊断入口，并保留材料打印。
 *
 * <p>0.9.33 起游戏开始时还会自动把 {@code RecipeManager#getLearnableRecipes()} 的全部配方解锁给
 * 所有在线玩家（等价 {@code /recipe give @a *}），诊断/手动入口是 {@code /gameplay recipe all}，
 * 状态行在 {@code /gameplay status} 与 {@code /gameplay recipe} 的输出里。
 */
public final class GameplayCommands {

    private GameplayCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
            CommandBuildContext buildContext,
            Commands.CommandSelection selection) {
        net.jhjack.gameplay.speedrun.Speedrun.registerTasks(dispatcher);
        net.jhjack.gameplay.tutorial.Tutorial.commands(dispatcher);
        dispatcher.register(
                Commands.literal("gameplay")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(net.jhjack.gameplay.tutorial.Tutorial.guideCommand())
                        .then(net.jhjack.gameplay.tutorial.Tutorial.practiceCommand())
                        .then(Commands.literal("status")
                                .executes(ctx -> reply(ctx, GameplayManager.get().status())))
                        .then(Commands.literal("dims")
                                .executes(ctx -> reply(ctx, RelayDimensionManager.get().dims())))
                        .then(Commands.literal("hop")
                                .executes(ctx -> reply(ctx, RelayDimensionManager.get().hopNow())))
                        .then(switchSubcommand())
                        .then(Commands.literal("reload")
                                .executes(ctx -> reply(ctx, GameplayManager.get().reload())))
                        // 0.9.34：一次性应用 gameplay 需求默认值（服务器推荐配置基线 + 用户覆盖）。
                        .then(Commands.literal("defaults")
                                .executes(ctx -> reply(ctx, GameplayDefaultsService.apply(
                                        ctx.getSource().getServer(), false)))
                                .then(Commands.literal("dry-run")
                                        .executes(ctx -> reply(ctx, GameplayDefaultsService.apply(
                                                ctx.getSource().getServer(), true)))))
                        .then(net.jhjack.gameplay.speedrun.Speedrun.admin())
                        .then(Commands.literal("bingo")
                                .then(Commands.literal("settings").executes(ctx -> {
                                    net.jhjack.gameplay.bingo.BingoSettingsNetwork.open(
                                            ctx.getSource().getPlayerOrException());
                                    return 1;
                                }))
                                .then(Commands.literal("status")
                                        .executes(ctx -> reply(ctx, BingoPoolGuard.status(
                                                ctx.getSource().getServer(), GameplayManager.get().config()))))
                                .then(Commands.literal("filter")
                                        .executes(ctx -> reply(ctx, BingoPoolGuard.applyNow(
                                                ctx.getSource().getServer(), GameplayManager.get().config()))))
                                .then(Commands.literal("card")
                                        .executes(ctx -> reply(ctx, BingoCardProbe.describe()))))
                        // 0.9.18 动态配方：打印 / 重算 / 匹配自检 / 静态配方校验。
                        // 0.9.33：recipe 输出附带「全配方解锁」诊断；recipe all 立即对在线玩家解锁全部配方。
                        .then(Commands.literal("recipe")
                                .executes(ctx -> reply(ctx, DynamicRecipes.describe()
                                        + "\n" + GameStartRecipeUnlock.describe(
                                                GameplayManager.get().config())))
                                .then(Commands.literal("refresh")
                                        .executes(ctx -> reply(ctx, DynamicRecipes.refreshNow())))
                                .then(Commands.literal("test")
                                        .executes(ctx -> reply(ctx, DynamicRecipes.selfTest())))
                                .then(Commands.literal("verify")
                                        .executes(ctx -> reply(ctx, DynamicRecipes.verifyStaticRecipes())))
                                .then(Commands.literal("resync")
                                        .executes(ctx -> reply(ctx, DynamicRecipes.forceResync())))
                                .then(Commands.literal("all")
                                        .executes(ctx -> reply(ctx, GameStartRecipeUnlock.awardAllNow(
                                                ctx.getSource().getServer(), GameplayManager.get().config())))))
                        // 兼容旧习惯：/gameplay relay status|dims|hop 仍可用。
                        .then(Commands.literal("relay")
                                .then(Commands.literal("status")
                                        .executes(ctx -> reply(ctx,
                                                RelayDimensionManager.get().status())))
                                .then(Commands.literal("dims")
                                        .executes(ctx -> reply(ctx,
                                                RelayDimensionManager.get().dims())))
                                .then(Commands.literal("hop")
                                        .executes(ctx -> reply(ctx,
                                                RelayDimensionManager.get().hopNow())))
                                .then(switchSubcommand())));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> switchSubcommand() {
        return Commands.literal("switch")
                .executes(ctx -> switchReply(ctx,
                        RelayDimensionManager.get().switchTeamDimension(ctx.getSource(), null)))
                .then(Commands.argument("team", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                RelayDimensionManager.get().suggestTeamTargets(), builder))
                        .executes(ctx -> switchReply(ctx,
                                RelayDimensionManager.get().switchTeamDimension(
                                        ctx.getSource(), StringArgumentType.getString(ctx, "team")))));
    }

    private static int switchReply(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Component.literal("换维 · " + message)
                .withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    /** 发送一段中文反馈（按行拆分），返回 1 让命令链继续。 */
    private static int reply(CommandContext<CommandSourceStack> ctx, String message) {
        CommandSourceStack source = ctx.getSource();
        String[] lines = message.split("\n");
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal("[玩法] " + line).withStyle(ChatFormatting.GREEN), false);
        }
        return 1;
    }
}
