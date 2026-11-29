package net.jhjack.infinity.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.registry.Reflect;
import net.jhjack.infinity.server.BoundsGuard;
import net.jhjack.infinity.server.LevelTickTimer;
import net.jhjack.infinity.server.PerformanceGuard;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.jhjack.infinity.worldgen.structure.PackedStructure;
import net.jhjack.infinity.worldgen.structure.PackedStructures;
import net.jhjack.infinity.worldgen.structure.PackedTesting;
import net.jhjack.infinity.worldgen.structure.PackedTuning;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.portal.TeleportTransition;

/**
 * M42-D: the packed <b>test</b> dimensions ({@code /infinity packedtest <structureId>}).
 *
 * <h2>Why a separate test dimension</h2>
 *
 * <p>The fourth play-test found two packed-dimension problems that must be measured and fixed
 * <b>without touching the persistent random-dimension world</b>:
 *
 * <ul>
 *   <li>a packed trial-chambers dimension spiked MSPT right after entering and the performance guard
 *       moved the players out;</li>
 *   <li>a packed stronghold dimension repeats an identical copy every vertical period (the M40 A2
 *       clone mode).</li>
 * </ul>
 *
 * <p>This class creates one <b>dedicated</b> void dimension per structure type
 * ({@code infinity:test_packed_<structure>}), fills it from {@code minY+margin} to
 * {@code maxY-margin} with that structure exactly like a packed random dimension and teleports the
 * command source's player into it. The random-dimension tables of {@link InfinityStore} are
 * <b>never</b> read or written: the dimension is a synthetic {@code ServerLevel} built by
 * {@link ServerLevelFactory} (the same pattern {@link TestDimensions} uses) with a stable synthetic
 * id ({@link PackedTesting#syntheticDimensionId}) that only exists in the packed structure/registry
 * keys. That id makes the fail-closed gate of {@link PackedStructure} cover the test dimension and
 * makes a re-created dimension resolve the chunk NBT keys of its earlier session.
 *
 * <h2>Lifecycle (command-safe)</h2>
 *
 * <p>Creating a level from a command happens inside the server tick, where inserting into
 * {@code MinecraftServer.levels} is unsafe. The level is built immediately (cheap: stem + generator +
 * {@code ServerLevel}) and published/teleported by {@link #tick(MinecraftServer)} on
 * {@code END_SERVER_TICK}; the first chunk (which triggers the vanilla structure-reference cascade) is
 * generated there too, so the command itself never blocks a tick for seconds. Removal is queued for the
 * same reason.
 *
 * <h2>Measurement</h2>
 *
 * <p>{@link #tick(MinecraftServer)} also samples, per test dimension, the per-tick cost of the level
 * ({@link LevelTickTimer}), the whole-server tick interval and the loaded-chunk count into a ring
 * buffer ({@link PackedTesting.TickRing}). {@code /infinity packedtest stats} prints the
 * median/p95/p99/max distribution, the "laggy tick" counts, the loaded-chunk range, the block-entity
 * ticker counts, the packed structure counters (starts/pieces/copies/stripped block entities) and the
 * coverage of the loaded starts. That is the data the M42-D report tables are built from.
 */
public final class PackedTestDimensions {

    /** The artefact directory of the M42-D packed measurements (relative to the run directory). */
    public static final String EVIDENCE_DIR = "m42/packed";

    /** The structure ids the command offers by default (the shipped pool; any vanilla id is accepted). */
    public static List<String> defaultStructures() {
        return PackedTesting.allowedStructures(PackedTuning.structurePool());
    }

    private record Pending(ServerLevel level, String structureId, String keyPath, int syntheticId,
                           @org.jspecify.annotations.Nullable UUID player, long startedAtNanos,
                           long levelAtNanos) {}

    private record Created(String structureId, int syntheticId, long seed) {}

    private record Removal(MinecraftServer server, ResourceKey<Level> key,
                           @org.jspecify.annotations.Nullable UUID player, boolean deleteFiles) {}

    private static final Map<ResourceKey<Level>, Pending> PENDING = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, Created> CREATED = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, BlockPos> SPAWNS = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, PackedTesting.TickRing> SAMPLERS =
            new ConcurrentHashMap<>();
    private static final Queue<Removal> REMOVALS = new ConcurrentLinkedQueue<>();
    private static final AtomicLong LAST_TICK_NANOS = new AtomicLong();
    private static volatile boolean eventsRegistered;

    private PackedTestDimensions() {}

    // ---------------------------------------------------------------------------------------
    // Keys / target parsing
    // ---------------------------------------------------------------------------------------

    /** {@code infinity:test_packed_<structure>}. */
    public static ResourceKey<Level> keyFor(String structureId) {
        String path = PackedTesting.testKeyPath(structureId);
        if (path.isEmpty()) {
            throw new IllegalArgumentException("not a usable structure id: " + structureId);
        }
        return ResourceKey.create(Registries.DIMENSION, InfinityMod.id(path));
    }

    /**
     * Parses a command target: a test dimension identifier ({@code test_packed_x} /
     * {@code infinity:test_packed_x}) or a structure id ({@code trial_chambers}).
     */
    public static ResourceKey<Level> keyFromTarget(String raw) {
        String trimmed = raw == null ? "" : raw.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("a structure id or a test dimension is required");
        }
        String path = trimmed;
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        if (PackedTesting.isTestKeyPath(path)) {
            String token = PackedTesting.tokenFromTestKeyPath(path);
            String structure = PackedTesting.structureIdFromToken(token);
            if (structure.isEmpty()) {
                throw new IllegalArgumentException("not a usable test dimension: " + raw);
            }
            return keyFor(structure);
        }
        return keyFor(PackedTesting.normaliseStructureId(trimmed));
    }

    /** The structure token of a test key ({@code test_packed_trial_chambers} → {@code trial_chambers}). */
    public static String structureTokenOf(ResourceKey<Level> key) {
        return PackedTesting.tokenFromTestKeyPath(key.identifier().getPath());
    }

    /** True for an {@code infinity:test_packed_*} dimension key. */
    public static boolean isTestKey(ResourceKey<Level> key) {
        return key != null && InfinityMod.MOD_ID.equals(key.identifier().getNamespace())
                && PackedTesting.isTestKeyPath(key.identifier().getPath());
    }

    // ---------------------------------------------------------------------------------------
    // Create / reuse / teleport
    // ---------------------------------------------------------------------------------------

    /** Creates (or reuses) the packed test dimension of {@code rawStructure} and teleports the player. */
    public static int request(CommandSourceStack source, String rawStructure) {
        ensureEvents();
        String structureId = PackedTesting.normaliseStructureId(rawStructure);
        if (structureId.isEmpty()) {
            throw new IllegalArgumentException("unknown structure id: " + rawStructure);
        }
        MinecraftServer server = source.getServer();
        ResourceKey<Level> key = keyFor(structureId);
        String token = PackedTesting.structureToken(structureId);
        if (!structureExists(server, structureId)) {
            throw new IllegalArgumentException("structure " + structureId + " is not in the structure"
                    + " registry (the packed delegate must exist)");
        }
        ServerPlayer player = source.getEntity() instanceof ServerPlayer sp ? sp : null;

        ServerLevel existing = ServerLevelFactory.levels(server).get(key);
        if (existing != null) {
            BlockPos spawn = spawnOf(existing);
            if (player != null) {
                teleport(player, existing, spawn);
            }
            Created created = CREATED.get(key);
            int syntheticId = created == null
                    ? PackedTesting.syntheticDimensionId(structureId) : created.syntheticId();
            source.sendSuccess(() -> Component.literal("infinity packedtest: " + key.identifier()
                    + " already exists (structure=" + structureId + ", syntheticId=" + syntheticId
                    + "); new chunks use the current tuning. Use /infinity packedtest remove "
                    + key.identifier() + " to rebuild it with different parameters."), false);
            logStats(server, key);
            return 1;
        }

        Pending pending = PENDING.get(key);
        if (pending != null && pending.level().getServer() != server) {
            PENDING.remove(key);
            closeQuietly(pending.level());
            pending = null;
        }
        if (pending != null) {
            PENDING.put(key, new Pending(pending.level(), structureId, key.identifier().getPath(),
                    pending.syntheticId(), player == null ? null : player.getUUID(),
                    pending.startedAtNanos(), pending.levelAtNanos()));
            source.sendSuccess(() -> Component.literal("infinity packedtest: " + key.identifier()
                    + " is being created"), false);
            return 1;
        }

        long startedAt = System.nanoTime();
        try {
            int syntheticId = PackedTesting.syntheticDimensionId(structureId);
            Holder.Reference<Biome> plains = server.registryAccess().lookupOrThrow(Registries.BIOME)
                    .getOrThrow(Biomes.PLAINS);
            HolderSet<Biome> biomeSet = HolderSet.direct(plains);
            // Register before the ServerLevel exists: its ChunkMap calls ChunkGenerator#createState
            // inside the constructor, and the state filter needs the registered set.
            Holder.Reference<net.minecraft.world.level.levelgen.structure.StructureSet> set =
                    PackedStructures.ensure(server, syntheticId, structureId, biomeSet);
            if (set == null) {
                throw new IllegalArgumentException("could not register the packed structure of "
                        + structureId + "; the dimension would stay a pure void (see the server log)");
            }
            String keyPath = key.identifier().getPath();
            long seed = seedFor(structureId);
            LevelStem stem = buildStem(server, structureId, seed);
            ServerLevel level = ServerLevelFactory.create(server, key, stem, seed);
            long levelAt = System.nanoTime();
            CREATED.put(key, new Created(structureId, syntheticId, seed));
            PENDING.put(key, new Pending(level, structureId, keyPath, syntheticId,
                    player == null ? null : player.getUUID(), startedAt, levelAt));
            source.sendSuccess(() -> Component.literal("infinity packedtest: creating "
                    + key.identifier() + " (structure=" + structureId + ", syntheticId=" + syntheticId
                    + ", seed=" + seed + ", " + PackedTuning.paramsFor(structureId).describe() + ")"),
                    false);
            InfinityMod.LOGGER.info("[packedtest] request {} structure={} token={} syntheticId={}"
                    + " seed={} biomeSet={} set={} setup={} ms",
                    key.identifier(), structureId, token, syntheticId, seed,
                    biomeSet.size(), set.key().identifier(), (levelAt - startedAt) / 1_000_000L);
            return 1;
        } catch (Throwable t) {
            CREATED.remove(key);
            InfinityMod.LOGGER.error("[packedtest] could not create {} ({}): {}", key.identifier(),
                    structureId, t.toString(), t);
            throw new IllegalArgumentException("packed test dimension creation failed: " + t, t);
        }
    }

    /** Teleports the command source's player to the (already loaded) test dimension. */
    public static int teleportBack(CommandSourceStack source, String rawTarget) {
        ensureEvents();
        ResourceKey<Level> key = keyFromTarget(rawTarget);
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            throw new IllegalArgumentException("this command needs a player source"
                    + " (/execute as <player> run ...)");
        }
        ServerLevel level = ServerLevelFactory.levels(source.getServer()).get(key);
        if (level == null) {
            throw new IllegalArgumentException(key.identifier() + " is not loaded; create it with"
                    + " /infinity packedtest " + structureTokenOf(key));
        }
        BlockPos spawn = spawnOf(level);
        teleport(player, level, spawn);
        source.sendSuccess(() -> Component.literal("infinity packedtest: teleported "
                + player.getName().getString() + " to " + key.identifier() + " at "
                + formatPos(spawn)), false);
        InfinityMod.LOGGER.info("[packedtest] re-entered {} player={} spawn={}", key.identifier(),
                player.getName().getString(), formatPos(spawn));
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // List / remove
    // ---------------------------------------------------------------------------------------

    /** Lists live, pending and on-disk packed test dimensions with their structure/parameters. */
    public static int list(CommandSourceStack source) {
        ensureEvents();
        MinecraftServer server = source.getServer();
        List<ResourceKey<Level>> keys = new ArrayList<>();
        for (ResourceKey<Level> key : ServerLevelFactory.levels(server).keySet()) {
            if (isTestKey(key) && !keys.contains(key)) {
                keys.add(key);
            }
        }
        for (ResourceKey<Level> key : CREATED.keySet()) {
            if (!keys.contains(key)) {
                keys.add(key);
            }
        }
        for (ResourceKey<Level> key : PENDING.keySet()) {
            if (isTestKey(key) && !keys.contains(key)) {
                keys.add(key);
            }
        }
        keys.sort(Comparator.comparing(key -> key.identifier().toString()));
        if (keys.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "infinity packedtest: no packed test dimensions in this session (create one with"
                            + " /infinity packedtest <structure>)"), false);
        }
        for (ResourceKey<Level> key : keys) {
            String token = structureTokenOf(key);
            String structureId = PackedTesting.structureIdFromToken(token);
            boolean live = ServerLevelFactory.levels(server).containsKey(key);
            String state = live ? "live" : (PENDING.containsKey(key) ? "pending" : "registered");
            source.sendSuccess(() -> Component.literal("infinity packedtest: " + key.identifier()
                    + " [" + state + "] structure=" + structureId
                    + " syntheticId=" + PackedTesting.syntheticDimensionId(structureId)
                    + " " + PackedTuning.paramsFor(structureId).describe()), false);
        }
        int diskOnly = 0;
        try {
            Path root = dimensionRoot(server);
            if (Files.isDirectory(root)) {
                try (Stream<Path> entries = Files.list(root)) {
                    for (Path entry : entries.filter(Files::isDirectory)
                            .sorted(Comparator.comparing(Path::getFileName))
                            .toList()) {
                        String name = entry.getFileName().toString();
                        if (!PackedTesting.isTestKeyPath(name)) {
                            continue;
                        }
                        Identifier id = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, name);
                        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
                        if (ServerLevelFactory.levels(server).containsKey(key)
                                || PENDING.containsKey(key)) {
                            continue;
                        }
                        diskOnly++;
                        source.sendSuccess(() -> Component.literal("infinity packedtest: " + id
                                + " [data only] region files on disk; remove to delete"), false);
                    }
                }
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[packedtest] could not scan the test dimension directories: {}",
                    t.toString());
        }
        return keys.size() + diskOnly;
    }

    /** Queues a packed test dimension for removal; players are moved to the overworld next tick. */
    public static int remove(CommandSourceStack source, String rawTarget, boolean deleteFiles) {
        ensureEvents();
        ResourceKey<Level> key = keyFromTarget(rawTarget);
        MinecraftServer server = source.getServer();
        Pending pending = PENDING.remove(key);
        if (pending != null) {
            closeQuietly(pending.level());
            CREATED.remove(key);
            SPAWNS.remove(key);
            SAMPLERS.remove(key);
            PackedStructure.resetCounters(PackedTesting.syntheticDimensionId(
                    structureTokenOf(key)));
            source.sendSuccess(() -> Component.literal("infinity packedtest: cancelled pending "
                    + key.identifier()), false);
            return 1;
        }
        ServerLevel existing = ServerLevelFactory.levels(server).get(key);
        boolean onDisk;
        try {
            onDisk = Files.exists(ServerLevelFactory.storage(server).getDimensionPath(key));
        } catch (Throwable t) {
            onDisk = false;
        }
        if (existing == null && !onDisk) {
            source.sendFailure(Component.literal("infinity packedtest: " + key.identifier()
                    + " is not loaded and has no region files"));
            return 0;
        }
        ServerPlayer player = source.getEntity() instanceof ServerPlayer sp ? sp : null;
        REMOVALS.add(new Removal(server, key, player == null ? null : player.getUUID(), deleteFiles));
        String action = deleteFiles
                ? "removing and permanently deleting its region files"
                : "unloading it and keeping its region files";
        source.sendSuccess(() -> Component.literal("infinity packedtest: " + action + ": "
                + key.identifier() + "; players will be moved to the overworld"), false);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics: info (multi-line) and stats (one grep-able line)
    // ---------------------------------------------------------------------------------------

    /** Multi-line description of one test dimension (structure, set, parameters, live state). */
    public static int info(CommandSourceStack source, String rawTarget) {
        ensureEvents();
        ResourceKey<Level> key = keyFromTarget(rawTarget);
        String token = structureTokenOf(key);
        String structureId = PackedTesting.structureIdFromToken(token);
        int syntheticId = PackedTesting.syntheticDimensionId(structureId);
        MinecraftServer server = source.getServer();
        ServerLevel live = ServerLevelFactory.levels(server).get(key);
        Created created = CREATED.get(key);
        boolean pending = PENDING.containsKey(key);
        String state = live != null ? "live" : (pending ? "pending" : "not created in this session");
        List<String> lines = new ArrayList<>();
        lines.add("infinity packedtest info | dim=" + key.identifier() + " structure=" + structureId
                + " syntheticId=" + syntheticId + " state=" + state
                + " seed=" + (created == null ? seedFor(structureId) : created.seed())
                + " registeredSet=" + (PackedStructures.registered(syntheticId) == null ? "<none>"
                        : PackedStructures.registered(syntheticId).key().identifier()));
        lines.add("infinity packedtest info | params=" + PackedTuning.paramsFor(structureId)
                .describe() + " biome=minecraft:plains (fixed void test box)");
        if (live != null) {
            BlockPos spawn = SPAWNS.get(key);
            lines.add("infinity packedtest info | spawn="
                    + (spawn == null ? "<pending>" : formatPos(spawn))
                    + " players=" + live.players().size()
                    + " loadedChunks=" + live.getChunkSource().getLoadedChunksCount()
                    + " forcedChunks=" + live.getForceLoadedChunks().size()
                    + " idleReleased=" + net.jhjack.infinity.server.IdleTicketReleaser
                    .alreadyReleased(live));
            lines.add("infinity packedtest info | tick=" + LevelTickTimer.describe(0)
                    + " serverAvg=" + PackedTesting.millis(
                            (long) (PerformanceGuard.averageMillis() * 1000.0D)) + " ms"
                    + " boundsDroppedWrites=" + BoundsGuard.droppedWrites());
            lines.add("infinity packedtest info | tickers=" + tickerLine(live));
            lines.add("infinity packedtest info | counters="
                    + PackedStructure.summary(syntheticId).describe()
                    + " sampler=" + samplerLine(key)
                    + " strikes=" + startsLine(live));
            if (created != null) {
                lines.add("infinity packedtest info | created=structure " + created.structureId()
                        + " syntheticId=" + created.syntheticId() + " seed=" + created.seed());
            }
        }
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /**
     * One grep-able statistics line: the last {@code lastTicks} per-tick samples, the packed counters,
     * the block-entity ticker count and the loaded-start coverage.
     */
    public static int stats(CommandSourceStack source, String rawTarget, int lastTicks) {
        ensureEvents();
        ResourceKey<Level> key = keyFromTarget(rawTarget);
        String token = structureTokenOf(key);
        String structureId = PackedTesting.structureIdFromToken(token);
        int syntheticId = PackedTesting.syntheticDimensionId(structureId);
        MinecraftServer server = source.getServer();
        ServerLevel live = ServerLevelFactory.levels(server).get(key);
        PackedTesting.TickRing ring = SAMPLERS.get(key);
        PackedTesting.TickSummary summary = ring == null
                ? PackedTesting.TickSummary.EMPTY : ring.summary(lastTicks);
        String tickers = live == null ? "tickers=<no level>" : tickerLine(live);
        String starts = live == null ? "starts=<no level>" : startsLine(live);
        long usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
                / (1024L * 1024L);
        long maxMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
        String message = "infinity packedtest stats | dim=" + key.identifier()
                + " structure=" + structureId
                + " syntheticId=" + syntheticId
                + " state=" + (live == null ? "not-live" : "live")
                + " params=[" + PackedTuning.paramsFor(structureId).describe() + "]"
                + " " + summary.describe()
                + " serverAvg=" + PackedTesting.millis((long) (PerformanceGuard.averageMillis() * 1000.0D))
                + " counters=[" + PackedStructure.summary(syntheticId).describe() + "]"
                + " " + tickers
                + " " + starts
                + " mem=" + usedMb + "/" + maxMb + "MB";
        InfinityMod.LOGGER.info("[perf] {}", message);
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    /** Clears the sampler ring and the packed counters of one test dimension (measurement window). */
    public static int reset(CommandSourceStack source, String rawTarget) {
        ensureEvents();
        ResourceKey<Level> key = keyFromTarget(rawTarget);
        String token = structureTokenOf(key);
        String structureId = PackedTesting.structureIdFromToken(token);
        PackedTesting.TickRing ring = SAMPLERS.get(key);
        if (ring != null) {
            ring.clear();
        }
        PackedStructure.resetCounters(PackedTesting.syntheticDimensionId(structureId));
        source.sendSuccess(() -> Component.literal("infinity packedtest: cleared the sampler and"
                + " counters of " + key.identifier()), false);
        return 1;
    }

    /**
     * Runtime tuning override ({@code /infinity packedtest tune packed.trial_chambers.maxPieces=2048}
     * or {@code tune clear}).
     *
     * <p>The measurement procedure removes and re-creates the test dimension between two
     * configurations: the packed parameters are read at generation time, so an override applies to
     * the new chunks without a server restart. <b>This does not change the config file</b>: the final
     * values are baked into {@link PackedTuning}'s defaults.
     */
    public static int tune(CommandSourceStack source, String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.equalsIgnoreCase("clear")) {
            TuningSupport.clearOverrides();
            source.sendSuccess(() -> Component.literal("infinity packedtest: cleared every runtime"
                    + " tuning override"), false);
            InfinityMod.LOGGER.info("[packedtest] cleared the runtime tuning overrides");
            return 1;
        }
        int equals = text.indexOf('=');
        if (equals <= 0 || equals >= text.length() - 1) {
            throw new IllegalArgumentException("expected <key>=<value> or 'clear' (got: " + text + ")");
        }
        String key = text.substring(0, equals).strip();
        String value = text.substring(equals + 1).strip();
        if (!key.startsWith("packed.")) {
            throw new IllegalArgumentException("only packed.* keys are tunable here (got: " + key + ")");
        }
        TuningSupport.override(key, value);
        source.sendSuccess(() -> Component.literal("infinity packedtest: runtime override " + key
                + "=" + value + " (not persisted; remove+recreate the test dimension to apply it)"),
                false);
        InfinityMod.LOGGER.info("[packedtest] runtime override {}={}", key, value);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // Level construction
    // ---------------------------------------------------------------------------------------

    /** The fixed test seed of one structure (A/B runs of the same structure share the chunk layout). */
    public static long seedFor(String structureId) {
        return DimHash.hash("packedtest_dimension:" + PackedTesting.normaliseStructureId(structureId));
    }

    /**
     * The void level stem of a packed test dimension: vanilla overworld dimension type, a fixed
     * plains biome and the same air-only router the void preset uses.
     */
    private static LevelStem buildStem(MinecraftServer server, String structureId, long seed) {
        RegistryAccess.Frozen access = server.registryAccess();
        Registry<DimensionType> dimensionTypes = access.lookupOrThrow(Registries.DIMENSION_TYPE);
        Registry<NoiseGeneratorSettings> settingsRegistry =
                access.lookupOrThrow(Registries.NOISE_SETTINGS);
        Holder<Biome> plains = access.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        Holder<DimensionType> type = dimensionTypes.getOrThrow(ResourceKey.create(
                Registries.DIMENSION_TYPE, Identifier.fromNamespaceAndPath("minecraft", "overworld")));
        NoiseGeneratorSettings base = settingsRegistry.getOrThrow(NoiseGeneratorSettings.OVERWORLD)
                .value();
        NoiseRouter router = RandomWorldPlan.voidRouter();
        NoiseGeneratorSettings tuned = new NoiseGeneratorSettings(
                base.noiseSettings(),
                Blocks.AIR.defaultBlockState(),
                Blocks.AIR.defaultBlockState(),
                router,
                base.materialRule(),
                base.spawnTarget(),
                // Like the M40 packed dimensions: the noise sea level must be the world bottom, else
                // 26.3's hard-coded "y < min(-54, seaLevel) => lava" fluid picker leaves ten layers of
                // lava under the test column (see docs/research/101 §3 #6).
                base.noiseSettings().minY(),
                base.disableMobGeneration(),
                Optional.empty(),
                base.useLegacyRandomSource(),
                base.debugFunctions());
        RandomNoiseChunkGenerator generator = new RandomNoiseChunkGenerator(
                new FixedBiomeSource(plains), Holder.direct(tuned), seed, 0, null, List.of());
        generator.packed(PackedTesting.syntheticDimensionId(structureId));
        InfinityMod.LOGGER.info("[packedtest] stem structure={} seed={} type=minecraft:overworld"
                + " biome=minecraft:plains preset=void packedId={}", structureId, seed,
                generator.packedDimensionId());
        return new LevelStem(type, generator);
    }

    // ---------------------------------------------------------------------------------------
    // End-of-tick publish / remove / sampler
    // ---------------------------------------------------------------------------------------

    /** Registers the end-of-tick publisher/remover/sampler exactly once. */
    public static synchronized void ensureEvents() {
        if (eventsRegistered) {
            return;
        }
        eventsRegistered = true;
        ServerTickEvents.END_SERVER_TICK.register(PackedTestDimensions::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(PackedTestDimensions::onStopping);
    }

    private static synchronized void onStopping(MinecraftServer server) {
        PENDING.entrySet().removeIf(entry -> {
            if (entry.getValue().level().getServer() != server) {
                return false;
            }
            closeQuietly(entry.getValue().level());
            return true;
        });
        REMOVALS.removeIf(removal -> removal.server() == server);
        CREATED.clear();
        SPAWNS.clear();
        SAMPLERS.clear();
        LAST_TICK_NANOS.set(0L);
        PackedStructure.clearCounters();
    }

    private static void closeQuietly(ServerLevel level) {
        try {
            level.close();
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[packedtest] could not close unpublished {}: {}",
                    level.dimension().identifier(), t.toString());
        }
    }

    /** Publishes pending levels, removes queued levels, teleports their requesters and samples. */
    private static void tick(MinecraftServer server) {
        Removal removal;
        while ((removal = REMOVALS.poll()) != null) {
            removeNow(server, removal);
        }
        if (!PENDING.isEmpty()) {
            publishPending(server);
        }
        sample(server);
    }

    private static void publishPending(MinecraftServer server) {
        for (ResourceKey<Level> key : new ArrayList<>(PENDING.keySet())) {
            Pending pending = PENDING.remove(key);
            if (pending == null) {
                continue;
            }
            long publishStart = System.nanoTime();
            try {
                if (pending.level().getServer() != server) {
                    closeQuietly(pending.level());
                    continue;
                }
                ServerLevel level = pending.level();
                ServerLevel winner = ServerLevelFactory.levels(server)
                        .putIfAbsent(level.dimension(), level);
                if (winner != null && winner != level) {
                    // Race with another request: never publish (or teleport into) the loser.
                    closeQuietly(level);
                    level = winner;
                }
                if (SPAWNS.containsKey(key)) {
                    // Reused level created in an earlier session: nothing to generate.
                } else {
                    // The expensive part: the first chunk triggers the vanilla structure-reference
                    // cascade (the start/piece generation of the whole 17x17 chunk neighbourhood).
                    level.getChunk(0, 0);
                    BlockPos spawn = findSpawn(level);
                    SPAWNS.put(key, spawn);
                    SAMPLERS.computeIfAbsent(key,
                            ignored -> new PackedTesting.TickRing(PackedTesting.MAX_SAMPLE_TICKS));
                }
                BlockPos spawn = SPAWNS.get(key);
                ServerPlayer player = pending.player() == null ? null
                        : server.getPlayerList().getPlayer(pending.player());
                if (player != null) {
                    teleport(player, level, spawn);
                }
                long spawnAt = System.nanoTime();
                String token = structureTokenOf(key);
                String structureId = PackedTesting.structureIdFromToken(token);
                PackedStructure.Summary counters = PackedStructure.summary(pending.syntheticId());
                InfinityMod.LOGGER.info("[packedtest] built {} structure={} syntheticId={}"
                                + " setup={} ms spawn={} ms total={} ms chunks={} spawnPos={}"
                                + " counters=[{}]",
                        level.dimension().identifier(), structureId, pending.syntheticId(),
                        (pending.levelAtNanos() - pending.startedAtNanos()) / 1_000_000L,
                        (spawnAt - publishStart) / 1_000_000L,
                        (spawnAt - pending.startedAtNanos()) / 1_000_000L,
                        level.getChunkSource().getLoadedChunksCount(), formatPos(spawn),
                        counters.describe());
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[packedtest] could not publish {}: {}", key.identifier(),
                        t.toString(), t);
            }
        }
    }

    private static void removeNow(MinecraftServer server, Removal removal) {
        if (removal.server() != server) {
            return;
        }
        ResourceKey<Level> key = removal.key();
        ServerLevel level = ServerLevelFactory.levels(server).get(key);
        if (level != null) {
            for (ServerPlayer player : List.copyOf(level.players())) {
                if (!teleportToOverworld(server, player)) {
                    InfinityMod.LOGGER.warn("[packedtest] could not move {} out of {}; removal"
                            + " aborted", player.getName().getString(), key.identifier());
                    return;
                }
            }
            ServerLevelFactory.levels(server).remove(key);
            try {
                level.close();
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[packedtest] could not close {}: {}", key.identifier(),
                        t.toString());
            }
        }
        String token = structureTokenOf(key);
        String structureId = PackedTesting.structureIdFromToken(token);
        int syntheticId = PackedTesting.syntheticDimensionId(structureId);
        CREATED.remove(key);
        SPAWNS.remove(key);
        SAMPLERS.remove(key);
        PackedStructure.resetCounters(syntheticId);
        if (!removal.deleteFiles()) {
            InfinityMod.LOGGER.info("[packedtest] unloaded {} (region files kept)", key.identifier());
            return;
        }
        try {
            Path path = ServerLevelFactory.storage(server).getDimensionPath(key);
            int files = deleteRecursively(path);
            InfinityMod.LOGGER.info("[packedtest] removed {} ({} file(s) deleted)", key.identifier(),
                    files);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[packedtest] removed {} from the level map but could not delete"
                    + " its region files: {}", key.identifier(), t.toString());
        }
    }

    private static void sample(MinecraftServer server) {
        if (SAMPLERS.isEmpty()) {
            LAST_TICK_NANOS.set(0L);
            return;
        }
        long now = System.nanoTime();
        long previous = LAST_TICK_NANOS.getAndSet(now);
        long serverMicros = previous == 0L ? 0L : Math.max(0L, (now - previous) / 1000L);
        for (Map.Entry<ResourceKey<Level>, PackedTesting.TickRing> entry : SAMPLERS.entrySet()) {
            ServerLevel level = ServerLevelFactory.levels(server).get(entry.getKey());
            if (level == null) {
                continue;
            }
            long levelMicros = (long) (LevelTickTimer.lastMillis(entry.getKey()) * 1000.0D);
            entry.getValue().add(levelMicros, serverMicros,
                    level.getChunkSource().getLoadedChunksCount());
        }
    }

    private static boolean teleportToOverworld(MinecraftServer server, ServerPlayer player) {
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getRespawnData().pos();
        TeleportTransition transition = new TeleportTransition(overworld,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5), Vec3.ZERO,
                player.getYRot(), player.getXRot(), TeleportTransition.PLAY_PORTAL_SOUND);
        return player.teleport(transition) != null;
    }

    private static int deleteRecursively(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        String slash = normalized.toString().replace('\\', '/');
        if (!slash.contains("/dimensions/infinity/")
                || !normalized.getFileName().toString().startsWith(PackedTesting.TEST_PREFIX)) {
            throw new IOException("refusing to delete a non packed-test dimension path: "
                    + normalized);
        }
        if (!Files.exists(normalized)) {
            return 0;
        }
        int[] count = {0};
        try (Stream<Path> walk = Files.walk(normalized)) {
            walk.sorted(Comparator.reverseOrder()).forEach(file -> {
                try {
                    if (Files.deleteIfExists(file)) {
                        count[0]++;
                    }
                } catch (IOException e) {
                    InfinityMod.LOGGER.warn("[packedtest] could not delete {}: {}", file, e.toString());
                }
            });
        }
        return count[0];
    }

    // ---------------------------------------------------------------------------------------
    // Spawn / teleport
    // ---------------------------------------------------------------------------------------

    /** The cached spawn of a live test dimension (computing it once on demand). */
    private static BlockPos spawnOf(ServerLevel level) {
        BlockPos cached = SPAWNS.get(level.dimension());
        if (cached != null) {
            return cached;
        }
        BlockPos spawn = findSpawn(level);
        SPAWNS.put(level.dimension(), spawn);
        return spawn;
    }

    /**
     * A safe feet position inside the packed column: the ordinary interior/void arrival search first,
     * a dry stone platform in the middle of the build box as the fallback.
     */
    private static BlockPos findSpawn(ServerLevel level) {
        try {
            BlockPos found = SpawnFinder.find(level, 0, 0);
            if (found != null && SpawnFinder.isLandingSafe(level, found)) {
                return found;
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[packedtest] interior arrival search failed: {}", t.toString());
        }
        int y = (level.getMinY() + level.getMaxY()) / 2;
        BlockPos spawn = new BlockPos(0, y, 0);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(dx, y - 1, dz),
                        Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(dx, y, dz), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(dx, y + 1, dz), Blocks.AIR.defaultBlockState());
            }
        }
        level.setChunkForced(0, 0, true);
        InfinityMod.LOGGER.warn("[packedtest] {}: no safe interior landing; placed a 3x3 stone"
                + " platform at {}", level.dimension().identifier(), formatPos(spawn));
        return spawn;
    }

    private static void teleport(ServerPlayer player, ServerLevel level, BlockPos spawn) {
        TeleportTransition transition = new TeleportTransition(level,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5), Vec3.ZERO,
                player.getYRot(), player.getXRot(), TeleportTransition.PLAY_PORTAL_SOUND);
        player.teleport(transition);
    }

    // ---------------------------------------------------------------------------------------
    // Statistics helpers
    // ---------------------------------------------------------------------------------------

    /** {@code tickers=<n> top=[trial_spawner=..,vault=..]}. */
    private static String tickerLine(ServerLevel level) {
        int tickers = 0;
        Map<String, Integer> byType = new java.util.TreeMap<>();
        try {
            List<?> list = Reflect.get(level, "blockEntityTickers");
            tickers = list == null ? 0 : list.size();
            if (list != null) {
                for (Object object : list) {
                    if (object instanceof net.minecraft.world.level.block.entity.TickingBlockEntity ticker) {
                        byType.merge(ticker.getType(), 1, Integer::sum);
                    }
                }
            }
        } catch (Throwable t) {
            return "tickers=<unreadable: " + t + ">";
        }
        String top = byType.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> e.getKey() + "=" + e.getValue())
                .reduce((a, b) -> a + "," + b)
                .orElse("none");
        return "tickers=" + tickers + " top=[" + top + "]";
    }

    /**
     * The packed starts in the loaded chunks around the players: count, pieces, bbox y range and the
     * share of starts whose column reaches {@code minY+16} / the middle / {@code maxY-16}.
     */
    private static String startsLine(ServerLevel level) {
        int starts = 0;
        long pieces = 0L;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int low = 0;
        int mid = 0;
        int high = 0;
        int lowY = level.getMinY() + 16;
        int midY = (level.getMinY() + level.getMaxY()) / 2;
        int highY = level.getMaxY() - 16;
        Map<ChunkPos, Boolean> visited = new LinkedHashMap<>();
        try {
            for (ServerPlayer player : level.players()) {
                ChunkPos center = player.chunkPosition();
                for (int dx = -8; dx <= 8; dx++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        ChunkPos pos = new ChunkPos(center.x() + dx, center.z() + dz);
                        if (visited.put(pos, Boolean.TRUE) != null) {
                            continue;
                        }
                        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
                        if (chunk == null) {
                            continue;
                        }
                        for (StructureStart start : chunk.getAllStarts().values()) {
                            if (!(start.getStructure() instanceof PackedStructure)
                                    || !start.isValid()) {
                                continue;
                                }
                            starts++;
                            pieces += start.getPieces().size();
                            net.minecraft.world.level.levelgen.structure.BoundingBox box =
                                    start.getBoundingBox();
                            minY = Math.min(minY, box.minY());
                            maxY = Math.max(maxY, box.maxY());
                            if (box.minY() <= lowY && box.maxY() >= lowY) {
                                low++;
                            }
                            if (box.minY() <= midY && box.maxY() >= midY) {
                                mid++;
                            }
                            if (box.minY() <= highY && box.maxY() >= highY) {
                                high++;
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            return "starts=<unreadable: " + t + ">";
        }
        if (starts == 0) {
            return "starts=0 loadedWindow=<no packed start in the loaded chunk window>";
        }
        return "starts=" + starts + " pieces=" + pieces
                + " avgPieces=" + (pieces / starts)
                + " bbox=[" + minY + ".." + maxY + "]"
                + " coverLow=" + percent(low, starts)
                + "% coverMid=" + percent(mid, starts)
                + "% coverHigh=" + percent(high, starts) + "%";
    }

    private static String percent(int part, int total) {
        return String.format(Locale.ROOT, "%.1f", total == 0 ? 0.0D : 100.0D * part / total);
    }

    private static String samplerLine(ResourceKey<Level> key) {
        PackedTesting.TickRing ring = SAMPLERS.get(key);
        if (ring == null) {
            return "samples=0";
        }
        PackedTesting.TickSummary all = ring.summary(0);
        return "samples=" + all.samples() + " levelP95=" + PackedTesting.millis(all.levelP95Micros())
                + "ms levelMax=" + PackedTesting.millis(all.levelMaxMicros()) + "ms";
    }

    /** Logs one stats line (used by the create/reuse path so a runtime script does not need two calls). */
    private static void logStats(MinecraftServer server, ResourceKey<Level> key) {
        String token = structureTokenOf(key);
        String structureId = PackedTesting.structureIdFromToken(token);
        int syntheticId = PackedTesting.syntheticDimensionId(structureId);
        InfinityMod.LOGGER.info("[packedtest] reused {} counters=[{}]", key.identifier(),
                PackedStructure.summary(syntheticId).describe());
    }

    // ---------------------------------------------------------------------------------------
    // Misc helpers
    // ---------------------------------------------------------------------------------------

    private static boolean structureExists(MinecraftServer server, String structureId) {
        Registry<Structure> structures = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        return structures.containsKey(ResourceKey.create(Registries.STRUCTURE,
                Identifier.parse(structureId)));
    }

    private static Path dimensionRoot(MinecraftServer server) {
        return ServerLevelFactory.storage(server)
                .getDimensionPath(ResourceKey.create(Registries.DIMENSION,
                        Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "probe")))
                .getParent();
    }

    private static String formatPos(BlockPos pos) {
        return pos == null ? "<none>" : "(" + pos.getX() + ", " + pos.getY() + ", "
                + pos.getZ() + ")";
    }
}
