package net.jhjack.gameplay.mixin.bingo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Map;
import net.jhjack.gameplay.bingo.CardLoreCounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(targets = "me.jfenn.bingo.common.card.objective.display.ObjectiveDisplayService", remap = false)
abstract class CardLoreCountsMixin {
    // In Bingo 2.15.1 the name gets substitutions but lore JSON goes straight to fromJson.
    @ModifyExpressionValue(method = "resolve", at = @At(value = "INVOKE", target =
            "Lkotlinx/serialization/json/Json;encodeToString(Lkotlinx/serialization/SerializationStrategy;Ljava/lang/Object;)Ljava/lang/String;"),
            slice = @Slice(from = @At(value = "INVOKE", target =
                    "Lme/jfenn/bingo/common/card/objective/display/ObjectiveDisplay$Data;getLore()Ljava/util/List;"),
                    to = @At(value = "INVOKE", target =
                    "Lme/jfenn/bingo/common/card/objective/display/ObjectiveDisplay$Resolved;getLore()Ljava/util/List;", ordinal = 0)),
            require = 1, allow = 1)
    private String infinityGameplay$resolveLore(String json, @Local(argsOnly = true) String id,
            @Local(argsOnly = true) Map<String, String> substitutions) {
        return CardLoreCounts.resolve(id, json, substitutions);
    }
}
