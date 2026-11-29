package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * M41-A 生成普查的累计计数器（纯逻辑，不依赖 Minecraft 类）。
 *
 * <p>数据模型：{@code 维度 id -> 实体 id -> long[来源数量]}。维度按 {@code infinity:dim_<id>}
 * 的数值 id 排序（{@code dim_2} 在 {@code dim_10} 前），其它命名空间按字典序。计数是累计的：
 * 同一维度里同一种实体每被加入世界一次就 +1；{@code /infinity spawncensus dump} 把整个结构
 * 序列化成 JSON（{@code toJson}），{@code reset} 清零，{@code status} 输出一行摘要。
 *
 * <p><b>线程模型</b>：区块生成在线程池里运行（{@code NaturalSpawner#spawnMobsForChunkGeneration}
 * 可能不在主线程），所以所有公开方法都 {@code synchronized}；真实刷怪速率下这点锁开销可以忽略。
 * 单测直接 new 这个对象即可，不需要 Minecraft bootstrap。
 */
public final class SpawnCensusAggregator {

    /** dump JSON 的格式标记；分析工具按它拒绝旧格式。 */
    public static final String FORMAT = "infinity-spawn-census-v1";

    private final long startedUnixMillis;
    private final Map<String, Map<String, long[]>> dimensions = new TreeMap<>(SpawnCensusAggregator::compareDimensions);

    public SpawnCensusAggregator() {
        this(System.currentTimeMillis());
    }

    public SpawnCensusAggregator(long startedUnixMillis) {
        this.startedUnixMillis = startedUnixMillis;
    }

    // ---------------------------------------------------------------------------------------
    // 写
    // ---------------------------------------------------------------------------------------

    /** 记一次生成；{@code dimensionId}/{@code entityId} 为注册表 id 的字符串形式。 */
    public synchronized void record(String dimensionId, String entityId, SpawnCensusSource source) {
        if (dimensionId == null || entityId == null || source == null) {
            throw new IllegalArgumentException("dimensionId/entityId/source must not be null");
        }
        long[] counters = dimensions
                .computeIfAbsent(dimensionId, key -> new TreeMap<>())
                .computeIfAbsent(entityId, key -> new long[SpawnCensusSource.COUNT]);
        counters[source.ordinal()]++;
    }

    /** 把另一份累计器（例如上一次 dump 读回来的数据）合并进来；只做加法，不改其它状态。 */
    public synchronized void mergeFrom(SpawnCensusAggregator other) {
        if (other == null) {
            return;
        }
        Map<String, Map<String, long[]>> snapshot = other.snapshot();
        for (Map.Entry<String, Map<String, long[]>> dimension : snapshot.entrySet()) {
            for (Map.Entry<String, long[]> entity : dimension.getValue().entrySet()) {
                long[] counters = dimensions
                        .computeIfAbsent(dimension.getKey(), key -> new TreeMap<>())
                        .computeIfAbsent(entity.getKey(), key -> new long[SpawnCensusSource.COUNT]);
                for (int i = 0; i < SpawnCensusSource.COUNT; i++) {
                    counters[i] += entity.getValue()[i];
                }
            }
        }
    }

    /** 清零所有计数；格式版本与启动时间不变。 */
    public synchronized void reset() {
        dimensions.clear();
    }

    // ---------------------------------------------------------------------------------------
    // 读
    // ---------------------------------------------------------------------------------------

    public long startedUnixMillis() {
        return startedUnixMillis;
    }

    public synchronized boolean isEmpty() {
        return dimensions.isEmpty();
    }

    public synchronized int dimensionCount() {
        return dimensions.size();
    }

    /** 出现过的 (维度, 实体) 条目数。 */
    public synchronized int entryCount() {
        int entries = 0;
        for (Map<String, long[]> byType : dimensions.values()) {
            entries += byType.size();
        }
        return entries;
    }

    public synchronized long totalCount() {
        return totalCountInternal();
    }

    public synchronized long count(String dimensionId, String entityId, SpawnCensusSource source) {
        Map<String, long[]> byType = dimensions.get(dimensionId);
        if (byType == null) {
            return 0L;
        }
        long[] counters = byType.get(entityId);
        return counters == null ? 0L : counters[source.ordinal()];
    }

    public synchronized long totalInDimension(String dimensionId) {
        Map<String, long[]> byType = dimensions.get(dimensionId);
        return byType == null ? 0L : sum(byType.values());
    }

    public synchronized long totalOfType(String entityId) {
        long total = 0L;
        for (Map<String, long[]> byType : dimensions.values()) {
            long[] counters = byType.get(entityId);
            if (counters != null) {
                total += sum(counters);
            }
        }
        return total;
    }

    /** 各来源的总计数（按枚举 ordinal 排列）。 */
    public synchronized long[] sourceTotals() {
        return sourceTotalsInternal();
    }

    /** 维度的防御性深拷贝副本（JSON dump 与分析工具用）。 */
    public synchronized Map<String, Map<String, long[]>> snapshot() {
        Map<String, Map<String, long[]>> copy = new TreeMap<>(SpawnCensusAggregator::compareDimensions);
        for (Map.Entry<String, Map<String, long[]>> dimension : dimensions.entrySet()) {
            Map<String, long[]> byType = new TreeMap<>();
            for (Map.Entry<String, long[]> entity : dimension.getValue().entrySet()) {
                byType.put(entity.getKey(), entity.getValue().clone());
            }
            copy.put(dimension.getKey(), byType);
        }
        return copy;
    }

    public synchronized List<String> dimensionIds() {
        return new ArrayList<>(dimensions.keySet());
    }

    /** 跨维度按总次数倒序（次数相同则按 entity id 字典序）的 Top-N 实体类型。 */
    public synchronized List<TypeTotal> topTypes(int limit) {
        Map<String, Long> totals = new LinkedHashMap<>();
        for (Map<String, long[]> byType : dimensions.values()) {
            for (Map.Entry<String, long[]> entity : byType.entrySet()) {
                totals.merge(entity.getKey(), sum(entity.getValue()), Long::sum);
            }
        }
        List<TypeTotal> sorted = new ArrayList<>(totals.size());
        for (Map.Entry<String, Long> entry : totals.entrySet()) {
            sorted.add(new TypeTotal(entry.getKey(), entry.getValue()));
        }
        sorted.sort(Comparator.comparingLong(TypeTotal::count).reversed()
                .thenComparing(TypeTotal::entityId));
        if (limit > 0 && sorted.size() > limit) {
            return new ArrayList<>(sorted.subList(0, limit));
        }
        return sorted;
    }

    /**
     * {@code /infinity spawncensus status} 的一行摘要（RCON 友好，稳定字段名）：
     * {@code dims=}, {@code entries=}, {@code total=}, {@code sources=[...]}, {@code top=[...]}。
     */
    public synchronized String statusLine(int topN) {
        StringBuilder out = new StringBuilder(256);
        out.append("dims=").append(dimensions.size())
                .append(" entries=").append(entryCountInternal())
                .append(" total=").append(totalCountInternal())
                .append(" sources=[");
        long[] totals = sourceTotalsInternal();
        SpawnCensusSource[] sources = SpawnCensusSource.values();
        for (int i = 0; i < SpawnCensusSource.COUNT; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(sources[i].jsonName()).append('=').append(totals[i]);
        }
        out.append("] top=[");
        List<TypeTotal> top = topTypes(topN);
        for (int i = 0; i < top.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(top.get(i).entityId()).append('=').append(top.get(i).count());
        }
        out.append(']');
        return out.toString();
    }

    /** 序列化成 JSON。字段顺序/名字稳定，分析脚本按名字读取。 */
    public synchronized String toJson(long dumpedUnixMillis) {
        StringBuilder out = new StringBuilder(4096);
        out.append("{\"format\":\"").append(FORMAT).append("\",")
                .append("\"startedUnixMillis\":").append(startedUnixMillis).append(',')
                .append("\"dumpedUnixMillis\":").append(dumpedUnixMillis).append(',')
                .append("\"dimensions\":").append(dimensions.size()).append(',')
                .append("\"entries\":").append(entryCountInternal()).append(',')
                .append("\"total\":").append(totalCountInternal()).append(',')
                .append("\"sourceTotals\":{");
        long[] totals = sourceTotalsInternal();
        SpawnCensusSource[] sources = SpawnCensusSource.values();
        for (int i = 0; i < SpawnCensusSource.COUNT; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append('"').append(sources[i].jsonName()).append("\":").append(totals[i]);
        }
        out.append("},\"byDimension\":{");
        boolean firstDimension = true;
        for (Map.Entry<String, Map<String, long[]>> dimension : dimensions.entrySet()) {
            if (!firstDimension) {
                out.append(',');
            }
            firstDimension = false;
            out.append('"').append(escapeJson(dimension.getKey())).append("\":{")
                    .append("\"total\":").append(sum(dimension.getValue().values()))
                    .append(",\"byType\":{");
            boolean firstEntity = true;
            for (Map.Entry<String, long[]> entity : dimension.getValue().entrySet()) {
                if (!firstEntity) {
                    out.append(',');
                }
                firstEntity = false;
                long[] counters = entity.getValue();
                out.append('"').append(escapeJson(entity.getKey())).append("\":{")
                        .append("\"total\":").append(sum(counters))
                        .append(",\"sources\":{");
                boolean firstSource = true;
                for (int i = 0; i < SpawnCensusSource.COUNT; i++) {
                    if (counters[i] == 0L) {
                        continue;
                    }
                    if (!firstSource) {
                        out.append(',');
                    }
                    firstSource = false;
                    out.append('"').append(sources[i].jsonName()).append("\":").append(counters[i]);
                }
                out.append("}}");
            }
            out.append("}}");
        }
        out.append("}}");
        return out.toString();
    }

    // ---------------------------------------------------------------------------------------
    // 内部
    // ---------------------------------------------------------------------------------------

    private int entryCountInternal() {
        int entries = 0;
        for (Map<String, long[]> byType : dimensions.values()) {
            entries += byType.size();
        }
        return entries;
    }

    private long totalCountInternal() {
        long total = 0L;
        for (Map<String, long[]> byType : dimensions.values()) {
            total += sum(byType.values());
        }
        return total;
    }

    private long[] sourceTotalsInternal() {
        long[] totals = new long[SpawnCensusSource.COUNT];
        for (Map<String, long[]> byType : dimensions.values()) {
            for (long[] counters : byType.values()) {
                for (int i = 0; i < SpawnCensusSource.COUNT; i++) {
                    totals[i] += counters[i];
                }
            }
        }
        return totals;
    }

    private static long sum(long[] counters) {
        long total = 0L;
        for (long value : counters) {
            total += value;
        }
        return total;
    }

    private static long sum(Iterable<long[]> countersList) {
        long total = 0L;
        for (long[] counters : countersList) {
            total += sum(counters);
        }
        return total;
    }

    /**
     * {@code infinity:dim_<id>} 按数值 id 排序（负数也能正确排），其它 id 按字典序且排在
     * 编号维度之后——这样 dump 的人类可读顺序与 {@code /gameplay dims} 的直观顺序一致。
     */
    public static int compareDimensions(String left, String right) {
        long leftId = numericDimensionId(left);
        long rightId = numericDimensionId(right);
        if (leftId != Long.MIN_VALUE || rightId != Long.MIN_VALUE) {
            if (leftId == Long.MIN_VALUE) {
                return 1;
            }
            if (rightId == Long.MIN_VALUE) {
                return -1;
            }
            int compared = Long.compare(leftId, rightId);
            if (compared != 0) {
                return compared;
            }
        }
        return left.compareTo(right);
    }

    private static long numericDimensionId(String dimensionId) {
        if (dimensionId == null) {
            return Long.MIN_VALUE;
        }
        String prefix = "infinity:dim_";
        if (!dimensionId.startsWith(prefix)) {
            return Long.MIN_VALUE;
        }
        String raw = dimensionId.substring(prefix.length());
        if (raw.isEmpty() || raw.equals("-") || raw.startsWith("+")) {
            return Long.MIN_VALUE;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException notNumeric) {
            return Long.MIN_VALUE;
        }
    }

    /** 最小 JSON 转义（注册表 id 实际只会出现 [a-z0-9_.:/-]，这里为测试与健壮性保留）。 */
    public static String escapeJson(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    /** 跨维度聚合后的一种实体类型统计。 */
    public record TypeTotal(String entityId, long count) {}
}
