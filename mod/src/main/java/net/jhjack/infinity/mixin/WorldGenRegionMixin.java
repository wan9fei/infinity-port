package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.BoundsGuard;
import net.jhjack.infinity.server.GenerationFluidFilter;
import net.jhjack.infinity.server.GravityTickGuard;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.structure.PackedStructures;
import net.jhjack.infinity.worldgen.structure.PackedTesting;
import net.jhjack.infinity.worldgen.structure.PackedTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelTickAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes world-generation block writes into a live chunk behave like writes into a {@code ProtoChunk}.
 *
 * <h2>The problem</h2>
 *
 * <p>26.3 generates a chunk in a {@link WorldGenRegion}. Most writes land in the {@code ProtoChunk}
 * being generated, and a proto chunk simply stores block states: it does not call {@code onPlace},
 * does not run neighbour updates and therefore cannot schedule a fluid tick or pop a support block.
 * But a feature is allowed to write into the chunks around it, and one of those neighbours may
 * already be a fully live {@code LevelChunk}. In that case {@code WorldGenRegion#setBlock} forwards
 * to {@code LevelChunk#setBlockState}, which <b>does</b> run the live-level side effects:
 *
 * <ul>
 *   <li>{@code state.onPlace(...)} (skipped when {@link Block#UPDATE_SKIP_ON_PLACE} is set) —
 *       {@code LiquidBlock#onPlace} schedules a fluid tick, so a shape/lake/column of water that
 *       crosses a chunk border starts flowing the moment the neighbour is live;</li>
 *   <li>{@code oldState.affectNeighborsAfterRemoval(...)} (only when
 *       {@link Block#UPDATE_NEIGHBORS} is set) — neighbour shape updates pop bamboo, cacti, potted
 *       plants, torches, doors whose support a feature just replaced, and each pop runs the loot
 *       table;</li>
 *   <li>block-entity {@code preRemoveSideEffects} (skipped with
 *       {@link Block#UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS}).</li>
 * </ul>
 *
 * <p>That asymmetry is the root cause of both M16-era symptoms: the 20 000-item floods (a feature
 * writing water across a border made the water wash the neighbouring chunk and drop its flower pots)
 * and the "generated bamboo pops and drops" stream. It is also why the old workaround had to
 * freeze fluids globally and suppress loot everywhere - the actual defect is that a <i>generation</i>
 * write is running <i>gameplay</i> side effects.
 *
 * <h2>The M27 rule</h2>
 *
 * <p>Inside a random {@code infinity:dim_<id>} dimension, {@code WorldGenRegion#setBlock} strips
 * {@link Block#UPDATE_NEIGHBORS} and adds {@link Block#UPDATE_SKIP_ON_PLACE} and
 * {@link Block#UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS} before the write. The block state still lands,
 * the light engine and heightmaps are still updated, chunk post-processing is untouched (bit
 * {@link Block#UPDATE_KNOWN_SHAPE} stays as the caller passed it), and nothing about the generated
 * terrain changes. The only difference is that the write no longer triggers gameplay side effects,
 * exactly like the same write into a proto chunk.
 *
 * <p>The rest of the M27 policy lives in the same class and in {@link LevelChunkPostProcessMixin}:
 *
 * <ul>
 *   <li><b>Fluids are not frozen.</b> The generation-time tick filter
 *       ({@link GenerationFluidFilter}, wrapped around {@code getFluidTicks()} below) drops every
 *       schedule except a single enclosed cave source, so generated lakes/aquifers/shapes stay put.
 *       The first player-caused neighbour update schedules a normal tick on the live level and the
 *       fluid then flows like vanilla: bucket, broken dam, dug-out lake wall and cave waterfall all
 *       work.</li>
 *   <li><b>Loot is not suppressed as a world rule.</b> Generation-time pops no longer happen, and a
 *       player-caused wash/pop drops exactly what vanilla drops. {@code UnobservedDrops} adds one
 *       narrow exception: if no player of the dimension is within 128 blocks, the item entities are
 *       skipped (they are invisible and expire before anyone can reach them). Near a player the
 *       drops are untouched; player mining never goes through those call sites at all.</li>
 *   <li><b>Cave springs still flow.</b> {@code SpringFeature} schedules its own fluid tick; that
 *       source is the one case {@link GenerationFluidFilter} lets through. Geode and structure fluid
 *       ticks are dropped because they are not single enclosed cave sources.</li>
 *   <li><b>Gravity blocks are frozen (M36.8).</b> {@code getBlockTicks()} is wrapped the same way:
 *       a {@link net.minecraft.world.level.block.Fallable} block tick that generation explicitly
 *       schedules ({@code SimpleBlockFeature#scheduleTick} or any ported feature) is dropped, so a
 *       sand/gravel/concrete-powder world generated here has exactly no physics tick - the vanilla
 *       desert behaviour. {@link GravityTickGuard} owns the decision;
 *       {@code FallingBlock.updateShape} still schedules a normal live tick on the first
 *       player-caused neighbour update, so placing one block still collapses the column like
 *       vanilla.</li>
 *   <li><b>Other dimensions are untouched.</b> The overworld, nether, end, the 43 hand-built G
 *       dimensions and every {@code /infinity test} dimension keep vanilla worldgen side effects,
 *       including the amplified "mountain" and nether presets the user asked to preserve.</li>
 * </ul>
 *
 * <h2>M36.8: out-of-bounds writes and the POI log storm</h2>
 *
 * <p>The 2026-11-22 00:24 incident was not a side-effect problem but an <b>out-of-bounds</b> one:
 * {@code WorldGenRegion#setBlock} never checks the y of the position. Writing at {@code y = -66} with
 * {@code min_y = -64} makes {@code ProtoChunk#setBlockState} return {@code VOID_AIR} (nothing stored)
 * but {@code WorldGenRegion} still stores the pending block entity in the chunk NBT and still calls
 * {@code level.updatePOIOnBlockStateChange(pos, oldState, newState)} unconditionally (line 335 of the
 * 26.3 source). If either state has a POI type, that queues {@code PoiManager#add}, whose
 * {@code SectionStorage#getOrCreate} throws {@code IllegalArgumentException: sectionPos out of
 * bounds}. One exception is ~180 lines of stack trace: 1,219 of them in 2 MB of log, 1.1 GB in 84 s,
 * and the watchdog killed the server while the main thread was inside the log flush
 * ({@code crash-2026-11-22_00.24.18-server.txt}). The bound is checked at {@code setBlock} HEAD and
 * the write is dropped, which is byte-for-byte what the proto-chunk path already did - minus the two
 * live-level side effects (dummy block entity + POI task) that cannot work outside build height.
 *
 * <h2>Signature check</h2>
 *
 * <p>26.3 {@code WorldGenRegion} has exactly one {@code setBlock}:
 * {@code public boolean setBlock(BlockPos, BlockState, int, int)}, so pinning the name is safe. The
 * flag argument is the first {@code int} argument ({@code ordinal = 0}). {@code getBlockTicks()} and
 * {@code getFluidTicks()} are the two ordinary accessors the conversion in the class above names.
 */
@Mixin(WorldGenRegion.class)
public abstract class WorldGenRegionMixin {

    @ModifyVariable(method = "setBlock", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1)
    private int infinity$silentGenerationWrite(int updateFlags) {
        if (!InfinityConfig.worldgenSilentUpdates()) {
            return updateFlags;
        }
        WorldGenRegion region = (WorldGenRegion) (Object) this;
        if (!RandomDimensions.isRandomDimension(region)) {
            return updateFlags;
        }
        // Proto-chunk-equivalent write: no neighbour updates, no onPlace, no block-entity side
        // effects. UPDATE_CLIENTS / UPDATE_KNOWN_SHAPE / UPDATE_SUPPRESS_DROPS are left alone.
        return (updateFlags & ~Block.UPDATE_NEIGHBORS)
                | Block.UPDATE_SKIP_ON_PLACE
                | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
    }

    /**
     * Drops a world-generation write that targets a y outside the level's build height.
     *
     * <p>Unconditional (no config switch): this is a correctness fix, not a gameplay policy. Vanilla
     * already drops such writes through {@code ProtoChunk#setBlockState} returning {@code VOID_AIR};
     * the live-chunk path (a feature spilling into a generated neighbour) would otherwise store a
     * dummy block entity outside the world and queue a POI task for a section the POI storage does not
     * contain, which throws on the next main-thread poll. See {@link BoundsGuard#shouldDropWrite}.
     *
     * <p>The check itself is two comparisons; the mixin returns on its first line for every
     * non-random dimension, so the overworld/nether/end/G dimensions and test dimensions keep vanilla
     * behaviour (vanilla itself never asks for an out-of-bounds write from a correct structure, so
     * there is nothing to preserve).
     */
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$dropOutOfBoundsWrite(BlockPos pos, BlockState state, int updateFlags,
                                               int updateLimit,
                                               CallbackInfoReturnable<Boolean> cir) {
        WorldGenRegion region = (WorldGenRegion) (Object) this;
        if (RandomDimensions.isRandomDimension(region)
                && BoundsGuard.shouldDropWrite(region.getMinY(), region.getHeight(), pos.getY())) {
            BoundsGuard.recordWriteDrop(region, pos);
            cir.setReturnValue(false);
        }
    }

    /**
     * Filters the fluid ticks world generation schedules in a random dimension down to single
     * enclosed cave sources; see {@link GenerationFluidFilter}.
     *
     * <p>{@code WorldGenRegion#getFluidTicks()} is the only route a feature or a structure piece has
     * to scheduling a fluid tick during generation ({@code ScheduledTickAccess#scheduleTick} forwards
     * here), so wrapping it covers {@code SpringFeature}, {@code GeodeFeature} and structure lava in
     * one place. The wrapper allocates once per call; generation asks for this accessor a handful of
     * times per chunk, not per tick.
     */
    @Inject(method = "getFluidTicks", at = @At("RETURN"), cancellable = true, require = 1)
    private void infinity$filterGenerationFluidTicks(
            CallbackInfoReturnable<LevelTickAccess<Fluid>> cir) {
        if (!InfinityConfig.worldgenSilentFluidTicks()) {
            return;
        }
        WorldGenRegion region = (WorldGenRegion) (Object) this;
        if (!RandomDimensions.isRandomDimension(region)) {
            return;
        }
        LevelTickAccess<Fluid> original = cir.getReturnValue();
        if (original != null) {
            cir.setReturnValue(new GenerationFluidFilter.Filtered(original, region));
        }
    }

    /**
     * Filters the block ticks world generation schedules in a random dimension: gravity blocks that a
     * feature/structure explicitly schedules are dropped when configured (M36.8). The inert
     * cave air tick from LakeFeature is filtered independently of the gravity setting.
     *
     * <p>This is the block-tick analogue of {@code getFluidTicks()} above and the only route a ported
     * 20w14 feature has to scheduling a block tick during generation. Vanilla's {@code ProtoChunk}
     * never runs {@code onPlace}, so a generated sand block normally has no tick at all; a feature
     * that calls {@code scheduleTick} explicitly would still land the tick in the chunk's tick
     * container and fire it as soon as the chunk starts ticking - one tilt of a sand world away from
     * the M36.7 avalanche. See {@link GravityTickGuard}.
     */
    @Inject(method = "getBlockTicks", at = @At("RETURN"), cancellable = true, require = 1)
    private void infinity$filterGenerationBlockTicks(
            CallbackInfoReturnable<LevelTickAccess<Block>> cir) {
        WorldGenRegion region = (WorldGenRegion) (Object) this;
        if (!RandomDimensions.isRandomDimension(region)) {
            return;
        }
        LevelTickAccess<Block> original = cir.getReturnValue();
        if (original != null) {
            cir.setReturnValue(new GravityTickGuard.GenerationFilter(original, region));
        }
    }

    /**
     * Deterministically thins structure-placed worldgen {@link Mob} entities in packed dimensions
     * so stacked structures with persistent template mobs (bastion, mansion, end city, monument)
     * do not multiply entities across vertical copies. Non-mob entities (item frames, chest
     * minecarts) are never dropped.
     */
    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$thinPackedWorldGenMobs(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!(entity instanceof Mob)) {
            return;
        }
        WorldGenRegion region = (WorldGenRegion) (Object) this;
        ServerLevel level = region.getLevel();
        if (level == null || level.getChunkSource() == null) {
            return;
        }
        if (!(level.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator generator)
                || !generator.packedVoid()) {
            return;
        }
        if (!PackedStructures.isStripHeavyEnabled(generator.packedDimensionId())) {
            return;
        }
        Entity root = entity.getRootVehicle();
        BlockPos pos = root != null ? root.blockPosition() : entity.blockPosition();
        if (!PackedTesting.shouldKeepWorldGenMob(true, pos.getX(), pos.getY(), pos.getZ(),
                PackedTuning.worldGenMobOneIn())) {
            cir.setReturnValue(false);
        }
    }
}
