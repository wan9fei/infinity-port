package net.jhjack.infinity.world;

import java.util.Locale;
import java.util.Set;
import net.jhjack.infinity.worldgen.ReliefParams;

/**
 * The parameters of one {@code /infinity test} dimension.
 *
 * <p>The original command took a single "factor" that was silently clamped to {@code -0.05..0.05}.
 * That made {@code /infinity test overworld 133} and {@code ... 135} both become offset {@code 0.05}
 * and therefore the same dimension key ({@code ..._5000}); the user reasonably read the two numbers
 * as heights. This record replaces the implicit clamp with an explicit parser and adds the deep-noise
 * switches that are being evaluated on test dimensions before they are allowed near random
 * dimensions.
 *
 * <h2>Offset is a density bias, not a height</h2>
 * The terrain surface is the zero crossing of the density field. For the vanilla-style presets the
 * raw offset is amplified by {@value TestDimensions#OFFSET_SCALE} and faded out between y=150 and
 * y=210 ({@link TestDimensions#offsetBias}), so a strong offset changes the surface without filling
 * the 256..320 air region into a solid slab.
 *
 * <pre>
 * smooth                relief 0.5 + sharp 5.0 + jagged 0 + base 0.8 + freq 0.5 + cells 2:4
 * normal   0.00
 * steep   +0.01
 * extreme +0.02
 * </pre>
 *
 * <h2>Modifiers</h2>
 * A comma/space-separated list, each optionally with a value:
 *
 * <pre>
 * caves[=amp[:scale]]   subtract a noise cave mask (flat defaults to 1.0)
 * shelf[=amp]           signed high-altitude bias, or flat floating islands
 * rough[=amp[:scale]]   add 3D density noise to the terrain (default 0.08, effective x4)
 * relief[=0..1]         scale the positive climate relief (1 = vanilla, 0.5 = half height)
 * sharp[=0.25..8]       factor multiplier: larger divides the base-noise contribution (smoother)
 * jagged[=0..2]         jagged-ridge scale (amplified doubles it)
 * base[=0..2]           base_3d_noise amplitude
 * freq[=0.25..2]        base_3d_noise frequency (smaller = broader features)
 * cells[=xz:y]          postProcess interpolation cells (default 4:8; 2:4 = 8x samples)
 * gentle[=amount]       shorthand: relief=1-amount, sharp=1+8*amount, jagged=1-amount, base=0.85, freq=1-0.8*amount, cells=2:4
 * smooth                relief 0.5 + sharp 5.0 + jagged 0 + base 0.8 + freq 0.5 + cells 2:4
 * spiky                 narrow caves + jagged terrain (high-frequency)
 * all                   caves + shelf + rough at defaults
 * plain                 no modifiers (including the flat preset's default caves)
 * </pre>
 *
 * <p>The {@code relief}/{@code sharp}/{@code jagged}/{@code base}/{@code freq} knobs rebuild the
 * overworld-family density graph (see {@link net.jhjack.infinity.worldgen.ReliefTuning}); they are
 * not a bias, so they do not move the sea level or flatten the plains. {@code gentle} is kept as a
 * shorthand for the same rebuild and no longer adds a height bias.
 *
 * <p>The optional {@code scale} is the noise frequency: smaller is smoother/broader, larger is
 * spikier/narrower. {@code caves=1.2:0.08} is a strong, fine-grained cave field;
 * {@code rough=0.06:0.08} is a jagged surface. Every modifier is test-only. Nothing in this record
 * is read by a random {@code dim_<id>}.
 */
public record TestOptions(
        double offset,
        boolean caves,
        double caveAmp,
        double caveScale,
        boolean shelf,
        double shelfAmp,
        boolean rough,
        double roughAmp,
        double roughScale,
        double gentle,
        ReliefParams relief) {

    /** Smallest accepted density bias. */
    public static final double MIN_OFFSET = -0.05D;

    /** Largest accepted density bias. */
    public static final double MAX_OFFSET = 0.05D;

    /**
     * Default carve strength.
     *
     * <p>1.0 is deliberately strong: at the deepest overworld density (about +0.458) the carve can
     * still reach air, while the vanilla-{@code slide}-style floor guard keeps the bottom 24 blocks
     * solid. A value of 0.4 (the first attempt) only shaved a few blocks and was invisible in play.
     */
    public static final double DEFAULT_CAVE_AMP_FLAT = 1.0D;

    /** Same strong default for a vanilla overworld-like router. */
    public static final double DEFAULT_CAVE_AMP_OVERWORLD = 1.0D;

    /** Backwards-compatible alias for the flat default. */
    public static final double DEFAULT_CAVE_AMP = DEFAULT_CAVE_AMP_FLAT;

    /** Default cave noise frequency (鈮?30-block base features). */
    public static final double DEFAULT_CAVE_SCALE = 0.030D;

    /** Default shelf amplitude (density units). */
    public static final double DEFAULT_SHELF_AMP = 0.12D;

    /** Default terrain roughness amplitude; visible but not world-breaking. */
    public static final double DEFAULT_ROUGH_AMP = 0.08D;

    /** Default terrain roughness frequency. */
    public static final double DEFAULT_ROUGH_SCALE = 0.035D;

    /**
     * Default relief removal for {@code gentle}. 0.45 means 55% of the positive climate relief
     * remains and the remaining noise is smoothed (factor x4.6, jaggedness x0.55, base frequency
     * x0.64, 2x4 interpolation). 0 keeps the vanilla field; values closer to 0.95 approach a
     */
    public static final double DEFAULT_GENTLE = 0.45D;

    private static final Set<String> MODIFIER_NAMES = Set.of(
            "caves", "shelf", "rough", "smooth", "spiky", "gentle", "all", "plain",
            "relief", "sharp", "jagged", "base", "freq", "cells", "yscale");

    /** The preset-specific default carve strength. */
    public static double defaultCaveAmp(String preset) {
        return "flat".equals(preset) ? DEFAULT_CAVE_AMP_FLAT : DEFAULT_CAVE_AMP_OVERWORLD;
    }

    /**
     * Parses the command's two optional arguments, including the shorthand where the second argument
     * is itself a modifier ({@code /infinity test flat caves shelf}).
     */
    public static TestOptions parseCommand(String preset, String offsetRaw, String modifiersRaw) {
        String offset = offsetRaw;
        String modifiers = modifiersRaw;
        if (offset != null && !offset.isBlank()) {
            String trimmed = offset.strip();
            int comma = trimmed.indexOf(',');
            if (comma > 0 && isNumeric(trimmed.substring(0, comma))) {
                // "0.02,caves" (only reachable through a quoted/console argument): split it.
                modifiers = trimmed.substring(comma + 1)
                        + (modifiers == null || modifiers.isBlank() ? "" : " " + modifiers);
                offset = trimmed.substring(0, comma);
            } else if (isModifierExpression(trimmed)) {
                modifiers = trimmed
                        + (modifiers == null || modifiers.isBlank() ? "" : " " + modifiers);
                offset = null;
            }
        }
        return parse(preset, offset, modifiers);
    }

    private static boolean isNumeric(String raw) {
        try {
            Double.parseDouble(raw.strip());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Parses the offset argument; an empty argument is the vanilla offset 0. */
    public static double parseOffset(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0.0D;
        }
        String trimmed = raw.strip().toLowerCase(Locale.ROOT);
        switch (trimmed) {
            case "normal", "vanilla" -> {
                return 0.0D;
            }
            case "smooth" -> {
                return -0.01D;
            }
            case "steep" -> {
                return 0.01D;
            }
            case "extreme" -> {
                return 0.02D;
            }
            default -> {
                // Fall through to the numeric parser.
            }
        }
        double value;
        try {
            value = Double.parseDouble(trimmed);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "offset must be a number -0.05..0.05 or normal/smooth/steep/extreme: " + raw);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("offset must be finite: " + raw);
        }
        if (value < MIN_OFFSET || value > MAX_OFFSET) {
            throw new IllegalArgumentException(String.format(Locale.ROOT,
                    "offset %s is outside [%.2f, %.2f]. This is a density bias, not a height;"
                            + " use e.g. 0.01/0.05, or /infinity height to read a column",
                    raw, MIN_OFFSET, MAX_OFFSET));
        }
        return value;
    }

    /** True when {@code raw} starts with a modifier name (e.g. {@code caves} or {@code shelf=0.1}). */
    public static boolean isModifierExpression(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String first = raw.strip().toLowerCase(Locale.ROOT);
        for (int i = 0; i < first.length(); i++) {
            char c = first.charAt(i);
            if (c == '=' || c == ',' || c == ';' || Character.isWhitespace(c)) {
                first = first.substring(0, i);
                break;
            }
        }
        return MODIFIER_NAMES.contains(first);
    }

    /**
     * Parses a complete test-dimension request.
     *
     * @param preset       one of the {@link TestDimensions#PRESETS}
     * @param offsetRaw    offset argument (may be {@code null})
     * @param modifiersRaw comma/space-separated modifier list (may be {@code null})
     */
    public static TestOptions parse(String preset, String offsetRaw, String modifiersRaw) {
        double offset = parseOffset(offsetRaw);
        boolean flat = "flat".equals(preset);
        boolean caves = flat;
        double caveAmp = flat ? defaultCaveAmp(preset) : 0.0D;
        double caveScale = DEFAULT_CAVE_SCALE;
        boolean shelf = false;
        double shelfAmp = 0.0D;
        boolean rough = false;
        double roughAmp = 0.0D;
        double roughScale = DEFAULT_ROUGH_SCALE;
        double gentle = 0.0D;
        ReliefParams relief = ReliefParams.NONE;

        if (modifiersRaw != null && !modifiersRaw.isBlank()) {
            String[] tokens = modifiersRaw.strip().toLowerCase(Locale.ROOT).split("[,;\\s]+");
            boolean sawPlain = false;
            for (String token : tokens) {
                if (token.isBlank()) {
                    continue;
                }
                String name = token;
                String valueText = null;
                int equals = token.indexOf('=');
                if (equals >= 0) {
                    name = token.substring(0, equals);
                    valueText = token.substring(equals + 1);
                }
                switch (name) {
                    case "plain" -> {
                        if (tokens.length > 1) {
                            throw new IllegalArgumentException(
                                    "plain cannot be combined with other modifiers: " + modifiersRaw);
                        }
                        sawPlain = true;
                        caves = false;
                        caveAmp = 0.0D;
                        shelf = false;
                        shelfAmp = 0.0D;
                        rough = false;
                        roughAmp = 0.0D;
                        gentle = 0.0D;
                        relief = ReliefParams.NONE;
                    }
                    case "all" -> {
                        caves = true;
                        caveAmp = defaultCaveAmp(preset);
                        caveScale = DEFAULT_CAVE_SCALE;
                        shelf = true;
                        shelfAmp = DEFAULT_SHELF_AMP;
                        rough = true;
                        roughAmp = DEFAULT_ROUGH_AMP;
                        roughScale = DEFAULT_ROUGH_SCALE;
                    }
                    case "caves" -> {
                        caves = true;
                        if (valueText == null) {
                            caveAmp = defaultCaveAmp(preset);
                            caveScale = DEFAULT_CAVE_SCALE;
                        } else {
                            String[] parts = valueText.split(":", 2);
                            caveAmp = parseValue("caves", parts[0], 0.0D, 2.0D);
                            caveScale = parts.length > 1
                                    ? parseValue("caves scale", parts[1], 0.002D, 0.200D)
                                    : DEFAULT_CAVE_SCALE;
                        }
                        if (caveAmp == 0.0D) {
                            caves = false;
                        }
                    }
                    case "shelf" -> {
                        shelf = true;
                        shelfAmp = valueText == null
                                ? DEFAULT_SHELF_AMP
                                : parseValue("shelf", valueText, 0.0D, 0.20D);
                        if (shelfAmp == 0.0D) {
                            shelf = false;
                        }
                    }
                    case "rough" -> {
                        rough = true;
                        if (valueText == null) {
                            roughAmp = DEFAULT_ROUGH_AMP;
                            roughScale = DEFAULT_ROUGH_SCALE;
                        } else {
                            String[] parts = valueText.split(":", 2);
                            roughAmp = parseValue("rough", parts[0], 0.0D, 0.20D);
                            roughScale = parts.length > 1
                                    ? parseValue("rough scale", parts[1], 0.002D, 0.300D)
                                    : DEFAULT_ROUGH_SCALE;
                        }
                        if (roughAmp == 0.0D) {
                            rough = false;
                        }
                    }
                    case "gentle" -> {
                        gentle = valueText == null
                                ? DEFAULT_GENTLE
                                : parseValue("gentle", valueText, 0.0D, 0.950D);
                        relief = ReliefParams.fromGentle(gentle);
                    }
                    case "relief" -> {
                        float value = valueText == null
                                ? 0.55F
                                : (float) parseValue("relief", valueText,
                                        ReliefParams.MIN_RELIEF, ReliefParams.MAX_RELIEF);
                        relief = withRelief(relief, value);
                    }
                    case "sharp" -> {
                        float value = valueText == null
                                ? 2.0F
                                : (float) parseValue("sharp", valueText,
                                        ReliefParams.MIN_SHARPNESS, ReliefParams.MAX_SHARPNESS);
                        relief = withSharpness(relief, value);
                    }
                    case "jagged" -> {
                        float value = valueText == null
                                ? 0.5F
                                : (float) parseValue("jagged", valueText, 0.0D, 2.0D);
                        relief = withJaggedness(relief, value);
                    }
                    case "base" -> {
                        float value = valueText == null
                                ? 0.85F
                                : (float) parseValue("base", valueText, 0.0D, 2.0D);
                        relief = withBaseScale(relief, value);
                    }
                    case "freq" -> {
                        float value = valueText == null
                                ? 0.75F
                                : (float) parseValue("freq", valueText, 0.25D, 2.0D);
                        relief = withBaseFreq(relief, value);
                    }
                    case "cells" -> {
                        if (valueText == null) {
                            relief = withCells(relief, 2, 4);
                        } else {
                            String[] parts = valueText.split(":", 2);
                            int xz = parseInt("cells xz", parts[0], 1, 8);
                            int y = parts.length > 1
                                    ? parseInt("cells y", parts[1], 1, 8)
                                    : 4;
                            relief = withCells(relief, xz, y);
                        }
                    }
                    case "yscale" -> {
                        float value = valueText == null
                                ? 2.0F
                                : (float) parseValue("yscale", valueText, 0.1D, 4.0D);
                        relief = withYScale(relief, value);
                    }
                    case "smooth" -> {
                        // Vanilla caves stay; the terrain itself is lowered and broadened.
                        relief = ReliefParams.SMOOTH;
                        caves = false;
                        caveAmp = 0.0D;
                        rough = false;
                        roughAmp = 0.0D;
                        gentle = 0.0D;
                    }
                    case "spiky" -> {
                        // Narrow, intersecting tunnels and jagged surface.
                        caves = true;
                        caveAmp = defaultCaveAmp(preset);
                        caveScale = 0.100D;
                        rough = true;
                        roughAmp = 0.05D;
                        roughScale = 0.120D;
                        gentle = 0.0D;
                        relief = ReliefParams.SPIKY;
                    }
                    default -> throw new IllegalArgumentException("unknown test modifier '"
                            + token + "'; use caves, shelf, rough, smooth, spiky, gentle,"
                            + " relief, sharp, jagged, base, freq, all or plain");
                }
            }
            if (sawPlain && (caves || shelf || rough || !relief.isIdentity())) {
                throw new IllegalArgumentException("plain cannot be combined with other modifiers");
            }
        }

        // A void dimension has no terrain to carve or perturb; rejecting it is clearer than silently
        // ignoring the flags and producing a dimension the user did not ask for.
        if ("void".equals(preset) && (caves || shelf || rough || !relief.isIdentity())) {
            throw new IllegalArgumentException("void has no terrain; caves/shelf/rough/relief are"
                    + " not applicable");
        }
        if ("void".equals(preset) && offset != 0.0D) {
            throw new IllegalArgumentException("void has no terrain; its offset is always 0");
        }
        return new TestOptions(offset, caves, caveAmp, caveScale, shelf, shelfAmp,
                rough, roughAmp, roughScale, gentle, relief);
    }

    private static ReliefParams withRelief(ReliefParams current, float relief) {
        return new ReliefParams(relief, current.sharpness(), current.jaggedness(),
                current.baseScale(), current.baseFreq(), current.caves(),
                current.cellXZ(), current.cellY(), current.yScale());
    }

    private static ReliefParams withSharpness(ReliefParams current, float sharpness) {
        return new ReliefParams(current.relief(), sharpness, current.jaggedness(),
                current.baseScale(), current.baseFreq(), current.caves(),
                current.cellXZ(), current.cellY(), current.yScale());
    }

    private static ReliefParams withJaggedness(ReliefParams current, float jaggedness) {
        return new ReliefParams(current.relief(), current.sharpness(), jaggedness,
                current.baseScale(), current.baseFreq(), current.caves(),
                current.cellXZ(), current.cellY(), current.yScale());
    }

    private static ReliefParams withBaseScale(ReliefParams current, float baseScale) {
        return new ReliefParams(current.relief(), current.sharpness(), current.jaggedness(),
                baseScale, current.baseFreq(), current.caves(),
                current.cellXZ(), current.cellY(), current.yScale());
    }

    private static ReliefParams withBaseFreq(ReliefParams current, float baseFreq) {
        return new ReliefParams(current.relief(), current.sharpness(), current.jaggedness(),
                current.baseScale(), baseFreq, current.caves(), current.cellXZ(), current.cellY(),
                current.yScale());
    }

    private static ReliefParams withCells(ReliefParams current, int cellXZ, int cellY) {
        return new ReliefParams(current.relief(), current.sharpness(), current.jaggedness(),
                current.baseScale(), current.baseFreq(), current.caves(), cellXZ, cellY,
                current.yScale());
    }

    private static ReliefParams withYScale(ReliefParams current, float yScale) {
        return new ReliefParams(current.relief(), current.sharpness(), current.jaggedness(),
                current.baseScale(), current.baseFreq(), current.caves(), current.cellXZ(),
                current.cellY(), yScale);
    }

    private static int parseInt(String name, String raw, int min, int max) {
        int value;
        try {
            value = Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer: " + raw);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]: "
                    + raw);
        }
        return value;
    }

    private static double parseValue(String name, String raw, double min, double max) {
        double value;
        try {
            value = Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " value must be a number: " + raw);
        }
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(String.format(Locale.ROOT,
                    "%s value must be in [%.2f, %.2f]: %s", name, min, max, raw));
        }
        return value;
    }

    /** True when no deep-noise modifier is active. */
    public boolean isPlain() {
        return !caves && !shelf && !rough && gentle <= 0.0D && relief.isIdentity();
    }

    /** Key fragment: {@code _c100_s120_r40}, empty for a plain dimension. */
    public String tag() {
        StringBuilder tag = new StringBuilder();
        if (caves) {
            tag.append("_c").append(Math.max(1, Math.round(caveAmp * 100.0D)));
            if (Math.abs(caveScale - DEFAULT_CAVE_SCALE) > 1.0e-9) {
                tag.append("x").append(Math.max(1, Math.round(caveScale * 1000.0D)));
            }
        }
        if (shelf) {
            tag.append("_s").append(Math.max(1, Math.round(shelfAmp * 1000.0D)));
        }
        if (rough) {
            tag.append("_r").append(Math.max(1, Math.round(roughAmp * 1000.0D)));
            if (Math.abs(roughScale - DEFAULT_ROUGH_SCALE) > 1.0e-9) {
                tag.append("x").append(Math.max(1, Math.round(roughScale * 1000.0D)));
            }
        }
        if (gentle > 0.0D) {
            tag.append("_g").append(Math.max(1, Math.round(gentle * 1000.0D)));
        }
        tag.append(relief.tag());
        return tag.toString();
    }

    /** Offset key fragment: {@code 5000} for +0.05, {@code -500} for -0.005. */
    public String offsetTag() {
        return Integer.toString((int) Math.round(offset * 100_000.0D));
    }

    /** Player-facing description used by commands and logs. */
    public String describe() {
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "offset=%+.5f", offset));
        if (caves) {
            text.append(String.format(Locale.ROOT, " caves=%.2f", caveAmp));
            if (Math.abs(caveScale - DEFAULT_CAVE_SCALE) > 1.0e-9) {
                text.append(String.format(Locale.ROOT, " caveScale=%.3f", caveScale));
            }
        }
        if (shelf) {
            text.append(String.format(Locale.ROOT, " shelf=%.3f", shelfAmp));
        }
        if (rough) {
            text.append(String.format(Locale.ROOT, " rough=%.3f", roughAmp));
            if (Math.abs(roughScale - DEFAULT_ROUGH_SCALE) > 1.0e-9) {
                text.append(String.format(Locale.ROOT, " roughScale=%.3f", roughScale));
            }
        }
        if (gentle > 0.0D) {
            text.append(String.format(Locale.ROOT, " gentle=%.3f", gentle));
        }
        if (!relief.isIdentity() || !relief.caves()) {
            text.append(" ").append(relief.describe());
        }
        if (isPlain()) {
            text.append(" plain");
        }
        return text.toString();
    }
}
