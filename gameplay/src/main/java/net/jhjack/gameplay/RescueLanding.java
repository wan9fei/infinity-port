package net.jhjack.gameplay;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Resolve a stand, not merely an onGround coordinate. The latter may hang off a cliff. */
final class RescueLanding {
    private RescueLanding() {}

    static @Nullable Vec3 find(Vec3 feet, @Nullable BlockPos support, Predicate<Vec3> safe) {
        if (safe.test(feet)) return feet;

        int x = (int) Math.floor(feet.x);
        int z = (int) Math.floor(feet.z);
        if (support != null && Math.abs(support.getX() - x) <= 1 && Math.abs(support.getZ() - z) <= 1) {
            Vec3 centered = new Vec3(support.getX() + .5, feet.y, support.getZ() + .5);
            if (safe.test(centered)) return centered;
        }

        // The ledge may have broken since the fall. Keep the search local and prefer
        // the closest surface at the original height (including partial block heights).
        Vec3 best = null;
        double distance = Double.POSITIVE_INFINITY;
        double base = Math.floor(feet.y);
        for (double y : feet.y == base ? new double[]{base, base - 1, base + 1}
                : new double[]{feet.y, base, base + 1, base - 1}) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Vec3 candidate = new Vec3(x + dx + .5, y, z + dz + .5);
                    double d = candidate.distanceToSqr(feet);
                    if (d < distance && safe.test(candidate)) {
                        best = candidate;
                        distance = d;
                    }
                }
            }
        }
        return best;
    }
}
