package net.jhjack.infinity.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.worldgen.BlendedTuning;
import net.jhjack.infinity.worldgen.ReliefTuning;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.random.InvertedSamplePlacement;
import net.jhjack.infinity.worldgen.random.InvertedTerrainGenerator;
import net.jhjack.infinity.worldgen.random.RailCorridor;
import net.jhjack.infinity.worldgen.random.RailCorridorGenerator;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.jhjack.infinity.worldgen.random.SampleDimensions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.TilingMode;
import net.minecraft.world.level.levelgen.densityfunction.generator.GradientFunction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.portal.TeleportTransition;

/**
 * Built-in test dimensions for comparing the underlying generation numbers.
 *
 * <p>The user asked for "vanilla overworld / nether / sky / void / superflat generation, with only
 * the deep generation values changed, adjustable or preset", so a world can be A/B-tested without
 * touching a random dimension's biomes/features:
 *
 * <ul>
 *   <li><b>overworld</b> - vanilla {@code NoiseGeneratorSettings.OVERWORLD} + overworld multi-noise
 *       biomes;</li>
 *   <li><b>nether</b> - vanilla {@code NETHER} + nether biomes;</li>
 *   <li><b>end</b> - vanilla {@code END} + {@code TheEndBiomeSource};</li>
 *   <li><b>sky</b> - vanilla {@code FLOATING_ISLANDS} + overworld biomes (the "澶╁煙" preset);</li>
 *   <li><b>void</b> - {@link RandomWorldPlan#voidRouter()} with a stone platform at y=64;</li>
 *   <li><b>flat</b> - a ground plane at y=64 that now also gets real noise caves by default;</li>
 *   <li><b>inverted</b> - M42-G sample "inverted plain": the vanilla overworld generator with every
 *       finished chunk mirrored top-to-bottom (structures/features/generation-time mobs disabled, a
 *       bedrock floor added and a hand-built arrival ledge below the hanging terrain). Its level key
 *       is a {@code infinity:test_*} key and it is never part of the random dimension pool; see
 *       {@link SampleDimensions}.</li>
 *   <li><b>rails</b> - M42-G sample "endless three-track tunnel": a static-geometry cobblestone
 *       corridor along +X with three parallel rails, deterministic rail breaks and periodic switch
 *       stations (no entities/structures/features); see
 *       {@link RailCorridor}.</li>
 * </ul>
 *
 * <h2>Parameters</h2>
 * The offset is a density bias ({@code -0.05..0.05}), not a height: the surface is the zero
 * crossing of {@code finalDensity}, so a constant bias moves it only where the local density is
 * near zero. The optional modifiers are test-only deep-noise experiments:
 *
 * <pre>
 * /infinity test overworld 0.05 shelf
 * /infinity test flat                  (caves on by default)
 * /infinity test flat 0.01 plain
 * /infinity test overworld 0.02 caves=1.8,rough=0.04
 * </pre>
 *
 * <p>Each parameter set gets its own level key ({@code infinity:test_<preset>_<offset><modifiers>}),
 * so two variants coexist and can be compared with the same seed. A level that already exists keeps
 * the generator it was created with: new chunks use those creation parameters, and a changed
 * command only becomes visible in a new key. {@code /infinity test remove} deletes a test dimension
 * (and its region files) so it can be rebuilt.
 *
 * <p>Creating a level from a command happens inside the server tick, where inserting into
 * {@code MinecraftServer.levels} is unsafe; the level is therefore built immediately (cheap) and
 * published/teleported by {@link #tick(MinecraftServer)} on {@code END_SERVER_TICK}, the same pattern
 * {@code DimensionManager} uses for its pending levels. Removal is queued for the same reason.
 */
public final class TestDimensions {

    /** Accepted preset names. */
    public static final Set<String> PRESETS = presetCatalog();

    /**
     * M42-G sample dimensions ({@code inverted}, see {@link SampleDimensions}) plus the original
     * comparison presets.
     *
     * <p>A sample preset is a <b>test-only</b> world: its level key is {@code infinity:test_*}, it is
     * built by an explicit {@code /infinity test} command and no random-dimension path can select it,
     * so its random-pool weight is zero by construction.
     */
    private static Set<String> presetCatalog() {
        Set<String> presets = new java.util.LinkedHashSet<>();
        presets.add("overworld");
        presets.add("amplified");
        presets.add("single");
        presets.add("nether");
        presets.add("end");
        presets.add("sky");
        presets.add("void");
        presets.add("flat");
        presets.addAll(SampleDimensions.presets());
        return java.util.Collections.unmodifiableSet(presets);
    }

    /**
     * Multiplier applied to the raw test offset.
     *
     * <p>0.01/0.02 are only a few blocks when added raw to the squeezed overworld density; the user
     * could not see them. The bias is doubled and faded out between y=150 and y=210 so a strong
     * +0.05 changes the surface visibly without filling the 256..320 air region.
     */
    public static final double OFFSET_SCALE = 2.0D;





    private record Pending(ServerLevel level, String preset, TestOptions options,
                           @org.jspecify.annotations.Nullable UUID player) {}

    /** Metadata for a published test dimension, for {@code list} and the "already exists" message. */
    private record Created(String preset, TestOptions options) {}

    private record Removal(MinecraftServer server, ResourceKey<Level> key,
                           @org.jspecify.annotations.Nullable UUID player, boolean deleteFiles) {}

    private static final Map<ResourceKey<Level>, Pending> PENDING = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, Created> CREATED = new ConcurrentHashMap<>();
    private static final Queue<Removal> REMOVALS = new ConcurrentLinkedQueue<>();
    private static volatile boolean eventsRegistered;

    private TestDimensions() {}

    /**
     * Parses the two optional arguments of {@code /infinity test}.
     *
     * <p>{@code /infinity test overworld caves} is accepted as "offset 0 + caves" because the second
     * argument is recognisable as a modifier rather than an offset.
     */
    public static TestOptions parseOptions(String preset, String offsetRaw, String modifiersRaw) {
        return TestOptions.parseCommand(preset, offsetRaw, modifiersRaw);
    }

    /** Creates (or reuses) a test dimension and teleports the command source's player to it. */
    public static int request(CommandSourceStack source, String preset, TestOptions options) {
        ensureEvents();
        if (!PRESETS.contains(preset)) {
            throw new IllegalArgumentException("unknown test preset: " + preset);
        }
        TestOptions effective = options == null
                ? TestOptions.parse(preset, null, null) : options;
        if (SampleDimensions.isSamplePreset(preset)
                && !(effective.isPlain() && effective.offset() == 0.0D)) {
            // A sample dimension is a fixed world shape (the inverted plain has no density field of
            // its own to bias, and the rail corridor has no terrain at all). Silently ignoring the
            // flags would hand the user a dimension they did not ask for; rejecting is clearer.
            throw new IllegalArgumentException("sample dimension '" + preset + "' has no terrain"
                    + " offset/modifiers; use /infinity test " + preset);
        }
        MinecraftServer server = source.getServer();
        ResourceKey<Level> key = keyFor(preset, effective);
        ServerPlayer player = source.getEntity() instanceof ServerPlayer sp ? sp : null;
        ServerLevel existing = ServerLevelFactory.levels(server).get(key);
        if (existing != null) {
            Created created = CREATED.get(key);
            String detail = created == null
                    ? "parameters were fixed when it was created"
                    : created.options().describe();
            if (player != null) {
                teleport(player, existing, spawnFor(existing, preset, effective));
            }
            source.sendSuccess(() -> Component.literal("infinity: test dimension "
                    + key.identifier() + " already exists (" + detail + "). New chunks use those"
                    + " creation parameters; a changed offset/modifier is a separate dimension."
                    + " Use /infinity test remove " + key.identifier()
                    + " to delete and recreate it."), false);
            return 1;
        }
        Pending pending = PENDING.get(key);
        if (pending != null && pending.level().getServer() != server) {
            PENDING.remove(key);
            closeQuietly(pending.level());
            pending = null;
        }
        if (pending != null) {
            PENDING.put(key, new Pending(pending.level(), preset, effective,
                    player == null ? null : player.getUUID()));
            source.sendSuccess(() -> Component.literal("infinity: test dimension "
                    + key.identifier() + " is being created"), false);
            return 1;
        }
        try {
            LevelStem stem = buildStem(server, key, preset, effective);
            // Deliberately preset-only, not key-only: two variants that differ in offset or
            // amplitude must share the terrain seed, otherwise an A/B test compares two worlds.
            ServerLevel level = ServerLevelFactory.create(server, key, stem,
                    DimHash.hash("test_dimension:" + preset));
            CREATED.put(key, new Created(preset, effective));
            PENDING.put(key, new Pending(level, preset, effective,
                    player == null ? null : player.getUUID()));
            source.sendSuccess(() -> Component.literal("infinity: creating test dimension "
                    + key.identifier() + " (preset=" + preset + ", " + effective.describe() + ")"),
                    false);
            InfinityMod.LOGGER.info("[test] creating {} preset={} {}", key.identifier(), preset,
                    effective.describe());
            return 1;
        } catch (Throwable t) {
            CREATED.remove(key);
            InfinityMod.LOGGER.error("[test] could not create {} ({}): {}", key.identifier(), preset,
                    t.toString(), t);
            throw new IllegalArgumentException("test dimension creation failed: " + t, t);
        }
    }

    /** Lists live, pending and on-disk test dimensions. */
    public static int list(CommandSourceStack source) {
        ensureEvents();
        MinecraftServer server = source.getServer();
        List<ResourceKey<Level>> keys = new ArrayList<>();
        for (ResourceKey<Level> key : ServerLevelFactory.levels(server).keySet()) {
            if (isTestKey(key)) {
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
                    "infinity: no test dimensions are loaded in this session"), false);
        }
        for (ResourceKey<Level> key : keys) {
            boolean live = ServerLevelFactory.levels(server).containsKey(key);
            Created created = CREATED.get(key);
            String detail = created == null ? "parameters unknown"
                    : created.options().describe();
            String state = live ? "live" : "pending";
            source.sendSuccess(() -> Component.literal("infinity test: " + key.identifier()
                    + " [" + state + "] " + detail), false);
        }

        // A test dimension survives a restart as region files but is not loaded; without this scan
        // the user cannot see (or remove) the stale key that is still sitting on disk.
        int diskOnly = 0;
        try {
            Path root = dimensionRoot(server);
            if (Files.isDirectory(root)) {
                try (Stream<Path> entries = Files.list(root)) {
                    List<String> names = entries
                            .filter(Files::isDirectory)
                            .map(path -> path.getFileName().toString())
                            .filter(name -> name.startsWith("test_"))
                            .sorted()
                            .toList();
                    for (String name : names) {
                        Identifier id = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, name);
                        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
                        if (ServerLevelFactory.levels(server).containsKey(key)
                                || PENDING.containsKey(key)) {
                            continue;
                        }
                        diskOnly++;
                        source.sendSuccess(() -> Component.literal("infinity test: " + id
                                + " [data only] region files on disk; remove to delete"), false);
                    }
                }
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[test] could not scan test dimension directories: {}",
                    t.toString());
        }
        return keys.size() + diskOnly;
    }

    private static Path dimensionRoot(MinecraftServer server) {
        return ServerLevelFactory.storage(server)
                .getDimensionPath(ResourceKey.create(Registries.DIMENSION,
                        Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "probe")))
                .getParent();
    }

    /**
     * Queues a test dimension for removal; players are moved to the overworld on the next tick.
     *
     * @param deleteFiles {@code true} permanently deletes the region files; {@code false} only
     *                    unloads the level and keeps them for a later restart
     */
    public static int remove(CommandSourceStack source, Identifier id, boolean deleteFiles) {
        ensureEvents();
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        if (!isTestKey(key)) {
            throw new IllegalArgumentException("only infinity:test_* dimensions can be removed: " + id);
        }
        MinecraftServer server = source.getServer();
        Pending pending = PENDING.remove(key);
        if (pending != null) {
            closeQuietly(pending.level());
            CREATED.remove(key);
            source.sendSuccess(() -> Component.literal("infinity: cancelled pending test dimension "
                    + id), false);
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
            source.sendFailure(Component.literal("infinity: test dimension " + id
                    + " is not loaded and has no region files"));
            return 0;
        }
        ServerPlayer player = source.getEntity() instanceof ServerPlayer sp ? sp : null;
        REMOVALS.add(new Removal(server, key, player == null ? null : player.getUUID(), deleteFiles));
        String action = deleteFiles
                ? "removing and permanently deleting its region files"
                : "unloading it and keeping its region files";
        source.sendSuccess(() -> Component.literal("infinity: " + action + ": " + id
                + "; players will be moved to the overworld"), false);
        return 1;
    }

    /** The preset names, for command suggestions. */
    public static Set<String> presets() {
        return PRESETS;
    }

    /** Registers the end-of-tick publisher/remover exactly once (called lazily by the command). */
    public static synchronized void ensureEvents() {
        if (eventsRegistered) {
            return;
        }
        eventsRegistered = true;
        ServerTickEvents.END_SERVER_TICK.register(TestDimensions::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(TestDimensions::onStopping);
    }

    /**
     * Drops per-server state.
     *
     * <p>{@code PENDING}, {@code CREATED} and {@code REMOVALS} are static because the command tree
     * is; without this cleanup a second world in the same JVM would inherit the first world's
     * unpublished {@link ServerLevel}s and queued removals (the level even keeps its old
     * {@code MinecraftServer} reference).
     */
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
    }

    private static void closeQuietly(ServerLevel level) {
        try {
            level.close();
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug("[test] could not close unpublished {}: {}",
                    level.dimension().identifier(), t.toString());
        }
    }

    /** Publishes pending levels, removes queued levels, and teleports their requesters. */
    private static void tick(MinecraftServer server) {
        Removal removal;
        while ((removal = REMOVALS.poll()) != null) {
            removeNow(server, removal);
        }
        if (PENDING.isEmpty()) {
            return;
        }
        List<ResourceKey<Level>> keys = new ArrayList<>(PENDING.keySet());
        for (ResourceKey<Level> key : keys) {
            Pending pending = PENDING.remove(key);
            if (pending == null) {
                continue;
            }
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
                BlockPos spawn = spawnFor(level, pending.preset(), pending.options());
                if (pending.player() != null) {
                    ServerPlayer player = server.getPlayerList().getPlayer(pending.player());
                    if (player != null) {
                        teleport(player, level, spawn);
                    }
                }
                InfinityMod.LOGGER.info("[test] published {} at {}", level.dimension().identifier(),
                        spawn);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[test] could not publish {}: {}", key.identifier(),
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
                    InfinityMod.LOGGER.warn("[test] could not move {} out of {}; removal aborted",
                            player.getName().getString(), key.identifier());
                    return;
                }
            }
            ServerLevelFactory.levels(server).remove(key);
            try {
                level.close();
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[test] could not close {}: {}", key.identifier(), t.toString());
            }
        }
        CREATED.remove(key);
        if (!removal.deleteFiles()) {
            InfinityMod.LOGGER.info("[test] unloaded {} (region files kept)", key.identifier());
            return;
        }
        try {
            Path path = ServerLevelFactory.storage(server).getDimensionPath(key);
            int files = deleteRecursively(path);
            InfinityMod.LOGGER.info("[test] removed {} ({} file(s) deleted)", key.identifier(), files);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[test] removed {} from the level map but could not delete its"
                    + " region files: {}", key.identifier(), t.toString());
        }
    }

    private static boolean teleportToOverworld(MinecraftServer server, ServerPlayer player) {
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getRespawnData().pos();
        TeleportTransition transition = new TeleportTransition(
                overworld,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                TeleportTransition.PLAY_PORTAL_SOUND);
        return player.teleport(transition) != null;
    }

    private static int deleteRecursively(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        String slash = normalized.toString().replace('\\', '/');
        if (!slash.contains("/dimensions/infinity/")
                || !normalized.getFileName().toString().startsWith("test_")) {
            throw new IOException("refusing to delete a non-test dimension path: " + normalized);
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
                    InfinityMod.LOGGER.warn("[test] could not delete {}: {}", file, e.toString());
                }
            });
        }
        return count[0];
    }

    /** Prepares the arrival area and returns the feet position. */
    private static BlockPos spawnFor(ServerLevel level, String preset, TestOptions options) {
        if (SampleDimensions.INVERTED.equals(preset)) {
            // The inverted plain has no walkable ground at the player's altitude; a hand-built ledge
            // under the hanging ceiling is the entry point (see InvertedSamplePlacement).
            level.getChunk(0, 0);
            BlockPos spawn = InvertedSamplePlacement.arrival(level, 0, 0);
            level.setChunkForced(0, 0, true);
            InfinityMod.LOGGER.info("[test] inverted arrival platform at {}", spawn);
            return spawn;
        }
        if (SampleDimensions.RAILS.equals(preset)) {
            // The corridor already provides its walkable floor; the station centred on x=0 is the
            // arrival point (the chunk must be generated before the player is teleported into it).
            level.getChunk(0, 0);
            BlockPos spawn = new BlockPos(0, RailCorridor.FLOOR_Y + 1, 1);
            level.setChunkForced(0, 0, true);
            InfinityMod.LOGGER.info("[test] rails arrival station at {}", spawn);
            return spawn;
        }
        if (preset.equals("void")) {
            level.getChunk(0, 0);
            BlockPos spawn = new BlockPos(0, 64, 0);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(new BlockPos(dx, spawn.getY() - 1, dz),
                            Blocks.STONE.defaultBlockState());
                }
            }
            level.setChunkForced(0, 0, true);
            return spawn;
        }
        boolean overworldFamily = preset.equals("overworld") || preset.equals("single")
                || preset.equals("amplified");
        if (overworldFamily && options != null && !options.relief().isIdentity()) {
            // The rebuilt overworld graph is close to vanilla cost, but the spawn finder would still
            // scan several chunks; one forced chunk is enough for a safe arrival in a test world.
            level.getChunk(0, 0);
            int surface = level.getHeight(
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0);
            int y = Math.max(level.getMinY() + 2, surface);
            level.setChunkForced(0, 0, true);
            return new BlockPos(0, y, 0);
        }
        BlockPos spawn = SpawnFinder.find(level, 0, 0);
        if (spawn.getY() >= level.getMaxY() - 2) {
            // Nether/sky ceilings sit at the build limit; SpawnFinder can return the top air block,
            // which is not a floor. Search downward for a real two-block air gap.
            BlockPos below = findGroundBelow(level, spawn.getX(), spawn.getZ(),
                    level.getMaxY() - 3);
            if (below != null) {
                spawn = below;
            } else {
                // Fully solid column (common in the nether ceiling): carve a small platform.
                int y = Math.max(level.getMinY() + 2,
                        Math.min(level.getMaxY() - 3, 64));
                level.getChunk(Math.floorDiv(spawn.getX(), 16), Math.floorDiv(spawn.getZ(), 16));
                platform(level, spawn.getX(), spawn.getZ(), y);
                spawn = new BlockPos(spawn.getX(), y, spawn.getZ());
            }
        }
        if (options != null && options.shelf() && spawn.getY() > 240) {
            // A shelf test puts a solid cap near the build limit; landing there is both awkward and
            // potentially inside a one-block-thick island. Search downward for a normal two-block
            // air gap above solid ground instead.
            BlockPos below = findGroundBelow(level, spawn.getX(), spawn.getZ(), 240);
            if (below != null) {
                spawn = below;
            }
        }
        level.setChunkForced(0, 0, true);
        return spawn;
    }

    /** First feet position below {@code fromY} with two air blocks and solid support. */
    private static BlockPos findGroundBelow(ServerLevel level, int x, int z, int fromY) {        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = Math.min(fromY, level.getMaxY() - 2); y > level.getMinY() + 1; y--) {
            if (level.getBlockState(cursor.set(x, y, z)).isAir()
                    && level.getBlockState(cursor.set(x, y + 1, z)).isAir()
                    && !level.getBlockState(cursor.set(x, y - 1, z)).isAir()) {
                return new BlockPos(x, y, z);
            }
        }
        return null;
    }

    /** Carves a 3x3 stone pad with two air blocks above it. */
    private static void platform(ServerLevel level, int x, int z, int y) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(x + dx, y - 1, z + dz),
                        Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(x + dx, y, z + dz),
                        Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(x + dx, y + 1, z + dz),
                        Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void teleport(ServerPlayer player, ServerLevel level, BlockPos spawn) {
        TeleportTransition transition = new TeleportTransition(
                level,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                TeleportTransition.PLAY_PORTAL_SOUND);
        player.teleport(transition);
    }

    /** Builds the vanilla-style stem with only the density router and test noise changed. */
    private static LevelStem buildStem(MinecraftServer server, ResourceKey<Level> levelKey,
                                       String preset, TestOptions options) {
        RegistryAccess.Frozen access = server.registryAccess();
        Registry<DimensionType> dimensionTypes = access.lookupOrThrow(Registries.DIMENSION_TYPE);
        Registry<NoiseGeneratorSettings> settingsRegistry =
                access.lookupOrThrow(Registries.NOISE_SETTINGS);
        Registry<Biome> biomes = access.lookupOrThrow(Registries.BIOME);

        String typeName = switch (preset) {
            case "nether" -> "the_nether";
            case "end" -> "the_end";
            default -> "overworld";
        };
        Holder<DimensionType> type = dimensionTypes.getOrThrow(
                ResourceKey.create(Registries.DIMENSION_TYPE,
                        Identifier.fromNamespaceAndPath("minecraft", typeName)));

        BiomeSource biomeSource = switch (preset) {
            case "end" -> TheEndBiomeSource.create(biomes);
            case "nether" -> MultiNoiseBiomeSource.createFromPreset(
                    access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                            .getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER));
            case "single" -> new FixedBiomeSource(biomes.getOrThrow(Biomes.PLAINS));
            default -> MultiNoiseBiomeSource.createFromPreset(
                    access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                            .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        };

        ResourceKey<NoiseGeneratorSettings> presetKey = switch (preset) {
            case "nether" -> NoiseGeneratorSettings.NETHER;
            case "end" -> NoiseGeneratorSettings.END;
            case "sky" -> NoiseGeneratorSettings.FLOATING_ISLANDS;
            case "amplified" -> NoiseGeneratorSettings.AMPLIFIED;
            default -> NoiseGeneratorSettings.OVERWORLD;
        };
        NoiseGeneratorSettings base = settingsRegistry.getOrThrow(presetKey).value();
        if (SampleDimensions.INVERTED.equals(preset)) {
            // M42-G sample: the vanilla overworld generator (same settings, same multi-noise biome
            // source, same seed as the normal overworld), whose finished chunks the wrapper mirrors
            // top-to-bottom. The settings are passed as a direct holder copy: no test-noise modifier
            // changes them, and the sample must be exactly "the overworld, inverted".
            InfinityMod.LOGGER.info("[test] stem {} mirrored vanilla overworld terrain"
                    + " (structures/features/generation-time mobs disabled); aquifers=vanilla", preset);
            return new LevelStem(type,
                    new InvertedTerrainGenerator(biomeSource, Holder.direct(base)));
        }
        if (SampleDimensions.RAILS.equals(preset)) {
            // M42-G sample: a static-geometry endless three-track cobblestone tunnel along +X, voxel
            // by voxel written by the sample generator. A fixed plains biome keeps the chunk biome
            // data simple (there is no terrain that could vary by climate).
            InfinityMod.LOGGER.info("[test] stem {} endless rail corridor (static geometry, no"
                    + " entities/structures/features)", preset);
            return new LevelStem(type, new RailCorridorGenerator(
                    new FixedBiomeSource(biomes.getOrThrow(Biomes.PLAINS))));
        }
        boolean emptyTerrain = preset.equals("void") || preset.equals("flat");
        TestNoise.Noises noises = TestNoise.create(server, preset, options);

        NoiseRouter router;
        ReliefTuning.Result reliefResult = null;
        if (preset.equals("void")) {
            router = RandomWorldPlan.voidRouter();
        } else if (preset.equals("flat")) {
            DensityFunction ground = flatDensity(options);
            ground = TestNoise.apply(ground, preset, options, noises);
            DensityFunction zero = DensityFunctions.constant(0.0F);
            router = new NoiseRouter(zero, zero, zero, zero, zero, zero, zero, ground);
        } else {
            boolean amplified = presetKey.equals(NoiseGeneratorSettings.AMPLIFIED);
            boolean overworldFamily = preset.equals("overworld") || preset.equals("single")
                    || preset.equals("amplified");
            router = base.noiseRouter();
            if (overworldFamily) {
                // Reverse-amplified rebuild: scale the positive climate offset down, multiply the
                // factor (smaller base-noise contribution) and rebuild the matching preliminary
                // surface. This replaces the old "add a downward bias to sloped_cheese" path, which
                // kept every ridge and disagreed with the surface rule.
                reliefResult = ReliefTuning.apply(access, router, amplified, options.relief());
                router = reliefResult.router();
            } else if (preset.equals("nether") || preset.equals("sky") || preset.equals("end")) {
                // These families have no offset/factor splines; their whole terrain is
                // slide(BlendedNoise). Tune the noise frequency / vertical scale / smear instead.
                BlendedTuning.Family family = switch (preset) {
                    case "nether" -> BlendedTuning.Family.NETHER;
                    case "sky" -> BlendedTuning.Family.SKY;
                    default -> BlendedTuning.Family.END;
                };
                if (!options.relief().isIdentity()) {
                    router = BlendedTuning.apply(access, router, family, options.relief()).router();
                }
            } else if (!options.relief().isIdentity()) {
                InfinityMod.LOGGER.warn("[test] relief/gentle is only implemented for the density"
                        + " families; {} keeps the vanilla density field", preset);
            }
            DensityFunction finalDensity = router.finalDensity();
            if (options.offset() != 0.0D) {
                finalDensity = finalDensity.add(offsetBias(options, preset));
            }
            finalDensity = TestNoise.apply(finalDensity, preset, options, noises);
            router = new NoiseRouter(
                    router.temperature(), router.vegetation(), router.continents(),
                    router.erosion(), router.depth(), router.ridges(),
                    router.chunkSurfaceLevel(), finalDensity);
        }

        java.util.Optional<net.minecraft.world.level.levelgen.Aquifer.Config> aquifers =
                emptyTerrain ? java.util.Optional.empty() : base.aquifers();
        if (!emptyTerrain && reliefResult != null && reliefResult.changed()
                && aquifers.isPresent()) {
            // Aquifers decide the fluid level from the preliminary surface; if that still points at
            // the vanilla function the tuned terrain gets water/lava at the wrong height (the
            // "lowland flooded" failure mode). Rebuild the config with the matching surface.
            net.minecraft.world.level.levelgen.Aquifer.Config cfg = aquifers.get();
            // The exclusion reads the climate erosion and the depth field; the latter changed with
            // the relief rebuild, so rebuild this too instead of leaving a vanilla depth reference.
            DensityFunction exclusion = net.minecraft.world.level.biome.OverworldBiomeBuilder
                    .deepDarkRegion(router.erosion(), reliefResult.depth());
            aquifers = java.util.Optional.of(new net.minecraft.world.level.levelgen.Aquifer.Config(
                    cfg.barrierNoise(), cfg.fluidLevelFloodednessNoise(),
                    cfg.fluidLevelSpreadNoise(), cfg.lavaNoise(), exclusion,
                    reliefResult.preliminarySurface()));
        }

        NoiseGeneratorSettings tuned = new NoiseGeneratorSettings(
                base.noiseSettings(),
                base.defaultBlock(),
                base.defaultFluid(),
                router,
                base.materialRule(),
                base.spawnTarget(),
                emptyTerrain ? 0 : base.seaLevel(),
                base.disableMobGeneration(),
                aquifers,
                base.useLegacyRandomSource(),
                base.debugFunctions());
        InfinityMod.LOGGER.info("[test] stem {} {} emptyTerrain={} caves={} shelf={} rough={}"
                        + " relief={}", preset, options.describe(), emptyTerrain, options.caves(),
                options.shelf(), options.rough(), options.relief().describe());
        return new LevelStem(type, new NoiseBasedChunkGenerator(biomeSource, Holder.direct(tuned)));
    }

    /**
     * The offset bias for a vanilla-style router: doubled, but faded out near the top so it moves
     * the terrain instead of filling the high-air shelf.
     *
     * <p>The overworld gate (150..210) is above the entire nether (0..128) and above most of the
     * sky islands, so those families need their own window; otherwise a small offset adds the full
     * 卤0.1 to a field whose middle band is a 50% isosurface and floods/collapses it. They also get
     * a smaller scale because their un-squeezed density is much smaller.
     */
    private static DensityFunction offsetBias(TestOptions options, String preset) {
        float amplitude = (float) (options.offset() * OFFSET_SCALE);
        DensityFunction gate;
        float familyScale;
        switch (preset) {
            case "nether" -> {
                gate = DensityFunctions.mul(
                        DensityFunctions.yClampedGradient(0, 16, 0.0F, 1.0F),
                        DensityFunctions.sub(DensityFunctions.constant(1.0F),
                                DensityFunctions.yClampedGradient(112, 128, 0.0F, 1.0F)));
                familyScale = 0.25F;
            }
            case "sky", "end" -> {
                gate = DensityFunctions.mul(
                        DensityFunctions.yClampedGradient(32, 64, 0.0F, 1.0F),
                        DensityFunctions.sub(DensityFunctions.constant(1.0F),
                                DensityFunctions.yClampedGradient(184, 240, 0.0F, 1.0F)));
                familyScale = 0.25F;
            }
            default -> {
                gate = DensityFunctions.sub(DensityFunctions.constant(1.0F),
                        DensityFunctions.yClampedGradient(150, 210, 0.0F, 1.0F));
                familyScale = 1.0F;
            }
        }
        return DensityFunctions.mul(
                DensityFunctions.constant(amplitude * familyScale), gate);
    }

    /** The flat plane, shifted by the density offset; caves are carved separately. */
    private static DensityFunction flatDensity(TestOptions options) {
        DensityFunction ground = new GradientFunction(
                Direction.Axis.Y,
                TilingMode.CLAMP_TO_EDGE,
                -64, 192, 1.0F, -1.0F);
        if (options.offset() != 0.0D) {
            ground = ground.add(DensityFunctions.constant(
                    (float) (options.offset() * OFFSET_SCALE)));
        }
        return ground;
    }

    /** Key version: changed generation semantics must never reuse an old test key's chunks. */
    private static final String KEY_VERSION = "v20";

    private static ResourceKey<Level> keyFor(String preset, TestOptions options) {
        String path = "test_" + preset + "_" + options.offsetTag() + options.tag()
                + "_" + KEY_VERSION;
        return ResourceKey.create(Registries.DIMENSION,
                Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, path));
    }

    private static boolean isTestKey(ResourceKey<Level> key) {
        return key.identifier().getNamespace().equals(InfinityMod.MOD_ID)
                && key.identifier().getPath().startsWith("test_");
    }
}

