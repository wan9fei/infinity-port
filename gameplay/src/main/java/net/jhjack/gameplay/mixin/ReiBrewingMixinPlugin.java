package net.jhjack.gameplay.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Gate only the optional brewing adapter. RecipeManager hooks also run on vanilla and JEI servers. */
public final class ReiBrewingMixinPlugin implements IMixinConfigPlugin {
    private static final String ADAPTER = "net.jhjack.gameplay.recipe.mixin.ReiBrewingDisplayMixin";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!ADAPTER.equals(mixinClassName)) return true;
        return FabricLoader.getInstance().getModContainer("roughlyenoughitems")
                .map(mod -> affected(mod.getMetadata().getVersion().getFriendlyString())).orElse(false);
    }

    // Do not change the meaning of EntryIngredient.map on newer, unverified releases.
    static boolean affected(String version) {
        return "26.3.824".equals(version) || "26.3.825".equals(version);
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
