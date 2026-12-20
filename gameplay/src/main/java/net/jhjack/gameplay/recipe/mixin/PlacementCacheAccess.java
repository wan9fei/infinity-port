package net.jhjack.gameplay.recipe.mixin;

import net.minecraft.world.item.crafting.NormalCraftingRecipe;
import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NormalCraftingRecipe.class)
public interface PlacementCacheAccess {
    @Accessor("placementInfo")
    void gameplay$setPlacement(PlacementInfo placement);
}
