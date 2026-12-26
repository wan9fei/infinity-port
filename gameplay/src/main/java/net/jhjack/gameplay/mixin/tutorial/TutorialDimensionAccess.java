package net.jhjack.gameplay.mixin.tutorial;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.DimensionManager.BiomePlan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Use Infinity's registry and packet ordering without opening the numbered world. */
@Mixin(value = DimensionManager.class, remap = false)
public interface TutorialDimensionAccess {
    @Invoker("encodeType")
    CompoundTag gameplay$encodeTutorialType(DimensionType type, int id);

    @Invoker("broadcast")
    int gameplay$broadcastTutorialType(Identifier key, CompoundTag nbt, int registryId);

    @Invoker("ensureGeneratedBiomes")
    BiomePlan gameplay$ensureTutorialBiomes(DimensionSpec spec, BiomePlan base);

    @Invoker("registerGeneratedStructures")
    void gameplay$registerTutorialStructures(BiomePlan palette);
}
