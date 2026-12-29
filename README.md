# Infinity Port · 20w14∞ → Minecraft 26.3

**客户端整合包包含小布丁 (BingKKni) 的 [NoLoadingScreen](https://github.com/BingKKni/NoLoadingScreen) 原版 1.3.2。** 多人换维可在 `/nls` 中调整显示选项。服务端使用单独的整合包。

自然换维提前 60 秒预热。`/relay vote` 投票通过、`/relay switch` 和 `/gameplay switch` 均倒计时 5 秒。服务器先生成安全落点，再按负载逐圈扩展至服端视距。到点还未就绪的队伍会看到“等待换维”，该队计时和操作暂时冻结。详见[换维流程与诊断](docs/SEAMLESS.md)。

> 把 2020 年愚人节快照 **20w14∞ / 20w14infinite** 的「无限维度」概念移植到 **Minecraft 26.3 / Fabric** 的可游玩工程：
> 每一条书页文本、每一个数字 id、每一次传送门都对应一个**确定性生成**的无限世界；同时提供随机维度探险、Bingo、接力生存等玩法整合。

![随机维度示例](docs/images/m19-plain-256.png)

**新手从这里开始**　输入 `/guide` 打开 [Relay × Bingo × Infinity 七页图解](docs/GUIDE.md)。局外用 `/tutorial` 前往浮岛练习场，按顺序右键五个材料台，用 `/tutorial leave` 回到原位。自整合包 0.1.29 起内置。

[速通模式](docs/SPEEDRUN.md)支持屏幕边缘箭头。点击任务界面右上角「设置」或输入 `/speedconfig`，即可调整声音、装备升级和收集新物品的偏好。快捷键在「按键绑定 → Infinity · 速通」，默认未指定。管理员用 `/gameplay speedrun on` 启用，玩家用 `/speedrun` 选择任务。另见[常见动物与水桶](docs/WORLDS.md#常见动物和水桶)和[0.1.24 联机试验](docs/VALIDATION-0.1.24.md)。

## 这是什么

本仓库是一个 **Fabric 26.3 模组工程**，包含三部分：

| 目录 | 内容 |
| --- | --- |
| [`mod/`](mod/) | 主模组 **infinity 0.1.17+mc26.3**：20w14∞ 语义移植（书→传送门、确定性维度、43 个硬编码彩蛋维度、`/infinity` 命令、随机世界生成、性能守卫等） |
| [`gameplay/`](gameplay/) | 玩法子模组 **infinity-gameplay 0.9.68**：随机维度 Bingo、单人切换维度计时、奖励箱、配方解锁、`/gameplay defaults` 等（可选集成 relay-survival / Yet Another Bingo） |
| [`bundle/`](bundle/) | 单 jar 整合包打包脚本：把 `infinity + gameplay + relay-survival + bingo + Ping Wheel` 以 Fabric 嵌套 jar（JiJ）形式打成一个可分发 jar，并内嵌 `infinity-bingo` 数据包 |

`relay-survival`（接力生存）是**独立开源仓库**：<https://github.com/wan9fei/relay-survival>，不在本仓库内；本仓库只把它作为可选编译期/运行期依赖。

## 特性概览

- **无限维度 / 确定性世界**：`/infinity goto <文本|数字id>`；书与笔写下地址丢进下界传送门，即可进入对应维度；同一 id 永远生成同一个世界。
- **20w14∞ 内容移植**：随机维度（surface / caves / floating / void / flat…）、随机方块调色板、随机群系气候、雾色/天空色、结构/矿物/地物随机化；43 个硬编码彩蛋维度按原版语义复刻。
- **Bingo 任务**　可选固定格数或逐格独立概率。进度池由服端本地准备，见[任务与设置](gameplay/BINGO.md)。
- **配方查看器**　支持 REI 和 JEI。Gameplay 0.9.42 修复 REI 专用服酿造显示，JEI 可查询 19 条静态配方，另有 2 条配方随 Bingo 卡种子刷新。见[安装说明](gameplay/README.md#jei-与-rei)。
- **玩法整合**：
  - 随机维度 + Bingo（配合 [Yet Another Minecraft Bingo](https://modrinth.com/mod/yet-another-minecraft-bingo) 与 `infinity-bingo` 数据包）；
  - 接力生存 × 随机维度 × Bingo（配合独立仓库 [relay-survival](https://github.com/wan9fei/relay-survival)，可单人切换维度计时、每回合换维等）。
- **工程与运维**：`/infinity` 诊断/清理、逐维度 tick 测量、性能守卫、`/gameplay defaults` 一键服务器默认配置。
- 用 `/infinity test inverted` 进入倒置世界，或用 `/infinity test megastructure` 探索巨构世界。Gameplay 新配置的巨构权重为 2，普通虚空和倒置世界均为 0，密集结构虚空仍为 2。巨构世界高度为 1,024 格。编号维度的城区类型、朝向和中心位置由种子决定。墙体、框架、装饰和整块台阶按群系从完整地形池取材。灯具和窗面使用专门材料池，玻璃板随墙面方向连接。13 个固定试游地点仍可直达，入口长街贯穿 160 个区块。用 `/infinity test megastructure ring` 前往环城广场。
- 普通随机维度按群系抽取结构种类、密度和地面、地下或浮空模式。26.3 全部 52 项原版结构均可参与。用 `/infinity info <编号>` 查看已创建维度的实际规则。
- **测试**。构建时自动运行单元测试，3 项历史存档测试需要本地数据。

查阅[样板权重、巨构坐标和逐群系结构](docs/WORLDS.md)、[换维预热与等待保护](docs/SEAMLESS.md)及[重力更新、重生点及三维度性能](docs/TUNING.md)。

## 环境要求

| 依赖 | 版本 |
| --- | --- |
| Minecraft | **26.3**（unobfuscated，官方类名） |
| Java | **25** |
| Fabric Loader | **0.20.1+** |
| Fabric API | **0.165.2+26.3** |
| Yet Another Minecraft Bingo | 2.15.1+mc26.3（仅 Bingo 玩法、且为可选） |
| relay-survival | 1.52.1（仅接力生存玩法、且为可选；独立仓库：https://github.com/wan9fei/relay-survival） |

## 快速开始（玩家）

1. 安装 Fabric Loader 0.20.1+ 与 Fabric API 0.165.2+26.3（Minecraft 26.3）。
2. 把构建出的 jar 放进 `mods/`：
   - 只想要一个文件：使用整合包 `bundle`（同时加载五个模组，见 `bundle/README`）；
   - 或分别安装 `infinity-0.1.17+mc26.3.jar` / `infinity-gameplay-0.9.68.jar`（玩法需要时再加 relay、Bingo）。
3. 新建世界（默认生成器即可），拿一本**书与笔**写下地址文本，保存后丢进下界传送门。
4. 常用命令：`/infinity goto <文本或id>`、`/infinity list`、`/infinity info <id>`。

更完整的玩法说明、配置项与命令见 **[docs/PLAY.md](docs/PLAY.md)**。

## 构建

需要 JDK 25、Git，以及可访问 Maven/Fabric 仓库的网络。仓库使用 Gradle Wrapper，无需预装 Gradle。

### 主模组

```bash
cd mod
./gradlew build        # Windows: gradlew.bat build
```

产物：`mod/build/libs/infinity-0.1.17+mc26.3.jar`。单元测试使用 `docs/research/` 下的金值向量（`06/09/10`）做回归。

### 玩法子模组

`gameplay` 编译期需要主模组 jar、relay-survival 编译期 jar、以及可选的 Bingo jar：

1. 先构建 `mod`（见上），确保 `mod/build/libs/infinity-0.1.17+mc26.3.jar` 存在；
2. 把 [relay-survival](https://github.com/wan9fei/relay-survival) 仓库克隆到与本仓库**同级**（目录名 `relay-survival`）并构建，或下载其 release jar 放到 `relay-survival/build/libs/relay-survival-1.52.1.jar`；也可用 `-Prelay_jar_path=<绝对或相对路径>` 覆盖；
3. 把 Yet Another Minecraft Bingo 2.15.1+mc26.3 的 jar 放到 `gameplay/run/mods/bingo-2.15.1+mc26.3.jar`（缺失时会跳过 Bingo 相关 mixin 源码，仍可构建其余功能）；
4. 构建：

```bash
cd gameplay
./gradlew build -Prelay_jar_path=../../relay-survival/build/libs/relay-survival-1.52.1.jar
```

产物：`gameplay/build/libs/infinity-gameplay-0.9.68.jar`。

### 单 jar 整合包

`bundle/build-bundle.ps1` 需要 Windows PowerShell 和 Python 3.10+，以及五个输入 jar（主模组、gameplay、Relay、Bingo 和 Ping Wheel）以及 `gameplay/datapacks/infinity-bingo.zip`：

```powershell
./bundle/build-bundle.ps1 -ClientOutput ./bundle/dist/Client-JH-Infinity-0.1.41+mc26.3.jar -WriteChecksums
```

默认从各 `build/libs/` 与同级 `relay-survival/` 取输入；可用参数覆盖路径。输出在 `bundle/dist/`，命名含 `∞` 字符，详见 [bundle/README.md](bundle/README.md) 与 [docs/BUILD.md](docs/BUILD.md)。

## 仓库结构

```
infinity-port/
├── mod/                    # 主模组（Java 源码、资源、单元测试、Gradle 构建）
├── gameplay/               # 玩法子模组（Java 源码、数据包、单元测试、Gradle 构建）
├── bundle/                 # 整合包打包脚本与 fabric.mod.json
├── docs/
│   ├── PLAY.md             # 玩家指南（安装/玩法/命令/配置）
│   ├── BUILD.md            # 构建与环境说明
│   ├── images/             # 截图
│   └── research/           # 单元测试金值向量（06/09/10）与说明
├── LICENSE                 # MIT
├── NOTICE                  # 非官方声明与商标/资产说明
└── README.md
```

## 许可证与声明

- 本仓库代码以 **MIT License** 发布，见 [LICENSE](LICENSE)。
- 本项目是**非官方粉丝移植工程**，与 Mojang / Microsoft 无关。Minecraft 及其资产、商标归 Mojang Studios / Microsoft 所有；仓库不包含 Minecraft 客户端/服务端本体或原版资产。
- 整合包内可选的第三方模组（Yet Another Minecraft Bingo、relay-survival 等）各自保留其许可证；详见 [bundle/THIRD-PARTY-LICENSES.md](bundle/THIRD-PARTY-LICENSES.md) 与 [NOTICE](NOTICE)。
- 20w14∞ 的原始创意与设计归 Mojang；本项目的世界生成/传送门等实现为独立代码复刻，不包含原版反编译代码。
