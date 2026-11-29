package net.jhjack.infinity.client.batche;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.client.DimensionKeys;
import net.jhjack.infinity.client.SpecialDimensionKeys;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.g25.G25WallPlan;
import net.minecraft.resources.Identifier;

/**
 * Client-side gate and colour lookup for 20w14inf's {@code G25} ({@code /warp wall}).
 *
 * <p>The original applies its colour half in {@code Dimension#getExtraTint(BlockState, BlockPos)} and
 * {@code Dimension#getEntityExtraTint(LivingEntity)}: red east of {@code x = 0}, blue west of it, no
 * tint on the wall itself. 26.3 has no such hook, so batch E's two client mixins
 * ({@link G25WallBlockTintMixin}, {@link G25WallEntityTintMixin}) call this helper and multiply the
 * vertex colour themselves.
 *
 * <p>The dimension is identified by decoding the level key with
 * {@link DimensionKeys#parseId(String, String)} — the same parser the rest of the client uses — so the
 * hooks are a no-op (a single string comparison) in every other dimension, including the 40 other
 * G-series dimensions.
 */
@Environment(EnvType.CLIENT)
public final class G25WallTint {

    private G25WallTint() {}

    /** True when the client is currently inside the {@code wall} dimension. */
    public static boolean active() {
        Identifier key = SpecialDimensionKeys.currentKey();
        if (key == null) {
            return false;
        }
        Integer id = DimensionKeys.parseId(key.getNamespace(), key.getPath());
        return id != null && id == SpecialDimensionIds.G25;
    }

    /** The tint of a world {@code x}; see {@link G25WallPlan#tintFor(int)}. */
    public static int tintFor(int x) {
        return G25WallPlan.tintFor(x);
    }

    /** True when {@code tint} changes the colour (i.e. the position is inside a coloured half). */
    public static boolean isTinted(int tint) {
        return tint != G25WallPlan.NO_TINT;
    }
}
