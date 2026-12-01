package net.jhjack.gameplay.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * 让 {@code infinity-gameplay.relay.mixins.json} 只在确实安装了 {@code relay_survival} 时生效。
 *
 * <p>判定必须延迟到 {@link #shouldApplyMixin}（与 {@link BingoMixinPlugin} 相同的原因：
 * {@link #onLoad} 阶段 FabricLoader 尚未解析完嵌套 jar）。
 */
public final class RelayMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    public static final String RELAY_MOD_ID = "relay_survival";
    private volatile Boolean enabled;

    @Override
    public void onLoad(String mixinPackage) {}

    private boolean resolveEnabled() {
        boolean modLoaded = FabricLoader.getInstance().isModLoaded(RELAY_MOD_ID);
        if (!modLoaded) {
            LOG.info("[gameplay] relay_survival not installed, skipping its mixins");
        } else {
            LOG.info("[gameplay] relay_survival detected, enabling relay mixins");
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
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
            IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
            IMixinInfo mixinInfo) {}
}
