# 怎么玩：20w14∞ on Minecraft 26.3

**第一次玩接力 Bingo**　先看[七页实机图解和练习场](GUIDE.md)。0.1.29 起游戏内输入 `/guide` 即可阅读。

本文面向玩家，介绍安装、四种玩法与常用命令。构建方法见 [BUILD.md](BUILD.md)；模组实现与配置项细节见各模块 README 与源码。

## 0. 需要哪些文件

| 文件 | 放在哪 | 什么时候需要 |
| --- | --- | --- |
| `infinity-0.1.1+mc26.3.jar`（主模组） | `mods/` | **总是需要**（客户端与服务端都要） |
| `infinity-gameplay-0.9.34.jar`（玩法子模组） | `mods/` | 随机维度 Bingo / 单人切维计时 / 奖励箱等玩法 |
| `bingo-2.15.1+mc26.3.jar`（Yet Another Bingo） | `mods/` | Bingo 玩法（服务端即可，客户端装才有卡片 GUI） |
| `infinity-bingo.zip`（Bingo 数据包） | 世界目录 `<saves>/<世界>/datapacks/` 或服务器 `<world>/datapacks/` | Bingo 玩法（全物品目标池 + 计分函数） |
| `relay-survival-1.48.1.jar`（接力生存，独立仓库） | `mods/` | 「接力生存 × 随机维度 × Bingo」玩法（客户端+服务端都装才有 HUD） |

依赖：**Fabric Loader 0.20.1+**、**Fabric API 0.165.2+26.3**、**Java 25**、**Minecraft 26.3**。
Sodium 可选（方块染色已兼容；部分 shader pack 可能覆盖顶点色）。

> **只想放一个 jar？** 使用整合包 `JH∞Infinity-0.1.0+mc26.3.jar`：通过 Fabric 嵌套 jar 同时加载
> infinity / gameplay / relay-survival / bingo，并把 `infinity-bingo` 数据包内嵌为模组内置数据；
> 此时 `mods/` 里**不要再放**单独的 `infinity-*.jar`、`relay-survival-*.jar`、`bingo-*.jar`。
> Fabric API 仍需单独安装。

## 1. 玩法一：随机无限维度（原版 20w14∞）

1. 新建世界（生成器选「默认」，模组会接管传送门）。
2. 拿一本**书与笔**，写下想去的地址文本（例如 `the hollow mountain`），保存后把书丢进**下界传送门**——门会变成
   `infinity:neither_portal` 并把你送进对应的无限维度。
3. 常用命令：

| 命令 | 作用 |
| --- | --- |
| `/infinity goto <文本或数字 id>` | 直接前往某个维度（文本按 1.16 书页哈希；拼错会得到另一个世界） |
| `/infinity list` | 列出已访问维度 |
| `/infinity info <id>` | 查看种子/地形/群系/雾色/染色/结构池等 |
| `/infinity test <preset>` | 建一个固定样板测试维度（如 `inverted`、`rails`，用于观察世界生成） |
| `/infinity cleanup items [半径]` | 清理掉落物 |
| `/infinity perf` | 查看性能守卫状态 |

每个维度 id 对应**确定性生成**的世界：同 id 永远同种子、同地形、同群系，可分享地址文本（书页哈希）
给别人探索同一个世界。

### 世界生成要点

- 随机维度固定 5 类生成器（surface / caves / floating / void / flat）+ 随机地貌/调色板/气候混搭；
  恶劣地形（浮空方块、岩浆海、极端结构）都经过落点安全与性能守卫处理。
- 43 个硬编码彩蛋维度按原版内容/命名复刻，可用 `/infinity goto <id>` 参观。
- 主模组配置：`config/infinity.properties`（可手动编辑或启动时通过 `-Dinfinity.<key>=...` 覆盖），
  常用项包括 `loot.singleItem`、`worldgen.deepLavaSea`、`packed.*`、`randomDimensionOres`、
  `explosion.tntChain` 等；用 `/infinity info` 查看当前生效值。

## 2. 玩法二：随机维度 Bingo

需要 **infinity + gameplay + Yet Another Minecraft Bingo** 三者（以及 `infinity-bingo` 数据包）。

1. 服务端安装 Bingo 并放置 `infinity-bingo.zip` 到世界目录 `datapacks/`；
2. 用 `/bingo` 系列命令开局（Bingo 模组自带大厅/队伍/卡片流程）；
3. gameplay 会把卡池限制为「生存可获得物品」、按难度分档随机化目标、按配置控制数量与复合目标
   （`all_of` / `one_of` / `some_of`），并可选地把队伍送进随机 infinity 维度。

常用命令：

| 命令 | 作用 |
| --- | --- |
| `/gameplay status` | 查看 gameplay 模块状态与版本 |
| `/gameplay bingo status` | 查看 Bingo 卡池 / 过滤 / 难度 / 卡面分布 |
| `/gameplay bingo card` | 只读打印当前 25 格卡面（含每格判定阈值） |
| `/gameplay dims` | 查看各队伍的随机维度分配与跳维状态 |
| `/gameplay relay status` | 查看接力/切维配置与单人或团队倒计时 |

## 3. 玩法三：接力生存 × 随机维度 × Bingo

需要 **infinity + gameplay + relay-survival + Bingo**（整合包已全部包含）。
每位玩家轮流接力，只保留一名「接力者」在随机维度中推进进度，其余人旁观；每次轮换/投票可切换维度，
Bingo 卡面与单人切维倒计时显示在右上角。

| 命令 | 作用 |
| --- | --- |
| `/relay start` | 开始一局接力（需在游戏大厅/组队后） |
| `/relay stop` / `/relay pause` / `/relay resume` | 停止 / 暂停 / 继续 |
| `/relay status` | 查看阶段、回合、当前接力者与剩余时间 |
| `/relay bingo <队伍数>` | 以 Bingo 模式开局并分队（需要足够在线玩家） |
| `/relay skip` / `/relay vote` | 跳过 / 投票跳过当前维度 |
| `/relay settings` | 查看/修改本局配置（仅 op） |

更多 relay 命令与配置见 relay-survival 独立仓库的文档。

## 4. 玩家/服务器建议

- 多人服务器建议：Fabric API + 上述模组；`view-distance`/`simulation-distance` 按机器性能调整。
- Bingo/接力局请确保客户端安装对应模组（Bingo 客户端才有卡片 GUI；relay 客户端才有右上角 HUD）。
- 随机维度生成较吃 CPU：刚进入新维度时短暂卡顿属正常；服务器可用 `/infinity perf` 观察。
- 存档中的大数据包（如 `infinity-bingo.zip`）位于世界目录，不要放进 `mods/`。

## 5. 常见问题

**Q：传送门不变成 infinity 传送门？**
确认书与笔已经**保存**（书页有内容），且主模组已加载；门必须是下界传送门方块结构。

**Q：Bingo 卡片不显示 / 只有地图？**
客户端需要安装 Yet Another Minecraft Bingo；服务端安装即可进行游戏逻辑。

**Q：`/gameplay` 命令不存在？**
确认安装了 `infinity-gameplay`（或使用整合包），且版本与主模组匹配。

**Q：想用服务器默认配置一键配置？**
op 执行 `/gameplay defaults dry-run` 预览差异，再 `/gameplay defaults` 应用（写入前自动备份，
server.properties 相关项需重启）。
