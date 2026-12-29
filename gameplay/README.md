# Infinity Gameplay（infinity-gameplay）

主模组 [infinity](../mod/) 的**玩法子模组**：在随机 infinity 维度上叠加 Bingo、接力生存集成与服务器默认配置工具。
服务端负责判定和换维。安装匹配版本的客户端模组可使用接力面板和卡面提示。

## 版本

**0.9.66** · Infinity 0.1.17+ · Minecraft 26.3 · Fabric Loader 0.20.1+ · Java 25

单人同维死亡重生时，集成服务器会复用客户端确认仍持有的相同区块。重生点周围 3×3、缺失和待发送区块继续刷新。跨维重生、远程连接和无法确认客户端状态时沿用原版发送流程。

编译期需要主模组 jar；可选依赖 [relay-survival](https://github.com/wan9fei/relay-survival) 与 Yet Another Minecraft Bingo（见 [docs/BUILD.md](../docs/BUILD.md) 的构建说明）。

[查看所有样板权重与两种新世界的试游命令](../docs/WORLDS.md)

[任务设置、队内进度和 BlazeandCave 条件包](BINGO.md)

[速通模式的指令、任务界面、搜索范围与限制](../docs/SPEEDRUN.md)

## 功能

- **[游玩指南与浮岛练习场](../docs/GUIDE.md)**　普通玩家用 `/guide` 看七页图解。局外用 `/tutorial` 练习一条连线，`/tutorial hint` 查看下一步，`/tutorial restart` 重练，`/tutorial leave` 回到原位。练习不计入正式卡片。

- **速通模式**根据本局配方、队伍卡片、接力者背包和附近裸露方块安排下一步。管理员用 `/gameplay speedrun on` 开启。玩家用 `/speedrun` 打开面板，`/speedrun select 13` 锁定中心，`/speedrun auto` 恢复自动推荐。默认关闭。

- **随机维度 Bingo**：把 Bingo 卡池限制在生存可获得物品池（`infinity_all_items` + 自定义目标
  `infinity_relay_goals`），按难度分档随机化单格数量、复合目标（`all_of` / `one_of` / `some_of`）的候选与要求数量，
  卡面显示数量与实际判定阈值一致（`/gameplay bingo card` 可核对）。
- **单人/团队切换维度计时**：为 Bingo 单人局提供切维倒计时（右上角 HUD + actionbar fallback），
  暂停/开局倒数不扣时、掉线冻结剩余时间、重连续计；与 relay 的计时面板协同。
- **奖励箱**：随机维度内的奖励箱改为战利品表（旁观者看到"战利品未生成"，开箱时才 roll 随机单物品）。
- **配方与进度**：每局自动解锁全部可学习配方；动态配方（精准采集附魔书 / 附魔之瓶）走原版配方书；
  56 条 26.3 gamerule 与 server.properties 42 个公开键的 `/gameplay defaults` 一键配置（op 2、dry-run、自动备份、幂等）。
- **服务器默认值注入**：preLaunch 阶段向 `config/infinity.properties` 注入 gameplay 需求默认值（不覆盖用户显式设置）。

### 复合目标和夜视

安装配套客户端后，悬停复合目标时，顶部保留 Bingo 原版的纯图标总览，下方显示每项物品图标、本地化名称和完成标记。详情根据剩余高度每页显示最多 8 项，滚动鼠标滚轮可查看其余项目，顶部总览保持不变。音乐唱片按曲名区分。服务器继续用原卡片条件判分。

兼容 Bingo 2.15.1 时，旁观夜视清理只撤销 Bingo 自己发放的效果。配合 Relay 1.52.0 可在 `/relay settings` 的 **基础规则** 中启用 **玩家永久夜视**，默认关闭。

### 虚空救援

开启 `voidRescue.enabled` 时，Infinity 维度或接力对局中的非旁观玩家掉到世界底部以下会受到一次虚空伤害，默认扣两颗心。成功传回后，落点播放升调的唤魔者召唤音，脚下出现一次女巫粒子，获救玩家失明 60 游戏刻。优先回到本维度最近一次站稳的位置。若当时脚尖搭在悬崖外侧或脚下方块已消失，会核对真实支撑块、附近立足面和头顶空间，再尝试本维度的重生点。救援同步清空客户端与服务端的速度。

## 计分与换维

每张活跃 Bingo 卡按自己的 ID 判定。默认每 3 tick 检查一次，`bingo.objectiveTickIntervalTicks=0` 可关闭节流。每次检查只展开一次该卡各玩家的背包，复合目标中的子项共享本次结果。下一张卡或下次检查会重新读取，物品没收、历史达成和计分继续由原有逻辑处理。

用 `/gameplay status` 检查计数。对局进行中，`ran` 为卡面判定次数，`skipped` 为按间隔跳过的次数，`snapshots` 为已生成的背包快照数，`playerScans` 为快照累计包含的玩家数。这些计数在重启时清零。如果存在活跃的物品目标且 `ran` 增长、`snapshots` 持续为零，请检查 Bingo 版本和服务端的 Mixin 日志。

自然换棒会换维，手动跳过、返回上一位或移除队员不触发换维。单人队使用右上角计时面板，旧客户端回退到动作栏。单人队和多人队共用 `/relay settings` 的回合时长。设置变更在新回合生效，队伍缩编为一人时保留当前剩余时间。只有无法读取 Relay 队伍或配置时才使用 `relay.soloTurnSeconds`。仅整局一人时投票换维重置单人计时。多人局中的单人队保留剩余时间。新落点使用临时传送票，离开后不再由接力逻辑永久加载原点区块。

换维完成后，队员在动作栏短暂看到本队的新维度编号。设置 `relay.announce=false` 可关闭。用 `/gameplay dims` 查看全部分配与落点。

约 5% 的随机维度允许生存和冒险玩家飞行。开局或换维成功后，如果本队抵达飞行维度，每位在线队员（含旁观队友）都会在聊天栏收到一次提示，起飞按键按各自的键位设置显示。这个提示独立于维度编号公告。管理员可通过 `/infinity info 37` 查看 `flight=true`。

接力 Bingo 使用默认开局公告时，鼠标移到「规则」上即可查看原来的规则、难度和筛选项。保留自定义公告。额外的积分目标只在阈值为正时显示，扩展积分在结算时只报正分最高者，允许并列。需要查看详细积分时可执行 `/function infinity_bingo:broadcast_scores`。

### 换维预加载

多人队自然交接、单人队定时换维前的最后 1200 tick（20 TPS 时为 60 秒），服务器会为每支队伍预留一个独立的随机维度并准备落点，每 100 tick 续期一次。提前准备不会改变换维时间。开局有倒计时且启用 `relay.hopOnStart` 时也会提前准备。已预热的交接在 Relay 交棒后即可换维，无需额外等待 `relay.hopDelayTicks`。非 Bingo 的最短换维间隔仍生效。

`/relay vote` 通过、`/relay switch`、`/gameplay switch`（含 `all`）均倒计时 100 tick（20 TPS 时为 5 秒），即使当前队伍的落点已准备好也一样。已有预热时沿用该目标。倒计时期间重复指令不会重置计时，恰逢自然交接也只执行一次。等待掉线玩家或暂停时也暂停切维。管理员的 `/gameplay hop` 和性能守卫隔离仍可立即换维。

倒计时结束后，若落点仍未就绪，该队进入“等待换维”，暂留原维度。Relay 1.52.0 会显示等待标题并暂停该队回合，其他队伍继续游戏。单人时钟也会暂停。旧版 Relay 仅支持已有的计时提示，无法提供完整的队伍暂停。额外等待达到 600 tick 或准备失败时，本次切换取消并提示队员。`/gameplay relay status` 可查看目标编号、准备状态与排队时间。取消、对局结束、队伍离场和传送完成后都会解除等待并释放预热资源。

首次启动保留 Relay 已有的旁观牵引设置。仅显式配置 `relay.freeBingoSpectators=true` 时，Gameplay 才会在启动时把 Relay 的 `bingoLeashSpectators` 设为 `false`。已有服务器不会自动恢复曾经被关闭的牵引。

### 动态配方

精准采集附魔书和附魔之瓶的材料随 Bingo 卡种子变化。服务器把配方保存到世界数据包，换卡时只更新这两条配方的合成材料、自动摆放和配方书显示。已学会配方的玩家收到原版增量更新，迟到玩家仍会自动解锁。

首次安装动态数据包、其他数据包覆盖同名配方或校验失败时，服务器会完整重载数据包，可能短暂卡顿。用 `/gameplay recipe test` 检查两条配方的材料、显示和产物。需要手动重写并完整重载时使用 `/gameplay recipe resync`。

### JEI 与 REI

服务端可同时安装两种查看器。客户端选择其中一种即可。使用 JEI 时，在服务端和客户端的 `mods` 目录各安装 [JEI 31.25.0.136](https://modrinth.com/mod/jei/version/E9rh5OqA) 与 [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/MzGKWwYI)。两者是独立的 Fabric 26.3 文件。保留 Infinity 客户端包，主模组的方块和物品注册需要在客户端可用。

* JEI 的工作台分类包含 19 条 `infinity_bingo` 静态配方和 2 条 `infinity_gameplay` 动态配方。可以按成品查合成，也可以按材料查用途。显示的精准采集附魔书带有等级 I，蜜脾块可拆成 4 个蜜脾。
* 进服和完整重载使用 Fabric 的正常配方同步。换卡时，如果原地更新了两条动态配方，服务器会给已声明 JEI 通道的玩家重发协商过的配方集合，再通知 JEI 重建索引。Fabric 接收配方时会替换整个集合，只发送两条会导致其他配方消失。换维本身不会触发重建。旧材料不再匹配，新材料生效。可见性与原版配方书是否解锁独立。
* 世界种子兜底或写盘失败时，运行期配方以相同的两个展示 ID 同步给 JEI，避免重复。服务端继续执行原来的合成匹配与解锁规则。
* 使用 REI 26.3.824 或 26.3.825 时，专用服组装酿造显示只保留材料和药水组件。提示文本交给客户端生成。REI 用户仍需安装相应的 Architectury 和 Cloth Config。
* 管理员可用 `/gameplay recipe verify` 检查内置配方，用 `/gameplay recipe test` 检查动态配方。需要强制完整刷新时使用 `/gameplay recipe resync`。

## 命令（部分）

| 命令 | 作用 |
| --- | --- |
| `/gameplay status` | 模块状态与版本 |
| `/gameplay defaults` / `/gameplay defaults dry-run` | 应用/预览服务器默认配置（op 2） |
| `/gameplay bingo settings` | 打开任务与卡池设置，需要管理员权限和匹配的客户端 |
| `/gameplay bingo status` / `/gameplay bingo card` | Bingo 卡池/卡面诊断 |
| `/gameplay dims` | 各队伍随机维度与跳维状态 |
| `/gameplay relay status` | 接力/切维计时状态 |
| `/gameplay switch [队名或序号或 all]` | 管理员换维，省略参数时选择本队 |
| `/relay vote [status 或 cancel]` | 投票换维、查询或撤票 |
| `/relay switch` | 超过两队时，每队每回合一次单独换维 |
| `/gameplay recipe test` | 动态配方自检 |

配置：`config/infinity-gameplay.json`（结构见源码 `GameplayConfig`）；主模组配置由 `GameplayPreLaunch` 注入。

## 构建

```bash
cd gameplay
./gradlew build -Prelay_jar_path=<relay jar 路径>
```

构建产物为 `gameplay/build/libs/infinity-gameplay-0.9.66.jar`。完整环境说明见 [docs/BUILD.md](../docs/BUILD.md)。

请先构建主模组与同级 Relay 工程，并将 Bingo 2.15.1 放入 `gameplay/run/mods/`。Gradle 从该 jar 读取嵌套的 Kotlin 标准库用于编译和测试。运行时由 Bingo 自带的依赖提供 Kotlin。

`BingoInventorySnapshotTest` 使用 Bingo 的实际递归背包遍历器与模拟玩家。3 个玩家、25 个非永久物品目标及 1 次新增得分检查时，读取全背包的调用次数从 78 降至 3。测试还覆盖容器中的收纳袋、重复物品、空背包和新一轮重新读取。实际 MSPT 仍需在具体世界和玩家负载下测量。

## 许可证

MIT（见仓库根 [LICENSE](../LICENSE)）。第三方模组（Bingo / relay-survival）保留各自许可证。
