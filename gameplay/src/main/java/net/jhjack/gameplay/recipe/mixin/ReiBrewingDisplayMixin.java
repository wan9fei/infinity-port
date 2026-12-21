package net.jhjack.gameplay.recipe.mixin;

import java.util.function.UnaryOperator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * REI calls the client-only EntryStack.tooltip on all three ingredients while constructing
 * the server display. Fabric strips that method on a dedicated server. The ingredient values
 * already contain their potion components here. The receiving client reconstructs the display
 * through this same constructor and applies the original tooltip decorations there.
 */
@Pseudo
@Mixin(targets = "me.shedaniel.rei.plugin.common.displays.brewing.DefaultBrewingDisplay", remap = false)
abstract class ReiBrewingDisplayMixin {
    @ModifyArg(
            method = "<init>(Lme/shedaniel/rei/api/common/entry/EntryIngredient;"
                    + "Lme/shedaniel/rei/api/common/entry/EntryIngredient;"
                    + "Lme/shedaniel/rei/api/common/entry/EntryIngredient;)V",
            at = @At(value = "INVOKE", target = "Lme/shedaniel/rei/api/common/entry/EntryIngredient;"
                    + "map(Ljava/util/function/UnaryOperator;)Lme/shedaniel/rei/api/common/entry/EntryIngredient;"),
            index = 0, require = 0, expect = 3, remap = false)
    private static UnaryOperator<?> infinityGameplay$preserveServerIngredient(UnaryOperator<?> decoration) {
        return UnaryOperator.identity();
    }
}
