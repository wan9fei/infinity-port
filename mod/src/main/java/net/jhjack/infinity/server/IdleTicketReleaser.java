package net.jhjack.infinity.server;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Releases the <b>permanent forced-chunk tickets</b> of a random dimension once nobody is inside it
 * (M38).
 *
 * <h2>Why this exists (measured, 2026-11-23)</h2>
 * A 100-hop relay stress test on the live server ("1 minute per hop, 2 new dimensions per hop")
 * measured the server's heap growing by <b>about 105 MB per visited dimension</b>, with
 * {@code levels} strictly {@code 20 + hops} and a {@code GC.class_histogram} showing
 * {@code LevelChunkSection x1.78M} / {@code PalettedContainer x3.56M} / {@code SavedTick x1.77M}.
 * At 8 GB that is a hard ceiling of ~75-80 dimensions, i.e. ~37-40 minutes of that play style.
 *
 * <p>The cause is not a broken unload chain: {@code ServerLevel#tick} calls
 * {@code ServerChunkCache#tick} unconditionally and the idle freeze only cancels
 * {@code tickChunk}/{@code tickNonPassenger}/{@code tickBlockEntities}. The cause is that
 * legacy versions forced each landing chunk permanently:
 *
 * <ul>
 *   <li>{@code InfinityCommands} ({@code /infinity goto}, {@code /infinity spawn}), {@code
 *       PendingTeleports} (portal arrival) and the relay handover all call
 *       {@code setChunkForced(x, z, true)};</li>
 *   <li>the only {@code setChunkForced(..., false)} in the whole mod is the
 *       {@link PerformanceGuard} quarantine branch, which normal play never reaches.</li>
 * </ul>
 *
 * <p>In 26.3 a forced chunk is ticket level 31 with <b>no timeout</b> and it is persisted. Because
 * {@code ChunkLevel.MAX_LEVEL} is 44, one ticket pins a {@code 27 x 27} square of
 * {@code ChunkHolder}s (25 at FULL plus 704 partially generated), and every holder pre-allocates a
 * full-height {@code LevelChunkSection[]} with two {@code PalettedContainer}s per section. That is
 * ~17.5k sections and tens of MB for a single landing chunk. The live server's idle dimensions
 * matched this exactly (729 holders each) while a view-distance-12 player area is only 625 chunks,
 * which rules out a player-ticket leak.
 *
 * <h2>What this class does</h2>
 * Once per server tick it looks at the random dimensions that have <b>no players</b>, counts how long
 * they have been empty, and when that reaches
 * {@link InfinityConfig#idleForcedChunkReleaseTicks()} it releases <b>every</b> forced ticket of that
 * dimension. The chunks then unload through the ordinary {@code ChunkMap} path (which saves them
 * first), so the sections, paletted containers and saved tick lists become collectable.
 *
 * <p>It releases <b>at most one dimension per tick</b> so a server that accumulated hundreds of idle
 * dimensions does not turn the release into an unload storm, and it never touches a dimension that
 * still has a player (the empty counter resets to zero on the first tick somebody is inside).
 *
 * <h2>Why it is safe to re-enter</h2>
 * Player arrivals use temporary {@link ArrivalTickets} or the portal implementation.
 * This cleanup is retained for existing worlds and explicit console preload commands.
 *
 * The level continues ticking until its unload queue is empty. Only then can the manager close
 * an idle prewarmed level and return its storage threads to the operating system.
 */
public final class IdleTicketReleaser {
    /** Bound only the compulsory part. Remaining work still runs while the server has time. */
    public static int forcedUnloads(int vanilla) {
        return Math.min(vanilla, 12);
    }


    /**
     * How many consecutive empty ticks each random dimension has seen.
     *
     * <p>Keyed by the level's dimension key rather than by the {@code ServerLevel} instance: a level
     * object is rebuilt when its registry entry is re-registered, and the counter is about the
     * <i>dimension</i>, not about one Java object.
     */
    private static final Map<ResourceKey<Level>, Integer> EMPTY_TICKS = new HashMap<>();

    /** Dimensions whose forced tickets have already been released while they stayed empty. */
    private static final Map<ResourceKey<Level>, Boolean> RELEASED = new HashMap<>();

    /** Logged-once set, so a busy server does not print one line per release per dimension. */
    private static int releasedTotal;

    private IdleTicketReleaser() {}

    /** Total forced tickets released this session (diagnostics; {@code /infinity perf tickets}). */
    public static int releasedTotal() {
        return releasedTotal;
    }

    /** The empty-tick counter of one dimension (diagnostics / tests). */
    public static int emptyTicks(ServerLevel level) {
        if (level == null) {
            return 0;
        }
        Integer value = EMPTY_TICKS.get(level.dimension());
        return value == null ? 0 : value;
    }

    /** Whether this dimension's tickets were already released while it was empty. */
    public static boolean alreadyReleased(ServerLevel level) {
        return level != null && Boolean.TRUE.equals(RELEASED.get(level.dimension()));
    }

    /** Forgets every per-dimension counter (server stop, and the unit test). */
    public static void forget(ResourceKey<Level> key) {
        EMPTY_TICKS.remove(key);
        RELEASED.remove(key);
    }

    public static void reset() {
        EMPTY_TICKS.clear();
        RELEASED.clear();
        releasedTotal = 0;
    }

    /** {@code ServerTickEvents.END_SERVER_TICK}. */
    public static void onEndServerTick(MinecraftServer server) {
        if (server == null || (!InfinityConfig.releaseIdleForcedChunks() && InfinityConfig.idleDimensionLimit() == 0)) {
            return;
        }
        int threshold = InfinityConfig.idleForcedChunkReleaseTicks();
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            return;
        }
        // One release per tick: a server that accumulated hundreds of idle dimensions must drain its
        // unload queue gradually instead of turning this into an unload storm.
        boolean releasedThisTick = false;
        // The manager's own map, not MinecraftServer.levels: a freshly built level only shows up in
        // the vanilla map after the deferred end-of-tick flush (measured 2026-11-23: a level created
        // by /infinity goto was still missing from it minutes later, which made this hook skip
        // exactly the dimensions it exists for).
        for (ServerLevel level : manager.builtLevels()) {
            if (level == null || !RandomDimensions.isRandomDimension(level)) {
                continue;
            }
            ResourceKey<Level> key = level.dimension();
            boolean empty = level.players().isEmpty();
            int ticks = advance(EMPTY_TICKS.getOrDefault(key, 0), empty);
            if (!empty) {
                EMPTY_TICKS.put(key, 0);
                RELEASED.remove(key);
                continue;
            }
            EMPTY_TICKS.put(key, ticks);
            if (!InfinityConfig.releaseIdleForcedChunks() || releasedThisTick
                    || !shouldRelease(ticks, threshold, level.getForceLoadedChunks().size(),
                            alreadyReleased(level))) {
                continue;
            }
            int released = releaseAll(level);
            RELEASED.put(key, Boolean.TRUE);
            releasedThisTick = true;
            if (released > 0) {
                releasedTotal += released;
                Integer id = DimensionManager.idFromKey(key);
                InfinityMod.LOGGER.info("[perf] released {} forced chunk ticket(s) of idle dimension {} "
                                + "after {} empty tick(s); its chunks can unload now",
                        released, id == null ? key.identifier() : id, ticks);
            }
        }
    }

    /**
     * The pure empty-tick counter transition.
     *
     * @param current the counter before this tick
     * @param empty   whether the dimension has no players right now
     * @return {@code 0} when somebody is inside, otherwise {@code current + 1} (saturating)
     */
    public static int advance(int current, boolean empty) {
        if (!empty) {
            return 0;
        }
        return current == Integer.MAX_VALUE ? current : current + 1;
    }

    /**
     * The pure release decision.
     *
     * @param emptyTicks     consecutive ticks with no player inside
     * @param threshold      {@code idleForcedChunkReleaseTicks}
     * @param forcedChunks   how many forced chunks the dimension still has
     * @param alreadyReleased whether this dimension was already drained during the current empty spell
     * @return {@code true} when this tick should release the dimension's forced tickets
     */
    public static boolean shouldRelease(int emptyTicks, int threshold, int forcedChunks,
                                        boolean alreadyReleased) {
        if (forcedChunks <= 0) {
            // Nothing to release: do not spend the one-release-per-tick budget on it.
            return false;
        }
        if (alreadyReleased) {
            // A dimension can force-load a new chunk while it is empty (a queued teleport, a command);
            // releasing it again would fight that, so the next release waits for a new empty spell.
            return false;
        }
        return emptyTicks >= Math.max(1, threshold);
    }

    /**
     * Releases every forced chunk of {@code level}.
     *
     * @return how many tickets were actually removed
     */
    private static int releaseAll(ServerLevel level) {
        int released = 0;
        try {
            long[] forced = level.getForceLoadedChunks().toLongArray();
            for (long value : forced) {
                if (level.setChunkForced(ChunkPos.getX(value), ChunkPos.getZ(value), false)) {
                    released++;
                }
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[perf] could not release the forced chunks of {}: {}",
                    level.dimension().identifier(), t.toString());
        }
        return released;
    }
}
