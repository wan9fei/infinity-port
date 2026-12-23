package net.jhjack.gameplay.mixin.bingo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import me.jfenn.bingo.common.card.CardService;
import me.jfenn.bingo.common.card.filter.ObjectiveFilterList;
import me.jfenn.bingo.common.options.BingoCardOptions;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.bingo.BingoDistribution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import me.jfenn.bingo.common.card.BingoCard;

@Mixin(value = CardService.class, remap = false)
public abstract class BingoDistributionMixin {
    /** Keep the generator's normal weights. Its own groups would penalize high-degree pairs. */
    @WrapOperation(method = "generateObjectives$addToExcluded", at = @At(value = "INVOKE",
            target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"), require = 1)
    private static boolean gameplay$avoidDoubleCredit(Set<String> excluded, Object id, Operation<Boolean> add) {
        boolean changed = add.call(excluded, id);
        if (id instanceof String key) BingoDistribution.excludeConflicts(excluded, key);
        return changed;
    }

    /** Use a copy so neither the saved preset nor the next card inherits temporary exclusions. */
    @WrapMethod(method = "generate", require = 1)
    private BingoCard gameplay$plan(UUID id, long seed, BingoCardOptions options, Set<String> excluded,
                                     Operation<BingoCard> generate) {
        GameplayManager manager = GameplayManager.get();
        GameplayConfig.Bingo config = manager.config().bingo;
        if (config == null || !config.applyCardDifficulty
                || (!BingoDistribution.managed(config) && !config.probabilityMode)) {
            return generate.call(id, seed, options, excluded);
        }
        boolean managed = BingoDistribution.managed(config);
        boolean bac = managed && BingoDistribution.hasPack(manager.server());
        var plan = BingoDistribution.plan(config, seed, bac, excluded);
        var filters = managed
                ? ObjectiveFilterList.Companion.fromString(BingoDistribution.filter(plan.tiers(), bac))
                : options.getItemFilter();
        var copy = options.copy(options.getGoal(), Arrays.stream(plan.tiers()).boxed().toList(), filters,
                options.isLockoutMode(), options.isInventoryMode(), options.isHiddenItemsMode(),
                options.isConsumeItemsMode());
        return generate.call(id, seed, copy, plan.excluded());
    }
}
