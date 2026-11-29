package net.jhjack.infinity.client;

/**
 * A Java re-implementation of 26.3's {@code assets/minecraft/shaders/core/lightmap.fsh}.
 *
 * <p>26.3 no longer builds the 16x16 lightmap on the CPU: {@code Lightmap#render} uploads ten
 * uniforms and a full-screen triangle writes the texture on the GPU. That makes
 * {@code modifyLightmapColor(x, y, color)} ("add 16x16 noise to the finished colour") impossible to
 * express as a uniform change, so the M5b {@code Lightmap} mixin takes over the whole texture for
 * dimensions whose spec has {@code lightmapNoise}: it rebuilds the same 16x16 RGBA8 texture in Java
 * (this class), adds the cached {@link LightmapNoise} table, and uploads it through a
 * {@code DynamicTexture}. Vanilla dimensions and {@code lightmapNoise=false} dimensions never touch
 * this path.
 *
 * <p>The formula below mirrors the shader line by line, including the {@code notGamma} step and the
 * gamma mix, so the only visible difference on a noise dimension is the noise itself.
 *
 * <p>{@link #buildTexture(Input, float[], int[])} is the allocation-free form used by the render
 * path: it fills a caller-owned {@code int[256]} (one ARGB pixel per lightmap texel, indexed
 * {@code sky * 16 + block}) and reuses one scratch triple for the whole rebuild. {@link #cell} and
 * {@link #withNoise} are the allocating forms kept for unit tests.
 *
 * <p>No Minecraft types are imported, so {@code LightmapColorsTest} can verify the math.
 */
public final class LightmapColors {

    /** 26.3 {@code Lightmap.TEXTURE_SIZE}. */
    public static final int SIZE = LightmapNoise.SIZE;

    private static final float[] WHITE = {1.0f, 1.0f, 1.0f};

    private LightmapColors() {}

    /**
     * The uniforms {@code lightmap.fsh} reads, copied out of 26.3's {@code LightmapRenderState}.
     *
     * @param blockFactor                {@code BlockFactor} (block light flicker + 1.4)
     * @param skyFactor                  {@code SkyFactor}
     * @param nightVisionEffectIntensity {@code NightVisionFactor}
     * @param darknessEffectScale        {@code DarknessScale}
     * @param bossOverlayWorldDarkening  {@code BossOverlayWorldDarkeningFactor}
     * @param brightness                 {@code BrightnessFactor} (gamma)
     * @param blockLightTint             {@code BlockLightTint}
     * @param skyLightColor              {@code SkyLightColor}
     * @param ambientColor               {@code AmbientColor}
     * @param nightVisionColor           {@code NightVisionColor}
     */
    public record Input(
            float blockFactor,
            float skyFactor,
            float nightVisionEffectIntensity,
            float darknessEffectScale,
            float bossOverlayWorldDarkening,
            float brightness,
            float[] blockLightTint,
            float[] skyLightColor,
            float[] ambientColor,
            float[] nightVisionColor) {}

    /**
     * Fills {@code out} with the 16x16 ARGB lightmap for this frame plus the dimension's noise.
     *
     * <p>Allocation-free: {@code out} and {@code noiseTable} are caller-owned, and only one 3-float
     * scratch triple is created per call (the loop reuses it for all 256 texels).
     *
     * @param input      the frame's lightmap uniforms
     * @param noiseTable {@link LightmapNoise#table(int)} for the current dimension
     * @param out        at least 256 ints; index {@code sky * 16 + block}
     * @throws IllegalArgumentException when either array is too short
     */
    public static void buildTexture(Input input, float[] noiseTable, int[] out) {
        if (noiseTable.length < LightmapNoise.TABLE_LENGTH) {
            throw new IllegalArgumentException(
                    "noise table must have " + LightmapNoise.TABLE_LENGTH + " floats");
        }
        if (out.length < SIZE * SIZE) {
            throw new IllegalArgumentException("output must have " + SIZE * SIZE + " pixels");
        }
        float[] cell = new float[3];
        for (int sky = 0; sky < SIZE; sky++) {
            for (int block = 0; block < SIZE; block++) {
                cellInto(input, block, sky, cell);
                int noise = LightmapNoise.index(block, sky);
                out[sky * SIZE + block] = toArgb(
                        LightmapNoise.apply(cell[0], noiseTable[noise]),
                        LightmapNoise.apply(cell[1], noiseTable[noise + 1]),
                        LightmapNoise.apply(cell[2], noiseTable[noise + 2]));
            }
        }
    }

    /**
     * The shader's {@code main()} for one texel, without contrast noise (allocating test helper).
     *
     * @param input      the frame's lightmap uniforms
     * @param blockLevel block-light level, {@code 0..15} (the shader's {@code texCoord.x * 16})
     * @param skyLevel   sky-light level, {@code 0..15} (the shader's {@code texCoord.y * 16})
     * @return a new 3-element RGB colour in {@code 0..1}
     */
    public static float[] cell(Input input, int blockLevel, int skyLevel) {
        float[] out = new float[3];
        cellInto(input, blockLevel, skyLevel, out);
        return out;
    }

    /**
     * Adds the 20w14 lightmap noise for texel {@code (block, sky)} and clamps to {@code 0..1}
     * (allocating test helper; the render path uses {@link #buildTexture}).
     */
    public static float[] withNoise(float[] color, float[] noiseTable, int blockLevel, int skyLevel) {
        int noise = LightmapNoise.index(blockLevel, skyLevel);
        return new float[] {
                LightmapNoise.apply(color[0], noiseTable[noise]),
                LightmapNoise.apply(color[1], noiseTable[noise + 1]),
                LightmapNoise.apply(color[2], noiseTable[noise + 2])};
    }

    /** The shader body, writing into a caller-owned 3-float target. */
    static void cellInto(Input input, int blockLevel, int skyLevel, float[] out) {
        float block = blockLevel / 15.0f;
        float sky = skyLevel / 15.0f;

        float blockBrightness = curve(block) * input.blockFactor();
        float skyBrightness = curve(sky) * input.skyFactor();

        float[] nightVision = scale(input.nightVisionColor(), input.nightVisionEffectIntensity());
        float[] ambient = max(input.ambientColor(), nightVision);
        addScaled(ambient, input.skyLightColor(), skyBrightness);

        float[] blockLight = mix(input.blockLightTint(), WHITE, 0.9f * parabolic(block));
        addScaled(ambient, blockLight, blockBrightness);

        float[] darkened = {
                ambient[0] * 0.7f,
                ambient[1] * 0.6f,
                ambient[2] * 0.6f};
        float[] color = mix(ambient, darkened, input.bossOverlayWorldDarkening());

        for (int i = 0; i < 3; i++) {
            color[i] = clamp(color[i] - input.darknessEffectScale());
        }

        float[] notGamma = notGamma(color);
        float[] result = mix(color, notGamma, input.brightness());
        out[0] = result[0];
        out[1] = result[1];
        out[2] = result[2];
    }

    /** Packs an RGB triple into the ARGB int {@code NativeImage#setPixel} expects. */
    public static int toArgb(float[] rgb) {
        return toArgb(rgb[0], rgb[1], rgb[2]);
    }

    /** Packs three {@code 0..1} channels into an opaque ARGB int. */
    public static int toArgb(float red, float green, float blue) {
        return 0xFF000000
                | channelByte(red) << 16
                | channelByte(green) << 8
                | channelByte(blue);
    }

    private static int channelByte(float value) {
        int rounded = Math.round(clamp(value) * 255.0f);
        return Math.max(0, Math.min(255, rounded));
    }

    /** {@code level / (4 - 3 * level)}. */
    static float curve(float level) {
        return level / (4.0f - 3.0f * level);
    }

    /** {@code (2 * level - 1)^2}. */
    static float parabolic(float level) {
        float offset = 2.0f * level - 1.0f;
        return offset * offset;
    }

    /** The shader's {@code notGamma(vec3)}. */
    static float[] notGamma(float[] color) {
        float maxComponent = Math.max(color[0], Math.max(color[1], color[2]));
        if (!(maxComponent > 0.0f)) {
            // The shader would divide by zero here; the degenerate black cell stays black.
            return new float[] {0.0f, 0.0f, 0.0f};
        }
        float inverted = 1.0f - maxComponent;
        float scaled = 1.0f - inverted * inverted * inverted * inverted;
        float factor = scaled / maxComponent;
        return new float[] {color[0] * factor, color[1] * factor, color[2] * factor};
    }

    private static float[] scale(float[] color, float factor) {
        return new float[] {color[0] * factor, color[1] * factor, color[2] * factor};
    }

    private static float[] max(float[] a, float[] b) {
        return new float[] {Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])};
    }

    private static void addScaled(float[] target, float[] color, float factor) {
        target[0] += color[0] * factor;
        target[1] += color[1] * factor;
        target[2] += color[2] * factor;
    }

    /** GLSL {@code mix(a, b, t)} component-wise. */
    private static float[] mix(float[] a, float[] b, float t) {
        return new float[] {
                a[0] + (b[0] - a[0]) * t,
                a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t};
    }

    private static float clamp(float value) {
        if (!(value >= 0.0f)) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }
}
