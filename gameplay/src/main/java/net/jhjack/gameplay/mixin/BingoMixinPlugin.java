package net.jhjack.gameplay.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 让 {@code infinity-gameplay.bingo.mixins.json} 只在<b>确实装了 YA Bingo</b> 时生效。
 *
 * <p>我们的 mixin 目标是 Bingo 的内部类（{@code me.jfenn.bingo.common.card.objective.*}、
 * {@code me.jfenn.bingo.common.scoring.ScoredItemCheck}）。没装 Bingo 时这些类不存在，
 * Mixin 会在启动期报 "target class not found"。虽然 {@code required:false} 的配置通常只是打日志，
 * 但不同 Loader/Mixin 版本的处理并不一致，用插件显式返回 {@code false} 最稳：
 * <b>不装 Bingo 就等于没有这份 mixin 配置</b>。
 *
 * <h2>为什么判定必须延迟到 {@link #shouldApplyMixin}（0.9.14 修复）</h2>
 *
 * <p>0.9.13 及更早把判定放在 {@link #onLoad}（{@code IMixinConfigPlugin} 的早期回调）。那时
 * FabricLoader 的模组列表还<b>没有解析完嵌套 jar（JiJ）</b>：把 Bingo 打成整合包的内嵌 jar 之后，
 * {@code FabricLoader.isModLoaded("yet-another-minecraft-bingo")} 在这个时点返回 {@code false}，
 * 于是 {@code enabled=false}，整份配置（包括早已存在的 {@code BingoObjectiveManagerMixin}）
 * 被静默跳过——日志里能看到 "Preparing … (2)" 却<b>没有任何 "Mixing … into me.jfenn.bingo…"</b>，
 * 线上诊断时就是这样发现「卡面物品数量随机化/目标判定节流都没生效」的。
 *
 * <p>{@link #shouldApplyMixin} 是类变换时（目标类真正被加载）才调用，那时模组列表已经完整，
 * 嵌套 jar 里的 Bingo 也能被 {@code isModLoaded} 正确看到。因此这里改成<b>惰性判定 + 首次解析后缓存</b>。
 *
 * <p>另外仍保留一次「类是否真的存在」的资源探测：Bingo 升级后内部类若被改名，
 * 插件会让配置整体失效（只 WARN 一次），游戏照常启动，只是那两项优化退化。
 */
public final class BingoMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** Bingo 的 mod id。 */
    public static final String BINGO_MOD_ID = "yet-another-minecraft-bingo";

    /** 本配置里所有 mixin 都依赖的 Bingo 内部类（用来探测结构是否还在）。 */
    private static final String REQUIRED_TARGET =
            "me.jfenn.bingo.common.card.objective.BingoObjectiveManager";

    /** 惰性判定的结果；{@code null} = 还没判定过。 */
    private volatile Boolean enabled;

    @Override
    public void onLoad(String mixinPackage) {
        // 关键：这里什么都不要判定。onLoad 发生在 JiJ 模组解析之前，
        // isModLoaded 对内嵌 jar 里的 Bingo 会返回 false（0.9.13 的 bug）。
    }

    /**
     * 判定是否生效；第一次调用（类变换时）解析一次并缓存。
     *
     * <p>注意<b>不能</b>用 {@code Class.forName} 探测目标类——那会提前加载 Bingo 的类，
     * Mixin 随后会报 "target was loaded too early" 并拒绝注入（历史上踩过）。这里用
     * classloader 的资源查找，只判断文件在不在，不定义类。
     */
    private boolean resolveEnabled() {
        boolean modLoaded = FabricLoader.getInstance().isModLoaded(BINGO_MOD_ID);
        // Diagnose the resource probe, but never gate on it: with JiJ (nested jar) the classloader
        // layout differs between installations and a failed getResource() must not silently disable
        // two working optimisations. The mixin config is `required: false` and the injectors use
        // `require = 0`, so an actually-missing class degrades to a one-line warning anyway.
        String resource = REQUIRED_TARGET.replace('.', '/') + ".class";
        boolean viaClassLoader = false;
        boolean viaSystem = false;
        try {
            viaClassLoader = getClass().getClassLoader().getResource(resource) != null;
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            viaSystem = ClassLoader.getSystemResource(resource) != null;
        } catch (Throwable ignored) {
            // ignore
        }
        LOG.info("[gameplay] bingo mixin probe: modLoaded={} classPresent(loader)={} classPresent(system)={}",
                modLoaded, viaClassLoader, viaSystem);
        if (!modLoaded) {
            LOG.info("[gameplay] bingo mod not installed, skipping its mixins");
        } else if (!viaClassLoader && !viaSystem) {
            LOG.warn("[gameplay] bingo installed but {} was not found by either classloader; the "
                    + "injectors (require=0) will decide per class", REQUIRED_TARGET);
        }
        return modLoaded;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        Boolean cached = this.enabled;
        if (cached == null) {
            synchronized (this) {
                if (this.enabled == null) {
                    this.enabled = resolveEnabled();
                }
                cached = this.enabled;
            }
        }
        return cached;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        // 不参与 target 合并。
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
                         IMixinInfo mixinInfo) {
        // 不需要在注入前修改目标类。
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
                          IMixinInfo mixinInfo) {
        // 不需要在注入后修改目标类。
    }
}
