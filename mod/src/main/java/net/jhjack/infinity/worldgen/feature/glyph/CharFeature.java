package net.jhjack.infinity.worldgen.feature.glyph;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.feature.DecorationTargetTest;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * 20w14inf's {@code CharFeature} ({@code minecraft:char}, feature index 74): paints one 8×8 bitmap
 * glyph out of single blocks.
 *
 * <p>Original body ({@code reference/.../feature/CharFeature.java:29-61}):
 *
 * <pre>
 * Direction right = config.orientation.rotate(EAST);
 * Direction down  = config.orientation.rotate(DOWN);
 * byte[] glyph    = config.getBytes();            // from /chars.bin
 * for (int row = 0; row &lt; 8; row++) {
 *     pos = origin.move(down, row);
 *     byte bits = glyph[row];
 *     for (int bit = 128; bit != 0; bit &gt;&gt;= 1) {   // MSB = leftmost column
 *         if ((bits &amp; bit) != 0) setBlock(pos);
 *         pos = pos.move(right);
 *     }
 * }
 * </pre>
 *
 * <p>The 8×8 bitmap is stored in {@code /chars.bin} (8640 bytes, {@code [char:2B BE][bits:8B]}); the
 * port copies it to {@code data/infinity/char/chars.bin}. The original {@code OctahedralGroup} (48
 * rotations) is reduced to the 8 orientations that matter visually: four standing planes and four
 * lying flat on the ground, each with the two mirror directions.
 *
 * <p>Unbound glyphs (including nested selectors) keep the original anchor semantics. A top-level
 * glyph bound by {@link #forBiome(int)} owns its placement, with upright letters resting on
 * terrain and horizontal letters suspended above it. Old serialized entries remain unbound.
 */
public record CharFeature(ShapeMaterial material, char glyph, int orientation, int biomeId) implements Feature {

    /** Orientation count: 4 standing (X-Y / Z-Y) + 4 flat (X-Z), two mirror directions each. */
    public static final int ORIENTATIONS = 8;

    public static final MapCodec<CharFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    ShapeMaterial.CODEC.fieldOf("material").forGetter(CharFeature::material),
                    Codec.INT.fieldOf("glyph").forGetter(feature -> (int) feature.glyph()),
                    Codec.INT.fieldOf("orientation").forGetter(CharFeature::orientation),
                    Codec.INT.optionalFieldOf("biome_id", -1).forGetter(CharFeature::biomeId)
            ).apply(instance, (state, glyph, orientation, biomeId) ->
                    new CharFeature(state, (char) (int) glyph, orientation, biomeId)));

    /** Glyph bitmaps in file order; {@code LinkedHashMap} keeps the random pick deterministic. */
    private static final Map<Character, byte[]> GLYPHS = loadGlyphs();
    private static final List<Character> GLYPH_KEYS = List.copyOf(GLYPHS.keySet());
    /** Fallback bitmap: the replacement character, as in the original. */
    private static final byte[] REPLACEMENT = GLYPHS.getOrDefault('\uFFFD', new byte[8]);
    private static final List<Character> VISIBLE = GLYPH_KEYS.stream()
            .filter(c -> GlyphField.legible(bitmap(c))).toList();
    private static final String FAMILIAR = "0123456789ΣΔΘΦΨΩαβγλπ∞#%&@+×♥8β";

    public CharFeature(ShapeMaterial material, char glyph, int orientation) {
        this(material, glyph, orientation, -1);
    }

    /** Bias one third of the draws towards familiar silhouettes, retaining the full legible font. */
    public static CharFeature scenic(ShapeMaterial material, RandomSource random) {
        // Draw one code point and one orientation, just as for the original decorator stream.
        int n = Math.max(1, VISIBLE.size());
        int roll = random.nextInt(3 * FAMILIAR.length() * n);
        char glyph = roll < FAMILIAR.length() * n ? FAMILIAR.charAt(roll / n)
                : VISIBLE.isEmpty() ? '\uFFFD' : VISIBLE.get(roll % n);
        return new CharFeature(material, glyph, random.nextInt(ORIENTATIONS));
    }

    /** Bind only the final, top-level occurrence. Selector children retain their own decorators. */
    public CharFeature forBiome(int id) {
        return new CharFeature(material, glyph, orientation, id);
    }

    /** 1 = sparse, 2 = one per chunk, 3 = dense (up to four). Fixed for a biome's field. */
    public int density() {
        return GlyphField.density(biomeId, glyph);
    }

    public CharFeature {
        if (material == null) {
            throw new IllegalArgumentException("char material must not be null");
        }
        if (orientation < 0 || orientation >= ORIENTATIONS) {
            throw new IllegalArgumentException("char orientation must be 0.." + (ORIENTATIONS - 1));
        }
    }

    @Override
    public MapCodec<CharFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random,
                         BlockPos origin) {
        if (biomeId >= 0) return GlyphField.place(this, level, random, origin);
        placeGlyph(level, origin, bitmap(glyph), orientation, material, random);
        return true;
    }

    /** One random glyph code point (deterministic for the given {@code random}). */
    public static char randomGlyph(RandomSource random) {
        if (GLYPH_KEYS.isEmpty()) {
            return '\uFFFD';
        }
        return GLYPH_KEYS.get(random.nextInt(GLYPH_KEYS.size()));
    }

    /** The bitmap of a code point, or the replacement glyph when absent. */
    public static byte[] bitmap(char glyph) {
        byte[] bytes = GLYPHS.get(glyph);
        return bytes == null ? REPLACEMENT : bytes;
    }

    /** Number of glyphs loaded (diagnostics / tests). */
    public static int glyphCount() {
        return GLYPHS.size();
    }

    /**
     * The pure placement body: 8 rows (down from the anchor) × 8 columns (right), MSB first.
     *
     * @param orientation 0..7, see {@link #direction(int)}
     */
    public static void placeGlyph(WorldGenLevel level, BlockPos origin, byte[] glyph, int orientation,
                                  ShapeMaterial material, RandomSource random) {
        placeGlyph(level, origin, origin, glyph, orientation, material, random);
    }

    /**
     * The same placement with the <b>write-zone anchor</b> given explicitly.
     *
     * <p>{@code anchor} is the position the feature was placed at (the chunk being generated); every
     * write must fall inside that chunk's 3x3 zone. {@link WatermarkFeature} needs this: its glyphs
     * are offset by up to 63 blocks, so anchoring on each glyph's own position would let a far glyph
     * write outside the region and log {@code Detected setBlock in a far chunk}.
     */
    public static void placeGlyph(WorldGenLevel level, BlockPos anchor, BlockPos origin, byte[] glyph,
                                  int orientation, ShapeMaterial material, RandomSource random) {
        if (glyph == null || glyph.length < 8) {
            return;
        }
        int[] right = direction(orientation, true);
        int[] down = direction(orientation, false);
        // M17: a glyph is only 64 blocks, but a model-heavy glyph repeated by its decorator is still
        // hundreds of visible models; map it to an opaque full block in random dimensions only.
        boolean optimize = RandomDimensions.isRandomDimension(level);
        for (int row = 0; row < 8; row++) {
            byte bits = glyph[row];
            if (bits == 0) {
                continue;
            }
            int rowX = origin.getX() + down[0] * row;
            int rowY = origin.getY() + down[1] * row;
            int rowZ = origin.getZ() + down[2] * row;
            for (int col = 0; col < 8; col++) {
                if ((bits & (128 >> col)) == 0) {
                    continue;
                }
                int x = rowX + right[0] * col;
                int y = rowY + right[1] * col;
                int z = rowZ + right[2] * col;
                if (y < level.getMinY() || y >= level.getMinY() + level.getHeight()) {
                    continue;
                }
                if (!withinWriteZone(anchor, x, z)) {
                    // M36.6: a glyph may only write the 3x3 chunk write zone around the chunk it
                    // was placed in. A long watermark (up to 72 blocks) used to run past it, and
                    // every such write made the WorldGenRegion log "Detected setBlock in a far
                    // chunk" (118k lines in one session) while dropping the block anyway.
                    continue;
                }
                BlockPos pos = new BlockPos(x, y, z);
                net.minecraft.world.level.block.state.BlockState state = material.stateAt(random, pos);
                if (optimize) {
                    // Consume the normal material draw before skipping a protected position.
                    if (!DecorationTargetTest.canReplace(level.getBlockState(pos))) continue;
                    state = ShapeMaterial.shapeOptimizeFallback(material, state);
                }
                level.setBlock(pos, state, 3);
            }
        }
    }

    /**
     * Whether {@code (x, z)} is inside the 3x3 <b>write zone</b> of the chunk that holds {@code origin}.
     *
     * <p>{@code WorldGenRegion} only lets the features step write the chunks around the one being
     * generated; anything further away is rejected <i>and logged</i> by
     * {@code WorldGenRegion#ensureCanWrite}. Checking the chunk deltas first keeps the rejection
     * silent and cheap, which matters because {@link WatermarkFeature} can span up to 72 blocks.
     *
     * <p>Pure, so the bound is unit-tested without a level.
     */
    public static boolean withinWriteZone(BlockPos origin, int x, int z) {
        int dx = (x >> 4) - (origin.getX() >> 4);
        int dz = (z >> 4) - (origin.getZ() >> 4);
        return dx >= -1 && dx <= 1 && dz >= -1 && dz <= 1;
    }

    /**
     * The {@code (dx,dy,dz)} of the glyph's "right" (column) or "down" (row) axis.
     *
     * <p>Orientations 0-3 stand the glyph upright (rows go down, columns go along ±X or ±Z);
     * 4-7 lay it flat on the ground (rows and columns both horizontal).
     */
    public static int[] direction(int orientation, boolean right) {
        return switch (orientation) {
            case 0 -> right ? new int[] {1, 0, 0} : new int[] {0, -1, 0};
            case 1 -> right ? new int[] {-1, 0, 0} : new int[] {0, -1, 0};
            case 2 -> right ? new int[] {0, 0, 1} : new int[] {0, -1, 0};
            case 3 -> right ? new int[] {0, 0, -1} : new int[] {0, -1, 0};
            case 4 -> right ? new int[] {1, 0, 0} : new int[] {0, 0, 1};
            case 5 -> right ? new int[] {1, 0, 0} : new int[] {0, 0, -1};
            case 6 -> right ? new int[] {0, 0, 1} : new int[] {1, 0, 0};
            case 7 -> right ? new int[] {0, 0, 1} : new int[] {-1, 0, 0};
            default -> right ? new int[] {1, 0, 0} : new int[] {0, -1, 0};
        };
    }

    private static Map<Character, byte[]> loadGlyphs() {
        Map<Character, byte[]> glyphs = new LinkedHashMap<>(1024);
        try (InputStream in = CharFeature.class.getResourceAsStream("/data/infinity/char/chars.bin")) {
            if (in == null) {
                InfinityMod.LOGGER.warn("[char] /data/infinity/char/chars.bin is missing; glyphs fall "
                        + "back to the replacement character");
                return Map.of();
            }
            DataInputStream data = new DataInputStream(in);
            while (true) {
                char code;
                byte[] bytes = new byte[8];
                try {
                    code = data.readChar();
                } catch (java.io.EOFException end) {
                    break;
                }
                data.readFully(bytes);
                glyphs.put(code, bytes);
            }
        } catch (IOException e) {
            InfinityMod.LOGGER.warn("[char] could not read chars.bin: {}", e.toString());
            return Map.of();
        }
        InfinityMod.LOGGER.info("[char] loaded {} glyph bitmap(s)", glyphs.size());
        // Map.copyOf randomizes iteration order between JVM launches.
        return Collections.unmodifiableMap(glyphs);
    }

    /** All loaded code points, in file order (tests / diagnostics). */
    public static List<Character> glyphKeys() {
        return new ArrayList<>(GLYPH_KEYS);
    }
}
