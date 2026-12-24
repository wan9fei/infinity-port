# 第三方组件与许可证（20w14∞ All-in-One）

本整合 jar 只是把以下**未经修改**的模组 jar 放进 `META-INF/jars/`，由 Fabric Loader 的嵌套 jar 机制加载；
各模组仍以各自的 mod id、版本、许可证独立存在。

| 组件 | 版本 | mod id | 许可证 | 来源 |
| --- | --- | --- | --- | --- |
| Infinity Port（20w14∞ 移植） | 0.1.16+mc26.3 | `infinity` | MIT | 本项目 `mod/` |
| Infinity Gameplay | 0.9.49 | `infinity-gameplay` | MIT | 本项目 `gameplay/` |
| Relay Survival | 1.52.0 | `relay_survival` | MIT | https://github.com/wan9fei/relay-survival |
| Yet Another Bingo | 2.15.1+mc26.3 | `yet-another-minecraft-bingo` | LGPL-3.0-only | https://modrinth.com/mod/yet-another-minecraft-bingo · https://gitlab.com/horrificdev/bingo |
| └ bingo-api | 2.15.1 | （嵌套于 bingo） | LGPL-3.0-only | 同上 |
| └ fabric-language-kotlin（Bingo 依赖） | 以 Bingo 发布包内实际版本为准 | | Apache-2.0 | https://github.com/FabricMC/fabric-language-kotlin |
| └ HikariCP（Bingo 依赖） | 以 Bingo 发布包内实际版本为准 | | Apache-2.0 | https://github.com/brettwooldridge/HikariCP |
| └ sqlite-jdbc（Bingo 依赖） | 以 Bingo 发布包内实际版本为准 | | Apache-2.0 | https://github.com/xerial/sqlite-jdbc |
| Ping Wheel | 1.12.2 | `pingwheel` | MIT | https://github.com/LukenSkyne/Minecraft-Ping-Wheel |
| NoLoadingScreen（仅客户端包） | 1.3.2-Fabric-26.3 | `noloadingscreen` | [NoLoadingScreen Project License v1.0](https://github.com/BingKKni/NoLoadingScreen/blob/v1.3.2/LICENSE) | [小布丁 (BingKKni)](https://github.com/BingKKni/NoLoadingScreen) |

客户端包原样内嵌小布丁 (BingKKni) 的 [NoLoadingScreen](https://github.com/BingKKni/NoLoadingScreen) 和版权声明，完整许可见其原始 jar 中的 `LICENSE_noloadingscreen`。再分发时须在发布、说明或下载页面显著署名并附上官方仓库链接，不得单独收费或设置付费下载门槛。

Yet Another Bingo 以 LGPL-3.0 分发：本包**未修改**其二进制，仅原样嵌套；其源码可从上面的仓库获取。
如果你再分发本整合包，请保留本文件并遵守各组件许可证（LGPL 组件需提供对应源码的获取方式）。

Minecraft 本体、原版资产与商标归 Mojang Studios / Microsoft 所有；本项目为非官方粉丝工程，详见仓库根 `NOTICE`。
