# ∞ Bingo —— 20w14∞ × Yet Another Bingo 数据包

把 **20w14∞（infinity）** 的全部可获得方块变成 Yet Another Bingo 的目标池，并提供一套
「积分 + 广播」用的记分板与函数。

- 目标平台：Minecraft **26.3**（`pack.mcmeta` 用 `min_format`/`max_format` `[121, 0]`）
- 配套模组：**Yet Another Bingo 2.15.1+mc26.3**（Fabric/Quilt，需 Fabric API）
- 数据包本身不依赖任何 Java 代码；没有装 Bingo 时也能正常加载（只有函数不会被调用）。

## 1. 安装

把 `infinity-bingo.zip`（或解包后的 `infinity-bingo/` 目录）放到：

| 环境 | 路径 |
| --- | --- |
| 单人/客户端世界 | `.minecraft/saves/<世界名>/datapacks/` |
| 服务端 | `<服务端根目录>/world/datapacks/`（`level-name` 不是 `world` 时改对应目录） |

然后在控制台执行 `/reload` 或 `/datapack list` 确认已启用：

```
/datapack list
# 应能看到 file/infinity-bingo.zip
```

Bingo 自身的配置在 `config/yet-another-minecraft-bingo/`。**必须保持 `server.isLobbyMode=false`（默认）**；
`/bingo lobby` 会删除世界文件夹，任何情况下都不要执行。

## 2. 目录结构

```
infinity-bingo/
├── pack.mcmeta
└── data/
    ├── infinity_bingo/
    │   ├── advancement/visit_skygrid.json              # 「抵达 skygrid」进度
    │   ├── function/
    │   │   ├── init.mcfunction                         # on_pregame
    │   │   ├── starting.mcfunction                     # on_starting / on_countdown
    │   │   ├── playing.mcfunction                      # on_playing
    │   │   ├── postgame.mcfunction                     # on_postgame（算胜者 + 广播比分）
    │   │   ├── broadcast_scores.mcfunction
    │   │   ├── tick.mcfunction                         # 每 tick（#minecraft:tick）
    │   │   ├── check.mcfunction                        # 每 20 tick 阈值检查
    │   │   ├── reach_target.mcfunction
    │   │   ├── setup_skygrid.mcfunction                # 手动：skygrid 玩法说明
    │   │   └── setup_random.mcfunction                 # 手动：随机维度玩法说明
    │   ├── tags/
    │   │   ├── function/tick.json
    │   │   └── item/block_items.json                   # 719 个可获得方块物品
    │   │       item/palette_block_items.json           # 其中默认调色板会生成的子集
    │   └── yet-another-minecraft-bingo/
    │       ├── objectives/*.json                       # 8 个可直接用的目标
    │       └── tierlists/
    │           ├── infinity_all_blocks.tierlist.json   # 719 个方块物品
    │           ├── infinity_random_palette.tierlist.json
    │           └── infinity_custom_objectives.tierlist.json  # 8 个自定义目标（诊断用）
    └── yet-another-minecraft-bingo/
        └── tags/function/on_{pregame,starting,countdown,playing,postgame}.json
```

## 3. 目标清单（`/bingo card <tile> set <id>` 可直接使用）

| 目标 id | 类型 | 判定 | 说明 |
| --- | --- | --- | --- |
| `infinity_bingo:mine_any_64` | `stats` | `minecraft:mined` 求和 ≥ 64 | 挖任意方块 64 个 |
| `infinity_bingo:craft_any_16` | `stats` | `minecraft:crafted` 求和 ≥ 16 | 合成任意物品 16 个 |
| `infinity_bingo:kill_any_10` | `stats` | `minecraft:killed` 求和 ≥ 10 | 击杀任意生物 10 只 |
| `infinity_bingo:visit_skygrid` | `advancement` | `infinity_bingo:visit_skygrid` | 进入 `infinity:dim_927632079`（skygrid） |
| `infinity_bingo:collect_any_block` | `one_of` | `#infinity_bingo:block_items` | 拾取任意一个方块物品（719 种） |
| `infinity_bingo:collect_any_block_stack` | `some_of` | 同上，`min: 16` | 背包里同时有 16 种不同方块 |
| `infinity_bingo:place_any_block_32` | `stats` | `minecraft:used` 求和 ≥ 32 | 放置/使用物品 32 次（含噪，见「已知限制」） |
| `infinity_bingo:score_placeholder` | `scoreboard` | `infinity_points` 增量 ≥ 1 | 供数据包/管理员加分 |

示例：把 1 号格子换成「挖 64 个方块」：

```
/bingo card 1 set infinity_bingo:mine_any_64
```

`visit_skygrid` 对应的进度文件（无 `display`，所以不会弹 toast）：

```json
{
  "criteria": {
    "in_skygrid": {
      "trigger": "minecraft:location",
      "conditions": {
        "player": {
          "type": "minecraft:location_check",
          "predicate": { "dimension": "infinity:dim_927632079" }
        }
      }
    }
  }
}
```

`minecraft:location` 每 20 tick 对每个玩家检一次（`ServerPlayer#tick` 里 `tickCount % 20 == 0`），
因此进入维度后最多 1 秒即授予；`on_playing` 会先 `advancement revoke`，
这样「本局重新判定」而不是沿用上一局。

## 4. 完整开局命令序列（SMP 模式）

```
# 0. 只做一次的自检
/datapack list
/bingo                       # 确认 isLobbyMode=false、没有卡面残留

# 1. 选择世界（二选一）
/infinity goto skygrid       # skygrid 单维度（= infinity:dim_927632079）
# 或让玩法1 的换维度循环接管，不要手动 goto

# 2. 队伍与规则
#    队伍：玩家自己 /join <team>（2.15.1 的 /bingo shuffleteams 有参数 bug，见 §8）
/bingo goal full_card        # 25 格全拿（2.15.1 里 /bingo goal items N 有解析 bug，见 §8）
/bingo timelimit off         # 时间由我们的循环控制
/bingo mode inventory        # 可选：物品离手就丢格子

# 3. 目标池
/bingo filter +infinity_all_blocks -unobtainable -tedious
/bingo difficulty 1 3 5 8 8  # S/A/B/C/D 各档抽几格（合计 ≤ 25）

# 4. 开局
/bingo start
```

`/bingo filter` 只写 include 时，卡池 = 该 tierlist 的全部条目；`-tedious` 会再筛掉
YA Bingo 内置「繁琐」标签里的方块（主要是铜的氧化/打蜡变体和部分烧炼方块）。

**不要**执行 `/bingo lobby`（会 `delete world folder`）。

## 5. 两种玩法

### 5.1 skygrid 单维度

1. `/function infinity_bingo:setup_skygrid`（初始化记分板 + 打印步骤）
2. `/infinity goto skygrid`
3. 按第 4 节第 2–4 步开局

skygrid 是空中方块网格，没有地面：先给自己一块落脚平台。出生点搜索距离用
`config/yet-another-minecraft-bingo/game-options.json` 的 `"spawnDistance": 1` 控制
（2.15.1 的 `/bingo options` 只有 `play_to|stalemate|end_when|elytra|preview_card`，没有 `spawn_distance`）；
SMP 模式下 Bingo 本来就不传送玩家，出生点搜索通常会被跳过。

### 5.2 随机维度

1. 服务端加 `-Dinfinity.palette=all`（选用 26.3 全方块调色板）后重启
2. `/function infinity_bingo:setup_random`
3. 按第 4 节开局，换维度由玩法1 的循环负责

`palette=all` 时 `block_pool_263_ground.json`（1017）∪ `block_pool_263_safe.json`（1200）
覆盖了全部 719 个可获得方块物品，所以此时用 `+infinity_all_blocks` 即可；
默认 `palette=116` 时只有 281 个方块物品会真的在世界里出现，
这时改用 `+infinity_random_palette` 更保险。

## 6. tierlist 切换

| 命令 | 含义 |
| --- | --- |
| `/bingo filter +infinity_all_blocks` | 只要本包的 719 个方块物品 |
| `/bingo filter +infinity_all_blocks -tedious -unobtainable` | 推荐配置（去掉繁琐/不可获得） |
| `/bingo filter +infinity_random_palette` | 只要默认 1.16 调色板会生成的 281 个方块 |
| `/bingo filter +infinity_custom_objectives` | 只要本包的 8 个自定义目标（诊断用，见 §9） |
| `/bingo filter +infinity_all_blocks +items` | 全方块 + 内置物品池混合 |
| `/bingo filter everything` | 恢复默认（内置 items + advancements） |

分级（照抄 YA Bingo 内置 `items.tierlist.json` 的分级，只保留方块物品）：

| 档 | 语义（官方定义） | 本次数量 | 例子 |
| --- | --- | --- | --- |
| S | 需要速通级投入 | 32 | 信标、导管、龙蛋、末地石砖、潜影盒、下界合金块、蛙明灯、凋灵玫瑰 |
| A | 难度高但 1 小时内可完成 | 256 | 远古残骸、珊瑚块、海晶石、紫颂/紫珀、樱花/红树/竹系列、幽匿系列 |
| B | 需中等准备或特定生物群系/结构 | 113 | 黑曜石、下界金矿、青金石块、铁块、苔石、冰、睡莲 |
| C | 需要一些准备（约 10–20 分钟） | 160 | 下界岩、灵魂沙、石英、凝灰岩、深板岩矿、蘑菇块、雪块 |
| D | 几乎立刻能拿到 | 158 | 圆石、泥土、橡木/云杉/白桦系列、玻璃、火把、甘蔗 |

> 官方语义是 **S = 最难、D = 最容易**（卡面难度分布按 S→D 递减）。
> 任务书里写的「常见建材 S … 极难 D」是同一套分类但字母方向相反；
> 如果确实需要反向，把 `S`↔`D`、`A`↔`C` 两对数组互换即可（`groups` 不需要动）。

`groups` 共 40 组（覆盖 488 个方块），把同族方块绑在一起，避免整张卡都是铜/羊毛/台阶变体：

```
铜、羊毛、地毯、混凝土、陶瓦、染色玻璃、蜡烛、潜影盒、珊瑚块/扇/珊瑚、
木板、原木、树叶、树苗、门/活板门/告示牌/栅栏/按钮/压力板、砂岩、深板岩、
黑石、下界砖、石英、凝灰岩、硫磺、朱砂、树脂、紫水晶、蛙明灯、冰块、
末地石、紫珀、海晶石、蘑菇、铁轨、玻璃、小花、高花
```

## 7. 记分板与函数

| 记分板 | 用途 |
| --- | --- |
| `infinity_points` | 玩家积分；`score_placeholder` 目标读它 |
| `infinity_bingo` | 内部状态：`#state`（0 空闲/1 准备/2 游戏中/3 结束）、`#timer`、`#reached`、`#best` |
| `infinity_bingo_target` | 胜利阈值，`#target` 默认 0 = 关闭 |

```
/scoreboard players set #target infinity_bingo_target 10   # 10 分即播报胜者
/scoreboard players add Steve infinity_points 1            # 给玩家加分
/function infinity_bingo:broadcast_scores                  # 手动广播比分
```

行为：

- `on_pregame` → `infinity_bingo:init`：补记分板、复位状态、清积分、播报规则（可重复执行）
- `on_starting` / `on_countdown` → `starting`：状态置 1
- `on_playing` → `playing`：状态置 2、清积分、`advancement revoke` 重置 skygrid 判定
- 每 tick：`#minecraft:tick` → `tick`（只在状态 2 累加计数器，每 20 tick 调 `check`）
- `check` → 有人 `infinity_points ≥ #target` 时 `reach_target`，每人每局只播报一次
- `on_postgame` → `postgame`：状态置 3、算最高分、广播胜者与全员比分

阈值达成**不会**自动结束对局（本包不调用 `/bingo end`，避免 Bingo 未安装时报错）；
管理员看到播报后手动 `/bingo end`。

## 8. 已知限制

1. **`place_any_block_32` 用的是 `minecraft:used` 统计**：原版把「放置方块」和「使用物品」
   合并计数，所以吃东西、拉弓也会算。想要严格「放置方块」只能每个方块写一个
   `minecraft:placed_block` 进度，代价过大。
2. **`visit_skygrid` 用的是进度**：进度一旦获得会持久化。`on_playing` 已经
   `advancement revoke @a only infinity_bingo:visit_skygrid`；如果你手动把玩家扔进
   skygrid 再开局，会立刻被判完成（这符合「本局内到达」的语义，但不适合 skygrid 单维度局）。
3. **`collect_any_block` / `collect_any_block_stack` 依赖物品标签**：
   `#infinity_bingo:block_items` 有 719 项，`one_of` 展开后是一个很大的子目标集合，
   首次生成卡面时可能比普通目标慢一点（实测见 `gameplay/docs/gameplay-2-bingo.md`）。
4. **只覆盖「有物品形态且可获得」的方块**：26.3 共有 752 个方块物品，
   其中 33 个（`air`/`bedrock`/`barrier`/命令方块/结构方块/spawner/`infested_*` 等）
   不在 YA Bingo 的可获得物品表里，已被排除。
5. **分级是官方 `items.tierlist.json` 的方块子集**：`deepslate_coal_ore` 之类在官方表里
   本来就偏高/偏低，没有逐条改写。
6. **依赖 Bingo 的函数标签名**：`function #yet-another-minecraft-bingo:on_<state>`
   是 2.15.1 反编译确认的行为；换 Bingo 大版本后需要重新核对。
7. **SMP 模式前提**：本包假设 `isLobbyMode=false`。Lobby 模式会删世界、接管传送与背包。
8. **Bingo 2.15.1 自己的命令 bug（与数据包无关）**：实测控制台/RCON 执行
   `/bingo goal items <N>`、`/bingo goal lines <N>`、`/bingo goal count`、`/bingo shuffleteams <N>`
   全部返回 `Incorrect argument for command`（整数参数解析失败）。可用替代：
   - 目标格数：`/bingo goal full_card`（实测可用），或直接改
     `config/yet-another-minecraft-bingo/game-options.json`：
     `"goal": { "type": "items", "items": 10 }`（改完需重启服务端才生效）；
   - 队伍：用玩家侧 `/join <team>`，或改 `game-options.json` 的 `teamCount`。
9. **同一张卡上同时放 `collect_any_block` 和 `collect_any_block_stack` 只会保留一个**：
   两者的 `objectives` 都展开成同一份 `#infinity_bingo:block_items`，Bingo 生成卡面时按
   “相同目标来源”去重（实测 8 个目标只出 7 格）。这是预期行为，不是加载错误。

## 9. 如何验证

```
# 1. 数据包是否被识别（无 JSON / metadata 错误）
/datapack list

# 2. 函数是否存在、能否执行（缺函数会直接报 Unknown function）
/function infinity_bingo:setup_skygrid
/function infinity_bingo:broadcast_scores

# 3. Bingo 的函数标签是否接上（标签不存在会报 Unknown function #...）
/function #yet-another-minecraft-bingo:on_pregame

# 4. 目标是否被识别
/bingo card 1 set infinity_bingo:mine_any_64
/bingo card 2 set infinity_bingo:visit_skygrid
/bingo card 3 set infinity_bingo:collect_any_block

# 5. tierlist 是否被识别
/bingo filter +infinity_all_blocks
/bingo                        # 输出里应显示刚设置的 filter 与卡面

# 6. 8 个自定义目标是否都能被解析（服务端诊断流程，不需要玩家）
/bingo filter +infinity_custom_objectives
/bingo difficulty 0 0 0 0 8   # 该表只有 8 个 D 档目标
/bingo start                  # 日志不应出现 “could not resolve objective …”
/bingo end
# 每次只验证一个目标时：把它单独放进一个 D 档 tierlist，filter 后看
# [CardService] “Card has generated with 1 entries” —— 出现 1 就说明该目标解析成功。
```

`/bingo card <tile> set <id>` 只允许**玩家**执行（控制台执行会得到
`permissions.requires.player`），所以上面的 tierlist 流程是不开客户端时最稳的验证方式。

服务端日志（`logs/latest.log`）里不应出现：

- `Failed to load datapack` / `Couldn't parse ... json`
- `Unknown function` / `Unknown or invalid command`
- `Couldn't load tag ... as it is missing following references`

## 10. 兼容性结论

- ✅ 只依赖数据包 API：objective / tierlist / advancement / function tag，全部是 Bingo 2.15.1
  的官方扩展点（`ObjectiveLoader` 读 `yet-another-minecraft-bingo/objectives`，
  `TierListLoader` 读 `.../tierlists`，`DatapackFunctionService` 执行
  `function #yet-another-minecraft-bingo:on_<state>`）。
- ✅ 不需要 Bingo 的 Kotlin/Java API，升级 Bingo 只需重新核对上面三类 JSON 的键名。
- ❌ 不支持 Lobby 模式；❌ 不接管传送（传送仍由 infinity 的玩法1 负责）。

> 以上全部结论都来自 26.3 + Bingo 2.15.1+mc26.3 的实机验证：
> `/datapack list` 显示 `file/infinity-bingo.zip (world)`；`/reload` 后
> `[TierListLoader]` 读到 3 张表、`[CardService] Validating list …` 无报错；
> `/bingo filter +infinity_all_blocks` 被接受并生成 25 格卡面；
> `/bingo start` 后 `GameState changed: … -> playing`，
> `#state` 记分板被本包的 `on_playing` 置为 2，`/bingo end` 后置为 3，
> 证明 `on_playing` / `on_postgame` 函数标签确实被 Bingo 调用。
> 详见 `gameplay/docs/gameplay-2-bingo.md`。

---

## 11. 0.4.0 新增目标与卡池（打平 tierlist + 83 个特殊目标）

0.4.0 把「全方块目标池」打平，并新增一组「收集 / 击杀」特殊目标。卡面由 Java 侧固定用
下面两条命令生成（25 格全部从 D 档抽取，两个 tierlist 的 D 档合并成一个等权池）：

```
/bingo filter +infinity_all_blocks +infinity_extra_goals -unobtainable
/bingo difficulty 0 0 0 0 25
```

### 11.1 卡池变化

| 项 | 0.3.1 | 0.4.0 |
| --- | --- | --- |
| `infinity_all_blocks` 档位 | S32 / A256 / B113 / C160 / D158 | **719 项全部进 D 档**（S/A/B/C 空、values 空） |
| `infinity_all_blocks` groups | 40 组（覆盖 488 项） | **空数组 `[]`** |
| 特殊目标 | 8 个（单独 `infinity_custom_objectives`） | **新增 83 个，全部进新表 `infinity_extra_goals` 的 D 档** |

`groups` 必须清空的原因：Bingo 的 `TierListConfig.pickFromTier` 按
`权重 = 1 / 该条目所在所有 groups 的总大小` 抽取；groups 非空时 25 格会偏向小组，
不是 719 项的等概率无放回抽样。清空后 D 档 = **802 项等权池**（719 方块 + 83 特殊目标），
平均每张卡约 2~3 个特殊目标。

### 11.2 新增目标（83 个，命名空间 `infinity_bingo:`）

| 类别 | 数量 | JSON type | 代表 id | 判定 |
| --- | --- | --- | --- | --- |
| 护甲全套 | 6 | `all_of` | `armor_set_leather` … `armor_set_netherite` | 头盔 + 胸甲 + 护腿 + 靴子全部持有（4 件） |
| 工具全套 | 7 | `all_of` | `tools_set_wooden` … `tools_set_netherite` | 剑 + 镐 + 斧 + 锹 + 锄 + 矛全部持有（26.3 共 6 件） |
| 随机集齐 | 8 | `some_of` | `collect_any_block_3_8`、`collect_any_wool_2_6`、`collect_any_disc_1_3` … | 背包里同时持有 N 种不同物品，N 每张卡随机（`min` 为 `{"type":"random"}`） |
| 随机收集数量 | 23 | `item` | `many_cobblestone_8_32`、`many_diamond_1_4` … | 持有 N~M 个同一物品（`count` 随机） |
| 击杀随机生物 | 39 | `stats` | `kill_zombie`、`kill_warden`、`kill_chicken` … | `minecraft:killed` 本局击杀 N 只（敌对生物 1~3 随机，被动生物固定 1） |

八个「随机集齐」目标分别为：`collect_any_block_3_8` / `collect_any_block_8_16` /
`collect_any_wool_2_6` / `collect_any_log_2_6` / `collect_any_plank_2_6` /
`collect_any_flower_2_5` / `collect_any_leaves_2_4` / `collect_any_disc_1_3`。

### 11.3 版本差异与标签替换

- **26.3 原版没有 `#minecraft:music_discs` 物品标签**：26.3 jar 的
  `data/minecraft/tags/item/` 里只有 `creeper_drop_music_discs`；Bingo 内置的
  `simplified/one_of_music_disc` 也引用了这个不存在的标签，在本版本会展开为空并报错。
  因此 `collect_any_disc_1_3` 使用等价的 `#minecraft:creeper_drop_music_discs`
  （12 张标准唱片的原版标签）。
- `#minecraft:wool` / `#minecraft:logs` / `#minecraft:planks` / `#minecraft:flowers` /
  `#minecraft:leaves` 均已在 26.3 原版数据中确认存在。

### 11.4 重新生成

```powershell
python tools/gen_infinity_bingo.py
```

脚本从现有 `infinity_all_blocks` tierlist 读取 719 个条目，生成全部目标与新 tierlist，
镜像同步到本目录（`data/infinity_bingo/**`）并重建两个 `infinity-bingo.zip`
（幂等、zip 固定时间戳、两个 zip 字节一致）。

