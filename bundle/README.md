# 整合包（All-in-One Bundle）

通过 Fabric 的**嵌套 jar（JiJ）**机制，把以下五个模组打进一个可分发 jar：

| 内嵌 jar | 组件 |
| --- | --- |
| `infinity-0.1.1+mc26.3.jar` | 主模组（本仓库 `mod/`） |
| `infinity-gameplay-0.9.34.jar` | 玩法子模组（本仓库 `gameplay/`） |
| `relay-survival-1.48.1.jar` | 接力生存（独立仓库） |
| `bingo-2.15.1+mc26.3.jar` | Yet Another Minecraft Bingo（第三方，LGPL-3.0-only） |
| `Ping-Wheel-1.12.2-fabric-26.3.jar` | Ping Wheel（第三方，MIT） |

另外把 `gameplay/datapacks/infinity-bingo.zip` 的 `data/` 内嵌为模组内置数据，因此使用整合包时：
`mods/` 里只放这一个 jar（+ Fabric API），**不要**再放单独的 `infinity-*.jar` / `relay-survival-*.jar` / `bingo-*.jar`，
世界目录也不需要再放 `infinity-bingo.zip`。

## 构建

前置：先用 Gradle 构建 `mod` 与 `gameplay`（见 [docs/BUILD.md](../docs/BUILD.md)），并准备
relay-survival 编译产物与 Bingo jar（第三方，不随本仓库分发）。

```powershell
cd bundle
./build-bundle.ps1
# 自定义输入：
./build-bundle.ps1 -Infinity ..\mod\build\libs\infinity-0.1.1+mc26.3.jar `
                   -Gameplay ..\gameplay\build\libs\infinity-gameplay-0.9.34.jar `
                   -Relay ..\..\relay-survival\build\libs\relay-survival-1.48.1.jar `
                   -Bingo ..\gameplay\run\mods\bingo-2.15.1+mc26.3.jar `
                   -PingWheel .\work\Ping-Wheel-1.12.2-fabric-26.3.jar
```

默认输出 `bundle/dist/JH∞Infinity-0.1.0+mc26.3.jar`（文件名中的 `∞` 用字符码写入脚本，避免 PowerShell 编码问题）。

## 注意

- `bundle/fabric.mod.json` 中 `jars` 条目的文件名**必须**与内嵌 jar 实际文件名一致；升级子模组版本时要同步改清单与脚本默认参数。
- 整合包只分发本项目代码 +（用户自行提供的）第三方 jar 原样嵌套，不修改第三方二进制；分发时请保留
  [THIRD-PARTY-LICENSES.md](THIRD-PARTY-LICENSES.md)。
- Bingo（LGPL-3.0-only）与 relay-survival（MIT）各自保留许可证；Bingo 源码可通过其官方仓库获取。
