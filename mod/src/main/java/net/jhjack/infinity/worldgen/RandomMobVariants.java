package net.jhjack.infinity.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.registry.Reflect;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import org.jspecify.annotations.Nullable;

/**
 * 随机维度的<b>通用、数据驱动的生物变种系统</b>（M35，取代 M34 的三硬编码变种）。
 *
 * <h2>数据来源</h2>
 * 变种表在 {@code data/infinity/mob_variants.json}（{@value #RESOURCE}），每条 {@code group}
 * 描述「一个实体 + 一个策略 + 若干带权重的值」。支持 5 种策略：
 *
 * <ul>
 *   <li>{@code entity_replace}：替换成另一种 {@link EntityType}（僵尸→尸壳/溺尸/僵尸村民、骷髅→
 *       流浪者/沼骸/焦骸、骆驼→骆驼尸壳、鹦鹉螺→僵尸鹦鹉螺）；</li>
 *   <li>{@code data_variant}：把数据驱动注册表（{@code minecraft:pig_variant} 等）里的
 *       {@link Holder} 写进实体的 {@code DATA_VARIANT_ID} 同步数据（猪/牛/鸡的冷/温/暖变种、
 *       狼/猫/青蛙/僵尸鹦鹉螺）；</li>
 *   <li>{@code baby}：{@link AgeableMob#setBaby(boolean)}（幼年快乐恶魂 = ghastling）；</li>
 *   <li>{@code synced_flag}：把 {@code true} 写进一个 boolean 同步数据（闪电苦力怕；26.3 的
 *       {@code Creeper} 没有 {@code setPowered}，只有私有 {@code DATA_IS_POWERED}）；</li>
 *   <li>{@code setter}：按名字调一个 setter（{@code setTrap}/{@code setCanBreakDoors}/
 *       {@code setVariant}/{@code setColor}/{@code setMainGene}/{@code setSize}/…），参数支持
 *       boolean、整数与枚举名——枚举按 {@link StringRepresentable#getSerializedName()} 或常量名
 *       （忽略大小写）解析。</li>
 * </ul>
 *
 * <h2>确定性</h2>
 * 模式与取值都是 {@code (维度 id, 群系 oldId, group id)} 的纯函数：
 *
 * <pre>
 * salt  = FNV-1a 64(group.id)                       // 每个群组独立的随机流
 * seed  = Seeds.mix64(0x9E3779B97F4A7C15*(dim+1) + 0xC2B2AE3D27D4EB4F*(oldId+2) + salt)
 * slot  = floorMod(seed, 8)                          // 0-2 BASE, 3-4 ALWAYS, 5-6 MIXED, 7 BASE
 * clim  = floorMod(Seeds.mix64(0x9E3779B97F4A7C15*(dim+1) + 0xC2B2AE3D27D4EB4F*(oldId+2)
 *                              + 0x0C11A7E5) &gt;&gt;&gt; 33, 16)   // 0-4 cold, 5-10 temperate, 11-15 warm
 * pick  = floorMod(Seeds.mix64(seed ^ 0x5DEECE66D), 权重和)   // 群系内固定的带权取值
 * </pre>
 *
 * <p>气候桶<b>与群组无关</b>（固定盐 {@code 0x0C11A7E5}）：同一个 (维度, 群系) 里的猪/牛/鸡/蛙/
 * 僵尸鹦鹉螺共享一个气候桶，寒带群系里的猪、牛、鸡都是寒带变种——与 26.3 的
 * {@code pig_variant.spawn_conditions} 用生物群系 tag 选变种同义。
 *
 * <p>BASE 群系/群组完全不动实体（原版 {@code finalizeSpawn} 的结果保留）；ALWAYS 必强化；MIXED
 * 用实体自己的 {@link RandomSource} 掷一次 50%。「气候桶」让同一个群系里的猪永远是寒带猪或热带猪
 * （与 {@code pig_variant} 的 {@code spawn_conditions} 同义），而不是每只猪再随机——这也是为什么
 * 取值不消耗实体的随机数：同一个 (_generated 群系, 群组) 必须得到同一个变种，才能在客户端/服务端、
 * 存档前后、以及 {@code /infinity varianttest} 里复现。
 *
 * <h2>应用点</h2>
 * 只对<b>自然生成</b>生效：{@code mixin/NaturalSpawnerMixin} 在 {@code NaturalSpawner} 的两条
 * {@code addFreshEntityWithPassengers} 调用上（常驻自然刷怪、区块生成初始生物）先调用
 * {@link #applyNaturalSpawn}，再把返回的实体（可能是替换出来的新实体）交给原版调用。
 * {@code /summon}、刷怪蛋、刷怪笼、结构模板生成不经过这两条路径，因此保持原版。
 *
 * <h2>替换的边界</h2>
 * {@code entity_replace} 用 {@code EntityType.create(level, EntitySpawnReason.NATURAL)} 造新实体、
 * 复制位置与朝向，然后 {@code discard()} 原实体。新实体<b>不再</b>跑 {@code finalizeSpawn}：它已经
 * 是目标类型，变种由本表显式写入，重复跑原版初始化反而会再次随机（例如把刚选好的猪变种覆盖掉）。
 * 原版在 {@code addFreshEntityWithPassengers} 之后还会用<b>原</b>实体做刷怪计数与
 * {@code spawnCallback}（{@code NaturalSpawner.SpawnState::afterSpawn}，按 {@code MobCategory}
 * 计数）；替换目标与原实体同类别（僵尸系都是 MONSTER，骆驼→骆驼尸壳、鹦鹉螺→僵尸鹦鹉螺是少数跨
 * 类别的情况）时计数不变，跨类别时该区块这一次的类别计数偏差 ±1，对刷怪上限的影响可以忽略。
 * 非和平难度才能创建 MONSTER 类实体：{@code create} 返回 {@code null} 时本组按「未应用」记录并
 * 保留原实体，不会丢怪。
 */
public final class RandomMobVariants {

    /** 变种表资源（{@code src/main/resources/data/infinity/mob_variants.json}）。 */
    public static final String RESOURCE = "/data/infinity/mob_variants.json";

    /** 模式槽总数。 */
    public static final int SLOT_COUNT = 8;

    /** slot → BASE 的边界（0–2）。 */
    public static final int BASE_SLOTS = 3;
    /** slot → ALWAYS 的数量（3–4）。 */
    public static final int ALWAYS_SLOTS = 2;
    /** slot → MIXED 的数量（5–6）。 */
    public static final int MIXED_SLOTS = 2;

    /** MIXED 模式下每个新生成实体被强化的概率（约 50%）。 */
    public static final float MIXED_FORCE_CHANCE = 0.5F;

    /** 气候桶数量（16）。 */
    public static final int CLIMATE_BUCKETS = 16;
    /** 冷桶数量（0–4，5 个）。 */
    public static final int COLD_BUCKETS = 5;
    /** 温带桶数量（5–10，6 个）；其余 11–15 为暖。 */
    public static final int TEMPERATE_BUCKETS = 6;

    /** 群系内取值用的混合盐（与模式槽的位段分开，见 {@link #selectValue}）。 */
    private static final long VALUE_SALT = 0x5DEECE66DL;

    /**
     * 气候桶的盐：<b>与群组无关</b>，所以同一个 (维度, 群系) 里的所有温度变种组（猪/牛/鸡/蛙/
     * 僵尸鹦鹉螺）共享同一个气候桶——寒带群系里的猪、牛、鸡都是寒带变种，就像原版按生物群系
     * 温度挑变种一样。
     */
    private static final long CLIMATE_SALT = 0x0C11A7E5L;

    /** 1.16 随机维度里 20w14 的黄金比例常数（与 {@link Seeds} 同一套）。 */
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    /** 第二个线性系数（{@link Seeds#of(int, int)} 同款）。 */
    private static final long PRIME = 0xC2B2AE3D27D4EB4FL;

    /** FNV-1a 64 的偏移与素数。 */
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    /** 日志里最多打印多少条模式调试行。 */
    private static final int LOG_LIMIT = 32;

    /** 每个带开关的群组最多打印一条「默认禁用」INFO，便于 `/infinity varianttest` 之外确认。 */
    private static final Set<String> DISABLED_LOGGED = ConcurrentHashMap.newKeySet();

    /** 每个群组最多打印一条「应用失败」WARN，避免刷屏。 */
    private static final Set<String> WARNED_GROUPS = ConcurrentHashMap.newKeySet();

    /** 反射得到的同步数据访问器缓存：实体类 + 字段名 → (accessor, 声明的值类型)。 */
    private static final Map<Class<?>, Map<String, AccessorRef>> ACCESSORS =
            new ConcurrentHashMap<>();

    /** 反射得到的无参/带参方法缓存。 */
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private static int logged;

    /** 懒加载的变种表；{@code null} 表示尚未加载。 */
    private static volatile @Nullable VariantTable table;

    private RandomMobVariants() {}

    // ---------------------------------------------------------------------------------------
    // Data model (parsed from mob_variants.json)
    // ---------------------------------------------------------------------------------------

    /** 一个变种策略。JSON 里用 {@link #id()} 拼写。 */
    public enum Strategy {
        ENTITY_REPLACE("entity_replace"),
        DATA_VARIANT("data_variant"),
        BABY("baby"),
        SYNCED_FLAG("synced_flag"),
        SETTER("setter");

        private final String id;

        Strategy(String id) {
            this.id = id;
        }

        /** JSON 里的策略名。 */
        public String id() {
            return this.id;
        }

        /** 解析 JSON 策略名，未知返回 {@code null}。 */
        public static @Nullable Strategy of(@Nullable String raw) {
            if (raw == null) {
                return null;
            }
            for (Strategy strategy : values()) {
                if (strategy.id.equals(raw)) {
                    return strategy;
                }
            }
            return null;
        }
    }

    /** 群系气候桶（寒带 / 温带 / 热带）。 */
    public enum Climate {
        COLD("cold"),
        TEMPERATE("temperate"),
        WARM("warm");

        private final String id;

        Climate(String id) {
            this.id = id;
        }

        /** JSON 里的气候名。 */
        public String id() {
            return this.id;
        }

        /** 解析 JSON 气候名，未知返回 {@code null}。 */
        public static @Nullable Climate of(@Nullable String raw) {
            if (raw == null) {
                return null;
            }
            for (Climate climate : values()) {
                if (climate.id.equals(raw)) {
                    return climate;
                }
            }
            return null;
        }
    }

    /** 一个候选值（实体 id / 注册表项 id / setter 参数组）。 */
    public record Value(String id, int weight, @Nullable Climate climate, List<Object> args) {}

    /** 一个变种群组：一个实体 + 一个策略 + 若干候选值。 */
    public record Group(String id, String entity, Strategy strategy, @Nullable String registry,
                        @Nullable String field, @Nullable String method, List<String> readback,
                        String vanilla, List<Value> values, @Nullable String enabledBy, long salt) {

        /** 是否是「替换成另一个实体」的群组。 */
        public boolean replacesEntity() {
            return this.strategy == Strategy.ENTITY_REPLACE;
        }

        /** 该组是否由一个 {@code config/infinity.properties} 开关控制（{@code null} = 总是启用）。 */
        public boolean hasSwitch() {
            return this.enabledBy != null && !this.enabledBy.isBlank();
        }
    }

    /** 一个已应用的群组结果（{@code /infinity info} 与 {@code varianttest} 的诊断行）。 */
    public record Action(Group group, Mode mode, Value value, boolean applied, String state) {}

    /** 一次应用结果：最终实体（可能是替换出来的新实体）+ 每个群组的决定。 */
    public record Outcome(Entity entity, List<Action> actions) {

        /** 实际是否动过实体。 */
        public boolean changed() {
            for (Action action : this.actions) {
                if (action.applied()) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 解析后的完整变种表。 */
    public static final class VariantTable {

        private final List<Group> groups;
        private final Map<String, List<Group>> byEntity;
        private final String source;

        VariantTable(List<Group> groups, String source) {
            this.groups = List.copyOf(groups);
            this.source = source;
            Map<String, List<Group>> map = new LinkedHashMap<>();
            for (Group group : this.groups) {
                map.computeIfAbsent(group.entity(), key -> new ArrayList<>()).add(group);
            }
            Map<String, List<Group>> frozen = new LinkedHashMap<>();
            map.forEach((key, value) -> frozen.put(key, List.copyOf(value)));
            this.byEntity = Map.copyOf(frozen);
        }

        /** 全部群组（JSON 顺序）。 */
        public List<Group> groups() {
            return this.groups;
        }

        /** 某个实体 id（{@code minecraft:zombie}）的群组，按 JSON 顺序；没有则空表。 */
        public List<Group> groupsFor(String entityId) {
            List<Group> list = this.byEntity.get(entityId);
            return list == null ? List.of() : list;
        }

        /** 群组数量。 */
        public int size() {
            return this.groups.size();
        }

        /** 表来源（资源路径或测试传入的名字）。 */
        public String source() {
            return this.source;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Table loading
    // ---------------------------------------------------------------------------------------

    /**
     * 当前变种表（懒加载 {@value #RESOURCE}）。
     *
     * <p>资源缺失或整体解析失败只 WARN 并返回空表：这个功能是锦上添花，任何情况下都不允许拖垮
     * 服务器启动或自然刷怪。单个 group 解析失败只禁用该组（{@link #parseGroup}）。
     */
    public static VariantTable table() {
        VariantTable current = table;
        if (current != null) {
            return current;
        }
        synchronized (RandomMobVariants.class) {
            if (table == null) {
                table = load();
            }
            return table;
        }
    }

    private static VariantTable load() {
        try (InputStream in = RandomMobVariants.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                InfinityMod.LOGGER.warn("[variants] {} is missing from the jar; mob variants disabled",
                        RESOURCE);
                return new VariantTable(List.of(), RESOURCE + " (missing)");
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (json.startsWith("\uFEFF")) {
                json = json.substring(1);
            }
            VariantTable parsed = parse(json, RESOURCE);
            InfinityMod.LOGGER.info("[variants] loaded {} mob variant group(s) from {}",
                    parsed.size(), RESOURCE);
            return parsed;
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[variants] could not load {}: {}; mob variants disabled",
                    RESOURCE, t.toString());
            return new VariantTable(List.of(), RESOURCE + " (broken)");
        }
    }

    /** 测试/重载入口：丢弃缓存，下一次 {@link #table()} 重新读资源。 */
    public static void reload() {
        synchronized (RandomMobVariants.class) {
            table = null;
        }
    }

    /** 解析一段 JSON（package-private：单元测试直接喂字符串验证失败隔离）。 */
    static VariantTable parse(String json, String source) {
        JsonElement rootElement = JsonParser.parseString(json);
        if (!rootElement.isJsonObject()) {
            throw new IllegalArgumentException(source + ": the root must be a JSON object");
        }
        JsonObject root = rootElement.getAsJsonObject();
        JsonArray array = root.getAsJsonArray("groups");
        if (array == null) {
            throw new IllegalArgumentException(source + ": missing the \"groups\" array");
        }
        List<Group> groups = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        int index = 0;
        for (JsonElement element : array) {
            index++;
            try {
                if (!element.isJsonObject()) {
                    throw new IllegalArgumentException("group #" + index + " is not an object");
                }
                Group group = parseGroup(element.getAsJsonObject(), index);
                if (!ids.add(group.id())) {
                    throw new IllegalArgumentException("duplicate group id '" + group.id() + "'");
                }
                groups.add(group);
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[variants] group #{} in {} disabled: {}", index, source,
                        t.getMessage() == null ? t.toString() : t.getMessage());
            }
        }
        return new VariantTable(groups, source);
    }

    private static Group parseGroup(JsonObject json, int index) {
        String id = requireString(json, "id", "group #" + index);
        String entity = parseIdentifier(requireString(json, "entity", id));
        Strategy strategy = Strategy.of(requireString(json, "strategy", id));
        if (strategy == null) {
            throw new IllegalArgumentException("unknown strategy '" + json.get("strategy").getAsString()
                    + "' in group " + id);
        }
        String vanilla = optionalString(json, "vanilla", "");
        String registry = optionalString(json, "registry", null);
        if (registry != null) {
            registry = parseIdentifier(registry);
        }
        String field = optionalString(json, "field", null);
        String method = optionalString(json, "method", null);
        String enabledBy = optionalString(json, "enabledBy", null);
        if (enabledBy != null) {
            enabledBy = enabledBy.strip();
            if (enabledBy.isEmpty()) {
                // An empty switch is a JSON mistake, not "always on": disable the group loudly.
                throw new IllegalArgumentException("group " + id + " has an empty \"enabledBy\"");
            }
        }
        List<String> readback = new ArrayList<>();
        JsonElement readbackElement = json.get("readback");
        if (readbackElement != null) {
            for (JsonElement element : asArray(readbackElement, id + ".readback")) {
                readback.add(element.getAsString());
            }
        }
        if (strategy == Strategy.DATA_VARIANT) {
            if (registry == null) {
                throw new IllegalArgumentException("group " + id + " (data_variant) needs \"registry\"");
            }
            if (field == null) {
                field = "DATA_VARIANT_ID";
            }
        }
        if (strategy == Strategy.SYNCED_FLAG && field == null) {
            throw new IllegalArgumentException("group " + id + " (synced_flag) needs \"field\"");
        }
        if (strategy == Strategy.SETTER && method == null) {
            throw new IllegalArgumentException("group " + id + " (setter) needs \"method\"");
        }
        JsonArray valuesArray = json.getAsJsonArray("values");
        if (valuesArray == null || valuesArray.isEmpty()) {
            throw new IllegalArgumentException("group " + id + " has no \"values\"");
        }
        List<Value> values = new ArrayList<>();
        for (JsonElement element : valuesArray) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("group " + id + ": a value is not an object");
            }
            JsonObject valueObject = element.getAsJsonObject();
            String valueId = requireString(valueObject, "id", id + ".value");
            if (strategy == Strategy.ENTITY_REPLACE || strategy == Strategy.DATA_VARIANT) {
                valueId = parseIdentifier(valueId);
            } else if (strategy == Strategy.BABY && !"baby".equals(valueId)) {
                // The id is only a label for other strategies; normalise the baby label for the
                // report/command output so the JSON cannot promise a different thing than it does.
                valueId = "baby";
            }
            int weight = optionalInt(valueObject, "weight", 1);
            if (weight <= 0) {
                throw new IllegalArgumentException("group " + id + ": weight must be > 0");
            }
            Climate climate = null;
            String climateRaw = optionalString(valueObject, "climate", null);
            if (climateRaw != null) {
                climate = Climate.of(climateRaw);
                if (climate == null) {
                    throw new IllegalArgumentException("group " + id + ": unknown climate '"
                            + climateRaw + "'");
                }
            }
            List<Object> args = new ArrayList<>();
            JsonElement argsElement = valueObject.get("args");
            if (argsElement != null) {
                for (JsonElement arg : asArray(argsElement, id + "." + valueId + ".args")) {
                    args.add(parseLiteral(arg));
                }
            }
            values.add(new Value(valueId, weight, climate, List.copyOf(args)));
        }
        if (strategy == Strategy.SETTER && values.stream().allMatch(v -> v.args().isEmpty())) {
            throw new IllegalArgumentException("group " + id + " (setter) needs value args");
        }
        return new Group(id, entity, strategy, registry, field, method, List.copyOf(readback),
                vanilla, List.copyOf(values), enabledBy, groupSalt(id));
    }

    private static List<JsonElement> asArray(JsonElement element, String what) {
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(what + " must be an array");
        }
        List<JsonElement> list = new ArrayList<>();
        for (JsonElement child : element.getAsJsonArray()) {
            list.add(child);
        }
        return list;
    }

    private static Object parseLiteral(JsonElement element) {
        if (element.isJsonPrimitive()) {
            var primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            if (primitive.isNumber()) {
                double value = primitive.getAsDouble();
                if (value == Math.rint(value) && !Double.isInfinite(value)) {
                    return (int) value;
                }
                return value;
            }
            return primitive.getAsString();
        }
        throw new IllegalArgumentException("setter argument must be a primitive: " + element);
    }

    private static String requireString(JsonObject json, String key, String what) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(what + " is missing the string \"" + key + "\"");
        }
        return element.getAsString();
    }

    private static String optionalString(JsonObject json, String key, @Nullable String fallback) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive()) {
            throw new IllegalArgumentException("\"" + key + "\" must be a string");
        }
        return element.getAsString();
    }

    private static int optionalInt(JsonObject json, String key, int fallback) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("\"" + key + "\" must be a number");
        }
        return element.getAsInt();
    }

    private static String parseIdentifier(String raw) {
        // Identifier.parse throws on a malformed id; that is exactly the per-group failure we want.
        return Identifier.parse(raw).toString();
    }

    // ---------------------------------------------------------------------------------------
    // Pure formula: salt, mode, climate, value selection
    // ---------------------------------------------------------------------------------------

    /** FNV-1a 64 of the group id: the per-group salt (adding a group never moves another stream). */
    public static long groupSalt(String groupId) {
        if (groupId == null) {
            throw new NullPointerException("groupId");
        }
        long hash = FNV_OFFSET;
        for (int i = 0; i < groupId.length(); i++) {
            hash ^= groupId.charAt(i);
            hash *= FNV_PRIME;
        }
        return hash;
    }

    /** The mixed seed of one (dimension, biome, group) triple (SplitMix64, see the class javadoc). */
    public static long seedFor(int dimensionId, int oldBiomeId, long groupSalt) {
        return Seeds.mix64(GOLDEN * (dimensionId + 1L) + PRIME * (oldBiomeId + 2L) + groupSalt);
    }

    /** {@link #seedFor(int, int, long)} for a parsed group. */
    public static long seedFor(int dimensionId, int oldBiomeId, Group group) {
        if (group == null) {
            throw new NullPointerException("group");
        }
        return seedFor(dimensionId, oldBiomeId, group.salt());
    }

    /** The slot {@code 0..7} of one (dimension, biome, group) triple. */
    public static int slotFor(int dimensionId, int oldBiomeId, Group group) {
        return (int) Math.floorMod(seedFor(dimensionId, oldBiomeId, group), (long) SLOT_COUNT);
    }

    /** The mode of one slot: {@code 0-2 BASE, 3-4 ALWAYS, 5-6 MIXED, 7 BASE}. */
    public static Mode modeForSlot(int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            throw new IllegalArgumentException("slot " + slot + " outside [0," + SLOT_COUNT + ")");
        }
        if (slot < BASE_SLOTS) {
            return Mode.BASE;
        }
        if (slot < BASE_SLOTS + ALWAYS_SLOTS) {
            return Mode.ALWAYS;
        }
        if (slot < BASE_SLOTS + ALWAYS_SLOTS + MIXED_SLOTS) {
            return Mode.MIXED;
        }
        return Mode.BASE;
    }

    /** The pure mode of one (dimension, biome, group) triple. */
    public static Mode modeFor(int dimensionId, int oldBiomeId, Group group) {
        return modeForSlot(slotFor(dimensionId, oldBiomeId, group));
    }

    /**
     * The climate bucket {@code 0..15} of one (dimension, biome) pair.
     *
     * <p><b>Per biome, not per group</b> ({@link #CLIMATE_SALT}): every temperature-variant group of
     * the same biome agrees, so a cold biome really has cold pigs, cows and chickens - the same
     * meaning the vanilla biome tags ({@code #minecraft:spawns_cold_variant_farm_animals}) have.
     */
    public static int climateBucket(int dimensionId, int oldBiomeId) {
        long seed = Seeds.mix64(GOLDEN * (dimensionId + 1L) + PRIME * (oldBiomeId + 2L)
                + CLIMATE_SALT);
        return (int) Math.floorMod(seed >>> 33, (long) CLIMATE_BUCKETS);
    }

    /** {@code 0-4 cold, 5-10 temperate, 11-15 warm}. */
    public static Climate climateOfBucket(int bucket) {
        if (bucket < 0 || bucket >= CLIMATE_BUCKETS) {
            throw new IllegalArgumentException(
                    "bucket " + bucket + " outside [0," + CLIMATE_BUCKETS + ")");
        }
        if (bucket < COLD_BUCKETS) {
            return Climate.COLD;
        }
        if (bucket < COLD_BUCKETS + TEMPERATE_BUCKETS) {
            return Climate.TEMPERATE;
        }
        return Climate.WARM;
    }

    /** The climate of one (dimension, biome) pair. */
    public static Climate climateFor(int dimensionId, int oldBiomeId) {
        return climateOfBucket(climateBucket(dimensionId, oldBiomeId));
    }

    /**
     * The deterministic value of one (dimension, biome, group) triple.
     *
     * <p>Only values whose {@code climate} matches the biome bucket (or that declare no climate) are
     * eligible, then a weighted pick consumes {@code Seeds.mix64(seed ^ VALUE_SALT)}. A group whose
     * values are all climate-tagged but none matches the bucket (e.g. a cold bucket with only
     * temperate/warm entries) falls back to the whole list rather than returning nothing.
     */
    public static Value selectValue(int dimensionId, int oldBiomeId, Group group) {
        Climate climate = climateFor(dimensionId, oldBiomeId);
        List<Value> eligible = new ArrayList<>();
        int total = 0;
        for (Value value : group.values()) {
            if (value.climate() == null || value.climate() == climate) {
                eligible.add(value);
                total += value.weight();
            }
        }
        if (eligible.isEmpty()) {
            for (Value value : group.values()) {
                eligible.add(value);
                total += value.weight();
            }
        }
        long mix = Seeds.mix64(seedFor(dimensionId, oldBiomeId, group) ^ VALUE_SALT);
        int pick = (int) Math.floorMod(mix, (long) total);
        for (Value value : eligible) {
            if (pick < value.weight()) {
                return value;
            }
            pick -= value.weight();
        }
        return eligible.get(eligible.size() - 1);
    }

    // ---------------------------------------------------------------------------------------
    // Modes
    // ---------------------------------------------------------------------------------------

    /**
     * One deterministic variant mode.
     *
     * <ul>
     *   <li>{@link #BASE}: vanilla base mob (about 50% of the (dimension, biome, group) triples);</li>
     *   <li>{@link #ALWAYS}: every natural spawn is forced into the variant (25%);</li>
     *   <li>{@link #MIXED}: about half of the spawns are forced (25%).</li>
     * </ul>
     */
    public enum Mode {
        BASE,
        ALWAYS,
        MIXED;

        /** Whether this mode forces the variant for a fresh spawn (MIXED needs a roll). */
        public boolean forces(@Nullable RandomSource random, float chance) {
            return switch (this) {
                case BASE -> false;
                case ALWAYS -> true;
                case MIXED -> random != null && random.nextFloat() < chance;
            };
        }
    }

    // ---------------------------------------------------------------------------------------
    // Entity lookup
    // ---------------------------------------------------------------------------------------

    /** {@code minecraft:zombie} for an entity type, or {@code null}. */
    public static @Nullable String entityId(EntityType<?> type) {
        if (type == null) {
            return null;
        }
        Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return key == null ? null : key.toString();
    }

    /** The groups of an entity type, in JSON order; empty when the entity has no variants. */
    public static List<Group> groupsFor(EntityType<?> type) {
        String id = entityId(type);
        return id == null ? List.of() : table().groupsFor(id);
    }

    /** The groups of an entity instance, in JSON order; empty when it has no variants. */
    public static List<Group> groupsFor(Entity entity) {
        return entity == null ? List.of() : groupsFor(entity.getType());
    }

    /**
     * Whether a parsed group may be applied: a group without {@code "enabledBy"} always runs, a
     * group with it is opt-in ({@code false} by default) through that
     * {@code config/infinity.properties} key.
     *
     * <p>Generic by design: the {@code mob_variants.json} schema has no switch field of its own, so
     * the JSON names the key ({@code "enabledBy": "randomMobs.zombieNautilusVariant"}). The known
     * M39 key is routed through {@link ContentTuning#zombieNautilusVariant()} to also materialise
     * the documented default into the config file; any future key is read straight from
     * {@link TuningSupport} (opt-in, default {@code false}).
     *
     * <p>Exposed for tests and for {@code /infinity varianttest}.
     */
    public static boolean isGroupEnabled(Group group) {
        if (group == null || !group.hasSwitch()) {
            return true;
        }
        if (ContentTuning.ZOMBIE_NAUTILUS_VARIANT.equals(group.enabledBy())) {
            return ContentTuning.zombieNautilusVariant();
        }
        return TuningSupport.flag(group.enabledBy(), false);
    }

    /** The one-off INFO that a switch-controlled group is off (keeps `/infinity info` readable). */
    private static void logDisabled(Group group) {
        if (DISABLED_LOGGED.add(group.id())) {
            InfinityMod.LOGGER.info("[variants] group {} is disabled by {} (default off); vanilla"
                    + " behaviour is kept for it", group.id(), group.enabledBy());
        }
    }

    // ---------------------------------------------------------------------------------------
    // Entry points
    // ---------------------------------------------------------------------------------------

    /**
     * Applies the deterministic variant chain of {@code (dimensionId, oldBiomeId)} to a freshly
     * created <b>natural-spawn</b> mob and returns the entity that should then be added to the level
     * (the same instance, or a replacement produced by an {@code entity_replace} group).
     *
     * <p>The groups of the spawn-time entity type are applied in JSON order; a later group of the
     * same entity still runs after an earlier one replaced the instance, so the table can express
     * "zombie becomes a husk <i>and</i> it can break doors" (the setter resolves against the
     * replacement's class, where {@code Zombie#setCanBreakDoors} is inherited).
     *
     * <p><b>M41-B2 replacement chain.</b> When an {@code entity_replace} group actually replaced the
     * instance, the groups of the <b>replacement</b> entity type are applied afterwards (still in a
     * single extra pass). This is what lets the data express "cow becomes a mooshroom, and the
     * mooshroom's colour is picked by the mooshroom group" without a second strategy in one group.
     * Only <b>one</b> extra pass runs and {@code entity_replace} groups are skipped inside it
     * ({@code state="chained-replace-skipped"}), so a table can never ping-pong between two entity
     * types. The chain does not consume any new seed/random stream it did not already use: each
     * chained group keeps its own {@code (dimension, biome, group)} mode/value.
     *
     * @return the outcome with one {@link Action} per matching group
     */
    public static Outcome apply(Mob mob, int dimensionId, int oldBiomeId) {
        if (mob == null) {
            throw new NullPointerException("mob");
        }
        List<Group> groups = groupsFor(mob);
        if (groups.isEmpty()) {
            return new Outcome(mob, List.of());
        }
        RandomSource random = mob.getRandom();
        List<Action> actions = new ArrayList<>(groups.size());
        Entity current = applyGroups(mob, groups, dimensionId, oldBiomeId, random, actions, true);
        EntityType<?> spawnType = mob.getType();
        if (current != mob && current.getType() != spawnType) {
            // M41-B2: one extra, replace-free pass over the replacement's own groups.
            current = applyGroups(current, groupsFor(current), dimensionId, oldBiomeId, random,
                    actions, false);
        }
        return new Outcome(current, actions);
    }

    /**
     * Applies one list of groups (JSON order) to {@code start} and records one {@link Action} per
     * group. {@code allowReplace == false} is the M41-B2 chain pass: {@code entity_replace} groups are
     * recorded as skipped so the table cannot ping-pong between two types.
     */
    private static Entity applyGroups(Entity start, List<Group> groups, int dimensionId,
                                      int oldBiomeId, RandomSource random, List<Action> actions,
                                      boolean allowReplace) {
        Entity current = start;
        for (Group group : groups) {
            Mode mode = modeFor(dimensionId, oldBiomeId, group);
            Value value = selectValue(dimensionId, oldBiomeId, group);
            if (!isGroupEnabled(group)) {
                // M39: an opt-in group (mob_variants.json "enabledBy") that is off does not touch the
                // entity at all. It still gets an Action so /infinity varianttest shows the decision.
                Action action = new Action(group, mode, value, false,
                        "disabled:" + group.enabledBy());
                actions.add(action);
                logDisabled(group);
                debug(dimensionId, oldBiomeId, action);
                continue;
            }
            if (!allowReplace && group.replacesEntity()) {
                // M41-B2: the chain pass only adds data/setter variants; a replacement inside it
                // would make the outcome depend on table order forever.
                Action action = new Action(group, mode, value, false, "chained-replace-skipped");
                actions.add(action);
                debug(dimensionId, oldBiomeId, action);
                continue;
            }
            boolean forced = mode.forces(random, MIXED_FORCE_CHANCE);
            boolean applied = false;
            String state = "";
            if (forced) {
                try {
                    current = applyAction(current, group, value);
                    applied = true;
                    state = describeState(current, group);
                } catch (Throwable t) {
                    state = "failed:" + t.getClass().getSimpleName();
                    warnOnce(group, "could not apply value '" + value.id() + "'", t);
                }
            }
            Action action = new Action(group, mode, value, applied, state);
            actions.add(action);
            debug(dimensionId, oldBiomeId, action);
        }
        return current;
    }

    /**
     * The server hook called by {@code NaturalSpawnerMixin} for the persistent-spawn path
     * ({@code NaturalSpawner#spawnCategoryForPosition}).
     *
     * <p>Everything that can make the decision ambiguous is skipped: the config off, a non-random
     * dimension, a non-{@link Mob} entity, an entity without any variant group, an unparseable
     * dimension id or a biome that is not one of this port's {@code _generated:<id>} biomes.
     *
     * @return the outcome, or {@code null} when nothing was decided
     */
    public static @Nullable Outcome applyNaturalSpawn(ServerLevel level, Entity entity) {
        if (!InfinityConfig.randomMobVariants() || !RandomDimensions.isRandomDimension(level)) {
            return null;
        }
        if (!(entity instanceof Mob mob) || groupsFor(mob).isEmpty()) {
            return null;
        }
        int dimensionId = DimensionManager.idFromKey(level.dimension());
        if (dimensionId == DimensionManager.NO_ID) {
            return null;
        }
        int oldBiomeId = biomeOldId(level, mob.blockPosition());
        if (oldBiomeId == RandomBiomeRegistry.UNKNOWN_OLD_ID) {
            return null;
        }
        return apply(mob, dimensionId, oldBiomeId);
    }

    /**
     * The chunk-generation flavour of {@link #applyNaturalSpawn(ServerLevel, Entity)}: the
     * {@code NaturalSpawner#spawnMobsForChunkGeneration} path only has a
     * {@link ServerLevelAccessor} (a {@code WorldGenRegion} during generation), which
     * {@link RandomDimensions} unwraps.
     */
    public static @Nullable Outcome applyNaturalSpawn(ServerLevelAccessor level, Entity entity) {
        if (level == null) {
            return null;
        }
        return applyNaturalSpawn(level.getLevel(), entity);
    }

    /** The {@code _generated} old id of the biome at {@code pos}, or {@code UNKNOWN_OLD_ID}. */
    public static int biomeOldId(LevelReader level, BlockPos pos) {
        try {
            Holder<Biome> biome = level.getBiome(pos);
            return RandomBiomeRegistry.oldIdOf(biome.unwrapKey().orElse(null));
        } catch (Throwable t) {
            // A WorldGenRegion whose chunk is not in a queryable status, a datapack biome reload in
            // progress, ...: skip rather than guess.
            InfinityMod.LOGGER.debug("[variants] could not resolve the biome at {}: {}",
                    pos, t.toString());
            return RandomBiomeRegistry.UNKNOWN_OLD_ID;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Strategies
    // ---------------------------------------------------------------------------------------

    /** Applies one value of one group to {@code current}; returns the (possibly replaced) entity. */
    private static Entity applyAction(Entity current, Group group, Value value) throws Exception {
        return switch (group.strategy()) {
            case ENTITY_REPLACE -> replaceEntity(current, group, value);
            case DATA_VARIANT -> {
                setDataVariant(current, group, value);
                yield current;
            }
            case BABY -> {
                if (!(current instanceof AgeableMob ageable)) {
                    throw new IllegalStateException(current.getType() + " is not an AgeableMob");
                }
                ageable.setBaby(true);
                if (!ageable.isBaby()) {
                    throw new IllegalStateException("setBaby(true) did not take effect");
                }
                yield current;
            }
            case SYNCED_FLAG -> {
                setSyncedFlag(current, group);
                yield current;
            }
            case SETTER -> {
                invokeSetter(current, group, value);
                yield current;
            }
        };
    }

    /**
     * {@code entity_replace}: create the target type on the current level, copy position/rotation,
     * discard the original.
     */
    private static Entity replaceEntity(Entity current, Group group, Value value) {
        Identifier targetId = Identifier.parse(value.id());
        EntityType<?> targetType = BuiltInRegistries.ENTITY_TYPE.getValue(targetId);
        if (targetType == null) {
            throw new IllegalArgumentException("unknown entity type " + targetId);
        }
        if (targetType == current.getType()) {
            // Degenerate group (replace with itself): keep the instance, no discard.
            return current;
        }
        Entity replacement = targetType.create(current.level(), EntitySpawnReason.NATURAL);
        if (replacement == null) {
            // EntityType#create returns null in peaceful difficulty (or with the feature flag off).
            throw new IllegalStateException(targetId + " cannot spawn here (peaceful difficulty?)");
        }
        replacement.snapTo(current.getX(), current.getY(), current.getZ(),
                current.getYRot(), current.getXRot());
        if (replacement instanceof net.minecraft.world.entity.LivingEntity living
                && current instanceof net.minecraft.world.entity.LivingEntity source) {
            living.setYHeadRot(source.getYHeadRot());
        }
        replacement.setYRot(current.getYRot());
        replacement.setXRot(current.getXRot());
        current.discard();
        return replacement;
    }

    /** {@code data_variant}: resolve a datapack registry entry and write the Holder into DATA_*. */
    private static void setDataVariant(Entity current, Group group, Value value) {
        String registryId = group.registry();
        if (registryId == null) {
            throw new IllegalStateException("group " + group.id() + " has no registry");
        }
        RegistryAccess access = current.registryAccess();
        ResourceKey<Registry<Object>> key =
                ResourceKey.createRegistryKey(Identifier.parse(registryId));
        Registry<Object> registry = access.lookupOrThrow(key);
        Optional<Holder.Reference<Object>> holder =
                registry.get(Identifier.parse(value.id()));
        if (holder.isEmpty()) {
            throw new IllegalArgumentException(
                    registryId + " has no entry " + value.id());
        }
        setAccessor(current, group.field() == null ? "DATA_VARIANT_ID" : group.field(),
                holder.get());
    }

    /** {@code synced_flag}: write {@code true} into a boolean synched-data accessor. */
    private static void setSyncedFlag(Entity current, Group group) {
        String field = group.field();
        if (field == null) {
            throw new IllegalStateException("group " + group.id() + " has no field");
        }
        setAccessor(current, field, Boolean.TRUE);
    }

    /** {@code setter}: resolve {@code group.method} on the current class and invoke it. */
    private static void invokeSetter(Entity current, Group group, Value value) throws Exception {
        String name = group.method();
        if (name == null) {
            throw new IllegalStateException("group " + group.id() + " has no method");
        }
        Object[] literals = value.args().toArray();
        Method method = resolveMethod(current.getClass(), name, literals);
        Object[] arguments = new Object[literals.length];
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < literals.length; i++) {
            arguments[i] = coerceArgument(literals[i], types[i], value.id());
        }
        method.invoke(current, arguments);
    }

    // ---------------------------------------------------------------------------------------
    // Reflection helpers
    // ---------------------------------------------------------------------------------------

    /** One resolved synched-data accessor plus the value class its declared field promises. */
    private record AccessorRef(EntityDataAccessor<?> accessor, Class<?> valueType) {}

    /**
     * Writes a value into the synched data accessor {@code fieldName}, coercing the value to the
     * accessor's declared type (the JSON only knows booleans/integers/holders).
     */
    private static void setAccessor(Entity entity, String fieldName, Object value) {
        AccessorRef ref = accessor(entity.getClass(), fieldName);
        Object coerced = coerceToAccessor(ref, value);
        @SuppressWarnings("unchecked")
        EntityDataAccessor<Object> typed = (EntityDataAccessor<Object>) ref.accessor();
        entity.getEntityData().set(typed, coerced);
    }

    /** Reads the current value of a synched data accessor (diagnostics/readback). */
    private static @Nullable Object readAccessor(Entity entity, String fieldName) {
        return entity.getEntityData().get(accessor(entity.getClass(), fieldName).accessor());
    }

    private static AccessorRef accessor(Class<?> entityClass, String fieldName) {
        Map<String, AccessorRef> perClass =
                ACCESSORS.computeIfAbsent(entityClass, key -> new ConcurrentHashMap<>());
        AccessorRef cached = perClass.get(fieldName);
        if (cached != null) {
            return cached;
        }
        Field field = Reflect.field(entityClass, fieldName);
        if (!EntityDataAccessor.class.isAssignableFrom(field.getType())) {
            throw new IllegalStateException("field " + fieldName + " of " + entityClass.getName()
                    + " is not an EntityDataAccessor");
        }
        Object value;
        try {
            value = field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("cannot read accessor " + fieldName + " of "
                    + entityClass.getName(), e);
        }
        if (!(value instanceof EntityDataAccessor<?> resolved)) {
            throw new IllegalStateException("accessor " + fieldName + " of " + entityClass.getName()
                    + " is null");
        }
        AccessorRef ref = new AccessorRef(resolved, declaredValueType(field));
        perClass.put(fieldName, ref);
        return ref;
    }

    /**
     * The declared {@code <T>} of an {@link EntityDataAccessor} field
     * ({@code EntityDataAccessor<Boolean>} → {@code Boolean.class},
     * {@code EntityDataAccessor<Holder<PigVariant>>} → {@code Holder.class}).
     */
    private static Class<?> declaredValueType(Field field) {
        Type generic = field.getGenericType();
        if (!(generic instanceof ParameterizedType parameterized)) {
            return Object.class;
        }
        Type[] arguments = parameterized.getActualTypeArguments();
        if (arguments.length != 1) {
            return Object.class;
        }
        if (arguments[0] instanceof Class<?> raw) {
            return raw;
        }
        if (arguments[0] instanceof ParameterizedType nested
                && nested.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        return Object.class;
    }

    private static Object coerceToAccessor(AccessorRef ref, Object value) {
        Class<?> expected = ref.valueType();
        if (value == null) {
            return null;
        }
        if (expected == Object.class || expected.isInstance(value)) {
            return value;
        }
        if (expected == Boolean.class || expected == boolean.class) {
            if (value instanceof Boolean bool) {
                return bool;
            }
        }
        if (value instanceof Number number) {
            if (expected == Integer.class || expected == int.class) {
                return number.intValue();
            }
            if (expected == Byte.class || expected == byte.class) {
                return number.byteValue();
            }
            if (expected == Short.class || expected == short.class) {
                return number.shortValue();
            }
            if (expected == Long.class || expected == long.class) {
                return number.longValue();
            }
            if (expected == Float.class || expected == float.class) {
                return number.floatValue();
            }
            if (expected == Double.class || expected == double.class) {
                return number.doubleValue();
            }
        }
        return value;
    }

    /**
     * Finds the most derived method {@code name} whose parameters can be fed by the JSON literals.
     *
     * <p>The class hierarchy is walked from {@code clazz} upwards, so an override such as
     * {@code Slime#setSize} wins over {@code AbstractCubeMob#setSize} (the override also updates the
     * slime's attack damage). Methods are sorted by signature inside one class so the choice is
     * deterministic.
     */
    private static Method resolveMethod(Class<?> clazz, String name, Object[] literals) {
        for (Class<?> cursor = clazz; cursor != null && cursor != Object.class;
             cursor = cursor.getSuperclass()) {
            List<Method> candidates = new ArrayList<>();
            for (Method method : cursor.getDeclaredMethods()) {
                if (!method.getName().equals(name)
                        || method.getParameterCount() != literals.length) {
                    continue;
                }
                candidates.add(method);
            }
            candidates.sort((a, b) -> a.toString().compareTo(b.toString()));
            for (Method method : candidates) {
                if (isInvokable(method, literals)) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        throw new IllegalStateException("no method " + name + "(" + literals.length
                + " args) on " + clazz.getName());
    }

    private static boolean isInvokable(Method method, Object[] literals) {
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < literals.length; i++) {
            if (!isCompatible(literals[i], types[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isCompatible(Object literal, Class<?> type) {
        if (literal == null) {
            return !type.isPrimitive();
        }
        if (literal instanceof Boolean) {
            return type == boolean.class || type == Boolean.class;
        }
        if (literal instanceof Number) {
            return type == int.class || type == Integer.class
                    || type == byte.class || type == Byte.class
                    || type == short.class || type == Short.class
                    || type == long.class || type == Long.class
                    || type == float.class || type == Float.class
                    || type == double.class || type == Double.class;
        }
        if (literal instanceof String) {
            return type == String.class || type.isEnum();
        }
        return false;
    }

    private static Object coerceArgument(Object literal, Class<?> type, String valueId) {
        if (literal instanceof Boolean bool) {
            return bool;
        }
        if (literal instanceof Number number) {
            if (type == int.class || type == Integer.class) {
                return number.intValue();
            }
            if (type == byte.class || type == Byte.class) {
                return number.byteValue();
            }
            if (type == short.class || type == Short.class) {
                return number.shortValue();
            }
            if (type == long.class || type == Long.class) {
                return number.longValue();
            }
            if (type == float.class || type == Float.class) {
                return number.floatValue();
            }
            if (type == double.class || type == Double.class) {
                return number.doubleValue();
            }
            throw new IllegalArgumentException("cannot pass " + number + " to " + type);
        }
        if (literal instanceof String text) {
            if (type == String.class) {
                return text;
            }
            if (type.isEnum()) {
                return enumConstant(type, text, valueId);
            }
            throw new IllegalArgumentException("cannot pass '" + text + "' to " + type);
        }
        throw new IllegalArgumentException("unsupported setter argument " + literal);
    }

    /** Resolves a JSON name to an enum constant, by serialised name first, then by constant name. */
    private static Object enumConstant(Class<?> type, String name, String valueId) {
        Object[] constants = type.getEnumConstants();
        if (constants != null) {
            for (Object constant : constants) {
                if (constant instanceof StringRepresentable representable
                        && representable.getSerializedName().equalsIgnoreCase(name)) {
                    return constant;
                }
            }
            for (Object constant : constants) {
                if (constant instanceof Enum<?> enumConstant) {
                    String constantName = enumConstant.name();
                    if (constantName.equalsIgnoreCase(name)
                            || constantName.toLowerCase(Locale.ROOT).equals(name)) {
                        return constant;
                    }
                }
            }
        }
        throw new IllegalArgumentException("enum " + type.getSimpleName() + " has no constant '"
                + name + "' (value " + valueId + ")");
    }

    /**
     * Finds the most derived no-arg method {@code name} (the readback getters, e.g.
     * {@code getVariant}/{@code isTrap}/{@code getSize}).
     */
    private static @Nullable Method findGetter(Class<?> clazz, String name) {
        String cacheKey = clazz.getName() + "#" + name;
        Method cached = METHODS.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        for (Class<?> cursor = clazz; cursor != null && cursor != Object.class;
             cursor = cursor.getSuperclass()) {
            for (Method method : cursor.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == 0) {
                    method.setAccessible(true);
                    METHODS.put(cacheKey, method);
                    return method;
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics / readback
    // ---------------------------------------------------------------------------------------

    /** The applied-state proof of one group, printed by {@code /infinity varianttest}. */
    public static String describeState(Entity entity, Group group) {
        try {
            return switch (group.strategy()) {
                case ENTITY_REPLACE -> "type=" + entityId(entity.getType());
                case DATA_VARIANT, SYNCED_FLAG -> {
                    String field = group.field() == null ? "DATA_VARIANT_ID" : group.field();
                    yield field + "=" + formatValue(readAccessor(entity, field));
                }
                case BABY -> "isBaby=" + (entity instanceof AgeableMob ageable
                        && ageable.isBaby());
                case SETTER -> {
                    StringBuilder builder = new StringBuilder();
                    for (String getter : group.readback()) {
                        Method method = findGetter(entity.getClass(), getter);
                        if (builder.length() > 0) {
                            builder.append(' ');
                        }
                        builder.append(getter).append('=')
                                .append(method == null ? "<missing>"
                                        : formatValue(method.invoke(entity)));
                    }
                    yield builder.length() == 0 ? "set" : builder.toString();
                }
            };
        } catch (Throwable t) {
            return "readback-failed:" + t.getClass().getSimpleName();
        }
    }

    private static String formatValue(@Nullable Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Holder<?> holder) {
            return holder.unwrapKey().map(key -> key.identifier().toString())
                    .orElseGet(value::toString);
        }
        if (value instanceof Enum<?> enumConstant) {
            if (enumConstant instanceof StringRepresentable representable) {
                return representable.getSerializedName();
            }
            return enumConstant.name().toLowerCase(Locale.ROOT);
        }
        return value.toString();
    }

    /** Debug line for the first {@link #LOG_LIMIT} applications (opt-in via {@code debug.variants}). */
    private static void debug(int dimensionId, int oldBiomeId, Action action) {
        if (!InfinityConfig.variantDebug() || logged >= LOG_LIMIT) {
            return;
        }
        logged++;
        InfinityMod.LOGGER.info("[variants] dim={} biome=_generated:{} group={} entity={} mode={}"
                        + " value={} applied={} state={}{}", dimensionId, oldBiomeId,
                action.group().id(), action.group().entity(), action.mode(), action.value().id(),
                action.applied(), action.state(),
                logged == LOG_LIMIT ? " (further variant log lines suppressed)" : "");
    }

    private static void warnOnce(Group group, String what, Throwable cause) {
        if (WARNED_GROUPS.add(group.id())) {
            InfinityMod.LOGGER.warn("[variants] group {}: {}: {}", group.id(), what,
                    cause.toString());
        } else {
            InfinityMod.LOGGER.debug("[variants] group {}: {}: {}", group.id(), what,
                    cause.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // /infinity info / report
    // ---------------------------------------------------------------------------------------

    /**
     * One line with the whole variant table summary of one (dimension, biome) pair, for
     * {@code /infinity info}, {@code /infinity varianttest} and the report's worked example:
     * group/mode counts, the biome climate bucket and a compact sample of the forced groups.
     */
    public static String describe(int dimensionId, int oldBiomeId) {
        VariantTable current = table();
        int base = 0;
        int always = 0;
        int mixed = 0;
        int forced = 0;
        int disabled = 0;
        StringBuilder sample = new StringBuilder();
        int shown = 0;
        Climate climate = climateFor(dimensionId, oldBiomeId);
        for (Group group : current.groups()) {
            if (!isGroupEnabled(group)) {
                // M39: a switch-controlled group that is off never touches a spawn, so it must not
                // show up as a forced group of this biome either.
                disabled++;
                continue;
            }
            Mode mode = modeFor(dimensionId, oldBiomeId, group);
            switch (mode) {
                case BASE -> base++;
                case ALWAYS -> always++;
                case MIXED -> mixed++;
            }
            if (mode != Mode.BASE) {
                forced++;
                if (shown < 8) {
                    if (sample.length() > 0) {
                        sample.append(',');
                    }
                    sample.append(group.id()).append('=').append(mode).append('>')
                            .append(selectValue(dimensionId, oldBiomeId, group).id());
                    shown++;
                }
            }
        }
        StringBuilder line = new StringBuilder("groups=").append(current.size())
                .append(" base=").append(base)
                .append(" always=").append(always)
                .append(" mixed=").append(mixed)
                .append(" climate=").append(climate == null ? "?" : climate.id());
        if (shown > 0) {
            line.append(" sample[").append(sample).append(']');
        }
        if (forced > shown) {
            line.append(" +").append(forced - shown).append(" more");
        }
        if (disabled > 0) {
            line.append(" disabled=").append(disabled);
        }
        return line.toString();
    }

    /**
     * The compact formula line (report + tests as a stability check), no context needed.
     */
    public static String formula() {
        return "seed=Seeds.mix64(0x9E3779B97F4A7C15*(dimId+1)+0xC2B2AE3D27D4EB4F*(oldId+2)"
                + "+FNV1a64(groupId)); slot=floorMod(seed,8): 0-2 BASE 3-4 ALWAYS 5-6 MIXED 7 BASE;"
                + " climate=floorMod(Seeds.mix64(0x9E3779B97F4A7C15*(dimId+1)+0xC2B2AE3D27D4EB4F*"
                + "(oldId+2)+0x0C11A7E5)>>>33,16): 0-4 cold 5-10 temperate 11-15 warm (per biome,"
                + " not per group); value=floorMod(Seeds.mix64(seed^0x5DEECE66D),weightsum) over the"
                + " climate-filtered values";
    }
}
