package net.jhjack.infinity.worldgen.random;

import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * One slice of the 75-entry 20w14 feature palette.
 *
 * <p>Implementations are stateless and are asked about every index; returning {@code null} means
 * "not mine". This keeps the palette open for extension: adding a group only changes
 * {@link FeaturePalette#GROUPS}, never the existing groups.
 */
public interface PaletteGroup {

    /**
     * @param index the 20w14 {@code Registry.FEATURE} index (0..74)
     * @param ctx   the draw context; implementations may consume the RNG freely
     * @return the placed feature, or {@code null} when this group does not handle {@code index}
     */
    PlacedFeature create(int index, DrawContext ctx);
}
