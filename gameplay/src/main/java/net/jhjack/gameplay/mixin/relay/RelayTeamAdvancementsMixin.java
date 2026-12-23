package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.game.RelayGame;
import com.jhjack.relay.game.RelayRuntime;
import net.jhjack.gameplay.bingo.TeamAdvancementAccess;
import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Relay can also read an offline character's save. It must not import stale Bingo criteria. */
@Mixin(value = RelayRuntime.class, remap = false)
abstract class RelayTeamAdvancementsMixin {
    @Redirect(method = {"transferProgress", "transferProgressFromFile"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/PlayerAdvancements;award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z"))
    private boolean gameplay$copyWithoutAnnouncing(PlayerAdvancements target, AdvancementHolder holder,
                                                    String criterion) {
        if (RelayGame.get().isBingo() && target instanceof TeamAdvancementAccess access) {
            if (TeamAdvancementSync.isTask(holder)) return false;
            if (holder.value().display().isPresent()) {
                return access.gameplay$mirrorCriterion(holder, criterion);
            }
        }
        // Keep the original handling of recipe unlocks and technical advancements.
        return target.award(holder, criterion);
    }
}
