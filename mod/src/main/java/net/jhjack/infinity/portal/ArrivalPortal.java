package net.jhjack.infinity.portal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.worldgen.ArrivalHeight;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * 20w14's <b>arrival position</b> for a random dimension: the place a nether portal would be built,
 * found by a <b>read-only</b> search.
 *
 * <h2>Why this class exists</h2>
 *
 * <p>20w14 never "spawns" a player in a generated dimension. Entering one runs 1.16's
 * {@code ServerPlayer#changeDimension(DimensionType)} (reference source
 * {@code net/minecraft/server/level/ServerPlayer.java} lines 673-676):
 * <pre>
 * } else if (!serverlevel1.getPortalForcer().findAndMoveToPortal(this, f2)) {
 *    serverlevel1.getPortalForcer().createPortal(this);      // &lt;- build a portal in the target
 *    serverlevel1.getPortalForcer().findAndMoveToPortal(this, f2);
 * }
 * </pre>
 * The {@code /8} and {@code *8} coordinate factors only apply to the overworld &lt;-&gt; nether pair
 * (reference {@code Entity#changeDimension} lines 2095-2113), so for an {@code _generated} dimension
 * the x/z/y are carried over unchanged and the portal is built <b>at the corresponding position</b>.
 * That portal is also the way back: {@code Entity#handleNetherPortal} (reference lines 1721-1731)
 * sends a portal inside an {@code _generated} namespace back to the overworld.
 *
 * <p>The port used to arrive at {@link SpawnFinder}'s "safe point", which is a <i>search</i> result:
 * on a random dimension it regularly landed on a tree canopy or a decorative feature, and on a
 * dimension without any usable column it fell back to a 3×3 stone platform (measured: y=1 and y=-54
 * in the saved test worlds).
 *
 * <h2>Read-only: this class never places a block</h2>
 *
 * <p>Only a <b>real portal trip</b> builds a portal ({@link ReturnPortal#arrive}, which uses 26.3's
 * {@code PortalForcer#createPortal} exactly like 1.16). Every command and non-portal path
 * ({@code /infinity goto|warp}, a gameplay relay hop, the respawn point) must not leave blocks
 * behind, so this class answers one question only: <i>where would the arrival portal be?</i>
 *
 * <h2>Search order</h2>
 *
 * <ol>
 *   <li>load the anchor chunk, so heightmaps/POI data are readable;</li>
 *   <li><b>reuse</b> a Funky Portal ({@link PortalIndex}, the port's stand-in for 20w14's
 *       {@code PoiType.NETHER_PORTAL} registration of {@code neither_portal});</li>
 *   <li><b>reuse</b> a vanilla portal ({@code findClosestPortalPosition(anchor, false, border)} — 128
 *       blocks, exactly 1.16's {@code findPortal} radius); the feet position is one block in front of
 *       the frame ({@link #standInFront});</li>
 *   <li><b>search-frame</b>: the frame-level spot — vanilla's {@code canHostFrame} (4 wide × 5 high:
 *       one solid row below, replaceable inside) for offset {@code 0} (offset {@code ±1} makes the
 *       candidate "full" instead of "partial"), nearest to the anchor wins;</li>
 *   <li><b>search-interior</b>: the relaxed spot — only "two replaceable blocks over a real floor",
 *       so a dimension where no 4×5 frame fits still has a landing place;</li>
 *   <li>{@code null}; the caller then keeps {@code SpawnFinder} as a last resort.</li>
 * </ol>
 *
 * <p>Every step is wrapped in {@code try/catch(Throwable)}: a dimension whose generator refuses
 * blocks must not break level creation.
 */
public final class ArrivalPortal {

    /** Radius of the ground spiral; 26.3's {@code PortalForcer.createPortal} uses the same value. */
    public static final int SEARCH_RADIUS = 16;

    /**
     * Radius of the "is there already a portal?" search; 26.3's
     * {@code findClosestPortalPosition(pos, isNether=false, …)} radius, i.e. 1.16's
     * {@code PortalForcer#findPortal} radius for every dimension.
     */
    public static final int REUSE_RADIUS = 128;

    /** Surface dimension: how far above the column's terrain surface the scan may start. */
    private static final int SURFACE_SCAN_ABOVE = 10;

    /** Surface dimension: how far below the column's terrain surface the scan may descend. */
    private static final int SURFACE_SCAN_BELOW = 8;

    /** Caves dimension: window above the target y (the target is drawn below the roof). */
    private static final int CAVES_SCAN_UP = 16;

    /** Caves dimension: window below the target y. */
    private static final int CAVES_SCAN_DOWN = 24;

    /** Floating / noodle / void: the window is symmetric around the target y. */
    private static final int OPEN_SCAN = 32;

    /** Keep a frame this far below {@code maxPlaceableY}, like vanilla's {@code maxPlaceableY - 9}. */
    private static final int PLACEABLE_MARGIN = 5;

    private ArrivalPortal() {}

    // ---------------------------------------------------------------------------------------
    // Public entry point
    // ---------------------------------------------------------------------------------------

    /**
     * Finds the arrival position near {@code anchor} <b>without touching the world</b>.
     *
     * @param level  the destination dimension
     * @param anchor the corresponding position of the traveller (x/z/y unscaled)
     * @param axis   axis of the portal plane the frame search assumes
     * @return the feet position (in front of a reused portal, or where the arrival portal would
     *         stand), or {@code null} when every step failed
     */
    public static @Nullable BlockPos search(ServerLevel level, BlockPos anchor, Direction.Axis axis) {
        return search(level, anchor, axis, SpawnFinder.arrivalKind(level));
    }

    /**
     * The same search with an <b>explicit</b> arrival kind.
     *
     * <p>M40: {@code DimensionManager} reads the kind from the dimension's persisted plan, which can
     * legitimately disagree with today's id predicates (a packed dimension is air no matter its
     * kind coin; a weighted/migrated plan keeps the kind it was built with). Passing the caller's
     * kind through keeps the target height the caller aimed at and the scan window around it
     * consistent, instead of deriving the band from a different source.
     *
     * @param level  the destination dimension
     * @param anchor the corresponding position of the traveller (x/z/y unscaled)
     * @param axis   axis of the portal plane the frame search assumes
     * @param kind   the plan-aware arrival band family of this dimension
     * @return the feet position (in front of a reused portal, or where the arrival portal would
     *         stand), or {@code null} when every step failed
     */
    public static @Nullable BlockPos search(ServerLevel level, BlockPos anchor, Direction.Axis axis,
                                            ArrivalHeight.Kind kind) {
        if (level == null || anchor == null) {
            return null;
        }
        long startedAt = System.nanoTime();
        Direction.Axis portalAxis = ReturnPortal.horizontalAxis(axis);

        // 1. The anchor chunk must exist before heightmaps, POI data and block reads are meaningful.
        //    Generating it is not a block edit: the caller (SpawnFinder / goto) does the same.
        try {
            level.getChunk(anchor.getX() >> 4, anchor.getZ() >> 4);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[arrival] {} anchor={} could not load the anchor chunk; "
                    + "no arrival position: {}", level.dimension().identifier(), format(anchor),
                    t.toString());
            return null;
        }

        // 2./3. An existing portal wins, exactly like 1.16's findAndMoveToPortal.
        Portal portal = reuseFunky(level, anchor);
        if (portal == null) {
            portal = reuseVanilla(level, anchor);
        }
        if (portal != null) {
            BlockPos feet = standInFront(level, portal.rectangle());
            if (feet != null) {
                log(level, anchor, portal.source(), format(portal.rectangle().minCorner), feet,
                        startedAt);
                return feet;
            }
        }

        // 4./5. Where the arrival portal would be.
        Ground ground = searchGround(level, anchor, portalAxis, kind);
        if (ground != null) {
            String source = ground.frame() != null ? "search-frame" : "search-interior";
            BlockPos feet = ground.frame() != null ? ground.frame() : ground.interior();
            log(level, anchor, source, ground.frame() == null ? "none" : format(ground.frame()), feet,
                    startedAt);
            return feet;
        }

        InfinityMod.LOGGER.warn("[arrival] {} target={} anchor={} source=none portal=none feet=none "
                        + "ms={} (no arrival position; the caller falls back to SpawnFinder)",
                level.dimension().identifier(), anchor.getY(), format(anchor), millis(startedAt));
        return null;
    }

    /** One step's answer: the rectangle to stand next to and the log tag of the step. */
    private record Portal(BlockUtil.FoundRectangle rectangle, String source) {}

    /** The read-only ground search result: the frame-level spot and/or the relaxed interior spot. */
    private record Ground(@Nullable BlockPos frame, @Nullable BlockPos interior) {}

    private static void log(ServerLevel level, BlockPos anchor, String source, String portal,
                            BlockPos feet, long startedAt) {
        // target= is the per-dimension random height the search aimed at (ArrivalHeight), feet= is
        // where it landed and below= the block it stands on (the evidence that a void dimension
        // really lands on a shape/feature instead of a stone pad).
        InfinityMod.LOGGER.info("[arrival] {} target={} anchor={} source={} portal={} feet={} "
                        + "below={} ms={}", level.dimension().identifier(), anchor.getY(),
                format(anchor), source, portal, format(feet),
                blockId(level.getBlockState(feet.below())), millis(startedAt));
    }

    // ---------------------------------------------------------------------------------------
    // Reuse steps
    // ---------------------------------------------------------------------------------------

    /** 20w14 registered {@code neither_portal} as a nether-portal POI; this is its 26.3 stand-in. */
    private static @Nullable Portal reuseFunky(ServerLevel level, BlockPos anchor) {
        try {
            BlockPos funky = PortalIndex.nearest(level, anchor, REUSE_RADIUS);
            if (funky == null) {
                return null;
            }
            return new Portal(rectangleAt(level, funky), "reuse-funky");
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[arrival] funky portal lookup failed in {}: {}",
                    level.dimension().identifier(), t.toString());
            return null;
        }
    }

    /** 1.16's {@code PortalForcer#findPortal} radius for a non-nether dimension: 128 blocks. */
    private static @Nullable Portal reuseVanilla(ServerLevel level, BlockPos anchor) {
        try {
            Optional<BlockPos> existing = level.getPortalForcer()
                    .findClosestPortalPosition(anchor, false, level.getWorldBorder());
            if (existing.isEmpty()) {
                return null;
            }
            return new Portal(rectangleAt(level, existing.get()), "reuse-vanilla");
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[arrival] portal POI lookup failed in {}: {}",
                    level.dimension().identifier(), t.toString());
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Ground search (read-only)
    // ---------------------------------------------------------------------------------------

    /**
     * One ground candidate of the search, with everything the ranking needs.
     *
     * @param pos        feet position (two replaceable blocks over a real floor)
     * @param delta      {@code |y - targetY|} — the primary ranking key
     * @param frameLevel 2 = a full 4×5 frame fits (offset {@code ±1} too), 1 = the frame fits at
     *                   offset {@code 0} only, 0 = only the two standable blocks fit
     * @param distanceSq horizontal distance² to the anchor — the last tie-break
     */
    record Spot(BlockPos pos, int delta, int frameLevel, int distanceSq) {}

    /**
     * Best-first ranking of two arrival candidates: nearest to the target height, then the better
     * frame fit, then nearest to the anchor horizontally.
     *
     * <p>Pure, so the whole "the arrival must not always be at the top of the band" rule is
     * unit-testable without a server. The frame fit is deliberately only the <b>second</b> key: a
     * standable spot at the target height wins over a perfect frame 20 blocks away, which is what
     * stops a caves dimension from collapsing back onto the first floor under the roof.
     */
    static int compareSpots(Spot a, Spot b) {
        int delta = Integer.compare(a.delta(), b.delta());
        if (delta != 0) {
            return delta;
        }
        int frame = Integer.compare(b.frameLevel(), a.frameLevel());
        if (frame != 0) {
            return frame;
        }
        return Integer.compare(a.distanceSq(), b.distanceSq());
    }

    /**
     * Walks the ±{@value #SEARCH_RADIUS} spiral around {@code anchor} and answers where a portal
     * frame would fit, and where a player could stand if it does not.
     *
     * <p>Only loaded chunks are inspected ({@code Level#hasChunk}); a portal search must never
     * generate a chunk, and {@code Level#getBlockState} would.
     *
     * <p>The scan window is centred on the <b>target height</b> ({@code anchor.y}, drawn per
     * dimension id by {@link ArrivalHeight}), so a nether-like dimension no longer always lands on
     * the first floor under its roof:
     *
     * <ul>
     *   <li>{@code CAVES}: {@code [targetY - 24, targetY + 16]} — the cave volume around the target;</li>
     *   <li>{@code FLOATING}/{@code NOODLE}/{@code VOID}: {@code [targetY - 32, targetY + 32]};</li>
     *   <li>{@code SURFACE}: the column's own {@code [surface - 8, surface + 10]}.</li>
     * </ul>
     *
     * <p>Every ground spot of the window is collected (no "first one per column" shortcut) and the
     * best one is picked by {@link #compareSpots}. When the window has no ground at all — a void
     * dimension whose shapes sit elsewhere, a noodle ribbon between the sampled columns — the whole
     * build box is scanned once as a fallback, still ranked by the same rule.
     *
     * @return the two candidates, or {@code null} when no column has usable ground
     */
    static @Nullable Ground searchGround(ServerLevel level, BlockPos anchor, Direction.Axis axis) {
        return searchGround(level, anchor, axis, SpawnFinder.arrivalKind(level));
    }

    /** The windowed/ground search with an explicit plan-aware arrival kind (see the 4-arg search). */
    static @Nullable Ground searchGround(ServerLevel level, BlockPos anchor, Direction.Axis axis,
                                         ArrivalHeight.Kind kind) {
        Direction.Axis portalAxis = ReturnPortal.horizontalAxis(axis);
        Direction direction = Direction.get(Direction.AxisDirection.POSITIVE, portalAxis);
        Direction clockWise = direction.getClockWise();
        WorldBorder border = level.getWorldBorder();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        int maxPlaceableY = Math.min(maxY, minY + level.dimensionType().logicalHeight() - 1);
        int highestScanY = Math.max(minY + 3, maxPlaceableY - PLACEABLE_MARGIN);
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        int targetY = anchor.getY();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        List<Spot> spots = collect(level, anchor, direction, clockWise, border, generator, kind,
                targetY, minY, maxY, highestScanY, cursor);
        if (spots.isEmpty()) {
            // Nothing near the target: fall back to the whole build box (still read-only, still only
            // loaded chunks) and rank by the same "nearest to the target" rule.
            spots = collectAll(level, anchor, direction, clockWise, border, targetY, minY,
                    highestScanY, cursor);
        }
        if (spots.isEmpty()) {
            return null;
        }
        spots.sort(ArrivalPortal::compareSpots);
        Spot best = spots.get(0);
        if (!SpawnFinder.isLandingSafe(level, best.pos())) {
            // M40 item 1: the ranked best spot can have a fluid in its 5×5 neighbourhood (a ground
            // spot on the shore of a lava lake, a cave pocket under a sea): the fluid flows onto the
            // arrival on the next tick. Prefer the best <b>dry</b> spot; when every candidate is wet
            // the old behaviour is kept (safeSpawn's final gate still repairs the point).
            for (Spot candidate : spots) {
                if (SpawnFinder.isLandingSafe(level, candidate.pos())) {
                    best = candidate;
                    break;
                }
            }
        }
        BlockPos frame = best.frameLevel() > 0 ? best.pos() : null;
        return new Ground(frame, best.pos());
    }

    /**
     * Incremental ground search for a fresh relay destination. The caller holds a 3x3
     * square of FULL chunks. Pick feet in its central chunk, so all eight neighbours
     * are ready for client lighting and rendering. No portal POI lookup or terrain
     * synthesis is needed here. Use the loaded heightmap and the same ranking, window
     * and dry-landing tests as the normal portal search.
     */
    public static final class LandingScan {
        private final ServerLevel level;
        private final BlockPos anchor;
        private final ArrivalHeight.Kind kind;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private final int min, max;
        private java.util.Iterator<BlockPos.MutableBlockPos> columns;
        private boolean widened;
        private Spot best;

        public LandingScan(ServerLevel level, BlockPos anchor, ArrivalHeight.Kind kind) {
            this.level = level;
            this.anchor = anchor;
            this.kind = kind;
            min = level.getMinY() + 2;
            max = Math.max(min + 1, Math.min(level.getMaxY(),
                    level.getMinY() + level.dimensionType().logicalHeight() - 1) - PLACEABLE_MARGIN);
            columns = spiral();
        }

        private java.util.Iterator<BlockPos.MutableBlockPos> spiral() {
            return BlockPos.spiralAround(anchor, SEARCH_RADIUS - 1, Direction.EAST, Direction.SOUTH).iterator();
        }

        public BlockPos anchor() { return anchor; }
        public @Nullable BlockPos best() { return best == null ? null : best.pos(); }

        /** Yield between columns. A second pass only runs if no safe spot was found. */
        public boolean advance(long deadlineNanos) {
            do {
                if (!columns.hasNext()) {
                    if (widened || best != null) return true;
                    widened = true;
                    columns = spiral();
                }
                BlockPos column = columns.next();
                if (insideCenter(column.getX(), anchor.getX()) && insideCenter(column.getZ(), anchor.getZ())
                        && level.getWorldBorder().isWithinBounds(column)) scan(column.getX(), column.getZ());
            } while (System.nanoTime() - deadlineNanos < 0);
            return false;
        }

        static boolean insideCenter(int block, int origin) {
            return (block >> 4) == (origin >> 4);
        }

        private void scan(int x, int z) {
            int target = anchor.getY();
            int top = max;
            int bottom = min;
            if (!widened) {
                switch (kind) {
                    case CAVES -> { top = target + CAVES_SCAN_UP; bottom = target - CAVES_SCAN_DOWN; }
                    case FLOATING, NOODLE, VOID -> { top = target + OPEN_SCAN; bottom = target - OPEN_SCAN; }
                    default -> {
                        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                        if (surface < min || surface >= level.getMaxY() - 1) surface = target;
                        top = surface + SURFACE_SCAN_ABOVE;
                        bottom = surface - SURFACE_SCAN_BELOW;
                    }
                }
            }
            if (best != null) {
                top = Math.min(top, target + best.delta());
                bottom = Math.max(bottom, target - best.delta());
            }
            for (int y = Math.min(top, max); y >= Math.max(bottom, min); y--) {
                if (!isGroundSpot(level, x, y, z, cursor)) continue;
                Spot candidate = spot(level, new BlockPos(x, y, z), target, anchor, Direction.EAST,
                        Direction.SOUTH, cursor);
                if ((best == null || compareSpots(candidate, best) < 0)
                        && SpawnFinder.isLandingSafe(level, candidate.pos())) {
                    best = candidate;
                    bottom = Math.max(bottom, target - candidate.delta());
                }
            }
        }
    }

    /** The windowed pass: each column scans the band its preset allows. */
    private static List<Spot> collect(ServerLevel level, BlockPos anchor, Direction direction,
                                      Direction clockWise, WorldBorder border,
                                      ChunkGenerator generator, ArrivalHeight.Kind kind, int targetY,
                                      int minY, int maxY, int highestScanY,
                                      BlockPos.MutableBlockPos cursor) {
        List<Spot> spots = new ArrayList<>();
        for (BlockPos.MutableBlockPos column : BlockPos.spiralAround(anchor, SEARCH_RADIUS,
                Direction.EAST, Direction.SOUTH)) {
            int x = column.getX();
            int z = column.getZ();
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue; // never generate a chunk from here
            }
            if (!border.isWithinBounds(column)) {
                continue;
            }
            Integer surface = surfaceOf(level, generator, x, z);
            int top;
            int bottom;
            if (kind == ArrivalHeight.Kind.SURFACE && surface != null
                    && surface > minY + 1 && surface < maxY - 1) {
                // Stay on the terrain of this column; the target only biases which column wins.
                top = Math.min(highestScanY, surface + SURFACE_SCAN_ABOVE);
                bottom = Math.max(minY + 2, surface - SURFACE_SCAN_BELOW);
            } else {
                int up;
                int down;
                switch (kind) {
                    case CAVES -> {
                        up = CAVES_SCAN_UP;
                        down = CAVES_SCAN_DOWN;
                    }
                    case FLOATING, NOODLE, VOID -> {
                        up = OPEN_SCAN;
                        down = OPEN_SCAN;
                    }
                    default -> {
                        up = SURFACE_SCAN_ABOVE;
                        down = SURFACE_SCAN_BELOW;
                    }
                }
                top = Math.min(highestScanY, targetY + up);
                bottom = Math.max(minY + 2, targetY - down);
            }
            if (top < bottom) {
                continue;
            }
            for (int y = top; y >= bottom; y--) {
                if (isGroundSpot(level, x, y, z, cursor)) {
                    spots.add(spot(level, new BlockPos(x, y, z), targetY, anchor, direction,
                            clockWise, cursor));
                }
            }
        }
        return spots;
    }

    /** The fallback pass: the whole build box, for dimensions whose ground is not near the target. */
    private static List<Spot> collectAll(ServerLevel level, BlockPos anchor, Direction direction,
                                         Direction clockWise, WorldBorder border, int targetY,
                                         int minY, int highestScanY,
                                         BlockPos.MutableBlockPos cursor) {
        List<Spot> spots = new ArrayList<>();
        for (BlockPos.MutableBlockPos column : BlockPos.spiralAround(anchor, SEARCH_RADIUS,
                Direction.EAST, Direction.SOUTH)) {
            int x = column.getX();
            int z = column.getZ();
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            if (!border.isWithinBounds(column)) {
                continue;
            }
            for (int y = highestScanY; y >= minY + 2; y--) {
                if (isGroundSpot(level, x, y, z, cursor)) {
                    spots.add(spot(level, new BlockPos(x, y, z), targetY, anchor, direction,
                            clockWise, cursor));
                }
            }
        }
        return spots;
    }

    /** Builds one ranked candidate; the frame fit costs block reads, so it is done here. */
    private static Spot spot(ServerLevel level, BlockPos origin, int targetY, BlockPos anchor,
                             Direction direction, Direction clockWise,
                             BlockPos.MutableBlockPos cursor) {
        int frameLevel = 0;
        if (canHostFrame(level, origin, direction, clockWise, 0, cursor)) {
            frameLevel = canHostFrame(level, origin, direction, clockWise, -1, cursor)
                    && canHostFrame(level, origin, direction, clockWise, 1, cursor) ? 2 : 1;
        }
        int dx = origin.getX() - anchor.getX();
        int dz = origin.getZ() - anchor.getZ();
        return new Spot(origin, Math.abs(origin.getY() - targetY), frameLevel, dx * dx + dz * dz);
    }

    /** {@code y}/{@code y+1} replaceable over a real floor; see {@link #searchGround}. */
    private static boolean isGroundSpot(ServerLevel level, int x, int y, int z,
                                        BlockPos.MutableBlockPos cursor) {
        if (!replaceable(level.getBlockState(cursor.set(x, y, z)))) {
            return false;
        }
        if (!replaceable(level.getBlockState(cursor.set(x, y + 1, z)))) {
            return false;
        }
        BlockState below = level.getBlockState(cursor.set(x, y - 1, z));
        // M40 item 1: a real floor means a non-empty collision shape. The old `below.isSolid()`
        // accepted sculk vein / glow lichen (forceSolidOn + noCollision): the playtest relay hop
        // "arrived" on such a block two above a lava ocean, fell through it and took lava damage
        // (21:30:47, infinity:dim_227993281).
        return SpawnFinder.isRealFloor(below, level, cursor)
                && !SpawnFinder.isBrittleFloor(below) && !SpawnFinder.isHazard(below);
    }

    /**
     * Vanilla's {@code PortalForcer#canHostFrame}: the 4×5 box around {@code origin}, shifted by
     * {@code offset} along the portal's clockwise direction. Below the frame the blocks must be
     * solid, inside it they must be replaceable.
     */
    private static boolean canHostFrame(ServerLevel level, BlockPos origin, Direction direction,
                                        Direction clockWise, int offset,
                                        BlockPos.MutableBlockPos cursor) {
        for (int width = -1; width < 3; width++) {
            for (int height = -1; height < 4; height++) {
                cursor.setWithOffset(origin,
                        direction.getStepX() * width + clockWise.getStepX() * offset, height,
                        direction.getStepZ() * width + clockWise.getStepZ() * offset);
                BlockState state = level.getBlockState(cursor);
                if (height < 0 && !state.isSolid()) {
                    return false;
                }
                if (height >= 0 && !replaceable(state)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Vanilla {@code PortalForcer#canPortalReplaceBlock}: replaceable and not a fluid. */
    private static boolean replaceable(BlockState state) {
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    /**
     * The noise surface of one column, or {@code null} when the generator cannot be asked.
     *
     * <p>{@code WORLD_SURFACE_WG} runs before features, so a tree, a shape or a glyph above the
     * ground never moves it, and the query does not generate a chunk. The heightmap fallback is only
     * reached for a generator without {@code getBaseHeight} (the G-series), where the chunk is loaded
     * anyway because of the {@code hasChunk} check.
     */
    private static @Nullable Integer surfaceOf(ServerLevel level, ChunkGenerator generator,
                                               int x, int z) {
        Integer noise = SpawnFinder.surfaceEstimate(level, x, z);
        if (noise != null) {
            return noise;
        }
        try {
            return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[arrival] no surface for column ({}, {}): {}", x, z, t.toString());
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Standing position
    // ---------------------------------------------------------------------------------------

    /**
     * The feet position one block in front of a portal plane.
     *
     * <p>The side is perpendicular to the portal's {@code HORIZONTAL_AXIS}; both sides are tried, and
     * on each side both portal columns ({@code minCorner} and {@code minCorner + 1} along the plane).
     * A candidate needs two passable blocks over a solid floor. When both sides are blocked the
     * portal's own {@code minCorner} is returned (and a WARN logged), because standing inside the
     * portal is still better than not arriving at all.
     *
     * <p><b>M40 item 1:</b> a candidate whose 5×5 neighbourhood holds a fluid at feet/head height is
     * only used when no dry side exists — a portal on the shore of a lava lake must prefer the dry
     * side instead of letting the lava flow onto the player. The old "first standable side" order is
     * kept as the fallback, so a portal built over a fluid sea behaves exactly as before.
     */
    public static @Nullable BlockPos standInFront(ServerLevel level, BlockUtil.FoundRectangle rectangle) {
        if (level == null || rectangle == null) {
            return null;
        }
        Direction.Axis axis = ReturnPortal.horizontalAxis(level.getBlockState(rectangle.minCorner)
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos wetFallback = null;
        for (BlockPos candidate : frontCandidates(rectangle, axis)) {
            if (!standable(level, candidate, cursor)) {
                continue;
            }
            if (SpawnFinder.isDryLanding(level, candidate)) {
                return candidate;
            }
            if (wetFallback == null) {
                wetFallback = candidate;
            }
        }
        if (wetFallback != null) {
            InfinityMod.LOGGER.warn("[arrival] every free side of the portal at {} has a fluid in its "
                    + "landing neighbourhood; using {}", format(rectangle.minCorner),
                    format(wetFallback));
            return wetFallback;
        }
        InfinityMod.LOGGER.warn("[arrival] portal at {} has no free side; standing inside the portal "
                + "instead", format(rectangle.minCorner));
        return rectangle.minCorner;
    }

    /**
     * The four candidate feet positions in front of a portal plane, in priority order.
     *
     * <p>Pure geometry (no level access), so the ordering and the fallback are unit-testable: the
     * positive perpendicular side first, then the negative one, each with both portal columns.
     */
    static List<BlockPos> frontCandidates(BlockUtil.FoundRectangle rectangle, Direction.Axis axis) {
        Direction.Axis horizontal = ReturnPortal.horizontalAxis(axis);
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, horizontal);
        Direction.Axis perpendicular = horizontal == Direction.Axis.X ? Direction.Axis.Z
                : Direction.Axis.X;
        Direction side = Direction.get(Direction.AxisDirection.POSITIVE, perpendicular);
        List<BlockPos> candidates = new ArrayList<>(4);
        for (Direction direction : new Direction[] {side, side.getOpposite()}) {
            for (int column = 0; column < 2; column++) {
                candidates.add(rectangle.minCorner.relative(direction).relative(along, column));
            }
        }
        return candidates;
    }

    /** Two passable blocks over a solid floor. */
    private static boolean standable(ServerLevel level, BlockPos feet,
                                     BlockPos.MutableBlockPos cursor) {
        if (!passable(level.getBlockState(feet))) {
            return false;
        }
        if (!passable(level.getBlockState(cursor.setWithOffset(feet, 0, 1, 0)))) {
            return false;
        }
        return level.getBlockState(cursor.setWithOffset(feet, 0, -1, 0)).isSolid();
    }

    /** Air, or a non-solid non-fluid block (short grass, a fern, a torch). */
    private static boolean passable(BlockState state) {
        return state.isAir() || (!state.isSolid() && state.getFluidState().isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // Portal recognition / rectangle
    // ---------------------------------------------------------------------------------------

    /**
     * A position that is not inside a portal block.
     *
     * <p>Used by the respawn hook: a player who arrives through a portal stands <i>inside</i> the
     * portal plane, and a respawn point written there would teleport them away again immediately.
     * Returns the feet position in front of the portal, or {@code pos} unchanged when the block there
     * is not a portal at all.
     */
    public static BlockPos outsideOfPortal(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return pos;
        }
        try {
            if (!isPortal(level.getBlockState(pos))) {
                return pos;
            }
            BlockPos feet = standInFront(level, rectangleAt(level, pos));
            return feet == null ? pos : feet;
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[arrival] could not inspect the portal at {}: {}",
                    format(pos), t.toString());
            return pos;
        }
    }

    /** A plain nether portal or this mod's Funky Portal. */
    private static boolean isPortal(BlockState state) {
        return state.is(Blocks.NETHER_PORTAL) || state.is(ModBlocks.NEITHER_PORTAL);
    }

    /** Rectangle of the portal plane around an existing portal block; vanilla's 21-block search. */
    private static BlockUtil.FoundRectangle rectangleAt(ServerLevel level, BlockPos portalPos) {
        BlockState state = level.getBlockState(portalPos);
        Direction.Axis axis = ReturnPortal.horizontalAxis(state
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X));
        return BlockUtil.getLargestRectangleAround(portalPos, axis, 21, Direction.Axis.Y, 21,
                pos -> level.getBlockState(pos) == state);
    }

    // ---------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------

    private static long millis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }

    /** Registry id of a block state, for the arrival log. */
    private static String blockId(BlockState state) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id == null ? state.getBlock().toString() : id.toString();
    }

    private static String format(BlockPos pos) {
        return String.format(Locale.ROOT, "(%d, %d, %d)", pos.getX(), pos.getY(), pos.getZ());
    }
}
