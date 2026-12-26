# JH∞Infinity 整合包

整合包 0.1.30 使用 Gameplay 0.9.57。普通玩家输入 `/guide` 看[游玩图解](../docs/GUIDE.md)，输入 `/tutorial` 进入练习场。要启用 164 项综合进度池，请先按[任务设置说明](../gameplay/BINGO.md)在服务器为当前世界准备本地条件包。

**客户端**使用 `Client-JH-Infinity-0.1.30+mc26.3.jar`。其中原样收录了小布丁 (BingKKni) 的 [NoLoadingScreen](https://github.com/BingKKni/NoLoadingScreen) 1.3.2，采用[原项目许可证](https://github.com/BingKKni/NoLoadingScreen/blob/v1.3.2/LICENSE)。

**专用服务器**使用 `JH-Infinity-0.1.30+mc26.3.jar` 或同内容的 `JH∞Infinity-0.1.30+mc26.3.jar`。服务端无需安装 NoLoadingScreen。想保留原版加载画面的客户端也可以使用这一版。

安装 Minecraft 26.3、Java 25、Fabric Loader 0.20.1 或更高版本及相应的 Fabric API。每个实例只在 `mods/` 里放一份整合包。请移除以下组件的重复副本。两份包均内置 `gameplay/datapacks/infinity-bingo.zip` 的数据，无需放入世界目录。

| 组件 | 版本 | 使用范围 |
| --- | --- | --- |
| Infinity Port | 0.1.17+mc26.3 | 两份包 |
| Infinity Gameplay | 0.9.57 | 两份包 |
| Relay Survival | 1.52.1 | 两份包 |
| Yet Another Minecraft Bingo | 2.15.1+mc26.3 | 两份包 |
| Ping Wheel | 1.12.2-fabric-26.3 | 两份包 |
| NoLoadingScreen | 1.3.2-Fabric-26.3 | 仅客户端包 |

多人切换维度时，NoLoadingScreen 默认隐藏加载页。同服换维期间，如果目的地区块仍在传输，可能短暂看到天空和 HUD。首次进服默认仍显示加载页。可以在客户端输入 `/nls` 调整“加载新世界”等设置。实际等待时间取决于区块生成、网络和本地渲染。

## 可选的配方查看器

服务端支持同时装 REI 和 JEI。JEI 31.25.0.136 和 MezzConfig 0.7.6 需要独立安装，不内嵌在整合 jar 中。客户端选用其中一种查看器并保留 Infinity 客户端包。详见[动态配方与查看器](../gameplay/README.md#jei-与-rei)。

## 构建

按 [构建说明](../docs/BUILD.md) 用 Gradle 构建本仓库的 `mod`、`gameplay` 和相邻仓库的 `relay-survival`。准备 `gameplay/run/mods/bingo-2.15.1+mc26.3.jar` 和 `bundle/work/Ping-Wheel-1.12.2-fabric-26.3.jar`。在仓库根目录运行以下任一命令。

```powershell
./bundle/build-bundle.ps1 -ClientOutput ./bundle/dist/Client-JH-Infinity-0.1.30+mc26.3.jar -WriteChecksums
```

```sh
python3 bundle/build_bundle.py --client-output bundle/dist/Client-JH-Infinity-0.1.30+mc26.3.jar --write-checksums
```

不指定客户端输出路径时只构建原有五组件整合包，无需下载 NoLoadingScreen。指定后，脚本从 [v1.3.2 官方发布页](https://github.com/BingKKni/NoLoadingScreen/releases/tag/v1.3.2) 获取 Fabric 26.3 原包，校验 SHA-256，再原样嵌套。离线构建可将原件放到 `bundle/work/NoLoadingScreen-1.3.2-Fabric-26.3.jar`。缓存同样需要通过校验。

`bundle/sync-and-build-bundle.ps1` 也支持 `-ClientOutput`。使用 `-FromGitHubRelease` 时，会按指定的输出下载并校验对应的发布包。GitHub Actions 同时构建两份包，并额外提供服务端包的 ASCII 文件名副本。

## 分发

请保留 [第三方许可证说明](THIRD-PARTY-LICENSES.md) 和所有内嵌原件。转发客户端包时，请在整合包说明页、发布页或下载页显著标注作者“小布丁 (BingKKni)”并附上 [NoLoadingScreen 官方仓库](https://github.com/BingKKni/NoLoadingScreen) 链接，不得单独收费或设置付费下载门槛。
