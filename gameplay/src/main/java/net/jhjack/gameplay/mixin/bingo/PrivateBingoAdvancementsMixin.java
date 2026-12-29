package net.jhjack.gameplay.mixin.bingo;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.bingo.PrivateBingoAdvancements;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceManagerRegistryLoadTask;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 26.3 loads advancements through the reloadable registries, before Bingo chooses its pool. */
@Mixin(ResourceManagerRegistryLoadTask.class)
abstract class PrivateBingoAdvancementsMixin {
    @ModifyReturnValue(method = "lambda$load$0", at = @At("RETURN"))
    private Map<Identifier, Resource> gameplay$addLocalConditions(Map<Identifier, Resource> files,
                                                                  FileToIdConverter converter) {
        if (!"advancement".equals(converter.prefix())) return files;
        return PrivateBingoAdvancements.merge(files, FabricLoader.getInstance().getConfigDir()
                .resolve("infinity/infinity-bingo-bac.zip"));
    }
}
