package net.jhjack.infinity.portal;

import java.util.Optional;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.core.DimensionIds;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Arrival side of a Funky Portal trip: finds a portal in the target dimension and — when there is
 * none — builds one, exactly like 1.16's {@code ServerPlayer#changeDimension(DimensionType)} and
 * 26.3's {@code NetherPortalBlock#getExitPortal} do.
 *
 * <h2>Why this class exists</h2>
 * The port used to send every entity to {@link DimensionManager#spawnFor(int)}, a fixed arrival
 * point, and never placed a portal in the destination. A player who walked into a Funky Portal in
 * the overworld therefore arrived in the middle of a generated dimension with no way back: the
 * 20w14 original relied on {@code ServerPlayer#changeDimension(DimensionType)} (reference source,
 * {@code server/level/ServerPlayer.java} lines 673-676), which does
 * <pre>
 * if (!portalForcer.findAndMoveToPortal(this, f2)) {
 *    portalForcer.createPortal(this);            // &lt;- the return portal
 *    portalForcer.findAndMoveToPortal(this, f2);
 * }
 * </pre>
 * and on {@code PortalForcer#findPortal} searching a 128 block radius around
 * {@code new BlockPos(x, this.getY(), z)} with the coordinates <i>unscaled</i> (the /8 and *8
 * factors only apply to the overworld &lt;-&gt; nether pair, reference lines 2095-2113).
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li>{@code PortalForcer#findClosestPortalPosition(pos, isNether, worldBorder)}: radius 16 for
 *       {@code isNether} and 128 otherwise, so 20w14's "128 blocks for every dimension" is
 *       {@code false};</li>
 *   <li>{@code PortalForcer#createPortal(pos, axis)}: the ±16 spiral ground search plus the
 *       obsidian frame and nether portal blocks, i.e. 1.16's {@code PortalForcer#createPortal};</li>
 *   <li>{@code PortalShape.findCollisionFreePosition} + the relative-position maths of
 *       {@code NetherPortalBlock#createDimensionTransition}, the descendant of 1.16's
 *       {@code PortalPattern#getPortalOutput}.</li>
 * </ul>
 *
 * <p>Everything is wrapped so that a broken destination (unloadable chunk, missing level, a
 * dimension whose generator refuses blocks) degrades to the old fixed-spawn arrival instead of
 * throwing inside the portal tick.
 */
public final class ReturnPortal {

    /** 1.16's {@code PortalForcer#findPortal} search radius; 26.3's {@code isNether=false} radius. */
    public static final int PORTAL_SEARCH_RADIUS = 128;

    private ReturnPortal() {}

    // ---------------------------------------------------------------------------------------
    // Arrival
    // ---------------------------------------------------------------------------------------

    /**
     * Builds the transition to {@code target} at the same x/z (and y) the entity is leaving from.
     *
     * <p>Order, mirroring {@code NetherPortalBlock#getExitPortal}:
     * <ol>
     *   <li>load the destination chunk, so heightmaps/POI data are available;</li>
     *   <li>{@code findClosestPortalPosition(anchor, false, border)} — an existing portal wins;</li>
     *   <li>otherwise {@code createPortal(anchor, axis)} and stand in the lowest, nearest portal
     *       block of the returned rectangle;</li>
     *   <li>when the level refuses to hold a portal, fall back to
     *       {@link DimensionManager#spawnFor(int)} (pre-fix behaviour).</li>
     * </ol>
     *
     * @param target destination level
     * @param entity the travelling entity, still in its source level
     * @param entry  the portal block the entity is leaving through
     * @param axis   axis of the entry portal ({@code null} is treated as {@code x})
     * @return the transition, or {@code null} only when the arguments are unusable
     */
    public static @Nullable TeleportTransition arrive(ServerLevel target, Entity entity, BlockPos entry,
                                                      Direction.Axis axis) {
        if (target == null || entity == null || entry == null) {
            return null;
        }
        Direction.Axis entryAxis = horizontalAxis(axis);
        BlockPos anchor = anchor(entry, target.getMinY(), target.getMaxY());
        try {
            // The chunk must exist before the heightmap-based ground search of createPortal runs.
            target.getChunk(anchor.getX() >> 4, anchor.getZ() >> 4);

            // 20w14 registers Blocks.NEITHER_PORTAL in PoiType.NETHER_PORTAL, so the return trip finds
            // the funky portal itself and never builds a duplicate next to it. 26.3's POI type cannot
            // be extended at runtime, so the equivalent is a scan of the anchor column (x/z is 1:1
            // between the two dimensions) before falling back to the vanilla portal search.
            BlockPos funky = findFunkyPortal(target, anchor);
            if (funky != null) {
                BlockUtil.FoundRectangle rectangle = rectangleAt(target, funky);
                InfinityMod.LOGGER.info(
                        "[portal] arrival in {}: reusing funky portal at {} for {} (anchor {})",
                        target.dimension().identifier(), formatPos(funky), describe(entity),
                        formatPos(anchor));
                return transition(target, entity, entry, entryAxis, rectangle, funky);
            }

            Optional<BlockPos> existing = target.getPortalForcer()
                    .findClosestPortalPosition(anchor, false, target.getWorldBorder());
            if (existing.isPresent()) {
                BlockPos portalPos = existing.get();
                BlockUtil.FoundRectangle rectangle = rectangleAt(target, portalPos);
                InfinityMod.LOGGER.info(
                        "[portal] arrival in {}: reusing portal at {} for {} (anchor {})",
                        target.dimension().identifier(), formatPos(portalPos), describe(entity),
                        formatPos(anchor));
                return transition(target, entity, entry, entryAxis, rectangle, portalPos);
            }

            if (entity.isSpectator()) {
                // 26.3's getExitPortal returns null for a spectator with no portal to land in. The
                // port keeps its old behaviour instead (a fixed spawn) so a spectator never gets
                // stuck in the source dimension.
                InfinityMod.LOGGER.info(
                        "[portal] arrival in {}: spectator {} and no portal within {} blocks; "
                                + "using the dimension spawn",
                        target.dimension().identifier(), describe(entity), PORTAL_SEARCH_RADIUS);
                return fallback(target, entity, anchor);
            }

            Optional<BlockUtil.FoundRectangle> created =
                    target.getPortalForcer().createPortal(anchor, entryAxis);
            if (created.isPresent()) {
                BlockUtil.FoundRectangle rectangle = verifyRectangle(target, created.get(), anchor);
                if (rectangle != null) {
                    InfinityMod.LOGGER.info(
                            "[portal] arrival in {}: created return portal at {} for {} (anchor {})",
                            target.dimension().identifier(), formatPos(rectangle.minCorner),
                            describe(entity), formatPos(anchor));
                    return transition(target, entity, entry, entryAxis, rectangle, rectangle.minCorner);
                }
                InfinityMod.LOGGER.warn(
                        "[portal] arrival in {}: createPortal reported a rectangle at {} but no "
                                + "portal block could be found there; using the dimension spawn",
                        target.dimension().identifier(), formatPos(created.get().minCorner));
            } else {
                InfinityMod.LOGGER.warn(
                        "[portal] arrival in {}: createPortal({}, {}) found no room; using the "
                                + "dimension spawn",
                        target.dimension().identifier(), formatPos(anchor), entryAxis);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn(
                    "[portal] arrival in {} at {} failed; falling back to the dimension spawn: {}",
                    target.dimension().identifier(), formatPos(anchor), t.toString(), t);
        }
        return fallback(target, entity, anchor);
    }

    /**
     * The funky portal of the anchor column, if any.
     *
     * <p>20w14 puts {@code Blocks.NEITHER_PORTAL} into the {@code nether_portal} POI type, so
     * {@code PortalForcer.findAndMoveToPortal} treats a funky portal as a valid return target and the
     * overworld never gets a duplicate obsidian frame next to it. 26.3's POI types are code-defined
     * values in a frozen registry, so the same guarantee is implemented by scanning the anchor column
     * (x/z are 1:1 between the two dimensions) — exact column first, then rings 1 and 2 for a portal
     * that was built one block off.
     *
     * @return the lowest funky portal block found, or {@code null}
     */
    private static @Nullable BlockPos findFunkyPortal(ServerLevel level, BlockPos anchor) {
        // Fast path: every loaded funky portal block is indexed (see PortalIndex), which is the
        // exact equivalent of 20w14's POI registration and uses the same 128-block radius.
        BlockPos indexed = PortalIndex.nearest(level, anchor, PORTAL_SEARCH_RADIUS);
        if (indexed != null) {
            return indexed;
        }
        // Fallback for a portal whose chunk is not loaded yet: the anchor column and its immediate
        // rings (x/z are 1:1 between the two dimensions).
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        for (int ring = 0; ring <= 2; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    for (int y = minY; y <= maxY; y++) {
                        cursor.set(anchor.getX() + dx, y, anchor.getZ() + dz);
                        if (level.getBlockState(cursor).is(ModBlocks.NEITHER_PORTAL)) {
                            return cursor.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The 20w14 rule for a plain nether portal inside a generated dimension: go back to the
     * overworld (reference {@code Entity#handleNetherPortal} lines 1726-1728, the
     * {@code "_generated"} namespace check), not to the nether as 26.3's
     * {@code NetherPortalBlock#getPortalDestination} would.
     *
     * <p>x/z are kept 1:1, like every other 20w14 dimension pair.
     */
    public static @Nullable TeleportTransition toOverworld(ServerLevel from, Entity entity, BlockPos entry) {
        if (from == null || entity == null || entry == null) {
            return null;
        }
        MinecraftServer server = from.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            InfinityMod.LOGGER.warn(
                    "[portal] cannot return {} to the overworld: the level is not loaded",
                    describe(entity));
            return null;
        }
        return arrive(overworld, entity, entry, axisAt(from, entry));
    }

    // ---------------------------------------------------------------------------------------
    // Pure helpers (unit tested without a server)
    // ---------------------------------------------------------------------------------------

    /**
     * The destination search anchor: same x/z as the entry portal, same y, clamped into the
     * target's build height so a portal above the target's ceiling can still be found.
     *
     * <p>No coordinate scaling: 20w14's custom dimensions are 1:1 with the overworld
     * (reference {@code Entity#changeDimension} lines 2095-2113 only divide/multiply for the
     * overworld/nether pair).
     */
    public static BlockPos anchor(BlockPos entry, int minY, int maxY) {
        int y = entry.getY();
        int low = minY + 1;
        int high = Math.max(low, maxY - 1);
        if (y < low) {
            y = low;
        } else if (y > high) {
            y = high;
        }
        return new BlockPos(entry.getX(), y, entry.getZ());
    }

    /**
     * Vanilla arrival point inside a portal rectangle.
     *
     * <p>Port of 26.3's {@code NetherPortalBlock#createDimensionTransition} (the same maths as
     * 1.16's {@code PortalPattern#getPortalOutput}): {@code relative} is the entity's normalised
     * position inside the <i>source</i> portal, {@code width}/{@code height} are the destination
     * rectangle's sizes and {@code entityWidth}/{@code entityHeight} the entity's dimensions.
     */
    public static Vec3 positionInPortal(BlockPos minCorner, Direction.Axis destinationAxis, int width,
                                        int height, Vec3 relative, float entityWidth,
                                        float entityHeight) {
        double alongX = entityWidth / 2.0 + (width - entityWidth) * relative.x();
        double up = (height - entityHeight) * relative.y();
        double across = 0.5 + relative.z();
        boolean xAxis = destinationAxis == Direction.Axis.X;
        double x = minCorner.getX() + (xAxis ? alongX : across);
        double y = minCorner.getY() + up;
        double z = minCorner.getZ() + (xAxis ? across : alongX);
        return new Vec3(x, y, z);
    }

    /** 1.16 rotates the player by 90° when the two portal planes are perpendicular. */
    public static float rotationOffset(Direction.Axis entryAxis, Direction.Axis destinationAxis) {
        return horizontalAxis(entryAxis) == horizontalAxis(destinationAxis) ? 0.0F : 90.0F;
    }

    /** {@code x}/{@code z} for a real horizontal axis; {@code y} and {@code null} become {@code x}. */
    public static Direction.Axis horizontalAxis(Direction.Axis axis) {
        return axis == Direction.Axis.X || axis == Direction.Axis.Z ? axis : Direction.Axis.X;
    }

    // ---------------------------------------------------------------------------------------
    // Transition construction
    // ---------------------------------------------------------------------------------------

    /** Builds the transition into {@code rectangle}; {@code portalPos} is the portal block used. */
    private static TeleportTransition transition(ServerLevel target, Entity entity, BlockPos entry,
                                                 Direction.Axis entryAxis,
                                                 BlockUtil.FoundRectangle rectangle, BlockPos portalPos) {
        BlockState destinationState = target.getBlockState(rectangle.minCorner);
        Direction.Axis destinationAxis = horizontalAxis(destinationState
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X));
        EntityDimensions dimensions = entity.getDimensions(entity.getPose());
        Vec3 relative = relativePosition(entity, entry);

        Vec3 position = positionInPortal(rectangle.minCorner, destinationAxis,
                rectangle.axis1Size, rectangle.axis2Size, relative,
                dimensions.width(), dimensions.height());
        Vec3 safe = PortalShape.findCollisionFreePosition(position, target, entity, dimensions);

        float yRot = rotationOffset(entryAxis, destinationAxis);
        InfinityMod.LOGGER.debug(
                "[portal] {} -> {} at {} (portal {}, relative {}, rotation +{})",
                describe(entity), target.dimension().identifier(),
                formatPos(BlockPos.containing(safe.x(), safe.y(), safe.z())), formatPos(portalPos),
                relative, yRot);
        return new TeleportTransition(target, safe, Vec3.ZERO, yRot, 0.0F,
                Relative.union(Relative.DELTA, Relative.ROTATION),
                TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET));
    }

    /**
     * Normalised position of {@code entity} inside the source portal plane.
     *
     * <p>Same computation as vanilla: the largest rectangle of identical portal blocks around the
     * entry position, then {@code Entity#getRelativePortalPosition}. A portal block that was
     * already removed yields the neutral {@code (0.5, 0, 0)} that 26.3 uses when the source state
     * has no {@code AXIS} property.
     */
    private static Vec3 relativePosition(Entity entity, BlockPos entry) {
        try {
            Level source = entity.level();
            BlockState state = source.getBlockState(entry);
            if (!state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
                return new Vec3(0.5, 0.0, 0.0);
            }
            Direction.Axis axis = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
            BlockUtil.FoundRectangle rectangle = BlockUtil.getLargestRectangleAround(entry, axis, 21,
                    Direction.Axis.Y, 21, pos -> source.getBlockState(pos) == state);
            return entity.getRelativePortalPosition(axis, rectangle);
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[portal] could not measure the entry portal at {}: {}",
                    formatPos(entry), t.toString());
            return new Vec3(0.5, 0.0, 0.0);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Rectangle helpers
    // ---------------------------------------------------------------------------------------

    /** Rectangle of the portal plane around an existing portal block; vanilla's 21-block search. */
    private static BlockUtil.FoundRectangle rectangleAt(ServerLevel level, BlockPos portalPos) {
        BlockState state = level.getBlockState(portalPos);
        Direction.Axis axis = horizontalAxis(state
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X));
        return BlockUtil.getLargestRectangleAround(portalPos, axis, 21, Direction.Axis.Y, 21,
                pos -> level.getBlockState(pos) == state);
    }

    /**
     * Confirms that {@code createPortal}'s rectangle really contains a nether portal and, if the
     * reported corner is not one (a broken dimension can trim the frame), scans the ±2 x/z / +3 y
     * box around it for the lowest then nearest portal block.
     *
     * @return the rectangle to stand in, or {@code null} when no portal block survived
     */
    private static BlockUtil.@Nullable FoundRectangle verifyRectangle(ServerLevel level,
                                                                      BlockUtil.FoundRectangle rectangle,
                                                                      BlockPos anchor) {
        BlockPos corner = rectangle.minCorner;
        if (level.getBlockState(corner).is(Blocks.NETHER_PORTAL)) {
            return rectangle;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dy = 0; dy <= 3; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos candidate = corner.offset(dx, dy, dz);
                    if (!level.getBlockState(candidate).is(Blocks.NETHER_PORTAL)) {
                        continue;
                    }
                    double distance = candidate.distSqr(anchor);
                    // "Lowest first, then nearest" (y dominates the tie-break by design).
                    if (best == null || candidate.getY() < best.getY()
                            || (candidate.getY() == best.getY() && distance < bestDistance)) {
                        best = candidate;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best == null ? null : rectangleAt(level, best);
    }

    // ---------------------------------------------------------------------------------------
    // Fallback (pre-fix behaviour)
    // ---------------------------------------------------------------------------------------

    /**
     * The old fixed-spawn arrival: {@link DimensionManager#spawnFor(int)} for a generated
     * dimension, the surface at the anchor for anything else (the overworld).
     */
    private static TeleportTransition fallback(ServerLevel target, Entity entity, BlockPos anchor) {
        BlockPos spawn = spawnFor(target);
        if (spawn == null) {
            int y = target.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    anchor.getX(), anchor.getZ());
            spawn = new BlockPos(anchor.getX(), Math.max(y, target.getMinY() + 1), anchor.getZ());
        }
        Vec3 position = new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        InfinityMod.LOGGER.info("[portal] arrival in {}: fallback spawn {} for {}",
                target.dimension().identifier(), formatPos(spawn), describe(entity));
        return new TeleportTransition(target, position, Vec3.ZERO, entity.getYRot(), entity.getXRot(),
                TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET));
    }

    /** The cached arrival point of {@code target} when it is one of our dimensions, else null. */
    private static @Nullable BlockPos spawnFor(ServerLevel target) {
        Integer id = DimensionIds.of(target.dimension());
        if (id == null) {
            return null;
        }
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != target.getServer()) {
            return null;
        }
        try {
            return manager.spawnFor(id);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[portal] spawn lookup for {} failed: {}",
                    target.dimension().identifier(), t.toString());
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------

    /** The {@code AXIS} of the block at {@code pos}, or {@code x} when it has none. */
    public static Direction.Axis axisAt(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return Direction.Axis.X;
        }
        return horizontalAxis(level.getBlockState(pos)
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X));
    }

    private static String describe(Entity entity) {
        String name = entity.getName().getString();
        return name.isEmpty() ? entity.getUUID().toString()
                : name + " (" + entity.getUUID() + ")";
    }

    private static String formatPos(BlockPos pos) {
        return String.format(java.util.Locale.ROOT, "(%d, %d, %d)", pos.getX(), pos.getY(), pos.getZ());
    }
}
