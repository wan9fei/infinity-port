package net.jhjack.infinity.worldgen.feature.glyph;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A multi-glyph watermark placed by the random {@code char} feature.
 *
 * <p>20w14's char feature draws one 8x8 glyph. This port adds four rare strings as the mod's
 * watermark: {@code JH}, {@code ∞}, {@code Inf} and {@code Infinity}. Each character is placed with
 * the exact same bitmap/placement code as {@link CharFeature}; characters are spaced nine blocks
 * apart (8 glyph columns + 1) along the glyph's right axis.
 *
 * <p>{@code ∞} is not in the vanilla {@code chars.bin}, so it has a small built-in bitmap here.
 */
public record WatermarkFeature(ShapeMaterial material, String text, int orientation) implements Feature {

    private static final int SPACING = 9;

    /** 8x8 infinity sign (two loops), MSB = leftmost column. */
    private static final byte[] INFINITY = {
            0b00000000,
            0b00111100,
            0b01100110,
            0b01000010,
            0b00111100,
            0b01000010,
            0b01100110,
            0b00111100
    };

    public static final MapCodec<WatermarkFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    ShapeMaterial.CODEC.fieldOf("material").forGetter(WatermarkFeature::material),
                    Codec.STRING.fieldOf("text").forGetter(WatermarkFeature::text),
                    Codec.INT.fieldOf("orientation").forGetter(WatermarkFeature::orientation)
            ).apply(instance, WatermarkFeature::new));

    public WatermarkFeature {
        if (material == null) {
            throw new IllegalArgumentException("watermark material must not be null");
        }
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException("watermark text must not be empty");
        }
        if (orientation < 0 || orientation >= CharFeature.ORIENTATIONS) {
            throw new IllegalArgumentException("watermark orientation must be 0.."
                    + (CharFeature.ORIENTATIONS - 1));
        }
    }

    @Override
    public MapCodec<WatermarkFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random,
                         BlockPos origin) {
        int[] right = CharFeature.direction(orientation, true);
        int index = 0;
        for (int i = 0; i < text.length(); i++) {
            char glyph = text.charAt(i);
            BlockPos glyphOrigin = origin.offset(right[0] * index * SPACING,
                    right[1] * index * SPACING, right[2] * index * SPACING);
            // The anchor is the placed position, not the glyph: a glyph several chunks away
            // must not be allowed to write (M36.6).
            CharFeature.placeGlyph(level, origin, glyphOrigin, bitmap(glyph), orientation,
                    material, random);
            index++;
        }
        return true;
    }

    /** The glyph bitmap, with a built-in {@code ∞}. */
    public static byte[] bitmap(char glyph) {
        return glyph == '∞' ? INFINITY : CharFeature.bitmap(glyph);
    }
}
