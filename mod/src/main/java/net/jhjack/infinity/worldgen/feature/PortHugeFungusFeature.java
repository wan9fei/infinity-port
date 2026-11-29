package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A port of 26.3's {@code huge_fungus} whose only ground requirement is a <b>solid</b> block below.
 *
 * <h2>Why a port is needed</h2>
 * 26.3's {@link net.minecraft.world.level.levelgen.feature.HugeFungusFeature} requires the block
 * below its position to be <b>exactly</b> its configured {@code valid_base_state}
 * ({@code crimson_nylium} / {@code warped_nylium}). The port's 20w14 palette entry drew all four
 * states (valid base, stem, hat, decor) at random out of the 1.16 {@code SAFE_BLOCKS} pool, so on a
 * random dimension the block under the position was almost never the configured base — the palette
 * entry therefore drew a huge fungus that could not grow, which is why players never saw nether trees
 * in random dimensions.
 *
 * <p>This feature keeps the vanilla <i>shape</i> (a 4–13 block stem, a blobby hat, a few hanging
 * decor blocks, only ever replacing air) but accepts <b>any occluding block</b> under the position,
 * exactly what the 20w14 random block palette makes possible. It is the same deviation
 * {@link net.jhjack.infinity.worldgen.feature.end.RandomEndIslandFeature} takes for the end island:
 * the original survives random materials, the 26.3 class does not.
 *
 * <h2>Where the states come from</h2>
 * {@code MiscGroup} passes the three random states drawn from the draw context
 * ({@link net.jhjack.infinity.worldgen.random.DrawContext#safeState()}): stem, hat and decor. The
 * fourth random value of the palette draw becomes {@link #warped}: the 20w14 palette has a single
 * huge-fungus index for both nether species, so the boolean picks the crimson-like (flat, wide) or
 * warped-like (taller, domed) silhouette.
 *
 * <h2>Shape</h2>
 * The geometry lives in {@link #layout(int, int, boolean)}, a pure function, so the ranges can be
 * unit tested without a level:
 *
 * <pre>
 * stem  : dy = 0 .. height-1 at (0, dy, 0)                       height 4..13
 * cap   : disk radius r        at dy = height                    r 2..4
 *         disk radius r-1      at dy = height+1
 *         disk radius r-2      at dy = height+2                 (warped only)
 * decor : every third rim cell of the brim, one block below it  (both variants)
 *         one block on top of the warped dome                    (warped only)
 * </pre>
 *
 * The largest horizontal offset is the cap radius (≤ 4) and the largest vertical offset is
 * {@code height + 3} (≤ 16), so a tree can never reach more than one chunk away from the feature
 * position — well inside the one-ring {@code WorldGenRegion} the generation code may write to. The
 * feature never writes outside the build height and never replaces a non-air block.
 */
public record PortHugeFungusFeature(BlockState stemState, BlockState hatState, BlockState decorState,
                                   boolean warped) implements Feature {

    /** Shortest stem 26.3's huge fungus generates ({@code Mth.nextInt(4, 13)}). */
    public static final int MIN_STEM_HEIGHT = 4;

    /** Tallest stem 26.3's huge fungus generates ({@code Mth.nextInt(4, 13)}). */
    public static final int MAX_STEM_HEIGHT = 13;

    /** Smallest cap radius this port generates. */
    public static final int MIN_CAP_RADIUS = 2;

    /** Largest cap radius this port generates; also the largest horizontal offset of any block. */
    public static final int MAX_CAP_RADIUS = 4;

    /** Every {@code DECOR_EVERY}-th cell of the brim ring hangs a decor block. */
    private static final int DECOR_EVERY = 3;

    /**
     * Extra dy of the tallest possible cell above the feature position: the warped variant's decor
     * block sits one above its third hat layer.
     */
    public static final int MAX_TOP_OFFSET = 3;

    public static final MapCodec<PortHugeFungusFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BlockState.CODEC.fieldOf("stem_state").forGetter(PortHugeFungusFeature::stemState),
                    BlockState.CODEC.fieldOf("hat_state").forGetter(PortHugeFungusFeature::hatState),
                    BlockState.CODEC.fieldOf("decor_state").forGetter(PortHugeFungusFeature::decorState),
                    Codec.BOOL.fieldOf("warped").forGetter(PortHugeFungusFeature::warped)
            ).apply(instance, PortHugeFungusFeature::new));

    public PortHugeFungusFeature {
        if (stemState == null || hatState == null || decorState == null) {
            throw new IllegalArgumentException("huge fungus needs three non-null block states");
        }
    }

    @Override
    public MapCodec<PortHugeFungusFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random,
                         BlockPos pos) {
        // The fix vs 26.3: any occluding block is a valid floor, not one exact nylium state.
        if (!level.getBlockState(pos.below()).canOcclude()) {
            return false;
        }
        // A fungus starts in free space; the stem then grows into the air above it.
        if (!level.getBlockState(pos).isAir()) {
            return false;
        }
        int stemHeight = stemHeight(random);
        int capRadius = capRadius(random);
        List<Cell> cells = layout(stemHeight, capRadius, warped);
        int topY = pos.getY() + stemHeight + MAX_TOP_OFFSET;
        if (topY > level.getMaxY()) {
            return false;
        }
        int placed = 0;
        for (Cell cell : cells) {
            BlockPos target = pos.offset(cell.dx(), cell.dy(), cell.dz());
            if (!level.getBlockState(target).isAir()) {
                continue;
            }
            setBlock(level, target, stateOf(cell.kind()));
            placed++;
        }
        return placed > 0;
    }

    /** The state a cell of the layout places. */
    public BlockState stateOf(Kind kind) {
        return switch (kind) {
            case STEM -> stemState;
            case HAT -> hatState;
            case DECOR -> decorState;
        };
    }

    /** {@code Mth.nextInt(random, 4, 13)} — the vanilla huge-fungus stem height. */
    public static int stemHeight(RandomSource random) {
        return Mth.nextInt(random, MIN_STEM_HEIGHT, MAX_STEM_HEIGHT);
    }

    /** A cap radius in {@code [2, 4]}. */
    public static int capRadius(RandomSource random) {
        return MIN_CAP_RADIUS + random.nextInt(MAX_CAP_RADIUS - MIN_CAP_RADIUS + 1);
    }

    // ---------------------------------------------------------------------------------------
    // Pure shape math
    // ---------------------------------------------------------------------------------------

    /** What a cell of {@link #layout} places. */
    public enum Kind {
        /** The 1×1 trunk. */
        STEM,
        /** The cap disks. */
        HAT,
        /** The hanging/crest decoration blocks. */
        DECOR
    }

    /** One block of the tree, relative to the feature position. */
    public record Cell(int dx, int dy, int dz, Kind kind) {

        /** Whether this cell is inside the horizontal square of {@code radius}. */
        public boolean withinRadius(int radius) {
            return Math.abs(dx) <= radius && Math.abs(dz) <= radius;
        }
    }

    /** Deduplication key while the layout is assembled; order is kept by the caller. */
    private record Pos(int dx, int dy, int dz) {}

    /**
     * The full block layout of one huge fungus, relative to the feature position.
     *
     * <p>Pure: same arguments, same list, no RNG. The stem occupies
     * {@code (0, 0..stemHeight-1, 0)}; the first cap layer starts at {@code stemHeight}. Every cell
     * is within {@code capRadius} horizontally, and the decor pass never overwrites a stem or cap
     * cell.
     *
     * @param stemHeight stem height, see {@link #MIN_STEM_HEIGHT}/{@link #MAX_STEM_HEIGHT}
     * @param capRadius  cap radius, see {@link #MIN_CAP_RADIUS}/{@link #MAX_CAP_RADIUS}
     * @param warped     {@code true} for the taller warped-like dome, {@code false} for the
     *                   crimson-like flat hat
     */
    public static List<Cell> layout(int stemHeight, int capRadius, boolean warped) {
        if (stemHeight < MIN_STEM_HEIGHT || stemHeight > MAX_STEM_HEIGHT) {
            throw new IllegalArgumentException("stem height out of range: " + stemHeight);
        }
        if (capRadius < MIN_CAP_RADIUS || capRadius > MAX_CAP_RADIUS) {
            throw new IllegalArgumentException("cap radius out of range: " + capRadius);
        }
        List<Cell> cells = new ArrayList<>();
        Set<Pos> occupied = new HashSet<>();

        // Trunk.
        for (int dy = 0; dy < stemHeight; dy++) {
            add(cells, occupied, 0, dy, 0, Kind.STEM);
        }

        // Cap: the vanilla two-layer hat; the warped silhouette gets a third, smaller layer.
        int capY = stemHeight;
        addDisk(cells, occupied, capY, capRadius, Kind.HAT);
        addDisk(cells, occupied, capY + 1, Math.max(1, capRadius - 1), Kind.HAT);
        if (warped) {
            addDisk(cells, occupied, capY + 2, Math.max(1, capRadius - 2), Kind.HAT);
        }

        // Shroomlight-like decor: a sparse fringe hanging under the brim of the hat. Every third rim
        // cell is used (deterministic, so the shape stays a pure function and cannot end up empty for
        // a radius whose ring coordinates happen to miss a modulo class).
        int brimY = capY - 1;
        int rim = 0;
        for (int dx = -capRadius; dx <= capRadius; dx++) {
            for (int dz = -capRadius; dz <= capRadius; dz++) {
                int distanceSq = dx * dx + dz * dz;
                if (distanceSq > (capRadius - 1) * (capRadius - 1)
                        && distanceSq <= capRadius * capRadius
                        && rim++ % DECOR_EVERY == 0) {
                    add(cells, occupied, dx, brimY, dz, Kind.DECOR);
                }
            }
        }
        if (warped) {
            // One crest block on top of the domed cap.
            add(cells, occupied, 0, capY + 3, 0, Kind.DECOR);
        }
        return List.copyOf(cells);
    }

    /** Adds a filled circle of hat blocks at {@code dy}. */
    private static void addDisk(List<Cell> cells, Set<Pos> occupied, int dy, int radius, Kind kind) {
        int radiusSq = radius * radius;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= radiusSq) {
                    add(cells, occupied, dx, dy, dz, kind);
                }
            }
        }
    }

    /** Adds one cell unless that offset is already part of the tree (stem wins over decor). */
    private static void add(List<Cell> cells, Set<Pos> occupied, int dx, int dy, int dz, Kind kind) {
        if (occupied.add(new Pos(dx, dy, dz))) {
            cells.add(new Cell(dx, dy, dz, kind));
        }
    }
}
