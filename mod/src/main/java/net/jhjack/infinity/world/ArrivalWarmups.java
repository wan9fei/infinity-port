package net.jhjack.infinity.world;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.portal.ArrivalPortal;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * Server-thread queue. Registration and the landing scan share one budget across
 * teams. The server's chunk scheduler owns generation, lighting and disk IO.
 * Never use getChunkFuture on the server thread: in 26.3 it may managedBlock.
 */
final class ArrivalWarmups {
    // One FULL border around the initial 3x3 makes all nine chunks sendable.
    // A 3x3 FULL area alone leaves only its center eligible for PlayerChunkSender.
    private static final int KEEPALIVE = 8; // PLAYER_SPAWN is loading-only and expires after 20 ticks.
    // Final minute, 30 s of fault tolerance and a grace period for cleanup.
    private static final int EXPIRE = 2100;
    private static final long MS = 1_000_000L;
    private final DimensionManager manager;
    private final Map<Integer, Job> jobs = new LinkedHashMap<>();
    private final ArrayDeque<Job> active = new ArrayDeque<>();
    private final ArrayDeque<Job> expanding = new ArrayDeque<>();
    private final LinkedHashMap<Integer, Job> landed = new LinkedHashMap<>();
    private int lastRelease = -3;
    private long start;
    private int busyTicks, cooldown;

    ArrivalWarmups(DimensionManager manager) {
        this.manager = manager;
    }

    private static final class Job {
        final int id, requested;
        final long started = System.nanoTime();
        List<Integer> biomes;
        int index, renewed, lastRequest, radius, complete;
        ServerLevel level;
        BlockPos origin;
        ChunkPos center;
        Set<ChunkPos> anchors = Set.of();
        ArrivalPortal.LandingScan scan;
        boolean ready, failed;

        Job(int id, int tick) {
            this.id = id;
            lastRequest = requested = tick;
        }

        void resize(int tick, int next) {
            var chunks = level.getChunkSource();
            var nextAnchors = next == radius ? anchors : ticketCenters(center, next);
            int currentSize = minimumRadius(radius), nextSize = minimumRadius(next);
            // Add before removing. Never create a hole, even on view-distance changes.
            for (var pos : nextAnchors) {
                chunks.addTicketWithRadius(TicketType.PLAYER_SPAWN, pos, nextSize);
            }
            if (next != radius) {
                for (var pos : anchors) {
                    if (nextSize != currentSize || !nextAnchors.contains(pos)) {
                        chunks.removeTicketWithRadius(TicketType.PLAYER_SPAWN, pos, currentSize);
                    }
                }
                anchors = nextAnchors;
            }
            radius = next;
            complete = Math.min(complete, next);
            renewed = tick;
        }

        void release() {
            if (center != null) {
                for (var pos : anchors) {
                    level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SPAWN, pos, minimumRadius(radius));
                }
                anchors = Set.of();
                InfinityMod.LOGGER.info("[warmup] released id={} fullRadius={} requestedRadius={} ready={}",
                        id, complete, radius, ready);
                center = null;
            }
        }

        boolean loaded(int minimum) {
            if (radius < minimum) return false;
            var chunks = level.getChunkSource();
            // Verify the whole minimum square at FULL and its interior at sendable.
            // Never let optional outer rings delay a transfer.
            for (int dx = -minimum; dx <= minimum; dx++) {
                for (int dz = -minimum; dz <= minimum; dz++) {
                    int x = center.x() + dx, z = center.z() + dz;
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == minimum) {
                        if (chunks.getChunkNow(x, z) == null) return false;
                    } else if (chunks.chunkMap.getChunkToSend(ChunkPos.pack(x, z)) == null) {
                        return false;
                    }
                }
            }
            complete = Math.max(complete, minimum);
            return true;
        }

        // Previous squares remain covered by the ticket grid. Only
        // poll the perimeter of the next ring, at most 8 * view-distance lookups.
        boolean ringLoaded() {
            if (complete >= radius) return true;
            var chunks = level.getChunkSource();
            int x = center.x(), z = center.z(), r = complete + 1;
            for (int i = -r; i < r; i++) {
                if (chunks.getChunkNow(x + i, z - r) == null
                        || chunks.getChunkNow(x + r, z + i) == null
                        || chunks.getChunkNow(x - i, z + r) == null
                        || chunks.getChunkNow(x - r, z - i) == null) return false;
            }
            return ++complete == radius;
        }
    }

    void request(int id) {
        int tick = manager.server().getTickCount();
        // A fast return may reuse the exact same ticket key. Finish the old ownership first.
        Job previous = landed.remove(id);
        if (previous != null) previous.release();
        Job job = jobs.get(id);
        if (job != null) {
            job.lastRequest = tick;
            return;
        }
        job = new Job(id, tick);
        jobs.put(id, job);
        active.addLast(job);
        InfinityMod.LOGGER.info("[warmup] queued id={} tick={}", id, job.requested);
    }

    boolean ready(int id) {
        Job job = jobs.get(id);
        if (job == null || !job.ready) return false;
        if (job.loaded(minimumRadius(viewRadius()))
                && SpawnFinder.isLandingSafe(job.level, manager.cachedSpawn(id))) return true;
        // The destination may also have been visited or edited during the countdown.
        job.ready = false;
        job.scan = null;
        job.complete = 0;
        expanding.remove(job);
        active.addLast(job);
        return false;
    }

    boolean failed(int id) {
        Job job = jobs.get(id);
        return job != null && job.failed;
    }

    boolean hasJobs() {
        return !jobs.isEmpty() || !landed.isEmpty();
    }

    void cancel(int id) {
        Job job = jobs.remove(id);
        if (job == null) return;
        active.remove(job);
        expanding.remove(job);
        if (job.ready && job.radius > 3 && job.level != null && !job.level.players().isEmpty()) {
            // Switching three teams on the same tick already replaces six player trackers.
            // Keep the loading-only ticket while the regular view tickets take over.
            job.lastRequest = manager.server().getTickCount();
            landed.put(id, job);
        } else {
            job.release();
        }
    }

    static boolean dueForRelease(int tick, int arrival, int previous) {
        return tick - arrival >= 3 && tick - previous >= 3;
    }

    private void releaseLanded(int tick) {
        var head = landed.firstEntry().getValue();
        if (dueForRelease(tick, head.lastRequest, lastRelease)) {
            landed.pollFirstEntry();
            head.release();
            lastRelease = tick;
        }
        // A long queue of teams must not time out at once.
        for (Job job : landed.values()) {
            if (tick - job.renewed >= KEEPALIVE) job.resize(tick, job.radius);
        }
    }

    void clear() {
        jobs.values().forEach(Job::release);
        landed.values().forEach(Job::release);
        landed.clear();
        jobs.clear();
        active.clear();
        expanding.clear();
    }

    void beginTick() {
        long now = System.nanoTime();
        if (!jobs.isEmpty() && start != 0 && now - start > 65 * MS) cooldown = 6;
        start = now;
    }

    private int viewRadius() {
        return Math.clamp(manager.server().getPlayerList().getViewDistance(), 1, 32);
    }

    static int minimumRadius(int view) { return Math.min(view, 2); }

    /**
     * A radius-16 loading ticket drives the centre to level 17, far stronger than the
     * player's level 31. Removing that ticket rebuilds the distance graph in one tick.
     * Keep all ticket sources at player strength. Each covers a 3x3 sendable interior
     * and a 5x5 FULL square. Offset the outermost centres to stop exactly at the view.
     */
    static Set<ChunkPos> ticketCenters(ChunkPos center, int radius) {
        if (radius <= 2) return Set.of(center);
        int bound = radius - 2;
        Set<ChunkPos> result = new LinkedHashSet<>();
        for (int dx = -bound; dx <= bound; dx++) {
            if (Math.abs(dx) != bound && dx % 3 != 0) continue;
            for (int dz = -bound; dz <= bound; dz++) {
                if (Math.abs(dz) != bound && dz % 3 != 0) continue;
                result.add(new ChunkPos(center.x() + dx, center.z() + dz));
            }
        }
        return result;
    }

    static int nextRadius(int radius, int complete, int view) {
        if (radius > view) return view;
        if (radius < minimumRadius(view)) return minimumRadius(view);
        return complete >= radius ? Math.min(view, radius + 1) : radius;
    }

    static boolean canExpand(boolean basePending, int cooldown, long elapsed, long average) {
        return !basePending && cooldown == 0 && elapsed < 34 * MS && average < 38 * MS;
    }

    static long budgetNanos(long elapsed) {
        return Math.clamp(39 * MS - elapsed, 0L, 5 * MS);
    }

    void tick() {
        if (!landed.isEmpty()) releaseLanded(manager.server().getTickCount());
        if (jobs.isEmpty()) return;
        int tick = manager.server().getTickCount();
        int view = viewRadius();
        if (cooldown > 0) cooldown--;
        for (var it = jobs.values().iterator(); it.hasNext();) {
            Job job = it.next();
            if (tick - job.lastRequest >= EXPIRE) {
                job.release();
                active.remove(job);
                expanding.remove(job);
                it.remove();
            } else if (job.center != null) {
                int cap = Math.clamp(job.radius, minimumRadius(view), view);
                if (job.radius != cap || tick - job.renewed >= KEEPALIVE) job.resize(tick, cap);
            }
        }
        long now = System.nanoTime();
        long budget = budgetNanos(now - start);
        // An already overloaded server must still make progress on the minimum.
        // Allow one bounded step every fourth busy tick, never an extra ring.
        boolean rescue = budget == 0 && !active.isEmpty() && ++busyTicks >= 4;
        if (rescue || budget > 0 || active.isEmpty()) busyTicks = 0;
        long deadline = now + (rescue ? MS / 2 : budget);
        // Round robin. Do not spin waiting for chunk workers, or create several
        // ServerLevels in a single tick.
        for (int n = active.size(); n > 0 && System.nanoTime() - deadline < 0; n--) {
            Job job = active.removeFirst();
            boolean creating = job.level == null && job.biomes != null && job.index >= job.biomes.size();
            long before = System.nanoTime();
            try {
                step(job, tick, deadline, minimumRadius(view));
                if (job.ready) {
                    expanding.addLast(job);
                    InfinityMod.LOGGER.info("[warmup] ready id={} tick={} elapsed={}t/{}ms spawn={}",
                            job.id, tick, tick - job.requested, (System.nanoTime() - job.started) / MS,
                            manager.cachedSpawn(job.id));
                } else {
                    active.addLast(job);
                }
            } catch (RuntimeException ex) {
                job.failed = true;
                job.release();
                InfinityMod.LOGGER.error("[warmup] failed id={}", job.id, ex);
            }
            long elapsed = System.nanoTime() - before;
            if (elapsed >= 12 * MS) {
                InfinityMod.LOGGER.info("[warmup] slow step id={} tick={} elapsed={}ms stage={}", job.id,
                        tick, elapsed / MS, creating ? "level" : job.level == null ? "registry" : "landing");
            }
            if (creating || rescue) break;
        }
        if (expanding.isEmpty() || !canExpand(!active.isEmpty(), cooldown, System.nanoTime() - start,
                manager.server().getAverageTickTimeNanos())) return;
        for (int n = expanding.size(); n > 0 && System.nanoTime() < deadline; n--) {
            Job job = expanding.removeFirst();
            expanding.addLast(job);
            if (job.complete >= view) continue;
            if (job.ringLoaded()) {
                if (job.complete == view) {
                    InfinityMod.LOGGER.info("[warmup] full view id={} radius={} tick={}", job.id, view, tick);
                } else {
                    job.resize(tick, nextRadius(job.radius, job.complete, view));
                    cooldown = 2;
                }
            }
            break; // At most one perimeter poll or expansion across all teams per tick.
        }
    }

    private void step(Job job, int tick, long deadline, int minimum) {
        if (job.biomes == null) {
            job.biomes = manager.warmupBiomes(job.id);
        } else if (job.index < job.biomes.size()) {
            int end = Math.min(job.biomes.size(), job.index + 3);
            manager.warmupBatch(job.id, job.biomes.subList(job.index, end));
            job.index = end;
        } else if (job.level == null) {
            job.level = manager.openForWarmup(job.id);
        } else if (job.center == null) {
            // Initializing the new level's distance manager is a separate unit of work.
            job.origin = manager.warmupOrigin(job.id);
            job.center = ChunkPos.containing(job.origin);
            job.resize(tick, minimum);
        } else if (job.loaded(minimum)) {
            if (job.scan == null) {
                job.scan = manager.warmupScan(job.level, job.id, job.origin);
                job.ready = job.scan == null;
            } else if (job.scan.advance(deadline)) {
                manager.finishWarmup(job.level, job.id, job.scan);
                job.ready = true;
            }
        }
    }
}
