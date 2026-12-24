package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlanResolver;
import org.jspecify.annotations.Nullable;

/** Bucket evaporation is independent of the fast-lava attribute. Never reroll the 20w14 spec. */
public final class WaterPolicy {
    private WaterPolicy() {}

    public static boolean evaporates(DimensionSpec spec, @Nullable ResolvedPlan recorded) {
        if (!spec.ultraWarm() || (spec.generatorSeed() & 1) != 0) return false;
        // Opt in only for an actual lava draw. This also excludes solid draws replaced with
        // water by the mega preset. Line/plane, noodle and lush have their own water settings.
        if (!GeneratorSpec.LAVA.equals(GeneratorSpec.from(spec).liquidBlock())) return false;
        ResolvedPlan p = recorded != null ? recorded : ResolvedPlanResolver.legacy(spec);
        return !p.lush() && !p.noodle() && !p.linePlane() && !p.packedVoid()
                && !p.voidPreset() && !p.flatPreset();
    }
}
