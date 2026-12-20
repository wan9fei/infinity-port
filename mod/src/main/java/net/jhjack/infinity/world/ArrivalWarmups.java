package net.jhjack.infinity.world;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final int SEND_RADIUS = 1;
    private static final int RADIUS = SEND_RADIUS + 1;
    private static final int KEEPALIVE = 8; // PLAYER_SPAWN is loading-only and expires after 20 ticks.
    private static final int EXPIRE = 900;
    private static final long MS = 1_000_000L;
    private final DimensionManager manager;
    private final Map<Integer, Job> jobs = new LinkedHashMap<>();
    private final ArrayDeque<Job> active = new ArrayDeque<>();
    private long start;

    ArrivalWarmups(DimensionManager manager) {
        this.manager = manager;
    }

    private static final class Job {
        final int id, requested;
        final long started = System.nanoTime();
        List<Integer> biomes;
        int index, renewed;
        ServerLevel level;
        BlockPos origin;
        ChunkPos center;
        ArrivalPortal.LandingScan scan;
        boolean ready, failed;

        Job(int id, int tick) {
            this.id = id;
            requested = tick;
        }

        void renew(int tick) {
            level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SPAWN, center, RADIUS);
            renewed = tick;
        }

        void release() {
            if (center != null) {
                level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SPAWN, center, RADIUS);
                center = null;
            }
        }

        boolean loaded() {
            var chunks = level.getChunkSource();
            // FULL alone is not enough. ChunkHolder also waits for its lighting
            // dependencies before PlayerChunkSender may put the chunk on the wire.
            for (int x = center.x() - SEND_RADIUS; x <= center.x() + SEND_RADIUS; x++) {
                for (int z = center.z() - SEND_RADIUS; z <= center.z() + SEND_RADIUS; z++) {
                    if (chunks.chunkMap.getChunkToSend(ChunkPos.pack(x, z)) == null) return false;
                }
            }
            return true;
        }
    }

    void request(int id) {
        if (jobs.containsKey(id)) return;
        Job job = new Job(id, manager.server().getTickCount());
        jobs.put(id, job);
        active.addLast(job);
        InfinityMod.LOGGER.info("[warmup] queued id={} tick={}", id, job.requested);
    }

    boolean ready(int id) {
        Job job = jobs.get(id);
        if (job == null || !job.ready) return false;
        if (job.loaded() && SpawnFinder.isLandingSafe(job.level, manager.cachedSpawn(id))) return true;
        // The destination may also have been visited or edited during the countdown.
        job.ready = false;
        job.scan = null;
        active.addLast(job);
        return false;
    }

    boolean failed(int id) {
        Job job = jobs.get(id);
        return job != null && job.failed;
    }

    void cancel(int id) {
        Job job = jobs.remove(id);
        if (job == null) return;
        active.remove(job);
        job.release();
    }

    void clear() {
        jobs.values().forEach(Job::release);
        jobs.clear();
        active.clear();
    }

    void beginTick() { start = System.nanoTime(); }

    static long budgetNanos(long elapsed) {
        return Math.clamp(39 * MS - elapsed, 0L, 5 * MS);
    }

    void tick() {
        if (jobs.isEmpty()) return;
        int tick = manager.server().getTickCount();
        for (var it = jobs.values().iterator(); it.hasNext();) {
            Job job = it.next();
            if (tick - job.requested >= EXPIRE) {
                job.release();
                active.remove(job);
                it.remove();
            } else if (job.center != null && tick - job.renewed >= KEEPALIVE) {
                job.renew(tick);
            }
        }
        long now = System.nanoTime();
        long deadline = now + budgetNanos(now - start);
        // Round robin. Do not spin waiting for chunk workers, or create several
        // ServerLevels in a single tick.
        for (int n = active.size(); n > 0 && System.nanoTime() - deadline < 0; n--) {
            Job job = active.removeFirst();
            boolean creating = job.level == null && job.biomes != null && job.index >= job.biomes.size();
            long before = System.nanoTime();
            try {
                step(job, tick, deadline);
                if (job.ready) {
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
            if (creating) break;
        }
    }

    private void step(Job job, int tick, long deadline) {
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
            job.renew(tick);
        } else if (job.loaded()) {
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
