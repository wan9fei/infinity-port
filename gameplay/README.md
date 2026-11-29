# Infinity Gameplay（infinity-gameplay）

主模组 [infinity](../mod/) 的**玩法子模组**：在随机 infinity 维度上叠加 Bingo、接力生存集成与服务器默认配置工具。
纯服务端逻辑（除少量 Bingo 客户端配置 preLaunch 注入外不依赖客户端模组）。

## 版本

**0.9.34** · Minecraft 26.3 · Fabric Loader 0.20.1+ · Java 25

编译期需要主模组 jar；可选依赖 [relay-survival](https://github.com/wan9fei/relay-survival) 与 Yet Another Minecraft Bingo（见 [docs/BUILD.md](../docs/BUILD.md) 的构建说明）。

## 功能

- **随机维度 Bingo**：把 Bingo 卡池限制在生存可获得物品池（`infinity_all_items` + 自定义目标
  `infinity_extra_goals`），按难度分档随机化单格数量、复合目标（`all_of` / `one_of` / `some_of`）的候选与要求数量，
  卡面显示数量与实际判定阈值一致（`/gameplay bingo card` 可核对）。
- **单人/团队切换维度计时**：为 Bingo 单人局提供切维倒计时（右上角 HUD + actionbar fallback），
  暂停/开局倒数不扣时、掉线冻结剩余时间、重连续计；与 relay 的计时面板协同。
- **奖励箱**：随机维度内的奖励箱改为战利品表（旁观者看到"战利品未生成"，开箱时才 roll 随机单物品）。
- **配方与进度**：每局自动解锁全部可学习配方；动态配方（精准采集附魔书 / 附魔之瓶）走原版配方书；
  56 条 26.3 gamerule 与 server.properties 42 个公开键的 `/gameplay defaults` 一键配置（op 2、dry-run、自动备份、幂等）。
- **服务器默认值注入**：preLaunch 阶段向 `config/infinity.properties` 注入 gameplay 需求默认值（不覆盖用户显式设置）。

## 命令（部分）

| 命令 | 作用 |
| --- | --- |
| `/gameplay status` | 模块状态与版本 |
| `/gameplay defaults` / `/gameplay defaults dry-run` | 应用/预览服务器默认配置（op 2） |
| `/gameplay bingo status` / `/gameplay bingo card` | Bingo 卡池/卡面诊断 |
| `/gameplay dims` | 各队伍随机维度与跳维状态 |
| `/gameplay relay status` | 接力/切维计时状态 |
| `/gameplay recipe test` | 动态配方自检 |

配置：`config/infinity-gameplay.json`（结构见源码 `GameplayConfig`）；主模组配置由 `GameplayPreLaunch` 注入。

## 构建

```bash
cd gameplay
./gradlew build -Prelay_jar_path=<relay jar 路径>
```

产物：`gameplay/build/libs/infinity-gameplay-0.9.34.jar`。完整环境说明见 [docs/BUILD.md](../docs/BUILD.md)。

## 许可证

MIT（见仓库根 [LICENSE](../LICENSE)）。第三方模组（Bingo / relay-survival）保留各自许可证。
