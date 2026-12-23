package net.jhjack.gameplay.bingo;

import net.minecraft.advancements.AdvancementHolder;

/** A copy is not a second award. Do not call reward functions or broadcast a second announcement. */
public interface TeamAdvancementAccess {
    boolean gameplay$mirrorCriterion(AdvancementHolder holder, String criterion);
}
