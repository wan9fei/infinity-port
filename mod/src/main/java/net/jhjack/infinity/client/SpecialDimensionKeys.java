package net.jhjack.infinity.client;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * Tells the client-side render hooks whether the current level is one of 20w14's <b>hard-coded</b>
 * dimensions ({@code shapes}, {@code holes}, …).
 *
 * <p>Those dimensions do not use the random {@code GeneratedDimension} spec: G06 has a fixed fog
 * colour, constant-ish sky and no per-face shade table, G40 is the plain overworld look. The M5b/M5c
 * hooks ({@link net.jhjack.infinity.mixin.client.AtmosphericFogEnvironmentMixin},
 * {@code SkyRendererMixin}, {@code CardinalLightingMixin}, {@code LightmapMixin}) must therefore
 * leave them alone — otherwise {@code shapes} gets the random green fog of its unused spec (observed
 * in the first G06 screenshot).
 */
public final class SpecialDimensionKeys {

    private SpecialDimensionKeys() {}

    /** True when {@code key} is {@code infinity:dim_<special id>}. */
    public static boolean isSpecial(Identifier key) {
        if (key == null) {
            return false;
        }
        Integer id = DimensionKeys.parseId(key.getNamespace(), key.getPath());
        return id != null && SpecialDimensionIds.isSpecial(id);
    }

    /** True when the client is currently inside a special dimension. */
    public static boolean inSpecialDimension() {
        return isSpecial(currentKey());
    }

    /** The current level's dimension key, or {@code null} (e.g. during loading). */
    public static Identifier currentKey() {
        Level level = currentLevel();
        return level == null ? null : level.dimension().identifier();
    }

    private static Level currentLevel() {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        return minecraft == null ? null : minecraft.level;
    }
}
