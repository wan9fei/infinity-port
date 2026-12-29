# Bingo 任务与队内进度

Minecraft Java 26.3 Fabric · 整合包 0.1.34 · Gameplay 0.9.61 · Relay 1.52.1 · YAMB 2.15.1

想查看最近可采材料和下一步合成，请看[速通模式](../docs/SPEEDRUN.md)。锁定目标只改变本队的提示，不会改动卡面或判分。

## 调整任务

管理员使用 `/relay settings` 页脚的「Bingo 任务」，也可直接执行 `/gameplay bingo settings`。需要安装对应版本的客户端。准备阶段保存会重抽当前卡面。结算阶段保存会在下局应用。对局进行中禁止改卡。

| 档位 | 类别 | 默认格数 | 概率模式初始值 |
|---|---|---:|---:|
| S | 铜套装 | 1 | 4% |
| A | 随机复合 | 5 | 20% |
| B | 固定复合 | 0 | 0% |
| C1 | 击杀（84 项） | 1 | 4% |
| C2 | 寻找结构（22 项） | 1 | 4% |
| C3 | 其他进度（58 项） | 2 | 8% |
| D | 单项物品（1,303 项） | 15 | 60% |

固定模式下七项合计 25 格。逐格概率模式下七项均为整数百分比，合计 100%。每格独立抽取类别，C1、C2、C3 的百分比均以整张卡为基准。两个模式独立保存。相同种子和规则可重现结果。界面中的 5×5 预览仅作示例。

C1 只计原有的普通击杀。需命名、戴头颅、指定武器等特殊条件的击杀归 C3，与相关的普通击杀互斥。C2 的同类结构合并变体，因此单卡最多 22 个不同结构。超过 22 的部分转为 D 物品格。C1 或 C3 可单独占满 25 格。缺少本世界条件包时，三个 C 子类合并到原版备用池，最多 12 个不同进度，超出部分转为 D。上述限制不会修改保存值。

A 的全部集齐默认要求 3–5 种，可调整到 1–16 种。任选一种、任选 N 种和固定套装独立判定。S、A、B 的普通候选分别为 15、9、11 个。超过各档数量时自动加入额外铜制品组合、随机模板或固定纺织品组合，这三档均可单独占满 25 格。

设置存储在 `config/infinity-gameplay.json` 的 `bingo` 段。两个数组均按 S、A、B、C1、C2、C3、D 排列。固定模式读 `itemDistribution`，开启 `probabilityMode` 后读 `slotWeights`。两种模式分别保留设置。全部集齐范围为 `allOfMinKinds` 和 `allOfMaxKinds`。管理员在界面保存会启用接力任务池、配额管理和随机复合改写。旧版五档数组升级时保留 S、A、B、D 和原 C 总数。每 4 个 C 按 1、1、2 分配，余数依次分给 C3、C1、C2。YAMB 本身仍用五档，`/gameplay bingo status` 会额外列出当前卡面的三类 C 格数量。

默认 D 池排除 26.3 的 124 种铜方块，含涂蜡、氧化、铜矿石、铜箱、避雷针和铜火把。铜锭、粗铜、铜装备和工具等 15 种材料与装备仍可抽取。S 铜套装和 A 随机复合的候选不受影响。旧版 YAMB 物品名单中已退役的单项会在生成默认卡时过滤，原名单文件保持不动。主动关闭接管或改用自定义过滤器时，卡面遵循自定义规则。

## 为新世界准备进度

服务器使用 [BlazeandCave’s Advancements Pack 1.21.1 的 26.3 发行](https://modrinth.com/datapack/blazeandcaves-advancements-pack/version/YPEkY5bZ)。按[作者使用说明](https://modrinth.com/project/VoVJ47kN)，第三方原包与修改后的条件包均不随模组分发。只在自己的服务器上生成和使用。

从仓库根目录执行以下命令。工具从官方源下载并校验原包。若已有官方文件，可追加 `--source` 和该文件路径。

```powershell
python gameplay/tools/prepare_bingo_bac.py --server 'E:\mc-server\server' --world world27
```

生成工具还会读取服务器下的 `versions/26.3/server-26.3.jar`。其他目录可用 `--vanilla` 指定解包后的 26.3 原版服务端 JAR。省略 `--world` 时读取 `server.properties` 的 `level-name`。工具缓存原包到服务器的 `config/infinity/bacap.zip`，在本世界的 `datapacks/infinity-bingo-bac.zip` 写入 80 条私有进度，去除原包奖励、公告、进度树和其他功能。请勿同时启用缓存中的完整原包。

自 0.1.34 起，可以把自己生成的条件包放入**游戏实例或服务器**的 `config/infinity/infinity-bingo-bac.zip`，让同一实例的新旧世界都能使用。世界自己的同名进度优先，Gameplay 只从通过校验的本地包补齐缺失条件。文件不会复制到存档，包里的其他内容不会启用。安装后重启或重载数据包。如果两处都不能提供完整的 80 条条件，卡面会使用 12 项原版备用池，默认四个 C 格从中抽取。

`/gameplay bingo status` 可检查综合池和载入的候选数，`/gameplay bingo card` 可核对实际卡面。空服自动暂停时，新卡的复合任务可能尚未展开，恢复服务器 tick 后再核对。

## 接力与得分

- 同队只有当前接力者操作躯体。接力者取得的进度会静默同步给队友，旁观和交棒复制不会额外发送原版进度公告。
- 进度格的得分消息优先使用实际达成者的姓名。队员离开后，已达成的卡格和已收集的复合子项由原队保留。新队不继承旧队的私有条件。
- 新局开始重置 `infinity_bingo:bac/` 下的私有条件，保留玩家原版进度。上一局的进度任务可以重新完成。

修改索引后运行 `python gameplay/tools/generate_bingo_goals.py`，重建 Gameplay 和整合包，并为目标世界重新生成本地条件包。

## C 档候选

综合池共 **164 项**。每张卡默认抽 4 格，三类合计可设为 25 格或 100%。同一卡不重复。下表按候选项计数，不把同一任务要求的多次击杀计成多个候选。

| 来源 | 数量 | 筛选方式 |
|---|---:|---|
| 原有击杀 | 84 | 保留原种类和数量范围，44 项按卡种子抽 1–3 只，40 项固定 1 只 |
| BlazeandCave | 48 | 上版 38 项中，普通鱼类击杀和成年硫方怪击杀归入原击杀池，另加入 12 项 |
| 结构探索 | 22 | 覆盖 26.3 原版注册的 52 个结构，按同一结构的不同变体合并 |
| 原版进度 | 10 | 从 126 条非配方进度（含 5 个根节点）筛选，保留可在随机维度独立完成、判定清楚的动作 |

旧版的 12 条原版进度仅用于条件包缺失时的备用池。现在主池也有原版进度。筛选时跳过单纯收集、吃喝和放置、需要固定维度或长流程的任务。找到结构统一归入探索，普通击杀归入击杀，已有同义条件不再单列。主池里的原版目标沿用 26.3 原版条件，每局独立结算，不读取历史完成记录，也不额外发放原版奖励。

抽卡时，先抽一个目标，再排除与它直接冲突的候选。共 31 对双向互斥，覆盖普通击杀与特殊击杀、能共享同一击杀的特殊任务、普通箭与剧毒箭、普通格挡与特定格挡。比如抽到蜘蛛骑士后，普通蜘蛛和对应的骷髅类击杀不会再出现。普通蜘蛛与普通骷髅之间仍可同时出现。

## 待核清单的 16 项处理结果

编号沿用 105 项待核清单。3、7、18 归入旧击杀，13 归入结构，其他 12 项归入 BlazeandCave。

| 编号 | 卡面任务 | 实际判定 |
|---:|---|---|
| 1 | 交给悦灵一件物品 | 成功将物品交到悦灵手上才算。取回物品、只接近悦灵都不计，无地点限制。 |
| 3 | 击杀 1–3 只旋风人 | 按旋风人击杀统计，不要求位于试炼密室。 |
| 7 | 击杀 1–3 只恼鬼 | 按恼鬼击杀统计，不限定召唤来源。 |
| 12 | 被非玩家建造的铁傀儡击杀 | 要求致死来源是非玩家建造的铁傀儡。无村庄位置限制。 |
| 13 | 找到雪屋 | 靠近雪屋部件即可，无需地下室、药水或治愈村民。 |
| 14 | 击杀名为 Slenderman 的末影人 | 检查死亡实体类型和自定义名，区分大小写。 |
| 18 | 击杀 1–3 只嘎枝 | 统计玩家击杀嘎枝。只拆除嘎枝之心而没有产生击杀统计时不计。 |
| 21 | 用金蒲公英阻止幼年生物长大 | 金蒲公英成功锁住幼体年龄才算。解除锁龄不计。 |
| 29 | 触发幽匿尖啸体 | 实际触发幽匿尖啸体。黑暗效果、附近有人触发均不计。 |
| 56 | 用蜘蛛眼繁殖两只犰狳 | 判定繁殖成功。 |
| 57 | 繁殖两匹马 | 判定繁殖成功。 |
| 58 | 用黏液球繁殖两只青蛙 | 判定繁殖成功。 |
| 69 | 获得潮涌能量效果 | 获得潮涌能量效果，单独放置潮涌核心不计。 |
| 77 | 戴着对应的头颅击杀同种生物 | 头颅必须与被杀死的苦力怕、僵尸、骷髅、凋灵骷髅或猪灵匹配。 |
| 81 | 用剧毒之箭射中生物 | 要求射中生物。普通、延长、加强三种剧毒之箭均可。 |
| 82 | 击杀蜘蛛骑士或其坐骑 | 必须存在骷髅类骑蜘蛛的关系，击杀其中任一方即可。 |

## 队内计数和结构范围

击杀按本局击杀时所在队伍累计，旁观者不计。队员离开或交棒不会扣减已取得的击杀数。未达标的击杀计数保存在内存中，服务器重启后不续算。开新局会清空计数。

结构按实际部件的三维包围盒判定，三个坐标轴各放宽 2 格。地表、地下、浮空均有效，只在正上方经过不会触发。每名参赛者每 5 个游戏刻检查一次。只读取已加载区块，不执行定位或强制加载。视距很小时，大型结构的起始区块若未加载，可能需要向结构内部再走一段。

## 结构探索（22 项）

| 卡面任务 | 原版变体数 | 结构 ID（均为 minecraft 命名空间） |
|---|---:|---|
| 找到雪屋 | 1 | `igloo` |
| 找到村庄 | 5 | `village_desert`、`village_plains`、`village_savanna`、`village_snowy`、`village_taiga` |
| 找到掠夺者前哨站 | 1 | `pillager_outpost` |
| 找到林地府邸 | 1 | `mansion` |
| 找到沙漠神殿 | 1 | `desert_pyramid` |
| 找到丛林神庙 | 1 | `jungle_pyramid` |
| 找到沼泽小屋 | 1 | `swamp_hut` |
| 找到废弃矿井 | 2 | `mineshaft`、`mineshaft_mesa` |
| 找到要塞 | 1 | `stronghold` |
| 找到远古城市 | 1 | `ancient_city` |
| 找到试炼密室 | 1 | `trial_chambers` |
| 找到古迹废墟 | 1 | `trail_ruins` |
| 找到废弃营地 | 18 | `abandoned_camp_bamboo_jungle`、`abandoned_camp_birch_forest`、`abandoned_camp_cherry_grove`、`abandoned_camp_dappled_forest`、`abandoned_camp_flower_forest`、`abandoned_camp_forest`、`abandoned_camp_meadow`、`abandoned_camp_old_growth_birch_forest`、`abandoned_camp_old_growth_pine_taiga`、`abandoned_camp_old_growth_spruce_taiga`、`abandoned_camp_pale_garden`、`abandoned_camp_savanna`、`abandoned_camp_snowy_taiga`、`abandoned_camp_sparse_jungle`、`abandoned_camp_swamp`、`abandoned_camp_taiga`、`abandoned_camp_windswept_forest`、`abandoned_camp_wooded_badlands` |
| 找到埋藏的宝藏 | 1 | `buried_treasure` |
| 找到沉船 | 2 | `shipwreck`、`shipwreck_beached` |
| 找到海底废墟 | 2 | `ocean_ruin_cold`、`ocean_ruin_warm` |
| 找到海底神殿 | 1 | `monument` |
| 找到废弃传送门 | 7 | `ruined_portal`、`ruined_portal_desert`、`ruined_portal_jungle`、`ruined_portal_mountain`、`ruined_portal_nether`、`ruined_portal_ocean`、`ruined_portal_swamp` |
| 找到下界要塞 | 1 | `fortress` |
| 找到堡垒遗迹 | 1 | `bastion_remnant` |
| 找到下界化石 | 1 | `nether_fossil` |
| 找到末地城 | 1 | `end_city` |

## 原版进度（10 项）

| 卡面任务 | 悬停补充条件 | 原始进度 ID |
|---|---|---|
| 潜行避免被振动侦测 | — | `minecraft:adventure/avoid_vibration` |
| 用箭射中生物 | — | `minecraft:adventure/shoot_arrow` |
| 与村民或流浪商人完成一次交易 | — | `minecraft:adventure/trade` |
| 用风弹将自己向上弹射至少 7 格 | — | `minecraft:adventure/who_needs_rockets` |
| 拾取悦灵投给你的物品 | — | `minecraft:husbandry/allay_deliver_item_to_player` |
| 用钓竿钓到一条鱼 | — | `minecraft:husbandry/fishy_business` |
| 登上已载有山羊的船 | — | `minecraft:husbandry/ride_a_boat_with_a_goat` |
| 不穿金甲，用金质物品吸引成年猪灵 | — | `minecraft:nether/distract_piglin` |
| 骑乘炽足兽并用诡异菌钓竿加速 | — | `minecraft:nether/ride_strider` |
| 用附魔台给一件物品附魔 | — | `minecraft:story/enchant_item` |

## BlazeandCave（48 项）

| 卡面任务 | 悬停补充条件 | 原始进度 ID |
|---|---|---|
| 让两只鸡繁殖 | — | `blazeandcave:animal/feeding_the_chickens` |
| 让两只绵羊繁殖 | — | `blazeandcave:animal/mary_had_a_little_lamb` |
| 钓上一件垃圾类物品 | — | `blazeandcave:animal/what_a_piece_of_junk` |
| 耗尽一件工具或装备的耐久 | — | `blazeandcave:mining/aww_it_broke` |
| 用盾牌挡住苦力怕爆炸 | — | `blazeandcave:monsters/blast_shield` |
| 亲手点燃苦力怕 | — | `blazeandcave:monsters/controlled_detonation` |
| 击杀幼年僵尸或其变种 | — | `blazeandcave:monsters/ooh_baby` |
| 用风弹击中站在活板门上的生物 | — | `blazeandcave:adventure/from_under_your_feet` |
| 用盾牌挡住劫掠兽的攻击 | — | `blazeandcave:adventure/i_am_ravager_hear_me_roar` |
| 格挡掠夺者发射的弹射物 | — | `blazeandcave:adventure/riot_shield` |
| 用盾牌挡下卫道士的攻击 | — | `blazeandcave:adventure/the_shielding` |
| 驯服一头驴 | — | `blazeandcave:animal/are_we_there_yet` |
| 用小麦繁殖两只山羊 | — | `blazeandcave:animal/billy_the_kid` |
| 驯服一匹马 | — | `blazeandcave:animal/cowboy` |
| 用海草繁殖两只海龟 | — | `blazeandcave:animal/hey_look_mom` |
| 用仙人掌繁殖两只骆驼 | — | `blazeandcave:animal/hump_day` |
| 繁殖两只兔子 | — | `blazeandcave:animal/theyre_breeding_like_rabbits` |
| 用花繁殖两只蜜蜂 | — | `blazeandcave:animal/ya_like_jazz` |
| 从至少 10 格高处落到滴水石锥尖端 | 须落在未含水的尖端 | `blazeandcave:mining/dripstone_drop` |
| 让成年硫方怪吞下方块 | — | `blazeandcave:mining/punching_bag` |
| 用盾牌格挡幻翼攻击 | — | `blazeandcave:monsters/ricochet_swoop` |
| 用末影珍珠击中生物 | — | `blazeandcave:monsters/tele_morph` |
| 从至少 30 格高处落到黏液块上 | — | `blazeandcave:monsters/trampoline` |
| 用盾牌格挡恶魂的攻击 | — | `blazeandcave:nether/fire_blast_shield` |
| 用钓竿钩住一只炽足兽 | — | `blazeandcave:nether/hot_reels` |
| 与生物同在熔岩中时击中它 | — | `blazeandcave:nether/im_in_lava_with_you` |
| 格挡至少 3 格外烈焰人发射的小火球 | — | `blazeandcave:nether/the_nethers_shield` |
| 酿造一瓶虚弱药水 | — | `blazeandcave:potion/a_weak_brew` |
| 酿造一瓶治疗药水 | — | `blazeandcave:potion/medic` |
| 酿造一瓶迅捷药水 | — | `blazeandcave:potion/performance_enhancing_drugs` |
| 用黏液块酿造一瓶渗浆药水 | — | `blazeandcave:potion/secret_of_the_ooze` |
| 酿造一瓶力量药水 | — | `blazeandcave:potion/super_strength` |
| 用雪球杀死烈焰人 | — | `blazeandcave:weaponry/a_snowballs_chance_in_hell` |
| 用钓鱼竿钩住一只猪 | — | `blazeandcave:weaponry/pig_fishing_tournament` |
| 用 TNT 炸死苦力怕 | — | `blazeandcave:weaponry/revenge` |
| 用盾牌挡下一次攻击 | — | `blazeandcave:weaponry/shield_luck` |
| 交给悦灵一件物品 | 须成功把物品放入悦灵手中，空手取回不计 | `blazeandcave:adventure/allayance` |
| 被非玩家建造的铁傀儡击杀 | — | `blazeandcave:adventure/rekt` |
| 击杀名为 Slenderman 的末影人 | 名称区分大小写 | `blazeandcave:adventure/slenderman` |
| 用金蒲公英阻止幼年生物长大 | — | `blazeandcave:biomes/welcome_to_neverland` |
| 触发幽匿尖啸体 | 须由你实际引发尖啸，仅获得黑暗效果不计 | `blazeandcave:mining/shriek_forever_after` |
| 用蜘蛛眼繁殖两只犰狳 | — | `blazeandcave:animal/farmadillo` |
| 繁殖两匹马 | — | `blazeandcave:animal/foal_play` |
| 用黏液球繁殖两只青蛙 | — | `blazeandcave:animal/frog_family` |
| 获得潮涌能量效果 | — | `blazeandcave:biomes/moskstraumen` |
| 戴着对应的头颅击杀同种生物 | 苦力怕、僵尸、骷髅、凋灵骷髅或猪灵 | `blazeandcave:monsters/camouflage` |
| 用剧毒之箭射中生物 | 普通、延长和加强的剧毒之箭均可 | `blazeandcave:monsters/poison_dart` |
| 击杀蜘蛛骑士或其坐骑 | 骷髅类须骑在蜘蛛身上，击杀任一方即可 | `blazeandcave:monsters/spider_skeleton` |

## 原有击杀（84 项）

| 卡面任务 | 原版击杀统计对象 | 任务 ID |
|---|---|---|
| 击杀 1–3 只僵尸 | `minecraft:zombie` | `infinity_bingo:kill_zombie` |
| 击杀 1–3 只尸壳 | `minecraft:husk` | `infinity_bingo:kill_husk` |
| 击杀 1–3 只溺尸 | `minecraft:drowned` | `infinity_bingo:kill_drowned` |
| 击杀 1–3 只僵尸村民 | `minecraft:zombie_villager` | `infinity_bingo:kill_zombie_villager` |
| 击杀 1–3 只骷髅 | `minecraft:skeleton` | `infinity_bingo:kill_skeleton` |
| 击杀 1–3 只流浪者 | `minecraft:stray` | `infinity_bingo:kill_stray` |
| 击杀 1–3 只沼骸 | `minecraft:bogged` | `infinity_bingo:kill_bogged` |
| 击杀 1–3 只凋灵骷髅 | `minecraft:wither_skeleton` | `infinity_bingo:kill_wither_skeleton` |
| 击杀 1–3 只骷髅马 | `minecraft:skeleton_horse` | `infinity_bingo:kill_skeleton_horse` |
| 击杀 1–3 只僵尸马 | `minecraft:zombie_horse` | `infinity_bingo:kill_zombie_horse` |
| 击杀 1–3 只苦力怕 | `minecraft:creeper` | `infinity_bingo:kill_creeper` |
| 击杀 1–3 只蜘蛛 | `minecraft:spider` | `infinity_bingo:kill_spider` |
| 击杀 1–3 只洞穴蜘蛛 | `minecraft:cave_spider` | `infinity_bingo:kill_cave_spider` |
| 击杀 1–3 只末影人 | `minecraft:enderman` | `infinity_bingo:kill_enderman` |
| 击杀 1–3 只末影螨 | `minecraft:endermite` | `infinity_bingo:kill_endermite` |
| 击杀 1–3 只蠹虫 | `minecraft:silverfish` | `infinity_bingo:kill_silverfish` |
| 击杀 1–3 只史莱姆 | `minecraft:slime` | `infinity_bingo:kill_slime` |
| 击杀 1–3 只岩浆怪 | `minecraft:magma_cube` | `infinity_bingo:kill_magma_cube` |
| 击杀 1–3 只烈焰人 | `minecraft:blaze` | `infinity_bingo:kill_blaze` |
| 击杀 1–3 只恶魂 | `minecraft:ghast` | `infinity_bingo:kill_ghast` |
| 击杀 1–3 只女巫 | `minecraft:witch` | `infinity_bingo:kill_witch` |
| 击杀 1–3 只幻翼 | `minecraft:phantom` | `infinity_bingo:kill_phantom` |
| 击杀 1–3 只守卫者 | `minecraft:guardian` | `infinity_bingo:kill_guardian` |
| 击杀 1–3 只远古守卫者 | `minecraft:elder_guardian` | `infinity_bingo:kill_elder_guardian` |
| 击杀 1–3 只潜影贝 | `minecraft:shulker` | `infinity_bingo:kill_shulker` |
| 击杀 1–3 只猪灵 | `minecraft:piglin` | `infinity_bingo:kill_piglin` |
| 击杀 1–3 只僵尸猪灵 | `minecraft:zombified_piglin` | `infinity_bingo:kill_zombified_piglin` |
| 击杀 1–3 只疣猪兽 | `minecraft:hoglin` | `infinity_bingo:kill_hoglin` |
| 击杀 1–3 只猪灵蛮兵 | `minecraft:piglin_brute` | `infinity_bingo:kill_piglin_brute` |
| 击杀 1–3 只僵尸疣猪兽 | `minecraft:zoglin` | `infinity_bingo:kill_zoglin` |
| 击杀 1–3 只掠夺者 | `minecraft:pillager` | `infinity_bingo:kill_pillager` |
| 击杀 1–3 只卫道士 | `minecraft:vindicator` | `infinity_bingo:kill_vindicator` |
| 击杀 1–3 只唤魔者 | `minecraft:evoker` | `infinity_bingo:kill_evoker` |
| 击杀 1–3 只幻术师 | `minecraft:illusioner` | `infinity_bingo:kill_illusioner` |
| 击杀 1–3 只劫掠兽 | `minecraft:ravager` | `infinity_bingo:kill_ravager` |
| 击杀 1–3 只巨人 | `minecraft:giant` | `infinity_bingo:kill_giant` |
| 击杀 1–3 只恼鬼 | `minecraft:vex` | `infinity_bingo:kill_vex` |
| 击杀 1–3 只铁傀儡 | `minecraft:iron_golem` | `infinity_bingo:kill_iron_golem` |
| 击杀 1–3 只旋风人 | `minecraft:breeze` | `infinity_bingo:kill_breeze` |
| 击杀 1–3 只嘎枝 | `minecraft:creaking` | `infinity_bingo:kill_creaking` |
| 击杀 1–3 只骆驼尸壳 | `minecraft:camel_husk` | `infinity_bingo:kill_camel_husk` |
| 击杀 1–3 只焦骸 | `minecraft:parched` | `infinity_bingo:kill_parched` |
| 击杀 1–3 只硫方怪 | `minecraft:sulfur_cube` | `infinity_bingo:kill_sulfur_cube` |
| 击杀 1–3 只僵尸鹦鹉螺 | `minecraft:zombie_nautilus` | `infinity_bingo:kill_zombie_nautilus` |
| 击杀 1 只鸡 | `minecraft:chicken` | `infinity_bingo:kill_chicken` |
| 击杀 1 只牛 | `minecraft:cow` | `infinity_bingo:kill_cow` |
| 击杀 1 只猪 | `minecraft:pig` | `infinity_bingo:kill_pig` |
| 击杀 1 只绵羊 | `minecraft:sheep` | `infinity_bingo:kill_sheep` |
| 击杀 1 只兔子 | `minecraft:rabbit` | `infinity_bingo:kill_rabbit` |
| 击杀 1 只马 | `minecraft:horse` | `infinity_bingo:kill_horse` |
| 击杀 1 只驴 | `minecraft:donkey` | `infinity_bingo:kill_donkey` |
| 击杀 1 只骡 | `minecraft:mule` | `infinity_bingo:kill_mule` |
| 击杀 1 只羊驼 | `minecraft:llama` | `infinity_bingo:kill_llama` |
| 击杀 1 只行商羊驼 | `minecraft:trader_llama` | `infinity_bingo:kill_trader_llama` |
| 击杀 1 只流浪商人 | `minecraft:wandering_trader` | `infinity_bingo:kill_wandering_trader` |
| 击杀 1 只狼 | `minecraft:wolf` | `infinity_bingo:kill_wolf` |
| 击杀 1 只豹猫 | `minecraft:ocelot` | `infinity_bingo:kill_ocelot` |
| 击杀 1 只猫 | `minecraft:cat` | `infinity_bingo:kill_cat` |
| 击杀 1 只狐狸 | `minecraft:fox` | `infinity_bingo:kill_fox` |
| 击杀 1 只熊猫 | `minecraft:panda` | `infinity_bingo:kill_panda` |
| 击杀 1 只北极熊 | `minecraft:polar_bear` | `infinity_bingo:kill_polar_bear` |
| 击杀 1 只哞菇 | `minecraft:mooshroom` | `infinity_bingo:kill_mooshroom` |
| 击杀 1 只鹦鹉 | `minecraft:parrot` | `infinity_bingo:kill_parrot` |
| 击杀 1 只蝙蝠 | `minecraft:bat` | `infinity_bingo:kill_bat` |
| 击杀 1 只蜜蜂 | `minecraft:bee` | `infinity_bingo:kill_bee` |
| 击杀 1 只海龟 | `minecraft:turtle` | `infinity_bingo:kill_turtle` |
| 击杀 1 只海豚 | `minecraft:dolphin` | `infinity_bingo:kill_dolphin` |
| 击杀 1 只鱿鱼 | `minecraft:squid` | `infinity_bingo:kill_squid` |
| 击杀 1 只鳕鱼 | `minecraft:cod` | `infinity_bingo:kill_cod` |
| 击杀 1 只鲑鱼 | `minecraft:salmon` | `infinity_bingo:kill_salmon` |
| 击杀 1 只河豚 | `minecraft:pufferfish` | `infinity_bingo:kill_pufferfish` |
| 击杀 1 只热带鱼 | `minecraft:tropical_fish` | `infinity_bingo:kill_tropical_fish` |
| 击杀 1 只炽足兽 | `minecraft:strider` | `infinity_bingo:kill_strider` |
| 击杀 1 只悦灵 | `minecraft:allay` | `infinity_bingo:kill_allay` |
| 击杀 1 只犰狳 | `minecraft:armadillo` | `infinity_bingo:kill_armadillo` |
| 击杀 1 只美西螈 | `minecraft:axolotl` | `infinity_bingo:kill_axolotl` |
| 击杀 1 只骆驼 | `minecraft:camel` | `infinity_bingo:kill_camel` |
| 击杀 1 只青蛙 | `minecraft:frog` | `infinity_bingo:kill_frog` |
| 击杀 1 只发光鱿鱼 | `minecraft:glow_squid` | `infinity_bingo:kill_glow_squid` |
| 击杀 1 只山羊 | `minecraft:goat` | `infinity_bingo:kill_goat` |
| 击杀 1 只快乐恶魂 | `minecraft:happy_ghast` | `infinity_bingo:kill_happy_ghast` |
| 击杀 1 只鹦鹉螺 | `minecraft:nautilus` | `infinity_bingo:kill_nautilus` |
| 击杀 1 只嗅探兽 | `minecraft:sniffer` | `infinity_bingo:kill_sniffer` |
| 击杀 1 只蝌蚪 | `minecraft:tadpole` | `infinity_bingo:kill_tadpole` |
