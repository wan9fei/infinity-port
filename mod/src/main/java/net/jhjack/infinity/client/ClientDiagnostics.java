package net.jhjack.infinity.client;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Client-side frame/memory diagnostic stream for the "random dimension runs at 0-2 FPS" report.
 *
 * <h2>Why client-side</h2>
 * The server-side {@code -Dinfinity.debug.perf=true} probe shows those chunks generate in 1-50 ms and
 * dim 73/74 have no shape features at all, so worldgen is not the cost. What remains is the client:
 * block-entity / light updates, entity or particle spam, chunk meshing backlog, or plain heap
 * pressure. This class samples the client once per 5 s and prints one line that separates those
 * causes, because each of them has a different field that moves.
 *
 * <h2>Switches</h2>
 * <ul>
 *   <li>{@code -Dinfinity.debug.client=true} - everything below. Read once at class initialisation;
 *       without it the tick handler is a single boolean check.</li>
 *   <li>{@code -Dinfinity.debug.render=true} - the existing {@code [render-debug]} lines
 *       ({@link RenderDiagnostics}); they are already one-shot per dimension and are not repeated
 *       here.</li>
 * </ul>
 *
 * <h2>The periodic line (exactly one per 100 ticks = 5 s)</h2>
 * <pre>
 * [client-diag] dim=infinity:dim_73 fps=2 particles=812 entities=137 blockEntities=41
 *               loadedChunks=441 renderDistance=12 heap=2031/8192 MB gc=97
 * </pre>
 * Fields, all measured with 26.3 APIs (verified with {@code javap} against
 * {@code minecraft-merged.jar}; see {@code docs/research/30-client-diagnostics.md}):
 * <ul>
 *   <li>{@code dim} - {@code ResourceKey#identifier()} of the current level;</li>
 *   <li>{@code fps} - {@link Minecraft#getFps()} ({@code Window} in 26.3 has no framerate getter);
 *       </li>
 *   <li>{@code particles} - live particles, summed from {@code ParticleEngine}'s private
 *       {@code Map<ParticleRenderType, ParticleGroup<?>>} via reflection, because the only public
 *       accessor {@code ParticleEngine#countParticles()} returns a debug <i>string</i> with no
 *       separators ({@code shorthand + size + "T" + total}), not a number;</li>
 *   <li>{@code entities} - {@link ClientLevel#entitiesForRendering()} (the client has no public
 *       {@code getEntities()}; the {@code EntityGetter} accessor is protected);</li>
 *   <li>{@code blockEntities} - sum of {@link LevelChunk#getBlockEntities()} over the loaded chunks
 *       within {@value #MAX_BLOCK_ENTITY_SCAN_RADIUS} chunks of the player (the client exposes no
 *       global block-entity list);</li>
 *   <li>{@code loadedChunks} - {@link ClientChunkCache#getLoadedChunksCount()};</li>
 *   <li>{@code renderDistance} - {@link Options#getEffectiveRenderDistance()} (client and server
 *       view distance already clamped together);</li>
 *   <li>{@code heap} - {@code Runtime.totalMemory() - freeMemory()} / {@code maxMemory()}, i.e.
 *       roughly {@code -Xmx};</li>
 *   <li>{@code gc} - sum of {@link GarbageCollectorMXBean#getCollectionCount()} over every collector.
 *       </li>
 * </ul>
 *
 * <h2>Additional lines (only when they carry information)</h2>
 * <ul>
 *   <li>{@code [client-diag] hooks ...} - lightmap render/rebuild counts, sky-colour hook calls and
 *       culled particles, once per 5 s if any of them is non-zero. A WARN follows when the lightmap
 *       rebuilds on (almost) every render call: with the vanilla
 *       {@code LightmapRenderStateExtractor} the state is dirty once per client tick, so more than
 *       ~100 rebuilds per 5 s means the cancellation in {@code LightmapMixin} broke the
 *       {@code needsUpdate} handshake and the 16x16 texture is rebuilt per frame (a real bug).</li>
 *   <li>{@code [client-diag] particles culled=...} - {@code ParticleCullingMixin} drops, once per
 *       5 s if above zero.</li>
 *   <li>{@code [client-diag] WARN low fps ...} - at most once per 5 s, with the same fields plus the
 *       measurable top contributors: particle count by render type, entity count by type (top 5),
 *       visible/nearby section count, section compile-queue length, free buffer count, graphics
 *       preset, particle setting and whether Sodium is installed.</li>
 *   <li>{@code [client-diag] WARN heap pressure ...} - once per dimension when used/max exceeds 90%.
 *       Deliberately does <b>not</b> call {@code System.gc()}: forcing a full GC at that point only
 *       turns a slow frame into a multi-second freeze.</li>
 *   <li>{@code [client-diag] dimension change old=... new=... heap=...} - every level change, plus a
 *       WARN listing any heap <i>pool</i> above 85% right after the change.</li>
 *   <li>{@code [client-diag] start ...} - one-shot, first client tick: {@code -Xmx}, max heap, GC
 *       names, render distance, graphics preset, Sodium presence.</li>
 * </ul>
 *
 * <p>All sampling happens on the client/render thread (client ticks and the render hooks this class
 * is fed from), so the counters are plain {@link AtomicLong}s rather than locks. The class is
 * defensive throughout: a failing probe logs once and never breaks a tick, and the reflection used
 * for the particle map is optional - if it is refused, {@code particles=-1} and the breakdown says
 * so.
 */
@Environment(EnvType.CLIENT)
public final class ClientDiagnostics {

    /** {@code -Dinfinity.debug.client=true} turns the whole stream on. */
    public static final String PROPERTY = "infinity.debug.client";

    /** Read once, as required: the per-tick gate is a single static boolean read. */
    public static final boolean ENABLED = Boolean.getBoolean(PROPERTY);

    /** One line per 100 client ticks; client ticks are fixed at 20/s, so this is 5 s. */
    public static final int INTERVAL_TICKS = 100;

    /** Below this FPS the extra WARN with the top contributors is printed. */
    private static final int LOW_FPS = 10;

    /** At most one low-FPS WARN per 5 s, as the low-FPS WARN and the periodic line would overlap. */
    private static final long LOW_FPS_WARN_MILLIS = 5_000L;

    /** Overall heap ratio that triggers the once-per-dimension watchdog WARN. */
    private static final double HEAP_WARN_RATIO = 0.90D;

    /** Per-pool heap ratio that triggers the WARN after a dimension change. */
    private static final double POOL_WARN_RATIO = 0.85D;

    /** How many entries of a "by type" breakdown are printed. */
    private static final int TOP_N = 5;

    /** Caps the entity pass so a pathological entity count cannot stall the client. */
    private static final int MAX_ENTITY_SCAN = 20_000;

    /** Block-entity scan radius in chunks; also bounds the per-sample work. */
    private static final int MAX_BLOCK_ENTITY_SCAN_RADIUS = 24;

    private static final long MEBIBYTE = 1024L * 1024L;

    private static final AtomicLong LIGHTMAP_RENDERS = new AtomicLong();
    private static final AtomicLong LIGHTMAP_REBUILDS = new AtomicLong();
    private static final AtomicLong LIGHTMAP_BY_NEEDS_UPDATE = new AtomicLong();
    private static final AtomicLong LIGHTMAP_BY_SPEC_CHANGE = new AtomicLong();
    private static final AtomicLong SKY_COLOUR_CALLS = new AtomicLong();
    private static final AtomicLong CULLED_PARTICLES = new AtomicLong();

    /** The private {@code ParticleEngine#particles} map; {@code null} until resolved. */
    private static volatile Field particleGroupsField;
    private static volatile boolean particleProbeFailed;

    private static boolean startupLogged;
    private static boolean errorLogged;
    private static boolean lightmapPerFrameWarned;
    private static boolean heapWarnedForDimension;
    private static long ticks;
    private static long lastLowFpsWarnMillis;

    /** Last dimension seen; {@code null} means "no level" (also the initial state). */
    private static ResourceKey<Level> lastDimension;

    private ClientDiagnostics() {}

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    /** Called once from {@code InfinityClient#onInitializeClient}. */
    public static void start() {
        if (!ENABLED) {
            return;
        }
        InfinityMod.LOGGER.info(
                "[client-diag] armed (-D{}=true): one line per {} client ticks (5 s), plus a WARN "
                        + "below {} FPS and at >90% heap",
                PROPERTY, INTERVAL_TICKS, LOW_FPS);
    }

    /** {@code ClientTickEvents.END_CLIENT_TICK} handler; the only entry point into this class. */
    public static void onClientTick(Minecraft client) {
        if (!ENABLED || client == null) {
            return;
        }
        try {
            if (!startupLogged) {
                startupLogged = true;
                logStartup(client);
            }
            trackDimension(client);
            ClientLevel level = client.level;
            if (level == null) {
                return;
            }
            if (++ticks % INTERVAL_TICKS != 0L) {
                return;
            }
            sample(client, level);
        } catch (Throwable t) {
            // Diagnostics must never take the game down; report once, then stay quiet.
            if (!errorLogged) {
                errorLogged = true;
                InfinityMod.LOGGER.warn(
                        "[client-diag] sampling failed (further failures suppressed): {}", t.toString());
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Hooks fed by the client mixins (no-ops unless the property is set)
    // ---------------------------------------------------------------------------------------

    /** One {@code Lightmap#render} call (vanilla returns early unless the state is dirty). */
    public static void noteLightmapRender() {
        if (ENABLED) {
            LIGHTMAP_RENDERS.incrementAndGet();
        }
    }

    /** One lightmap rebuild in {@code LightmapMixin}; {@code needsUpdate} tells the two causes apart. */
    public static void noteLightmapRebuild(boolean needsUpdate) {
        if (!ENABLED) {
            return;
        }
        LIGHTMAP_REBUILDS.incrementAndGet();
        (needsUpdate ? LIGHTMAP_BY_NEEDS_UPDATE : LIGHTMAP_BY_SPEC_CHANGE).incrementAndGet();
    }

    /** One {@code SkyRenderer#extractRenderState} sky-colour hook call (once per frame). */
    public static void noteSkyColourHook() {
        if (ENABLED) {
            SKY_COLOUR_CALLS.incrementAndGet();
        }
    }

    /** One particle dropped by {@code ParticleCullingMixin}. */
    public static void noteCulledParticle() {
        if (ENABLED) {
            CULLED_PARTICLES.incrementAndGet();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Sampling
    // ---------------------------------------------------------------------------------------

    /** Everything one 5 s sample collects; built once so the periodic line and the WARN agree. */
    private record Sample(
            String dimension,
            int fps,
            long frameTimeNanos,
            int particles,
            String particleBreakdown,
            int entities,
            String entityBreakdown,
            String itemBreakdown,
            int blockEntities,
            int loadedChunks,
            int renderDistance,
            long heapUsedBytes,
            long heapMaxBytes,
            long gcCount) {}

    private static void sample(Minecraft client, ClientLevel level) {
        Options options = client.options;
        ParticleSnapshot particles = probeParticles(client);
        EntitySnapshot entities = probeEntities(level);
        Runtime runtime = Runtime.getRuntime();
        Sample sample = new Sample(
                dimensionName(level.dimension()),
                client.getFps(),
                client.getFrameTimeNs(),
                particles.total(),
                particles.breakdown(),
                entities.total(),
                entities.breakdown(),
                entities.items(),
                countBlockEntities(client, level),
                level.getChunkSource().getLoadedChunksCount(),
                options == null ? -1 : options.getEffectiveRenderDistance(),
                runtime.totalMemory() - runtime.freeMemory(),
                runtime.maxMemory(),
                gcCount());

        InfinityMod.LOGGER.info(
                "[client-diag] dim={} fps={} particles={} entities={} blockEntities={} "
                        + "loadedChunks={} renderDistance={} heap={}/{} MB gc={}",
                sample.dimension(), sample.fps(), sample.particles(), sample.entities(),
                sample.blockEntities(), sample.loadedChunks(), sample.renderDistance(),
                mebibytes(sample.heapUsedBytes()), mebibytes(sample.heapMaxBytes()), sample.gcCount());

        logHookCounters(sample.dimension());
        logCulledParticles(sample.dimension());
        maybeWarnLowFps(client, sample);
        maybeWarnHeap(sample);
    }

    private static void logHookCounters(String dimension) {
        long renders = LIGHTMAP_RENDERS.getAndSet(0L);
        long rebuilds = LIGHTMAP_REBUILDS.getAndSet(0L);
        long byUpdate = LIGHTMAP_BY_NEEDS_UPDATE.getAndSet(0L);
        long bySpec = LIGHTMAP_BY_SPEC_CHANGE.getAndSet(0L);
        long sky = SKY_COLOUR_CALLS.getAndSet(0L);
        if (renders == 0L && rebuilds == 0L && sky == 0L) {
            return;
        }
        InfinityMod.LOGGER.info(
                "[client-diag] hooks dim={} lightmapRenders={}/5s lightmapRebuilds={}/5s "
                        + "(needsUpdate={} specChange={}) skyColourCalls={}/5s",
                dimension, renders, rebuilds, byUpdate, bySpec, sky);

        // Vanilla marks the lightmap dirty once per client tick (20/s), so 5 s has at most ~100
        // rebuilds. Rebuilding on nearly every render call means the mixin's reflectively-computed
        // spec id keeps changing, or some other mod keeps setting needsUpdate - either way the 16x16
        // texture is being rebuilt per frame, which the M5b design explicitly must not do.
        if (!lightmapPerFrameWarned && renders > 100L && rebuilds >= renders - 2L) {
            lightmapPerFrameWarned = true;
            InfinityMod.LOGGER.warn(
                    "[client-diag] WARN lightmap rebuilt on (almost) every render call: "
                            + "renders={}/5s rebuilds={}/5s (needsUpdate={}, specChange={}); expected "
                            + "at most ~100/5s (one per client tick). Per-frame lightmap rebuild is a "
                            + "bug - report it with this line plus the dim= field.",
                    renders, rebuilds, byUpdate, bySpec);
        }
    }

    private static void logCulledParticles(String dimension) {
        long culled = CULLED_PARTICLES.getAndSet(0L);
        if (culled > 0L) {
            InfinityMod.LOGGER.info(
                    "[client-diag] particles culled={}/5s dim={} radius={} blocks",
                    culled, dimension, ParticleCulling.radius());
        }
    }

    private static void maybeWarnLowFps(Minecraft client, Sample sample) {
        if (sample.fps() >= LOW_FPS) {
            return;
        }
        // During a level load the level exists before the player and the frame rate is still the
        // loading screen's; a WARN there would be noise, not evidence.
        if (client.player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastLowFpsWarnMillis < LOW_FPS_WARN_MILLIS) {
            return;
        }
        lastLowFpsWarnMillis = now;

        SectionCounts sections = sectionCounts(client.levelRenderer);
        Options options = client.options;
        String graphics = options == null ? "unknown" : graphicsName(options);
        String particleSetting = options == null
                ? "unknown"
                : options.particles().get().name().toLowerCase(Locale.ROOT);

        InfinityMod.LOGGER.warn(
                "[client-diag] WARN low fps dim={} fps={} frameMs={} particles={} entities={} "
                        + "blockEntities={} loadedChunks={} renderDistance={} heap={}/{} MB gc={} | "
                        + "particlesByRenderType={} entitiesByType={} itemsByType={} "
                        + "sections=visible:{} nearby:{} "
                        + "compileQueue:{} freeBuffers:{} graphics={} particleSetting={} sodium={}",
                sample.dimension(), sample.fps(), millis(sample.frameTimeNanos()),
                sample.particles(), sample.entities(), sample.blockEntities(), sample.loadedChunks(),
                sample.renderDistance(), mebibytes(sample.heapUsedBytes()),
                mebibytes(sample.heapMaxBytes()), sample.gcCount(),
                sample.particleBreakdown(), sample.entityBreakdown(), sample.itemBreakdown(),
                sections.visible(),
                sections.nearby(), sections.compileQueue(), sections.freeBuffers(),
                graphics, particleSetting, sodiumLoaded());
    }

    private static void maybeWarnHeap(Sample sample) {
        if (sample.heapMaxBytes() <= 0L) {
            return;
        }
        double ratio = (double) sample.heapUsedBytes() / (double) sample.heapMaxBytes();
        if (ratio <= HEAP_WARN_RATIO || heapWarnedForDimension) {
            return;
        }
        heapWarnedForDimension = true;
        // Explicitly no System.gc(): a forced full GC while the heap is >90% turns a bad frame into
        // a multi-second stop-the-world freeze and usually cannot reclaim enough to help.
        InfinityMod.LOGGER.warn(
                "[client-diag] WARN heap pressure dim={} used={}/{} MB ({}%) - raise the launcher "
                        + "-Xmx (currently {} MB), lower render/simulation distance, or leave the "
                        + "dimension. No System.gc() is called on purpose.",
                sample.dimension(), mebibytes(sample.heapUsedBytes()),
                mebibytes(sample.heapMaxBytes()), percent(ratio), mebibytes(sample.heapMaxBytes()));
    }

    // ---------------------------------------------------------------------------------------
    // Dimension changes, startup, heap pools
    // ---------------------------------------------------------------------------------------

    private static void trackDimension(Minecraft client) {
        ClientLevel level = client.level;
        ResourceKey<Level> dimension = level == null ? null : level.dimension();
        if (Objects.equals(dimension, lastDimension)) {
            return;
        }
        String oldName = dimensionName(lastDimension);
        String newName = dimensionName(dimension);
        lastDimension = dimension;
        heapWarnedForDimension = false;
        lightmapPerFrameWarned = false;
        // Start the hook counters from zero so the next 5 s line is attributed to the new dimension.
        LIGHTMAP_RENDERS.set(0L);
        LIGHTMAP_REBUILDS.set(0L);
        LIGHTMAP_BY_NEEDS_UPDATE.set(0L);
        LIGHTMAP_BY_SPEC_CHANGE.set(0L);
        SKY_COLOUR_CALLS.set(0L);
        CULLED_PARTICLES.set(0L);

        Runtime runtime = Runtime.getRuntime();
        InfinityMod.LOGGER.info(
                "[client-diag] dimension change old={} new={} heap={}/{} MB",
                oldName, newName, mebibytes(runtime.totalMemory() - runtime.freeMemory()),
                mebibytes(runtime.maxMemory()));

        if (dimension != null) {
            warnHeapPools(newName);
        }
    }

    private static void logStartup(Minecraft client) {
        Runtime runtime = Runtime.getRuntime();
        String xmx = "not-in-input-arguments";
        for (String argument : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (argument.startsWith("-Xmx")) {
                xmx = argument;
                break;
            }
        }
        Options options = client.options;
        int renderDistance = options == null ? -1 : options.getEffectiveRenderDistance();
        String graphics = options == null ? "unknown" : graphicsName(options);
        String particleSetting = options == null
                ? "unknown"
                : options.particles().get().name().toLowerCase(Locale.ROOT);

        InfinityMod.LOGGER.info(
                "[client-diag] start java={} xmx={} maxHeap={} MB heap={}/{} MB gc={} gcCount={} "
                        + "renderDistance={} graphics={} particleSetting={} sodium={}",
                System.getProperty("java.version"), xmx, mebibytes(runtime.maxMemory()),
                mebibytes(runtime.totalMemory() - runtime.freeMemory()),
                mebibytes(runtime.maxMemory()), gcNames(), gcCount(), renderDistance, graphics,
                particleSetting, sodiumLoaded());
    }

    /**
     * Warns once per dimension change about heap pools above 85% of their own maximum.
     *
     * <p>Overall {@code Runtime} usage lags behind the individual pools (G1 old-gen can be nearly
     * full while {@code used/max} still looks healthy), so the pools are checked separately. The
     * check runs only on a dimension change, which is exactly when a new level's chunk storage and
     * light data are allocated.
     */
    private static void warnHeapPools(String dimension) {
        List<String> over = new ArrayList<>();
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != MemoryType.HEAP) {
                continue;
            }
            MemoryUsage usage = pool.getUsage();
            if (usage == null || usage.getMax() <= 0L || usage.getUsed() <= 0L) {
                continue;
            }
            double ratio = (double) usage.getUsed() / (double) usage.getMax();
            if (ratio > POOL_WARN_RATIO) {
                over.add(String.format(Locale.ROOT, "%s=%d/%d MB (%s)",
                        pool.getName(), mebibytes(usage.getUsed()), mebibytes(usage.getMax()),
                        percent(ratio)));
            }
        }
        if (!over.isEmpty()) {
            InfinityMod.LOGGER.warn(
                    "[client-diag] WARN heap pool over 85% after dimension change to {}: {} - the "
                            + "level change just allocated this memory; raise -Xmx (currently {} MB) "
                            + "or lower render distance. No System.gc() is called on purpose.",
                    dimension, String.join(", ", over), mebibytes(Runtime.getRuntime().maxMemory()));
        }
    }

    // ---------------------------------------------------------------------------------------
    // Probes
    // ---------------------------------------------------------------------------------------

    private record ParticleSnapshot(int total, String breakdown) {}

    private record EntitySnapshot(int total, String breakdown, String items) {}

    private record SectionCounts(int visible, int nearby, int compileQueue, int freeBuffers) {}

    /**
     * Reads the live particle groups through {@code ParticleEngine#particles}.
     *
     * <p>26.3 has no public particle count: {@code ParticleEngine#countParticles()} concatenates
     * {@code shorthand + size} per group and appends {@code "T" + total} without any separator, so it
     * cannot be split reliably. The field is private and final; reflection is acceptable here
     * because this whole class is debug-only and both sides are in the same unnamed module under
     * Fabric. If the lookup is refused, the class falls back to the trailing total of
     * {@code countParticles()} and the breakdown reports {@code unavailable}.
     */
    private static ParticleSnapshot probeParticles(Minecraft client) {
        ParticleEngine engine = client.particleEngine;
        if (engine == null) {
            return new ParticleSnapshot(-1, "unavailable(no-engine)");
        }
        if (particleProbeFailed) {
            return new ParticleSnapshot(fallbackParticleTotal(engine), "unavailable(reflection)");
        }
        try {
            Field field = particleGroupsField;
            if (field == null) {
                field = ParticleEngine.class.getDeclaredField("particles");
                field.setAccessible(true);
                particleGroupsField = field;
            }
            Object raw = field.get(engine);
            if (!(raw instanceof Map<?, ?> groups)) {
                particleProbeFailed = true;
                particleGroupsField = null;
                return new ParticleSnapshot(fallbackParticleTotal(engine), "unavailable(not-a-map)");
            }
            int total = 0;
            Map<String, Integer> byType = new HashMap<>();
            for (Map.Entry<?, ?> entry : groups.entrySet()) {
                if (!(entry.getValue() instanceof ParticleGroup<?> group)) {
                    continue;
                }
                int size = group.size();
                total += size;
                if (size > 0 && entry.getKey() instanceof ParticleRenderType type) {
                    byType.merge(type.shorthand(), size, Integer::sum);
                }
            }
            return new ParticleSnapshot(total, formatTop(byType));
        } catch (Throwable t) {
            particleProbeFailed = true;
            particleGroupsField = null;
            InfinityMod.LOGGER.info(
                    "[client-diag] particle breakdown unavailable ({}); using the total from "
                            + "ParticleEngine#countParticles()",
                    t.toString());
            return new ParticleSnapshot(fallbackParticleTotal(engine), "unavailable(reflection)");
        }
    }

    /** {@code countParticles()} ends in {@code "T" + total}; the last 'T' is always that marker. */
    private static int fallbackParticleTotal(ParticleEngine engine) {
        try {
            String text = engine.countParticles();
            int marker = text.lastIndexOf('T');
            if (marker < 0 || marker + 1 >= text.length()) {
                return -1;
            }
            return Integer.parseInt(text.substring(marker + 1).trim());
        } catch (Throwable t) {
            return -1;
        }
    }

    private static EntitySnapshot probeEntities(ClientLevel level) {
        int total = 0;
        Map<String, Integer> byType = new HashMap<>();
        // Item entities get their own breakdown: after the M16 drop fix the remaining question in a
        // low-FPS report is "which item is it, and is it a legacy pile from an older build?".
        Map<String, Integer> items = new HashMap<>();
        try {
            for (Entity entity : level.entitiesForRendering()) {
                if (entity == null) {
                    continue;
                }
                total++;
                EntityType<?> type = entity.getType();
                Identifier key = type == null ? null : BuiltInRegistries.ENTITY_TYPE.getKey(type);
                String name = key != null
                        ? key.toString()
                        : type == null ? "unknown" : type.getDescriptionId();
                byType.merge(name, 1, Integer::sum);
                if (entity instanceof ItemEntity itemEntity) {
                    Item item = itemEntity.getItem().getItem();
                    Identifier itemKey = item == null ? null : BuiltInRegistries.ITEM.getKey(item);
                    items.merge(itemKey != null ? itemKey.toString()
                                    : item == null ? "unknown" : item.getDescriptionId(),
                            1, Integer::sum);
                }
                if (total >= MAX_ENTITY_SCAN) {
                    break;
                }
            }
        } catch (Throwable t) {
            return new EntitySnapshot(total, "unavailable(" + t.getClass().getSimpleName() + ")",
                    "unavailable");
        }
        return new EntitySnapshot(total, formatTop(byType), formatTop(items));
    }

    /**
     * Sums block entities over the loaded chunks around the player.
     *
     * <p>{@code ClientLevel} only exposes {@code getGloballyRenderedBlockEntities()} (the special
     * renderer set), not every block entity. The scan is bounded to
     * {@value #MAX_BLOCK_ENTITY_SCAN_RADIUS} chunks around the player so it stays cheap; at render
     * distances above that the number is a lower bound and the field is still comparable between
     * dimensions.
     */
    private static int countBlockEntities(Minecraft client, ClientLevel level) {
        if (client.player == null) {
            return 0;
        }
        ClientChunkCache cache = level.getChunkSource();
        ChunkPos center = client.player.chunkPosition();
        int radius = Math.min(MAX_BLOCK_ENTITY_SCAN_RADIUS, Math.max(2,
                (client.options == null ? 12 : client.options.getEffectiveRenderDistance()) + 1));
        int count = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                LevelChunk chunk = cache.getChunk(center.x() + dx, center.z() + dz, ChunkStatus.FULL,
                        false);
                if (chunk != null) {
                    count += chunk.getBlockEntities().size();
                }
            }
        }
        return count;
    }

    private static SectionCounts sectionCounts(LevelRenderer renderer) {
        if (renderer == null) {
            return new SectionCounts(-1, -1, -1, -1);
        }
        try {
            int visible = renderer.visibleSections().size();
            int nearby = renderer.nearbyVisibleSections().size();
            SectionRenderDispatcher dispatcher = renderer.sectionRenderDispatcher();
            int queue = dispatcher == null ? -1 : dispatcher.getCompileQueueSize();
            int freeBuffers = dispatcher == null ? -1 : dispatcher.getFreeBufferCount();
            return new SectionCounts(visible, nearby, queue, freeBuffers);
        } catch (Throwable t) {
            return new SectionCounts(-1, -1, -1, -1);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------

    private static String dimensionName(ResourceKey<Level> dimension) {
        return dimension == null ? "none" : dimension.identifier().toString();
    }

    /** Sorts {@code byType} descending by count and formats the top {@value #TOP_N} as {@code [a=1, b=2]}. */
    private static String formatTop(Map<String, Integer> byType) {
        if (byType.isEmpty()) {
            return "[]";
        }
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(byType.entrySet());
        entries.sort((left, right) -> {
            int byCount = Integer.compare(right.getValue(), left.getValue());
            return byCount != 0 ? byCount : left.getKey().compareTo(right.getKey());
        });
        StringBuilder builder = new StringBuilder("[");
        int limit = Math.min(TOP_N, entries.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            Map.Entry<String, Integer> entry = entries.get(i);
            builder.append(entry.getKey()).append('=').append(entry.getValue());
        }
        if (entries.size() > limit) {
            builder.append(", +").append(entries.size() - limit).append(" more");
        }
        return builder.append(']').toString();
    }

    private static String gcNames() {
        try {
            List<String> names = new ArrayList<>();
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                names.add(gc.getName());
            }
            return String.join(", ", names);
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static long gcCount() {
        try {
            long total = 0L;
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                long count = gc.getCollectionCount();
                if (count > 0L) {
                    total += count;
                }
            }
            return total;
        } catch (Throwable t) {
            return -1L;
        }
    }

    private static String graphicsName(Options options) {
        try {
            return options.graphicsPreset().get().getSerializedName();
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static boolean sodiumLoaded() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            return loader.isModLoaded("sodium") || loader.isModLoaded("sodium-fabric");
        } catch (Throwable t) {
            return false;
        }
    }

    private static long mebibytes(long bytes) {
        return bytes < 0L ? -1L : bytes / MEBIBYTE;
    }

    private static String percent(double ratio) {
        return String.format(Locale.ROOT, "%.1f%%", ratio * 100.0D);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.2f", nanos / 1.0e6D);
    }
}
