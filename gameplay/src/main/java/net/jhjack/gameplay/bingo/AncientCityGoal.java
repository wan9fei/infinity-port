package net.jhjack.gameplay.bingo;

import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;

/** Vanilla handles its own ancient cities. Infinity stores starts under separate wrapper keys. */
final class AncientCityGoal {
    static final Identifier ID = Identifier.fromNamespaceAndPath(
            "infinity_bingo", "bac/animal/silence_of_the_lambs");

    private AncientCityGoal() {}

    private static boolean wrapsAncientCity(Structure structure) {
        return structure instanceof UndergroundLandmark landmark && "ancient_city".equals(landmark.typeName())
                || structure instanceof BiomeWrapperStructure wrapper && wrapper.delegate().is(BuiltinStructures.ANCIENT_CITY);
    }

    static void afterDeath(LivingEntity victim, DamageSource source) {
        if (!(victim instanceof Sheep) || !(victim.level() instanceof ServerLevel level)) return;
        var killer = source.getEntity() instanceof ServerPlayer direct ? direct : victim.getKillCredit();
        if (!(killer instanceof ServerPlayer player) || !TeamAdvancementSync.canEarnTask(player)) return;
        var task = level.getServer().getAdvancements().get(ID);
        if (task == null || player.getAdvancements().getOrStartProgress(task).isDone()) return;

        // Check the sheep's actual piece, not the player's chunk or the structure's outer bounds.
        if (level.structureManager().getStructureWithPieceAt(victim.blockPosition(),
                holder -> wrapsAncientCity(holder.value())).isValid()) {
            var criteria = task.value().criteria();
            if (criteria.size() == 1) player.getAdvancements().award(task, criteria.keySet().iterator().next());
        }
    }
}
