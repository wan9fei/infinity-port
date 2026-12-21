package net.jhjack.gameplay.mixin.bingo;

import java.io.InputStream;
import me.jfenn.bingo.common.map.MapRenderService;
import net.jhjack.gameplay.bingo.InfinityMapIcons;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MapRenderService.class, remap = false)
abstract class MapRenderServiceMixin {
    // Keep configured icons and any matching image that ships with a future Bingo release.
    @Inject(method = "readTileImage(Ljava/lang/String;)Ljava/io/InputStream;", at = @At("RETURN"),
            cancellable = true, require = 0)
    private void gameplay$infinityTile(String id, CallbackInfoReturnable<InputStream> result) {
        if (result.getReturnValue() != null) return;
        var fallback = InfinityMapIcons.fallback(id);
        if (fallback != null) result.setReturnValue(fallback);
    }
}
