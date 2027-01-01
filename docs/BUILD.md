# 构建与环境

本仓库包含两个 Gradle 工程和一套整包脚本，分别是`mod/`（主模组）、`gameplay/`（玩法子模组）、`bundle/`（整包脚本）。
统一要求：**JDK 25**、Minecraft **26.3**、Fabric Loader **0.20.1**、Fabric API **0.165.2+26.3**。

## 1. 主模组 `mod/`

```bash
cd mod
./gradlew build          # Windows: .\gradlew.bat build
./gradlew test           # 仅跑测试
```

- 产物：`mod/build/libs/infinity-0.1.17+mc26.3.jar`
- 测试：`src/test/java`，共 202 个测试类 / 1,500 项（约 30–60 s）。其中金值回归测试会从
  `docs/research/` 读取 `06-golden-vectors.jsonl`、`09-generator-vectors.jsonl`、`10-block-pools-116.jsonl`，
  因此请在**仓库根目录**或其子目录运行 Gradle（测试会向上查找 `docs/research/`）。
- 开发运行：`./gradlew runClient` / `./gradlew runServer`（需要 26.3 dev 环境；首次会下载依赖）。
- 可选 Sodium 验证：`./gradlew runClient -PinfinitySodium`（Sodium 仅 compileOnly，不随模组发布）。

常用覆盖参数（`mod/gradle.properties` 中也可改）：

| 参数 | 说明 |
| --- | --- |
| `-PinfinityQuickPlay` | 启动客户端后直接 quickPlay 到本地服务器 |
| `-PinfinityQuickPlayServer=host:port` | quickPlay 目标（默认 `127.0.0.1:25565`） |
| `-PgoldenVectors=...` / `-PgeneratorVectors=...` / `-PblockPools=...` | 金值文件路径覆盖 |

## 2. 玩法子模组 `gameplay/`

编译 `gameplay` 时使用以下依赖。

1. **主模组**：先构建 `mod`，确保 `mod/build/libs/infinity-0.1.17+mc26.3.jar` 存在（`compileOnly files("../mod/build/libs/...")`）。
2. **relay-survival**：默认路径 `../../relay-survival/build/libs/relay-survival-1.52.1.jar`
   （即把 [relay-survival](https://github.com/wan9fei/relay-survival) 仓库克隆到本仓库的**同级目录**并构建/release），也可用
   `-Prelay_jar_path=<路径>` 覆盖：
   ```bash
   cd gameplay
   ./gradlew build -Prelay_jar_path=../../relay-survival/build/libs/relay-survival-1.52.1.jar
   ```
3. **Yet Another Minecraft Bingo 2.15.1+mc26.3**：放到
   `gameplay/run/mods/bingo-2.15.1+mc26.3.jar`。缺失时构建仍可通过，但会跳过 Bingo 相关 mixin 源码
   （日志有 WARN），运行时也不能使用 Bingo 玩法。Bingo 是第三方模组，本仓库不附带。

4. **Mod Menu 21.0.1** 仅作编译依赖，运行时可选。默认从 TerraformersMC Maven 获取。离线编译可将 jar 放到 `gameplay/run/mods/modmenu-21.0.1.jar`，或传入 `-Pmodmenu_jar_path=<本地 jar 路径>`。

构建产物为 `gameplay/build/libs/infinity-gameplay-0.9.75.jar`。使用 `./gradlew test` 可运行 103 个测试类中的 733 项测试。
- 开发服务器：`./gradlew runServer`（端口来自 `gradle.properties`：`25566`，RCON `25576`）。
- 开发客户端：`./gradlew runClient -PgameplayClient`（quickPlay 到本地 25566）。

## 3. 整合包 `bundle/`

需要同时输出客户端和服务端时，使用下方带 `-ClientOutput` 的命令。客户端额外原样嵌入小布丁 (BingKKni) 的 [NoLoadingScreen 1.3.2](https://github.com/BingKKni/NoLoadingScreen)，首次构建会下载并验证上游 Fabric 26.3 发布包。每个实例只安装一份对应的整合包。

`bundle/build-bundle.ps1` 调用 Python 脚本把五个模组以 Fabric 嵌套 jar（JiJ）方式打包，
并内嵌 `infinity-bingo` 数据包。依赖：

- `mod/build/libs/infinity-*.jar`
- `gameplay/build/libs/infinity-gameplay-*.jar`
- `<同级>/relay-survival/build/libs/relay-survival-*.jar`（或 `-Relay` 覆盖）
- `gameplay/run/mods/bingo-*.jar`（或 `-Bingo` 覆盖）
- `gameplay/datapacks/infinity-bingo.zip`
- Python 3.10+ 和 `bundle/work/Ping-Wheel-1.12.2-fabric-26.3.jar`（或 `-PingWheel` 覆盖）

```powershell
./bundle/build-bundle.ps1 -ClientOutput ./bundle/dist/Client-JH-Infinity-0.1.48+mc26.3.jar -WriteChecksums
# 自定义路径示例：
./bundle/build-bundle.ps1 -Gameplay ..\gameplay\build\libs\infinity-gameplay-0.9.38.jar -Bingo ..\gameplay\run\mods\bingo-2.15.1+mc26.3.jar
```

输出默认 `bundle/dist/JH∞Infinity-0.1.48+mc26.3.jar`。**嵌套清单 `bundle/fabric.mod.json` 里的文件名
必须与实际输入 jar 文件名一致**，否则 Fabric 无法加载嵌套模组；升级子模组版本时请同步修改
`bundle/fabric.mod.json` 与脚本默认参数。

## 4. 版本号与发布一致性

| 组件 | 版本所在 |
| --- | --- |
| 主模组 | `mod/gradle.properties` 的 `mod_version`，`mod/src/main/resources/fabric.mod.json` 用 `${version}` 注入 |
| gameplay | `gameplay/gradle.properties` 的 `mod_version`，`gameplay/src/main/resources/fabric.mod.json` 用 `${version}` |
| 整包 | `bundle/fabric.mod.json` 的 `version`；内嵌条目名随子模组版本 |
| relay | 独立仓库（默认路径 `relay_jar_path` 指向其 build/libs 产物） |

发布前请确保：`mod` 与 `gameplay` 的测试全部通过、`bundle` 内嵌 jar 文件名和版本一致、
`docs/research/` 金值向量随测试更新而更新。

## 5. 常见构建问题

- **`JAVA_HOME` 不是 JDK 25**：Gradle 报 `Unsupported class file major version` 或 Loom 失败；设置 `JAVA_HOME` 指向 JDK 25。
- **Fabric Loom 下载失败**：需要能访问 `https://maven.fabricmc.net/` 与 Maven Central；可配置代理或 Gradle 镜像。
- **gameplay 报 relay 编译期 jar 不存在**：按上面的第 2 步放入 relay jar，或忽略（relay 集成相关源码不编译，但影响玩法 3）。
- **gameplay 报 bingo 相关符号缺失**：放入 Bingo jar；或接受 WARN 跳过 Bingo mixin。
- **Windows 下 Gradle 锁冲突**：确保没有其他 Gradle 进程同时使用同目录；用 `--no-daemon` 可复现问题。
