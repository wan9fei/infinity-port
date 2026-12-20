package net.jhjack.infinity.portal;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.InfinityPortalEntity;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.server.ArrivalTickets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * M3b: finishes a portal teleport whose destination level did not exist yet.
 *
 * <h2>The bug this fixes</h2>
 * {@code InfinityPortalBlock#getPortalDestination} used to ask
 * {@link DimensionManager#requestPortalLevel(int)} to build the missing level at the next
 * {@code START_SERVER_TICK} and then returned {@code null} for the current attempt. 26.3's
 * {@code Entity#handlePortal} sets the portal cooldown <i>before</i> asking for a destination, and
 * {@code Entity#setAsInsidePortal} only keeps resetting that cooldown while the entity stands in the
 * portal. The result was the M6a "must enter the portal twice" defect: the first attempt was wasted,
 * and the second one only worked after leaving the portal and waiting out the cooldown.
 *
 * <h2>The fix</h2>
 * The portal now enqueues the entity here and returns {@code null} for its tick. At
 * {@code END_SERVER_TICK} — after {@code DimensionManager.flushPending()}, i.e. after the level list
 * has been iterated — {@link #flush(MinecraftServer)}:
 *
 * <ol>
 *   <li>drains the tick's requests;</li>
 *   <li>re-checks that the entity is still alive, still in the same level, and that the portal block
 *       it entered still points at the same dimension;</li>
 *   <li>builds the destination synchronously with {@link DimensionManager#getOrCreateNow(int)};</li>
 *   <li>teleports the entity with the very same {@link TeleportTransition} the normal (already
 *       built) path returns.</li>
 * </ol>
 *
 * <p>Because the request is made from {@code Entity#handlePortal} during the level tick and drained
 * in the same tick's {@code END_SERVER_TICK}, the player arrives without ever standing in the portal
 * for a second portal attempt.
 *
 * <p><b>Safety.</b> Inserting a {@code ServerLevel} into {@code MinecraftServer.levels} is only safe
 * outside {@code tickChildren}'s iteration, which is exactly where {@code END_SERVER_TICK} runs (the
 * existing {@code flushPending()} already relies on that). Every request is handled inside its own
 * {@code try}/{@code catch (Throwable)}: one broken dimension logs a WARN and is dropped instead of
 * aborting the flush or bubbling into the server tick.
 *
 * <p>De-duplication is delegated to {@link PendingTeleportQueue}: one request per entity per tick,
 * first request wins. The queue is static because the only production caller is the block's
 * {@code getPortalDestination}; {@link #clear()} is called on {@code SERVER_STOPPING}.
 */
public final class PendingTeleports {

    /** One entity's pending request. The {@link Entity} reference lives at most until the next flush. */
    private record Request(UUID entityId, ServerLevel sourceLevel, Entity entity, int dimensionId,
                           BlockPos portalPos) {}

    private static final PendingTeleportQueue<Request> QUEUE = new PendingTeleportQueue<>();

    private PendingTeleports() {}

    // ---------------------------------------------------------------------------------------
    // Queue (called from the portal block, inside the entity tick)
    // ---------------------------------------------------------------------------------------

    /**
     * Queues one tick-end teleport for {@code entity}.
     *
     * <p>Only the first request for an entity in a tick is accepted; the portal block may be reached
     * through several blocks of the same plane, and a duplicated request would teleport twice.
     *
     * @return {@code true} when the request was queued, {@code false} when it was a duplicate or the
     *         entity is not on a server level
     */
    public static boolean queue(Entity entity, int dimensionId, BlockPos portalPos) {
        if (entity == null || portalPos == null || dimensionId == 0) {
            return false;
        }
        if (!(entity.level() instanceof ServerLevel sourceLevel)) {
            return false;
        }
        UUID entityId = entity.getUUID();
        boolean added = QUEUE.offer(entityId,
                new Request(entityId, sourceLevel, entity, dimensionId, portalPos.immutable()));
        if (!added) {
            InfinityMod.LOGGER.debug(
                    "[portal] {} already has a pending tick-end teleport; keeping the first request",
                    describe(entity));
            return false;
        }
        InfinityMod.LOGGER.info(
                "[portal] queued tick-end teleport for {} -> {} via portal {} (tick {})",
                describe(entity), DimensionManager.dimensionName(dimensionId),
                formatPos(portalPos), sourceLevel.getServer().getTickCount());
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Flush (called from END_SERVER_TICK)
    // ---------------------------------------------------------------------------------------

    /**
     * Teleports every entity queued during this tick and returns how many were moved.
     *
     * <p>Runs after {@code DimensionManager.flushPending()} in {@code END_SERVER_TICK}, so the level
     * map is not being iterated. The queue is always drained, failures included: a stale request must
     * never be replayed on a later tick after the player has left the portal.
     *
     * @return number of entities that were actually teleported
     */
    public static int flush(MinecraftServer server) {
        if (QUEUE.isEmpty()) {
            return 0;
        }
        List<Request> batch = QUEUE.drain();

        DimensionManager manager = InfinityMod.manager();
        if (server == null || manager == null || manager.server() != server) {
            InfinityMod.LOGGER.warn(
                    "[portal] dropping {} tick-end teleport request(s): no live DimensionManager",
                    batch.size());
            return 0;
        }

        int teleported = 0;
        int dropped = 0;
        for (Request request : batch) {
            try {
                if (!isStillValid(request)) {
                    dropped++;
                    continue;
                }
                ServerLevel target = manager.getOrCreateNow(request.dimensionId());
                TeleportTransition transition = transitionTo(manager, target, request.dimensionId(),
                        request.entity(), request.portalPos(), ReturnPortal.axisAt(
                                request.sourceLevel(), request.portalPos()));
                Entity moved = request.entity().teleport(transition);
                if (moved == null) {
                    dropped++;
                    InfinityMod.LOGGER.warn(
                            "[portal] tick-end teleport of {} to {} returned null; dropped",
                            describe(request.entity()),
                            DimensionManager.dimensionName(request.dimensionId()));
                    continue;
                }
                teleported++;
                InfinityMod.LOGGER.info(
                        "[portal] tick-end teleport done: {} -> {} at {} (tick {})",
                        describe(request.entity()),
                        target.dimension().identifier(),
                        formatPos(moved.blockPosition()), server.getTickCount());
            } catch (Throwable t) {
                dropped++;
                InfinityMod.LOGGER.warn(
                        "[portal] tick-end teleport of {} to {} failed; dropped: {}",
                        describe(request.entity()),
                        DimensionManager.dimensionName(request.dimensionId()), t.toString(), t);
            }
        }

        InfinityMod.LOGGER.info(
                "[portal] tick-end flush (tick {}): {} teleported, {} dropped, {} request(s)",
                server.getTickCount(), teleported, dropped, batch.size());
        return teleported;
    }

    /** Drops every queued request without teleporting; called on {@code SERVER_STOPPING}. */
    public static void clear() {
        QUEUE.clear();
    }

    // ---------------------------------------------------------------------------------------
    // Arrival transition (shared with InfinityPortalBlock's already-built path)
    // ---------------------------------------------------------------------------------------

    /**
     * Builds the transition to {@code target} for {@code entity}, arriving at the portal the
     * entity came out of.
     *
     * <p>Shared by the normal path in {@code InfinityPortalBlock#getPortalDestination} and by
     * {@link #flush(MinecraftServer)}, so "level already existed" and "level was created during
     * this teleport" cannot drift apart: both call {@link ReturnPortal#arrive}, which finds or
     * builds the return portal at the entering x/z (the 20w14
     * {@code ServerPlayer#changeDimension} behaviour) and falls back to
     * {@link DimensionManager#spawnFor(int)} when the destination cannot hold a portal.
     *
     * @param entry the portal block the entity is leaving through, in the source level
     * @param axis  the {@code AXIS} of that portal block
     */
    public static TeleportTransition transitionTo(DimensionManager manager, ServerLevel target, int id,
                                                  Entity entity, BlockPos entry, Direction.Axis axis) {
        TeleportTransition arrival = ReturnPortal.arrive(target, entity, entry, axis);
        if (arrival != null) {
            return arrival;
        }
        // Last resort: the pre-fix fixed-spawn arrival. arrive() only returns null for unusable
        // arguments, but a teleport must never be lost to a null transition.
        BlockPos spawn = manager.spawnFor(id);
        Vec3 position = spawn == null
                ? new Vec3(0.5, 100.0, 0.5)
                : new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        if (spawn != null) {
            ArrivalTickets.hold(target, spawn);
            target.getChunk(spawn.getX() >> 4, spawn.getZ() >> 4);
        }
        return new TeleportTransition(target, position, Vec3.ZERO,
                entity.getYRot(), entity.getXRot(), TeleportTransition.PLAY_PORTAL_SOUND);
    }

    // ---------------------------------------------------------------------------------------
    // Validation / logging helpers
    // ---------------------------------------------------------------------------------------

    /**
     * Cheap re-validation before teleporting, one tick after the request was made.
     *
     * <p>It deliberately does not require the entity's bounding box to still intersect the portal
     * block: the portal plane is only 4 px thick and the player's movement for this tick already ran,
     * so a strict "still inside" test would recreate the very bug this class fixes. The block itself
     * is the stable witness — if it was removed or re-targeted, the request is stale and dropped.
     */
    private static boolean isStillValid(Request request) {
        Entity entity = request.entity();
        if (entity.isRemoved() || !entity.isAlive()) {
            InfinityMod.LOGGER.info(
                    "[portal] dropping tick-end teleport for {}: entity is no longer alive",
                    request.entityId());
            return false;
        }
        if (entity.level() != request.sourceLevel()) {
            InfinityMod.LOGGER.info(
                    "[portal] dropping tick-end teleport for {}: entity left {} before the flush",
                    request.entityId(), request.sourceLevel().dimension().identifier());
            return false;
        }
        BlockState state = request.sourceLevel().getBlockState(request.portalPos());
        if (!state.is(ModBlocks.NEITHER_PORTAL)) {
            InfinityMod.LOGGER.info(
                    "[portal] dropping tick-end teleport for {}: portal at {} no longer exists",
                    request.entityId(), formatPos(request.portalPos()));
            return false;
        }
        BlockEntity blockEntity = request.sourceLevel().getBlockEntity(request.portalPos());
        if (!(blockEntity instanceof InfinityPortalEntity portal)
                || portal.getDimensionId() != request.dimensionId()) {
            InfinityMod.LOGGER.info(
                    "[portal] dropping tick-end teleport for {}: portal at {} was re-targeted",
                    request.entityId(), formatPos(request.portalPos()));
            return false;
        }
        return true;
    }

    private static String describe(Entity entity) {
        String name = entity.getName().getString();
        return name.isEmpty() ? entity.getUUID().toString()
                : name + " (" + entity.getUUID() + ")";
    }

    private static String formatPos(BlockPos pos) {
        return String.format(Locale.ROOT, "(%d, %d, %d)", pos.getX(), pos.getY(), pos.getZ());
    }
}
