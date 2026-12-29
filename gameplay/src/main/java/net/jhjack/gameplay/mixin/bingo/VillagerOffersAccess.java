package net.jhjack.gameplay.mixin.bingo;

import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.MerchantOffers;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read only an already rolled offer list. getOffers() generates trades on first access. */
@Mixin(AbstractVillager.class)
public interface VillagerOffersAccess {
    @Accessor("offers")
    @Nullable MerchantOffers infinityGameplay$existingOffers();
}
