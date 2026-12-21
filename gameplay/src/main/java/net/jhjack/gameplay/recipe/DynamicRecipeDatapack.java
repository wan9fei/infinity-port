package net.jhjack.gameplay.recipe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把「每局动态配方」写成<b>世界数据包</b>，已有的两条配方在主线程定向更新。
 *
 * <h2>为什么用数据包</h2>
 *
 * <p>0.9.18–0.9.24 的动态配方是「运行期注入」：{@code RecipeManager#getRecipeFor} mixin 让合成能匹配，
 * {@code getRecipes()} mixin 让配方查看器能枚举。但运行期注入的配方不是真正的原版配方：不在
 * {@code RecipeManager} 的 {@code byKey} 里、{@code isSpecial()=true}、无法解锁进原版配方书。
 *
 * <p>数据包方案让两个配方成为<b>真正的原版配方</b>（{@code minecraft:crafting_shapeless}）：
 * 合成、原版配方书、客户端配方同步全部走原版链路，换种时沿用固定的配方和显示 ID。
 *
 * <h2>内容</h2>
 *
 * <p>写入 {@code <world>/datapacks/infinity-gameplay-dynamic/}：
 *
 * <ul>
 *   <li>{@code pack.mcmeta}（{@code min_format}/{@code max_format} = 121，与内置数据包一致）；</li>
 *   <li>{@code data/infinity_gameplay/recipe/dynamic_silk_touch_book.json}：
 *       书 + N 种材料 → {@code enchanted_book} + {@code components.stored_enchantments.silk_touch=1}；</li>
 *   <li>{@code data/infinity_gameplay/recipe/dynamic_experience_bottle.json}：
 *       玻璃瓶 + N 种材料 → {@code experience_bottle}。</li>
 * </ul>
 *
 * <p>首次加载、手动 resync 或定向校验失败时：{@code PackRepository#reload()} 重新发现 → {@code addPack} 启用 → {@code MinecraftServer#reloadResources}
 * 热重载（会重建 {@code RecipeManager} 并把配方同步给所有客户端）。
 *
 * <h2>原版配方书同步</h2>
 *
 * <p>26.3 在主线程调用 {@code reloadResources()} 时会阻塞到加载完成。
 * 定向更新跳过整服重载，已解锁条目用增量配方书包刷新。两条路径完成后都调用
 * {@link DynamicRecipes#unlockForOnlinePlayers(MinecraftServer)}：
 *
 * <ul>
 *   <li>遍历在线玩家 {@code ServerPlayer#awardRecipesByKey(book/bottle key)}，解锁进原版配方书；</li>
 *   <li>26.3 的原版 {@code MinecraftServer#reloadResources} → {@code PlayerList#reloadResources()}
 *       已经会对全部在线玩家调用 {@code ServerRecipeBook#sendInitialRecipeBook}（全量 replace 重发
 *       当前 display），所以换卡（配方 id 相同、内容变化）后客户端配方书会刷新到新内容；本模组再
 *       award 一次把还没解锁的玩家补上（已解锁的玩家 award 是幂等空操作，不会重复发包）。</li>
 * </ul>
 *
 * <p><b>失败（磁盘不可写/重载异常）</b>时保持 {@link #isActive()} 为 {@code false}，回退到 mixin 注入路径；
 * 该回退模式下配方无法解锁原版配方书（只能手动摆材料合成），{@link DynamicRecipes} 会 WARN 说明。
 */
public final class DynamicRecipeDatapack {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 世界数据包目录名。 */
    public static final String DIR_NAME = "infinity-gameplay-dynamic";
    /** PackRepository 里的 id（世界数据包统一前缀 {@code file/}）。 */
    public static final String PACK_ID = "file/" + DIR_NAME;
    /** 数据包版本（与内置 infinity-bingo 数据包一致：26.3 = 121.0）。 */
    private static final int PACK_FORMAT = 121;

    public static final String BOOK_RECIPE_ID = "dynamic_silk_touch_book";
    public static final String BOTTLE_RECIPE_ID = "dynamic_experience_bottle";

    private static volatile boolean active;
    private static volatile boolean reloadPending;
    private static String lastWrittenIdentity;

    private DynamicRecipeDatapack() {}

    /** 数据包模式是否已生效（生效时 mixin 注入自动让路，避免两套配方并存）。 */
    public static boolean isActive() {
        return active;
    }

    /** 是否正在等待一次热重载完成（此时 RecipeManager 还是旧配方）。 */
    public static boolean isReloadPending() {
        return reloadPending;
    }

    /** 状态行（{@code /gameplay recipe} 用）。 */
    public static String statusText() {
        if (active) {
            return "数据包模式（" + DIR_NAME + "）" + (reloadPending ? "，热重载进行中" : "");
        }
        return "运行期注入模式（数据包未启用，回退到 mixin）";
    }

    /**
     * 持久化并应用配方。连续换卡不能因时间间隔过短而丢掉最后一张卡。
     *
     * @return 是否写入成功（失败时回退到 mixin 路径）
     */
    public static boolean apply(MinecraftServer server, DynamicRecipeSet set) {
        return apply(server, set, false);
    }

    private static boolean apply(MinecraftServer server, DynamicRecipeSet set, boolean forceReload) {
        if (server == null || set == null) {
            return false;
        }
        String identity = set.identity();
        if (!forceReload && active && identity.equals(lastWrittenIdentity)) {
            return true;
        }

        try {
            Path root = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(DIR_NAME);
            writePack(root, set);
        } catch (Throwable t) {
            LOG.warn("[gameplay] 写入动态配方数据包失败，回退到运行期注入：{}", t.toString());
            active = false;
            return false;
        }

        try {
            if (!forceReload && isEnabled(server) && !reloadPending) {
                long start = System.nanoTime();
                // Suppress the special-recipe fallback while testing native RecipeManager lookups.
                active = true;
                try {
                    DynamicRecipePatch.apply(server, set);
                    lastWrittenIdentity = identity;
                    LOG.info("[gameplay] 动态配方定向更新 2/2（seed={}，{} ms），保留原版配方书显示 ID",
                            set.seed(), (System.nanoTime() - start) / 1_000_000L);
                    DynamicRecipes.unlockForOnlinePlayers(server);
                    ReiDynamicRecipeSync.onDatapackReloaded(server);
                    JeiRecipeSync.changed(server);
                    return true;
                } catch (RuntimeException | LinkageError ex) {
                    LOG.warn("[gameplay] 无法验证两条动态配方，改用完整数据包重载：{}", ex.toString());
                }
            }
            PackRepository repo = server.getPackRepository();
            repo.reload();
            boolean alreadySelected = repo.getSelectedIds().contains(PACK_ID);
            if (!alreadySelected) {
                repo.addPack(PACK_ID);
            }
            reloadPending = true;
            active = true;
            server.reloadResources(repo.getSelectedIds())
                    .whenComplete((unused, throwable) -> server.execute(() -> {
                        reloadPending = false;
                        if (throwable != null) {
                            LOG.warn("[gameplay] 动态配方数据包热重载失败，回退到运行期注入：{}",
                                    throwable.toString());
                            active = false;
                            JeiRecipeSync.changed(server);
                            return;
                        }
                        lastWrittenIdentity = identity;
                        LOG.info("[gameplay] 动态配方数据包已热重载（{}）：{}；{}",
                                set.seedSourceText(), set.bookMaterialLine(), set.bottleMaterialLine());
                        // 原版已刷新全部已解锁的条目，只需补齐尚未解锁的配方。
                        DynamicRecipes.unlockForOnlinePlayers(server);
                        ReiDynamicRecipeSync.onDatapackReloaded(server);
                    }));
            return true;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 启用动态配方数据包失败，回退到运行期注入：{}", t.toString());
            active = false;
            reloadPending = false;
            return false;
        }
    }

    // ------------------------------------------------------------------ 写文件

    private static void writePack(Path root, DynamicRecipeSet set) throws IOException {
        String packMeta = """
                {
                  "pack": {
                    "description": "infinity-gameplay dynamic recipes (per Bingo card)",
                    "min_format": [%d, 0],
                    "max_format": [%d, 0]
                  }
                }
                """.formatted(PACK_FORMAT, PACK_FORMAT);
        writeFile(root.resolve("pack.mcmeta"), packMeta);

        Path recipeDir = root.resolve("data").resolve("infinity_gameplay").resolve("recipe");
        writeFile(recipeDir.resolve(BOOK_RECIPE_ID + ".json"),
                shapelessJson(set.bookMaterials(), "minecraft:enchanted_book",
                        "{\"minecraft:stored_enchantments\":{\"minecraft:silk_touch\":1}}"));
        writeFile(recipeDir.resolve(BOTTLE_RECIPE_ID + ".json"),
                shapelessJson(set.bottleMaterials(), "minecraft:experience_bottle", null));
    }

    /** 生成 {@code crafting_shapeless} JSON：固定底材 + N 种随机材料。 */
    private static String shapelessJson(List<Item> materials, String resultId, String componentsJson) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\n  \"type\": \"minecraft:crafting_shapeless\",\n  \"category\": \"misc\",\n");
        sb.append("  \"ingredients\": [\n");
        int i = 0;
        if (materials != null) {
            for (Item item : materials) {
                String id = BuiltInRegistries.ITEM.getKey(item).toString();
                if (i++ > 0) {
                    sb.append(",\n");
                }
                sb.append("    \"").append(id).append('"');
            }
        }
        sb.append("\n  ],\n  \"result\": {\n    \"count\": 1,\n    \"id\": \"");
        sb.append(resultId).append('"');
        if (componentsJson != null) {
            sb.append(",\n    \"components\": ").append(componentsJson);
        }
        sb.append("\n  }\n}\n");
        return sb.toString();
    }

    private static void writeFile(Path target, String content) throws IOException {
        Files.createDirectories(target.getParent());
        // 先写临时文件再原子替换，避免热重载读到半截 JSON。
        Path temp = target.resolveSibling(target.getFileName() + ".tmp-" + UUID.randomUUID());
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        try {
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 强制重写（忽略「同 identity 不重写」记忆），{@code /gameplay recipe resync} 用。 */
    public static void forceRewrite(MinecraftServer server, DynamicRecipeSet set) {
        apply(server, set, true);
    }

    /** 该数据包是否已被启用（诊断用）。 */
    public static boolean isEnabled(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        return server.getPackRepository().getSelectedIds().contains(PACK_ID);
    }

    /** 世界切换时不能沿用上一服的已安装标记。 */
    static void reset() {
        active = false;
        reloadPending = false;
        lastWrittenIdentity = null;
    }
}
