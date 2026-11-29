package net.jhjack.infinity.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * M41-A：debug 门控的累计生物生成普查（spawn census）。
 *
 * <h2>为什么需要它</h2>
 * {@code /infinity fluidstats} 只能看到「此刻还活着的实体」，而 200 维 Bingo/Relay 长测里
 * 每个维度只被驻留 1 分钟：很多生物生成后很快被清掉/卸载，瞬时快照会系统性低估。本类把
 * 「实体被加入世界」这件事<b>累计</b>记到 {@code 维度 -> 实体类型 -> 来源} 的计数器里，由
 * {@code /infinity spawncensus status|dump|reset} 读取，dump 写出一个几 MB 的 JSON 供 scp 回传。
 *
 * <h2>门控</h2>
 * 默认<b>关闭</b>，只有 JVM 启动参数 {@code -Dinfinity.debug.spawnCensus=true}（或
 * {@code System.setProperty} 在类首次加载前设置）才开启。关闭时所有注入点在第一个 {@code if}
 * 就返回，代价是一次 volatile 读。自动 dump 间隔：
 * {@code -Dinfinity.debug.spawnCensusDumpSeconds=N}（默认 300 秒）。
 *
 * <h2>计数注入点（26.3 源码核对）</h2>
 * <ul>
 *   <li>{@code ServerLevel#addEntity(Entity)}（{@code @Inject RETURN}，只在返回 true 时计数）——
 *       这是「实体真正进入活着的 ServerLevel」的唯一漏斗：{@code addFreshEntity}、
 *       {@code addFreshEntityWithPassengers}、{@code tryAddFreshEntityWithPassengers}、
 *       {@code /summon}、繁殖、僵尸增援/转换、刷怪笼、结构模板实体、投射物/掉落物全部经过它。
 *       {@code addWithUUID}/{@code addDuringTeleport} 也经过，但目标维度不是 infinity 命名空间时
 *       被忽略。</li>
 *   <li>{@code NaturalSpawner#spawnCategoryForPosition}：常驻自然刷怪；mixin 在调用
 *       {@code addFreshEntityWithPassengers} 前把来源标成 {@link SpawnCensusSource#NATURAL}，
 *       漏斗计数时读取该标签。</li>
 *   <li>{@code NaturalSpawner#spawnMobsForChunkGeneration}：区块生成初始生物。这些实体先进入
 *       {@code WorldGenRegion}/{@code ProtoChunk}，之后由
 *       {@code PersistentEntitySectionManager#addWorldGenChunkEntities} 进入世界，<b>不</b>经过
 *       {@code ServerLevel#addEntity}，所以在这里直接记一次
 *       {@link SpawnCensusSource#CHUNK_GENERATION}，并把实体 UUID 放进去重集合，防止极端情况下
 *       它又从漏斗进来被重复计数。</li>
 *   <li>{@code BaseSpawner#serverTick}（刷怪笼）：来源标 {@link SpawnCensusSource#MOB_SPAWNER}。</li>
 *   <li>{@code StructureTemplate#placeEntities}（结构模板实体）：来源标
 *       {@link SpawnCensusSource#STRUCTURE}。</li>
 * </ul>
 *
 * <p><b>已知缺口</b>（报告里显式标注）：试炼刷怪笼（{@code TrialSpawner}）没有单独接线，归
 * {@link SpawnCensusSource#OTHER}；{@code /summon} 也归 OTHER（调试验证时用它造实体，报告里区分）。
 * 区块生成期的实体是在写入 {@code ProtoChunk} 时计数的：若一个生成中的区块被丢弃/重新生成，
 * 计数可能略高于真正进入世界的数量（实际压力测试里未观察到）。
 */
public final class SpawnCensus {

    /** 打开普查的 JVM 系统属性。 */
    public static final String PROPERTY = "infinity.debug.spawnCensus";
    /** 自动 dump 间隔（秒）的系统属性。 */
    public static final String DUMP_SECONDS_PROPERTY = "infinity.debug.spawnCensusDumpSeconds";
    /** dump 文件名（写在 {@code <world>/infinity/} 下）。 */
    public static final String FILE_NAME = "spawn-census.json";
    private static final String NAMESPACE = "infinity";
    private static final long DEFAULT_DUMP_SECONDS = 300L;
    /** 区块生成 UUID 去重集合的上限；超过后只停止去重，不丢弃计数。 */
    private static final int CHUNK_GENERATION_FINGERPRINT_LIMIT = 262_144;

    private static final SpawnCensusAggregator AGGREGATOR = new SpawnCensusAggregator();
    /** 当前实体是被哪条路径加进来的（只在被包装的刷怪路径上有值）。 */
    private static final ThreadLocal<SpawnCensusSource> CURRENT_SOURCE = new ThreadLocal<>();
    /** 已在区块生成时计过数的实体 UUID；漏斗再见到它时跳过，避免重复计数。 */
    private static final Set<UUID> CHUNK_GENERATION_ENTITIES = ConcurrentHashMap.newKeySet();

    private static volatile Boolean enabledCache;
    private static volatile Long dumpIntervalMillisCache;
    private static volatile long lastDumpMillis = System.currentTimeMillis();
    private static volatile boolean fingerprintOverflowLogged;

    private SpawnCensus() {}

    // ---------------------------------------------------------------------------------------
    // 开关
    // ---------------------------------------------------------------------------------------

    public static boolean enabled() {
        Boolean cached = enabledCache;
        if (cached == null) {
            cached = Boolean.getBoolean(PROPERTY);
            enabledCache = cached;
            if (cached) {
                InfinityMod.LOGGER.info("[census] spawn census ENABLED (-D{}={})", PROPERTY, true);
            }
        }
        return cached;
    }

    public static long dumpIntervalMillis() {
        Long cached = dumpIntervalMillisCache;
        if (cached == null) {
            long seconds;
            try {
                seconds = Long.getLong(DUMP_SECONDS_PROPERTY, DEFAULT_DUMP_SECONDS);
            } catch (NumberFormatException malformed) {
                seconds = DEFAULT_DUMP_SECONDS;
            }
            cached = Math.max(30L, seconds) * 1000L;
            dumpIntervalMillisCache = cached;
        }
        return cached;
    }

    /** 返回本次记录使用的来源（未标记时 = OTHER），仅供日志/测试观察。 */
    @Nullable
    public static SpawnCensusSource currentSource() {
        return CURRENT_SOURCE.get();
    }

    // ---------------------------------------------------------------------------------------
    // 注入点
    // ---------------------------------------------------------------------------------------

    /** 在一条已知来源的「加实体」调用外打标签（例如自然刷怪 / 刷怪笼 / 结构）。 */
    public static void enterSource(SpawnCensusSource source) {
        if (!enabled()) {
            return;
        }
        CURRENT_SOURCE.set(source);
    }

    public static void exitSource() {
        if (!enabled()) {
            return;
        }
        CURRENT_SOURCE.remove();
    }

    /**
     * {@code ServerLevel#addEntity} 的漏斗：实体真正被加进活着的 ServerLevel 时调用（只在成功时
     * 调用，见 {@code ServerLevelCensusMixin}）。只统计 infinity 命名空间的维度。
     */
    public static void onEntityAdded(ServerLevel level, Entity entity) {
        if (!enabled() || level == null || entity == null) {
            return;
        }
        // 玩家（包括 Carpet 假人，它们以 ServerPlayer 形式入世界）不是「生物生成」，不计数。
        if (entity instanceof Player) {
            return;
        }
        String dimensionId = dimensionId(level);
        if (!isInfinityDimension(dimensionId)) {
            return;
        }
        UUID uuid = entity.getUUID();
        if (CHUNK_GENERATION_ENTITIES.remove(uuid)) {
            // 已经在区块生成路径记过数。
            return;
        }
        SpawnCensusSource source = CURRENT_SOURCE.get();
        AGGREGATOR.record(dimensionId, entityTypeId(entity), source == null ? SpawnCensusSource.OTHER : source);
    }

    /**
     * 区块生成完成后进入世界的实体（{@code ServerLevel#addWorldGenChunkEntities}）：它们来自
     * 生成期写进 {@code ProtoChunk} 的实体列表，由 {@code ChunkStatusTasks#postLoadProtoChunk} 在
     * 区块到达 FULL 状态时一次性放入实体管理器，<b>不</b>经过 {@code ServerLevel#addEntity} 漏斗。
     *
     * <p>这个流里混着两类实体：
     * <ul>
     *   <li>区块生成初始自然生物——{@link #onChunkGeneration} 已经记过，UUID 在
     *       {@link #CHUNK_GENERATION_ENTITIES} 里，这里跳过；</li>
     *   <li>结构模板实体（船/村庄/末地城潜影贝等经 {@code StructureTemplate#placeEntities} 写进
     *       protochunk 的实体）——记作 {@link SpawnCensusSource#STRUCTURE}。</li>
     * </ul>
     * 这是「结构来源」的近似实现：26.3 的 {@code StructureTemplate#placeEntities} 把
     * {@code addFreshEntityWithPassengers} 放在 lambda 里，直接对该方法做 {@code @WrapOperation}
     * 会扫不到注入点（M41 第一次部署因此崩溃），所以改为在实体真正进入世界时按「非区块生成自然
     * 生物」归类。非结构、非自然生成的生成期实体（极少）也会落到这一档。
     */
    public static Stream<Entity> censusWorldGenEntities(ServerLevel level, Stream<Entity> entities) {
        if (!enabled() || level == null || entities == null) {
            return entities;
        }
        String dimensionId = dimensionId(level);
        if (!isInfinityDimension(dimensionId)) {
            return entities;
        }
        return entities.map(entity -> {
            if (entity != null) {
                UUID uuid = entity.getUUID();
                if (!CHUNK_GENERATION_ENTITIES.remove(uuid)) {
                    AGGREGATOR.record(dimensionId, entityTypeId(entity), SpawnCensusSource.STRUCTURE);
                }
            }
            return entity;
        });
    }

    /**
     * 区块生成初始生物：{@code NaturalSpawner#spawnMobsForChunkGeneration} 把实体写进
     * {@code WorldGenRegion} 时调用。{@code accessor} 在生成期是 {@code WorldGenRegion}，用
     * {@link ServerLevelAccessor#getLevel()} 拿到真正的 ServerLevel。
     */
    public static void onChunkGeneration(LevelAccessor accessor, Entity entity) {
        if (!enabled() || accessor == null || entity == null) {
            return;
        }
        ServerLevel level = unwrapLevel(accessor);
        if (level == null) {
            return;
        }
        String dimensionId = dimensionId(level);
        if (!isInfinityDimension(dimensionId)) {
            return;
        }
        AGGREGATOR.record(dimensionId, entityTypeId(entity), SpawnCensusSource.CHUNK_GENERATION);
        UUID uuid = entity.getUUID();
        if (CHUNK_GENERATION_ENTITIES.size() < CHUNK_GENERATION_FINGERPRINT_LIMIT) {
            CHUNK_GENERATION_ENTITIES.add(uuid);
        } else if (!fingerprintOverflowLogged) {
            fingerprintOverflowLogged = true;
            InfinityMod.LOGGER.warn("[census] chunk-generation UUID dedupe set reached {} entries; "
                    + "further chunk-generation entities are counted once at placement and no longer "
                    + "deduped", CHUNK_GENERATION_FINGERPRINT_LIMIT);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 命令后端
    // ---------------------------------------------------------------------------------------

    /** {@code /infinity spawncensus status} 的一行摘要。 */
    public static String status() {
        SpawnCensusAggregator stats = AGGREGATOR;
        String state = enabled()
                ? "enabled=true"
                : "enabled=false (set -D" + PROPERTY + "=true and restart)";
        return "spawncensus | " + state + " | " + stats.statusLine(12);
    }

    /** {@code /infinity spawncensus dump}：把当前累计数据写成 {@code <world>/infinity/spawn-census.json}。 */
    public static String dump(MinecraftServer server) {
        if (server == null) {
            return "spawncensus dump | FAILED: no server";
        }
        Path directory = server.getWorldPath(LevelResource.ROOT).resolve("infinity");
        Path file = directory.resolve(FILE_NAME);
        String json = AGGREGATOR.toJson(System.currentTimeMillis());
        try {
            Files.createDirectories(directory);
            Files.writeString(file, json, StandardCharsets.UTF_8);
        } catch (IOException writeFailure) {
            InfinityMod.LOGGER.warn("[census] dump failed: {}", writeFailure.toString());
            return "spawncensus dump | FAILED: " + writeFailure;
        }
        lastDumpMillis = System.currentTimeMillis();
        String message = "spawncensus dump | path=" + file.toAbsolutePath()
                + " dims=" + AGGREGATOR.dimensionCount()
                + " entries=" + AGGREGATOR.entryCount()
                + " total=" + AGGREGATOR.totalCount()
                + " bytes=" + json.length();
        InfinityMod.LOGGER.info("[census] {}", message);
        return message;
    }

    /** {@code /infinity spawncensus reset}：清零。 */
    public static String reset() {
        int dimensions = AGGREGATOR.dimensionCount();
        int entries = AGGREGATOR.entryCount();
        long total = AGGREGATOR.totalCount();
        AGGREGATOR.reset();
        CHUNK_GENERATION_ENTITIES.clear();
        String message = "spawncensus reset | cleared dims=" + dimensions
                + " entries=" + entries + " total=" + total;
        InfinityMod.LOGGER.info("[census] {}", message);
        return message;
    }

    // ---------------------------------------------------------------------------------------
    // 自动 dump / 关机 dump
    // ---------------------------------------------------------------------------------------

    /** {@code ServerTickEvents.END_SERVER_TICK}：每 {@link #dumpIntervalMillis()} 自动 dump 一次。 */
    public static void onEndServerTick(MinecraftServer server) {
        if (!enabled() || server == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastDumpMillis < dumpIntervalMillis()) {
            return;
        }
        lastDumpMillis = now;
        try {
            dump(server);
        } catch (Throwable dumpFailure) {
            // 自动 dump 绝不能影响 tick 循环。
            InfinityMod.LOGGER.warn("[census] automatic dump threw: {}", dumpFailure.toString());
        }
    }

    /** {@code ServerLifecycleEvents.SERVER_STOPPING}：关机前再 dump 一次，尽量不丢数据。 */
    public static void onServerStopping(MinecraftServer server) {
        if (!enabled() || server == null || AGGREGATOR.isEmpty()) {
            return;
        }
        try {
            dump(server);
        } catch (Throwable dumpFailure) {
            InfinityMod.LOGGER.warn("[census] shutdown dump threw: {}", dumpFailure.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------------------------

    private static @Nullable ServerLevel unwrapLevel(LevelAccessor accessor) {
        if (accessor instanceof ServerLevel level) {
            return level;
        }
        if (accessor instanceof ServerLevelAccessor serverAccessor) {
            return serverAccessor.getLevel();
        }
        return null;
    }

    private static String dimensionId(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    private static boolean isInfinityDimension(String dimensionId) {
        return dimensionId != null && dimensionId.startsWith(NAMESPACE + ":");
    }

    private static String entityTypeId(Entity entity) {
        Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return key == null ? "unknown:unknown" : key.toString();
    }
}
