package net.jhjack.infinity.server;

/**
 * M41-A 生成普查（spawn census）的来源分类。
 *
 * <p>分类的粒度只到「哪一条代码路径把实体加进了世界」：Bingo/Relay 压力测试里同一维度会被
 * 两支队伍轮流驻留，真正需要的区分是「自然刷怪（会随时间累积）」与「一次性其它来源」。
 * 26.3 的刷怪路径已经逐条核对过（见 M41 报告的注入点表），其中
 *
 * <ul>
 *   <li>{@link #NATURAL}：{@code NaturalSpawner#spawnCategoryForPosition}，常驻自然刷怪；</li>
 *   <li>{@link #CHUNK_GENERATION}：{@code NaturalSpawner#spawnMobsForChunkGeneration}，区块首次
 *       生成时的初始生物（它们先被写进 {@code ProtoChunk}，之后经
 *       {@code PersistentEntitySectionManager#addWorldGenChunkEntities} 进入 {code ServerLevel}，
 *       <b>不</b>经过 {@code ServerLevel#addEntity}，所以必须单独记一次）；</li>
 *   <li>{@link #STRUCTURE}：{@code StructureTemplate#placeEntities}（结构模板自带的实体）；</li>
 *   <li>{@link #MOB_SPAWNER}：{@code BaseSpawner#serverTick}（刷怪笼）；</li>
 *   <li>{@link #TRIAL_SPAWNER}：预留（试炼刷怪笼；本轮未单独接线，其生成在 census 里会落到
 *       {@link #OTHER}）；</li>
 *   <li>{@link #OTHER}：兜底——{@code /summon}、繁殖、僵尸增援/转换、投射物、掉落物、经验球等。</li>
 * </ul>
 *
 * <p>这个枚举<b>不</b>依赖任何 Minecraft 类，纯逻辑单测可以直接使用它。
 */
public enum SpawnCensusSource {
    NATURAL("natural"),
    CHUNK_GENERATION("chunk_generation"),
    STRUCTURE("structure"),
    MOB_SPAWNER("mob_spawner"),
    TRIAL_SPAWNER("trial_spawner"),
    OTHER("other");

    /** 每个 (维度, 实体) 条目要保存的计数器个数（= 枚举常量数）。 */
    public static final int COUNT = values().length;

    private final String jsonName;

    SpawnCensusSource(String jsonName) {
        this.jsonName = jsonName;
    }

    /** JSON/census dump 里使用的稳定名字（不要随枚举常量名变化）。 */
    public String jsonName() {
        return jsonName;
    }
}
