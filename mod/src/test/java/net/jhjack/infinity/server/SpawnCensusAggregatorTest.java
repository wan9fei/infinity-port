package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * M41-A 生成普查累计器的纯逻辑测试。
 *
 * <p>这里不触碰任何 Minecraft 类（{@link SpawnCensusAggregator} 只依赖 {@code java.util}），所以
 * 不需要 server/bootstrap；注入点（mixin）本身由远程 2 维冒烟验证覆盖。
 */
class SpawnCensusAggregatorTest {

    private static SpawnCensusAggregator aggregator() {
        // 固定启动时间，快照/JSON 断言不受时钟影响。
        return new SpawnCensusAggregator(1_764_000_000_000L);
    }

    // ---------------------------------------------------------------------------------------
    // 计数 / 合并
    // ---------------------------------------------------------------------------------------

    @Test
    void recordAccumulatesPerDimensionPerType() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_7", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_7", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_7", "minecraft:zombie", SpawnCensusSource.NATURAL);

        assertEquals(1, census.dimensionCount());
        assertEquals(1, census.entryCount());
        assertEquals(3L, census.count("infinity:dim_7", "minecraft:zombie", SpawnCensusSource.NATURAL));
        assertEquals(3L, census.totalInDimension("infinity:dim_7"));
        assertEquals(3L, census.totalOfType("minecraft:zombie"));
        assertEquals(3L, census.totalCount());
    }

    @Test
    void sameTypeInDifferentDimensionsIsCountedSeparately() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_2", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_2", "minecraft:cow", SpawnCensusSource.NATURAL);

        assertEquals(2, census.dimensionCount());
        assertEquals(3, census.entryCount());
        assertEquals(1L, census.totalInDimension("infinity:dim_1"));
        assertEquals(2L, census.totalInDimension("infinity:dim_2"));
        assertEquals(2L, census.totalOfType("minecraft:zombie"));
        // cow 只在 dim_2 里。
        assertEquals(0L, census.count("infinity:dim_1", "minecraft:cow", SpawnCensusSource.NATURAL));
        assertEquals(1L, census.count("infinity:dim_2", "minecraft:cow", SpawnCensusSource.NATURAL));
    }

    @Test
    void recordMergesSourcesIntoOneEntry() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_3", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_3", "minecraft:zombie", SpawnCensusSource.CHUNK_GENERATION);
        census.record("infinity:dim_3", "minecraft:zombie", SpawnCensusSource.STRUCTURE);
        census.record("infinity:dim_3", "minecraft:zombie", SpawnCensusSource.OTHER);

        assertEquals(1, census.entryCount());
        assertEquals(4L, census.totalInDimension("infinity:dim_3"));
        assertEquals(1L, census.count("infinity:dim_3", "minecraft:zombie",
                SpawnCensusSource.CHUNK_GENERATION));
        assertEquals(1L, census.count("infinity:dim_3", "minecraft:zombie",
                SpawnCensusSource.STRUCTURE));
        long[] totals = census.sourceTotals();
        assertEquals(SpawnCensusSource.COUNT, totals.length);
        assertEquals(1L, totals[SpawnCensusSource.NATURAL.ordinal()]);
        assertEquals(1L, totals[SpawnCensusSource.CHUNK_GENERATION.ordinal()]);
        assertEquals(1L, totals[SpawnCensusSource.STRUCTURE.ordinal()]);
        assertEquals(1L, totals[SpawnCensusSource.OTHER.ordinal()]);
        // 本轮只在四条路径上打了标签，刷怪笼/试炼刷怪笼保持 0，形状仍然是完整的一行。
        assertEquals(0L, totals[SpawnCensusSource.MOB_SPAWNER.ordinal()]);
        assertEquals(0L, totals[SpawnCensusSource.TRIAL_SPAWNER.ordinal()]);
    }

    @Test
    void missingLookupsReturnZeroInsteadOfNull() {
        SpawnCensusAggregator census = aggregator();
        assertEquals(0L, census.count("infinity:dim_404", "minecraft:zombie",
                SpawnCensusSource.NATURAL));
        assertEquals(0L, census.totalInDimension("infinity:dim_404"));
        assertEquals(0L, census.totalOfType("minecraft:end_dragon"));
        assertTrue(census.isEmpty());
        assertTrue(census.dimensionIds().isEmpty());
        assertEquals(0, census.entryCount());
        assertEquals(0L, census.totalCount());
    }

    @Test
    void mergeFromAddsCountersAndKeepsExistingData() {
        SpawnCensusAggregator first = aggregator();
        first.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        first.record("infinity:dim_9", "minecraft:cow", SpawnCensusSource.OTHER);

        SpawnCensusAggregator second = aggregator();
        second.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        second.record("infinity:dim_2", "minecraft:skeleton", SpawnCensusSource.CHUNK_GENERATION);

        first.mergeFrom(second);
        assertEquals(3, first.dimensionCount());
        assertEquals(2L, first.count("infinity:dim_1", "minecraft:zombie",
                SpawnCensusSource.NATURAL));
        assertEquals(1L, first.totalInDimension("infinity:dim_9"));
        assertEquals(1L, first.count("infinity:dim_2", "minecraft:skeleton",
                SpawnCensusSource.CHUNK_GENERATION));
        assertEquals(4L, first.totalCount());
        // 合并不得改动源累计器。
        assertEquals(2, second.dimensionCount());
        assertEquals(2L, second.totalCount());
    }

    @Test
    void mergeFromNullIsANoOp() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.mergeFrom(null);
        assertEquals(1L, census.totalCount());
    }

    @Test
    void resetClearsCountsButKeepsFormatAndStartTime() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_2", "minecraft:cow", SpawnCensusSource.OTHER);
        assertEquals(2, census.dimensionCount());

        census.reset();
        assertTrue(census.isEmpty());
        assertEquals(0, census.dimensionCount());
        assertEquals(0, census.entryCount());
        assertEquals(0L, census.totalCount());
        assertEquals(1_764_000_000_000L, census.startedUnixMillis());
        assertTrue(census.topTypes(5).isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // 排序 / Top
    // ---------------------------------------------------------------------------------------

    @Test
    void dimensionIdsSortNumericallyNotLexically() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_10", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_2", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_100", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_-3", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:custom", "minecraft:zombie", SpawnCensusSource.NATURAL);

        assertEquals(List.of("infinity:dim_-3", "infinity:dim_2", "infinity:dim_10",
                "infinity:dim_100", "infinity:custom"), census.dimensionIds());
        assertTrue(SpawnCensusAggregator.compareDimensions("infinity:dim_5", "infinity:dim_40") < 0);
        assertTrue(SpawnCensusAggregator.compareDimensions("infinity:dim_40", "infinity:dim_5") > 0);
        assertEquals(0, SpawnCensusAggregator.compareDimensions("infinity:dim_7", "infinity:dim_7"));
        // 非编号 id 按字典序：同为非编号时按字符串比较。
        assertTrue(SpawnCensusAggregator.compareDimensions("infinity:alpha", "infinity:beta") < 0);
    }

    @Test
    void topTypesAggregatesAcrossDimensionsAndBreaksTiesByName() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_2", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_1", "minecraft:cow", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_1", "minecraft:bat", SpawnCensusSource.NATURAL);

        List<SpawnCensusAggregator.TypeTotal> top = census.topTypes(3);
        assertEquals(3, top.size());
        assertEquals("minecraft:zombie", top.get(0).entityId());
        assertEquals(2L, top.get(0).count());
        // cow 与 bat 都是 1 次，按 entity id 字典序 bat 在前。
        assertEquals("minecraft:bat", top.get(1).entityId());
        assertEquals("minecraft:cow", top.get(2).entityId());

        List<SpawnCensusAggregator.TypeTotal> all = census.topTypes(0);
        assertEquals(3, all.size());
        assertEquals(4L, census.totalCount());
    }

    @Test
    void statusLineCarriesStableFields() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.CHUNK_GENERATION);

        String line = census.statusLine(5);
        assertNotNull(line);
        assertTrue(line.startsWith("dims=1 entries=1 total=2 sources=["), line);
        assertTrue(line.contains("natural=1"), line);
        assertTrue(line.contains("chunk_generation=1"), line);
        assertTrue(line.contains("mob_spawner=0"), line);
        assertTrue(line.contains("top=[minecraft:zombie=2]"), line);
        assertFalse(line.contains("null"), line);
    }

    // ---------------------------------------------------------------------------------------
    // 序列化
    // ---------------------------------------------------------------------------------------

    @Test
    void jsonContainsFormatStartTimeTotalsAndDimensions() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_10", "minecraft:zombie", SpawnCensusSource.NATURAL);
        census.record("infinity:dim_10", "minecraft:zombie", SpawnCensusSource.STRUCTURE);
        census.record("infinity:dim_2", "minecraft:cow", SpawnCensusSource.OTHER);

        String json = census.toJson(1_764_000_123_456L);
        assertTrue(json.startsWith("{\"format\":\"" + SpawnCensusAggregator.FORMAT + "\","), json);
        assertTrue(json.contains("\"startedUnixMillis\":1764000000000"), json);
        assertTrue(json.contains("\"dumpedUnixMillis\":1764000123456"), json);
        assertTrue(json.contains("\"dimensions\":2"), json);
        assertTrue(json.contains("\"entries\":2"), json);
        assertTrue(json.contains("\"total\":3"), json);
        assertTrue(json.contains("\"sourceTotals\":{\"natural\":1"), json);
        // 数值 id 排序：dim_2 必须在 dim_10 前面。
        int dim2 = json.indexOf("\"infinity:dim_2\"");
        int dim10 = json.indexOf("\"infinity:dim_10\"");
        assertTrue(dim2 >= 0 && dim10 > dim2, "dim_2 before dim_10 in JSON: " + json);
        assertTrue(json.contains("\"minecraft:zombie\":{\"total\":2,\"sources\":{\"natural\":1,"
                + "\"structure\":1}}"), json);
        assertTrue(json.contains("\"minecraft:cow\":{\"total\":1,\"sources\":{\"other\":1}}"), json);
        assertTrue(json.endsWith("}}"), json);
        assertEquals(countChar(json, '{'), countChar(json, '}'), "balanced braces");
        assertEquals(countChar(json, '['), countChar(json, ']'), "balanced brackets");
    }

    @Test
    void jsonSkipsZeroCountersAndEscapesStrings() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        String json = census.toJson(123L);
        // 每个 (维度, 实体) 的 sources 里只写非零来源（sourceTotals 里保留全 6 个键）。
        assertTrue(json.contains("\"sources\":{\"natural\":1}}"), json);
        assertFalse(json.contains("\"sources\":{\"natural\":1,\"chunk_generation\""),
                "zero counters are omitted inside per-type sources: " + json);

        // escapeJson 是公开的最小转义工具（真实注册表 id 不会出现引号/反斜杠）。
        assertEquals("a\\\"b", SpawnCensusAggregator.escapeJson("a\"b"));
        assertEquals("a\\\\b", SpawnCensusAggregator.escapeJson("a\\b"));
        assertEquals("a\\nb", SpawnCensusAggregator.escapeJson("a\nb"));
        assertEquals("a\\u0001b", SpawnCensusAggregator.escapeJson("a\u0001b"));
        assertEquals("plain_minecraft:zombie", SpawnCensusAggregator.escapeJson("plain_minecraft:zombie"));
    }

    @Test
    void emptyAggregatorSerializesToEmptyDimensionObject() {
        SpawnCensusAggregator census = aggregator();
        String json = census.toJson(0L);
        assertTrue(json.contains("\"dimensions\":0"), json);
        assertTrue(json.contains("\"entries\":0"), json);
        assertTrue(json.contains("\"total\":0"), json);
        assertTrue(json.contains("\"byDimension\":{}"), json);
        assertEquals(countChar(json, '{'), countChar(json, '}'), "balanced braces");
    }

    @Test
    void snapshotIsADefensiveDeepCopy() {
        SpawnCensusAggregator census = aggregator();
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        Map<String, Map<String, long[]>> snapshot = census.snapshot();
        long[] counters = snapshot.get("infinity:dim_1").get("minecraft:zombie");
        counters[SpawnCensusSource.NATURAL.ordinal()] = 999L;
        assertEquals(1L, census.count("infinity:dim_1", "minecraft:zombie",
                SpawnCensusSource.NATURAL), "mutating the snapshot must not touch the census");
        assertEquals(1L, census.totalCount());
        // 直接改源数据同样不影响已取出的快照。
        census.record("infinity:dim_1", "minecraft:zombie", SpawnCensusSource.NATURAL);
        assertEquals(999L, counters[SpawnCensusSource.NATURAL.ordinal()]);
        assertEquals(1, snapshot.size());
    }

    // ---------------------------------------------------------------------------------------
    // 来源枚举
    // ---------------------------------------------------------------------------------------

    @Test
    void sourceEnumJsonNamesAreUniqueAndStable() {
        Set<String> names = new HashSet<>();
        for (SpawnCensusSource source : SpawnCensusSource.values()) {
            assertTrue(names.add(source.jsonName()), "duplicate json name: " + source.jsonName());
            assertEquals(source.name().toLowerCase(), source.jsonName(),
                    "json name follows enum name so analysis scripts are stable");
        }
        assertEquals(6, SpawnCensusSource.COUNT);
        assertEquals("natural", SpawnCensusSource.NATURAL.jsonName());
        assertEquals("chunk_generation", SpawnCensusSource.CHUNK_GENERATION.jsonName());
        assertEquals("structure", SpawnCensusSource.STRUCTURE.jsonName());
        assertEquals("mob_spawner", SpawnCensusSource.MOB_SPAWNER.jsonName());
        assertEquals("trial_spawner", SpawnCensusSource.TRIAL_SPAWNER.jsonName());
        assertEquals("other", SpawnCensusSource.OTHER.jsonName());
    }

    @Test
    void formatConstantIsTheDocumentedVersion() {
        assertEquals("infinity-spawn-census-v1", SpawnCensusAggregator.FORMAT);
    }

    private static int countChar(String text, char needle) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == needle) {
                count++;
            }
        }
        return count;
    }
}
