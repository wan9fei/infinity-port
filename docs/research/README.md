# docs/research 数据文件

本目录只保留单元测试所需的**金值向量**（项目自建数据，用于保证移植语义与确定性），不是完整调研资料。

| 文件 | 用途 |
| --- | --- |
| `06-golden-vectors.jsonl` | 209 条 DimensionSpec 金值：`SpecGoldenTest` 逐字段验证维度 id → 种子/地形/群系/颜色等 |
| `09-generator-vectors.jsonl` | 209 条生成器金值：`GeneratorSpecGoldenTest` 验证 `seaLevel/biomeSize/riverSize/ground/liquid` |
| `10-block-pools-116.jsonl` | 1.16 `GROUND_BLOCKS` 原始池顺序，`GeneratorSpecGoldenTest` 校验池子顺序一致性 |
| `07-biome-map.json` | 1.16 → 26.3 群系映射（81/81）；`BiomeMapTest` 做抽查 |

测试通过相对路径查找 `docs/research/<file>`（从 `mod/` 工程目录向上查找），因此请勿移动这些文件。

这些数据由项目作者依据 20w14∞ 的公开行为/公开资料独立整理，不包含 Mojang 反编译源码或原版资源文件；
如需引用请注明来源（本项目仓库）。
