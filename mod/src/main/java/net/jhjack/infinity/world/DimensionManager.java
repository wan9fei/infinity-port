package net.jhjack.infinity.world;

import com.mojang.serialization.DataResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.IdleTicketReleaser;
import net.jhjack.infinity.server.IdleRegionClose;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.portal.ArrivalPortal;
import net.jhjack.infinity.registry.BiomeAddPayload;
import net.jhjack.infinity.registry.DimensionTypeAddPayload;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.ArrivalHeight;
import net.jhjack.infinity.worldgen.BiomeMap;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.GeneratedStructureRegistry;
import net.jhjack.infinity.worldgen.InfinityBiomeSource;
import net.jhjack.infinity.worldgen.InfinityChunkGenerator;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.SpawnSearchMath;
import net.jhjack.infinity.worldgen.random.BiomeClimatePlan;
import net.jhjack.infinity.worldgen.random.ClimateBiomeSource;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlanResolver;
import net.jhjack.infinity.worldgen.structure.PackedStructures;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;

/**
 * Owns the lifecycle of the 20w14infinity dimensions on the server side.
 *
 * <h2>Create path</h2>
 * <pre>
 * getOrCreate(id)
 *   spec     = DimensionSpec.from(id)                      // pure, deterministic
 *   genSpec  = GeneratorSpec.from(spec)                    // sea level / ground / liquid
 *   holder   = ensureType(id)                              // register DimensionType (+ broadcast)
 *   biomes   = BiomeMap.keyFor(spec.biomeIds)              // 1.16 ids -> 26.3 keys
 *   source   = new InfinityBiomeSource(biomes, spec.biomeSettingsSeed()).bind(level biome registry)
 *   gen      = new InfinityChunkGenerator(source, spec.generatorSeed(), spec.generatorType(), genSpec)
 *   stem     = new LevelStem(holder, gen)                  // MUST use the registry holder
 *   level    = ServerLevelFactory.create(...)              // not yet in MinecraftServer.levels
 *   spawn    = SpawnFinder.find(level, 0, 0)               // cached, used by /infinity goto
 *   pending += level                                       // drained at END_SERVER_TICK
 * </pre>
 *
 * <p>The holder requirement is not cosmetic: {@code DimensionType.STREAM_CODEC} is
 * {@code ByteBufCodecs.holderRegistry(Registries.DIMENSION_TYPE)} and resolves the numeric id, so a
 * {@code Holder.direct(...)} makes {@code ClientboundRespawnPacket} throw
 * {@code IllegalStateException} (verified in the M1 spike).
 *
 * <h2>Per-dimension generator</h2>
 * M1 reused the overworld generator; since M2a-2 every dimension gets its own
 * {@link InfinityChunkGenerator} and {@link InfinityBiomeSource} built from its
 * {@link GeneratorSpec}. The biome source is bound to the server's biome registry before the
 * generator is constructed: 26.3 has no static {@code BuiltInRegistries.BIOME}, biomes are a
 * data-driven registry owned by the {@code RegistryAccess}.
 *
 * <p><b>26.3 spawn note.</b> 26.3 removed the per-level {@code ServerLevel#setDefaultSpawnPos}; the
 * only remaining setter, {@code ServerLevel#setRespawnData}, writes the <i>global</i> world respawn
 * point (and persists it in the overworld {@code level.dat}). Writing it from here would move the
 * whole server's respawn into the last created dimension, so the spawn is cached per level instead
 * ({@link #spawnFor(int)}) and used by {@code /infinity goto}.
 *
 * <h2>Restart path (M1/M2a)</h2>
 * {@link #restoreVisited()} runs on {@code SERVER_STARTED}, before any player can log in, and only
 * re-registers the {@code DimensionType}s of previously visited ids; levels are created lazily.
 * That keeps the vanilla login-time registry sync complete while avoiding 21 billion
 * {@code ServerLevel}s.
 *
 * <h2>Login path (M2b)</h2>
 * A player who logged out inside {@code infinity:dim_X} makes 26.3's {@code PrepareSpawnTask} call
 * {@code MinecraftServer#getLevel(dim_X)} while the connection is still configuring. A {@code null}
 * answer is not an error there: {@code PrepareSpawnTask} silently falls back to the overworld (the
 * player loses the dimension, verified on a real server). Two layers keep that from happening:
 *
 * <ol>
 *   <li>{@link #restoreRecentLevels(int)} pre-builds the {@code N} most recently seen ids at
 *       {@code SERVER_STARTED} — cheap, deterministic, and before any client can log in;</li>
 *   <li>{@code MinecraftServerMixin} answers a {@code null} {@code getLevel} for an
 *       {@code infinity:dim_<id>} key by calling {@link #getOrCreateNowFromKey(MinecraftServer,
 *       ResourceKey)}. That path builds the level and inserts it into {@code MinecraftServer.levels}
 *       immediately (unlike {@link #getOrCreate(int)}, which defers the insert to the end of the
 *       tick), because the login path runs outside {@code tickChildren}'s level iteration.</li>
 * </ol>
 */
public final class DimensionManager {

    /** Dimension resource path prefix: {@code infinity:dim_<id>}. */
    public static final String DIMENSION_PREFIX = "dim_";

    /** Returned by {@link #idFromKey(ResourceKey)} for keys that are not {@code infinity:dim_<id>}. */
    public static final int NO_ID = Integer.MIN_VALUE;

    /**
     * The y a void preset's arrival is built at. A void dimension has no terrain to anchor on, so the
     * arrival portal (or the stone platform, when no portal can be placed) sits at this height.
     */
    public static final int VOID_ARRIVAL_Y = 64;

    /**
     * Re-entrancy guard for {@link #getOrCreateNowFromKey}.
     *
     * <p>It lives here rather than in the mixin class to keep the mixin free of static fields:
     * building a {@code ServerLevel} calls back into {@code MinecraftServer#getLevel} (the overworld,
     * and indirectly while the spawn chunk generates), so without this the {@code getLevel} hook
     * could start a nested creation of the same dimension.
     */
    private static final ThreadLocal<Boolean> CREATING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final MinecraftServer server;
    private final InfinityStore store;

    /** Levels this manager created (kept so repeated /infinity goto is cheap). */
    private final Map<Integer, ServerLevel> builtById = new LinkedHashMap<>();
    private final Set<Integer> prewarmed = new LinkedHashSet<>();
    private Set<Integer> existingAtStartup = Set.of();
    private final Set<Integer> historicalSurfaceIds = new HashSet<>();
    private final Map<Integer, java.util.concurrent.CompletableFuture<Void>> retirementWrites = new LinkedHashMap<>();
    private int retiredCount;
    private boolean retirementBlocked;
    private final IdleRegionClose regionClose = new IdleRegionClose();

    /** Safe arrival point per created level, computed once by {@link SpawnFinder}. */
    private final Map<Integer, BlockPos> spawnById = new LinkedHashMap<>();

    /** Levels waiting to be inserted into {@code MinecraftServer.levels} at the end of the tick. */
    private final List<ServerLevel> pendingLevels = new ArrayList<>();

    /**
     * Portal destinations requested from inside a level tick.
     *
     * <p>{@code MinecraftServer.levels} is a {@code LinkedHashMap} and {@code tickChildren} iterates
     * it; inserting a level there while a portal teleports would throw
     * {@link java.util.ConcurrentModificationException}. The request is therefore drained at the
     * next {@code START_SERVER_TICK} (outside the iteration) through {@link #getOrCreateNow(int)}.
     */
    private final Set<Integer> portalRequests = new LinkedHashSet<>();

    /** Ids whose {@code DimensionType} this server instance has registered. */
    private final Set<Integer> registeredIds = new HashSet<>();

    /** M39: id -> resolved plan of this session (the store is the persistence, this is the cache). */
    private final Map<Integer, ResolvedPlan> resolvedPlans = new LinkedHashMap<>();

    /** M39: id -> where the resolved plan came from ({@code /infinity info}). */
    private final Map<Integer, ResolvedPlanResolver.PlanSource> planSources = new LinkedHashMap<>();

    /** M39: true when a plan was recorded and the store still has to be written. */
    private boolean plansDirty;

    /**
     * M4a: the {@code _generated:<id>} biome registry of this server (cached per server instance, so
     * a restart in the same JVM starts from the fresh {@code RegistryAccess} again).
     */
    private final RandomBiomeRegistry generatedBiomes;

    /**
     * M4c: the per-biome wrapper structures. {@code null} when the server's dynamic registries are not
     * available (a data-pack-less test setup); the dimension then simply gets vanilla structure sets.
     */
    private final GeneratedStructureRegistry generatedStructures;
    private final ArrivalWarmups warmups = new ArrivalWarmups(this);

    public DimensionManager(MinecraftServer server, InfinityStore store) {
        this.server = server;
        this.store = store;
        this.generatedBiomes = RandomBiomeRegistry.forServer(server);
        this.generatedStructures = createStructureRegistry(server);
    }

    /** Best-effort: a missing structure registry must not make dimensions unenterable. */
    private static GeneratedStructureRegistry createStructureRegistry(MinecraftServer server) {
        try {
            return GeneratedStructureRegistry.forServer(server);
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[structure] dynamic STRUCTURE/STRUCTURE_SET registries are not "
                    + "available; per-biome structures are disabled", t);
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Keys
    // ---------------------------------------------------------------------------------------

    /** {@code infinity:dim_<id>} as a {@code Level} key. */
    public static ResourceKey<Level> levelKey(int id) {
        return ResourceKey.create(Registries.DIMENSION, dimensionIdentifier(id));
    }

    /** {@code infinity:dim_<id>} as a {@code DimensionType} key. */
    public static ResourceKey<DimensionType> typeKey(int id) {
        return ResourceKey.create(Registries.DIMENSION_TYPE, dimensionIdentifier(id));
    }

    public static Identifier dimensionIdentifier(int id) {
        return Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, DIMENSION_PREFIX + id);
    }

    /** {@code infinity:dim_<id>}, for messages. */
    public static String dimensionName(int id) {
        return InfinityMod.MOD_ID + ":" + DIMENSION_PREFIX + id;
    }

    /**
     * The id encoded in a level key, or {@link #NO_ID} when the key is not {@code infinity:dim_<n>}.
     *
     * <p>Parses only the exact shape this mod writes; {@code /infinity goto}'s text-hash ids always
     * end up as {@code dim_<int>}, so no other form can be legitimately present.
     */
    public static int idFromKey(ResourceKey<Level> key) {
        if (key == null) {
            return NO_ID;
        }
        Identifier identifier = key.identifier();
        if (!InfinityMod.MOD_ID.equals(identifier.getNamespace())) {
            return NO_ID;
        }
        String path = identifier.getPath();
        if (!path.startsWith(DIMENSION_PREFIX)) {
            return NO_ID;
        }
        try {
            return Integer.parseInt(path.substring(DIMENSION_PREFIX.length()));
        } catch (NumberFormatException e) {
            return NO_ID;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    public MinecraftServer server() {
        return server;
    }

    public InfinityStore store() {
        return store;
    }

    // ---------------------------------------------------------------------------------------
    // M39 plans
    // ---------------------------------------------------------------------------------------

    /**
     * The resolved plan of {@code id}: persisted plan first, then the pre-M39 migration for an old
     * visited id, then the current config. Records a new plan (idempotently) but never rewrites an
     * existing one; the caller decides when the store is written ({@link #persistPlans()}).
     *
     * <p>The returned plan is the single authority for this id in this session: {@link #ensureType},
     * {@link #build} and the info command all read it, so the dimension type, the noise box and the
     * decoration of one id can never disagree.
     */
    public ResolvedPlan planFor(int id) {
        ResolvedPlan cached = resolvedPlans.get(id);
        if (cached != null) {
            return cached;
        }
        DimensionSpec spec = DimensionSpec.from(id);
        // The 43 hard-coded G dimensions never use RandomWorldPlan: their type is built by their own
        // GameDimension class, so a plan record for them would be pure noise in the save file.
        if (SpecialDimensions.forId(id) != null || SpecialDimensions.isKnown(id)) {
            return ResolvedPlanResolver.legacy(spec);
        }
        ResolvedPlan stored = store.planOf(id);
        boolean force = net.jhjack.infinity.worldgen.random.PlanTuning.forceRerollExisting();
        ResolvedPlanResolver.Resolution resolution = ResolvedPlanResolver.resolve(spec, stored,
                store.isVisited(id), store.legacyFile(), force);
        ResolvedPlan plan = resolution.plan();
        boolean existing = stored != null;
        if (force && existing) {
            store.forceRecordPlan(id, plan);
            plansDirty = true;
            InfinityMod.LOGGER.warn("[plan] plan.forceRerollExisting=true: id {} re-resolved from the "
                    + "current config ({}); existing chunks of this dimension may now disagree", id,
                    resolution.source().label());
        } else if (!existing && store.recordPlan(id, plan)) {
            plansDirty = true;
        }
        resolvedPlans.put(id, plan);
        planSources.put(id, resolution.source());
        if (existing) {
            InfinityMod.LOGGER.debug("[plan] id {} using persisted plan ({})", id,
                    resolution.source().label());
        }
        return plan;
    }

    /** The source label of an already resolved plan, or {@code null} when the id was not touched. */
    public @org.jspecify.annotations.Nullable String planSourceLabel(int id) {
        ResolvedPlanResolver.PlanSource source = planSources.get(id);
        return source == null ? null : source.label();
    }

    /**
     * A side-effect-free preview of the plan resolution priority for {@code /infinity info}: no plan
     * is recorded and no save is scheduled.
     */
    public ResolvedPlanResolver.Resolution previewPlan(int id) {
        ResolvedPlan cached = resolvedPlans.get(id);
        if (cached != null) {
            return new ResolvedPlanResolver.Resolution(cached, planSources.get(id));
        }
        DimensionSpec spec = DimensionSpec.from(id);
        return ResolvedPlanResolver.resolve(spec, store.planOf(id), store.isVisited(id),
                store.legacyFile(), net.jhjack.infinity.worldgen.random.PlanTuning.forceRerollExisting());
    }

    /** Writes the store once when a plan was recorded this session; safe to call repeatedly. */
    public void persistPlans() {
        if (plansDirty) {
            plansDirty = false;
            store.save();
        }
    }

    public Registry<DimensionType> dimensionTypeRegistry() {
        return server.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE);
    }

    public boolean isRegistered(int id) {
        return dimensionTypeRegistry().containsKey(typeKey(id));
    }

    /** True once the level exists either in this manager or in {@code MinecraftServer.levels}. */
    /**
     * Every random-dimension level this manager has built, in build order.
     *
     * <p>This is the authoritative list for {@code server} hooks: a level created by {@code /infinity
     * goto} or the relay handover is inserted into {@code MinecraftServer.levels} through a deferred
     * end-of-tick flush, so in the tick the level was built (and, measured on 2026-11-23, for a while
     * afterwards) it is <b>not</b> visible through that map. Hook code that needs "all random levels
     * that exist" must read this map instead of reflecting the vanilla one.
     *
     * @return a live, unmodifiable view of the built levels
     */
    public java.util.Collection<ServerLevel> builtLevels() {
        return java.util.Collections.unmodifiableCollection(this.builtById.values());
    }

    public boolean isLevelBuilt(int id) {
        return levelDirect(id) != null;
    }

    /**
     * The live level for {@code id}, or {@code null}. Never creates anything.
     *
     * <p>Deliberately bypasses {@link MinecraftServer#getLevel(ResourceKey)}: since M2b that method is
     * intercepted and would <i>create</i> a missing infinity level, which a read-only accessor such
     * as {@code /infinity info} must not do.
     */
    public ServerLevel levelIfPresent(int id) {
        return levelDirect(id);
    }

    /** Ids whose {@code DimensionType} is registered on this server instance. */
    public Set<Integer> registeredIds() {
        return Set.copyOf(registeredIds);
    }

    // ---------------------------------------------------------------------------------------
    // Startup restore
    // ---------------------------------------------------------------------------------------

    /**
     * Loads {@code world/infinity/dimensions.json} and re-registers every visited
     * {@code DimensionType} without creating levels.
     */
    public void restoreVisited() {
        store.load();
        existingAtStartup = Set.copyOf(store.visited());
        historicalSurfaceIds.clear();
        if (store.isEmpty()) {
            InfinityMod.LOGGER.info("[restore] no previously visited dimensions to restore");
            return;
        }
        int restored = 0;
        for (int id : store.visited()) {
            try {
                // M39: resolve (or migrate from a v1/v2 save) the plan first; the dimension type and
                // the generated biomes must be rebuilt from the same plan the dimension was first
                // generated with.
                ResolvedPlan plan = planFor(id);
                ensureType(id, false, plan);
                // M4a: register this dimension's generated biomes too, *before* any client can
                // connect. A level that is built during the login phase (PrepareSpawnTask asks
                // MinecraftServer#getLevel for a visited dimension) registers its biomes after the
                // client's registry sync has already happened, and the client would then be unable to
                // decode the level stem's _generated:<id> biome keys. Doing it here makes every biome
                // of every visited dimension part of the login sync instead.
                DimensionSpec spec = DimensionSpec.from(id);
                ensureVisitedBiomes(spec);
                if (ResolvedPlanResolver.matchesHistoricalPlan(spec, plan)) {
                    historicalSurfaceIds.add(id);
                }
                restored++;
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[restore] failed to restore dimension type for id {}: {}",
                        id, t.toString(), t);
            }
        }
        // One write for the whole migration: a v1/v2 save now records every visited id's plan.
        persistPlans();
        InfinityMod.LOGGER.info("[restore] re-registered {} of {} visited dimension type(s): {} "
                        + "(generated biomes: {})",
                restored, store.visited().size(), store.visited(), generatedBiomes.registeredIds().size());
    }

    /**
     * Registers (without broadcasting) the generated biomes of one dimension.
     *
     * <p>Used only from {@link #restoreVisited()}, where there is no player to send a payload to: the
     * vanilla login sync will ship the whole biome registry to every joining player afterwards.
     */
    private void ensureVisitedBiomes(DimensionSpec spec) {
        if (!RandomBiomeRegistry.generatedEnabled()) {
            return;
        }
        BiomePlan plan = biomePlan(spec);
        if (!plan.usesGenerated()) {
            return;
        }
        generatedBiomes.ensureAll(plan.generatedOldIds());
    }

    /**
     * Pre-builds the {@code requested} most recently seen levels, newest first.
     *
     * <p>This is the M2b fix for "player logged out inside {@code infinity:dim_X}, server restart,
     * player logs straight back in": {@code PrepareSpawnTask} asks
     * {@code MinecraftServer#getLevel(dim_X)} during the configuration phase, and a {@code null}
     * answer silently sends the player to the overworld. Building the recent levels at
     * {@code SERVER_STARTED} makes that call hit the map instead.
     *
     * <p>Runs before the first tick, so inserting into {@code MinecraftServer.levels} is safe. One
     * broken dimension must not abort the server start, hence the per-id catch.
     *
     * <p>Deliberately does <b>not</b> refresh the recency order (see
     * {@link InfinityStore#markVisited(int)}), otherwise every restart would rotate the recent set.
     *
     * @return how many levels were built (or already existed)
     */
    public int restoreRecentLevels(int requested) {
        List<Integer> recent = store.recent(requested);
        if (recent.isEmpty()) {
            InfinityMod.LOGGER.info(
                    "[restore-levels] nothing to pre-build (restoreLevels={}, visited={})",
                    requested, store.visited().size());
            return 0;
        }
        int built = 0;
        long deadline = System.currentTimeMillis() + RESTORE_BUDGET_MS;
        int skipped = 0;
        for (int id : recent) {
            if (System.currentTimeMillis() > deadline) {
                // M36.4: the pre-build must never eat the watchdog budget. The remaining ids are
                // built on demand (and still answered by the getLevel fallback), they just do not
                // get their level object cached at boot.
                skipped = recent.size() - built;
                break;
            }
            try {
                getOrCreateNow(id, false, false);
                built++;
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[restore-levels] failed to pre-build {}: {}",
                        dimensionName(id), t.toString(), t);
            }
        }
        InfinityMod.LOGGER.info(
                "[restore-levels] pre-built {}/{} recent level(s) (restoreLevels={}, budget={} ms, "
                        + "skipped={}): {}",
                built, recent.size(), requested, RESTORE_BUDGET_MS, skipped, recent);
        return built;
    }

    // ---------------------------------------------------------------------------------------
    // Registration
    // ---------------------------------------------------------------------------------------

    /** Registers the {@code DimensionType} for {@code id} if needed, and notifies online players. */
    public Holder.Reference<DimensionType> ensureType(int id) {
        return ensureType(id, true);
    }

    private Holder.Reference<DimensionType> ensureType(int id, boolean broadcast) {
        return ensureType(id, broadcast, planFor(id));
    }

    /**
     * M39: registers the {@code DimensionType} of {@code id} from its resolved plan (the plan was
     * recorded before the first chunk of this id, so it cannot move under an existing level).
     */
    private Holder.Reference<DimensionType> ensureType(int id, boolean broadcast, ResolvedPlan plan) {
        Registry<DimensionType> registry = dimensionTypeRegistry();
        ResourceKey<DimensionType> key = typeKey(id);

        if (registry.containsKey(key)) {
            registeredIds.add(id);
            return registry.getOrThrow(key);
        }

        DimensionSpec spec = DimensionSpec.from(id);
        DimensionType type = DimensionTypeFactory.create(registry, spec, plan);
        CompoundTag nbt = encodeType(type, spec.id());
        int sizeBefore = registry.size();

        Holder.Reference<DimensionType> holder = RegistryBridge.register(registry, key, type);
        int registryId = registry.getId(holder.value());
        registeredIds.add(id);

        InfinityMod.LOGGER.info(
                "[register] id={} key={} registryId={} size {} -> {} frozen={} minY={} height={} "
                        + "skyLight={} ceiling={} fixedTime={} ambientLight={} skybox={}",
                id, key.identifier(), registryId, sizeBefore, registry.size(),
                RegistryBridge.isFrozen(registry), type.minY(), type.height(),
                type.hasSkyLight(), type.hasCeiling(), type.hasFixedTime(), type.ambientLight(),
                type.skybox());

        if (broadcast) {
            broadcast(key.identifier(), nbt, registryId);
        }
        return holder;
    }

    /** Serialises a {@code DimensionType} with the network (syncable attributes) codec. */
    private CompoundTag encodeType(DimensionType type, int id) {
        DataResult<Tag> result = DimensionType.NETWORK_CODEC.encodeStart(
                server.registryAccess().createSerializationContext(NbtOps.INSTANCE), type);
        Tag tag = result.getOrThrow(message -> new IllegalStateException(
                "[infinity] NETWORK_CODEC encode failed for id " + id + ": " + message));
        if (!(tag instanceof CompoundTag compound)) {
            throw new IllegalStateException(
                    "[infinity] NETWORK_CODEC produced " + tag.getClass().getName() + " for id " + id);
        }
        return compound;
    }

    /** Sends the already-encoded type to every online player, so hot-created dimensions work. */
    private int broadcast(Identifier key, CompoundTag nbt, int registryId) {
        int sent = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!ServerPlayNetworking.canSend(player, DimensionTypeAddPayload.TYPE)) {
                InfinityMod.LOGGER.debug("[broadcast] {} cannot receive {} yet",
                        player.getScoreboardName(), DimensionTypeAddPayload.TYPE.id());
                continue;
            }
            ServerPlayNetworking.send(player,
                    new DimensionTypeAddPayload(key, nbt, registryId));
            sent++;
            InfinityMod.LOGGER.info("[broadcast] sent DimensionType {} (registryId={}) to {}",
                    key, registryId, player.getScoreboardName());
        }
        return sent;
    }

    // ---------------------------------------------------------------------------------------
    // Level creation
    // ---------------------------------------------------------------------------------------

    /**
     * Returns the level for {@code id}, creating the {@code DimensionType}, the per-dimension
     * generator and the {@code ServerLevel} on demand.
     *
     * <p>The returned level is fully constructed and usable; it only becomes visible through
     * {@link MinecraftServer#getLevel(ResourceKey)} after the next {@link #flushPending()}, which
     * {@link InfinityMod} schedules at the end of the current tick. Use {@link #getOrCreateNow(int)}
     * when the caller cannot wait for the next tick (the login path).
     *
     * <p>The existence check goes through {@link #levelDirect(int)} rather than
     * {@code MinecraftServer#getLevel}: the latter is intercepted by M2b's lazy hook, which would
     * build the level synchronously and defeat the deferred insert this method exists for.
     */
    public ServerLevel getOrCreate(int id) {
        ServerLevel existing = levelDirect(id);
        if (existing != null) {
            store.markVisitedAndSave(id);
            return existing;
        }

        ServerLevel level = build(id);
        pendingLevels.add(level);
        store.markVisitedAndSave(id);

        InfinityMod.LOGGER.info("[create] level {} queued for the end-of-tick flush (pendingCount={})",
                level.dimension().identifier(), pendingLevels.size());
        return level;
    }

    /**
     * Builds the level for {@code id} and inserts it into {@code MinecraftServer.levels} right away.
     *
     * <p>Unlike {@link #getOrCreate(int)} this does not go through {@code pendingLevels}, because the
     * caller is answering a {@code getLevel} call and has no next tick to wait for. The two callers
     * are the boot-time pre-build ({@link #restoreRecentLevels(int)}) and the {@code getLevel}
     * fallback ({@link #getOrCreateNowFromKey}); both run outside the {@code tickChildren} level
     * iteration (server start, and the configuration phase inside {@code tickConnection}), so the
     * insert cannot invalidate an in-flight iterator over the map.
     */
    public ServerLevel getOrCreateNow(int id) {
        return getOrCreateNow(id, true, true);
    }

    private ServerLevel getOrCreateNow(int id, boolean markSeen, boolean computeSpawn) {
        ServerLevel present = levelDirect(id);
        if (present != null) {
            if (markSeen) {
                store.markVisitedAndSave(id);
            }
            return present;
        }

        // Restore fixed special-dimension platforms exactly as before. Only the
        // separate warmup path defers them until its loading ticket is ready.
        ServerLevel level = build(id, computeSpawn || SpecialDimensions.forId(id) != null);
        insertIntoLevels(level);
        if (markSeen) {
            store.markVisitedAndSave(id);
        } else {
            // Boot-time pre-build: keep the persisted recency order untouched, otherwise restarting
            // the server would rotate the "recent N" set.
            store.markVisited(id);
        }
        return level;
    }

    /**
     * Asks for the level of a portal destination to be created at the start of the next tick.
     *
     * <p><b>M3b:</b> the Funky Portal no longer uses this path. Returning {@code null} from
     * {@code getPortalDestination} while the level was created at the next tick start lost the
     * attempt, because 26.3 sets the portal cooldown before asking for the destination. The portal
     * now queues the entity in {@code PendingTeleports} and is teleported from
     * {@code END_SERVER_TICK} in the same tick. This method is kept for callers that only need the
     * level, without moving an entity.
     */
    public void requestPortalLevel(int id) {
        portalRequests.add(id);
    }

    /**
     * Creates every queued portal destination synchronously and returns how many levels were
     * created or already present.
     *
     * <p>Called from {@code ServerTickEvents.START_SERVER_TICK}, i.e. before {@code tickChildren}
     * starts iterating {@code MinecraftServer.levels}, so the immediate insert is safe. Since M3b
     * the portal block does not queue here anymore (see {@link #requestPortalLevel(int)}); the
     * tick-end path in {@code PendingTeleports} owns both level creation and the teleport.
     */
    public int flushPortalRequests() {
        if (portalRequests.isEmpty()) {
            return 0;
        }
        List<Integer> ids = new ArrayList<>(portalRequests);
        portalRequests.clear();
        int built = 0;
        for (int id : ids) {
            try {
                getOrCreateNow(id);
                built++;
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[portal] failed to create queued destination {}: {}",
                        dimensionName(id), t.toString(), t);
            }
        }
        InfinityMod.LOGGER.info("[portal] created {} queued portal destination(s) at tick start: {}",
                built, ids);
        return built;
    }

    /**
     * The {@code getLevel} fallback entry point used by {@code MinecraftServerMixin}.
     *
     * <p>Returns {@code null} for anything that is not an {@code infinity:dim_<id>} key, when no
     * server/manager is live, and when creation fails (the failure is logged, never thrown into
     * vanilla code, so a broken dimension degrades to 26.3's default overworld fallback instead of
     * disconnecting the player).
     */
    public static ServerLevel getOrCreateNowFromKey(MinecraftServer server, ResourceKey<Level> key) {
        if (server == null || key == null) {
            return null;
        }
        int id = idFromKey(key);
        if (id == NO_ID) {
            return null;
        }
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) {
            return null;
        }
        if (CREATING.get()) {
            InfinityMod.LOGGER.debug("[lazy] re-entrant getLevel({}) ignored", key.identifier());
            return null;
        }
        CREATING.set(Boolean.TRUE);
        try {
            // A login or respawn may refer to an old relay world by key. During a level tick
            // publish it via the normal end-of-tick queue so tickChildren's iterator stays valid.
            if (!server.isSameThread() || !server.isRunning()) return null;
            for (ServerLevel ticking : server.getAllLevels()) {
                if (ticking.isHandlingTick()) return manager.getOrCreate(id);
            }
            ServerLevel level = manager.getOrCreateNow(id);
            InfinityMod.LOGGER.info("[lazy] getLevel({}) created {} synchronously (levels.size={})",
                    key.identifier(), level.dimension().identifier(), manager.countLevels());
            return level;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[lazy] could not create {} on demand: {}",
                    key.identifier(), t.toString(), t);
            return null;
        } finally {
            CREATING.set(Boolean.FALSE);
        }
    }

    /**
     * 20w14's G-series dimensions: everything whose behaviour is defined by a
     * {@link SpecialDimension} implementation (G06's void shapes, G40's holes, …).
     *
     * <p>The registration order is the same as the generic path, so a special dimension keeps the
     * {@code _generated} biomes and wrapper structures of its spec (G40 needs both); a dimension that
     * does not use them (G06) says so via {@link SpecialDimension#usesGeneratedBiomes()} and gets an
     * empty biome source for its generator to ignore.
     *
     * <p>The arrival point comes from {@link SpecialDimension#spawn()} when the dimension overrides it
     * (G06: a platform at y=30 in the void); otherwise {@link SpawnFinder} runs exactly as it does for
     * a random dimension.
     */
    private ServerLevel buildSpecial(int id, SpecialDimension special, boolean computeSpawn) {
        long startedAt = System.nanoTime();
        DimensionSpec spec = DimensionSpec.from(id);
        Holder.Reference<DimensionType> holder = ensureType(id);
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            throw new IllegalStateException(
                    "[infinity] cannot create " + dimensionName(id) + ": overworld level is null");
        }

        // Same order as the generic path: biomes (must exist before the source binds), wrapper
        // structures, then the generator and the level.
        BiomeSource biomeSource;
        String biomeLabel;
        if (special.usesGeneratedBiomes()) {
            BiomePlan biomePlan = ensureGeneratedBiomes(spec, biomePlan(spec));
            registerGeneratedStructures(biomePlan);
            InfinityBiomeSource infinity = new InfinityBiomeSource(biomePlan.keys(),
                    biomePlan.oldIds(), spec.biomeSettingsSeed()).bind(biomeRegistry());
            biomeSource = infinity;
            biomeLabel = infinity.describe();
        } else {
            // A dimension that supplies its own fixed biome (G04's void world). The generator may
            // ignore the source; the log then says "fixed:<biome>" instead of "placeholder".
            // The biome still decides natural mob spawning, so it is the 20w14 value per dimension.
            ResourceKey<Biome> fixed = special.fixedBiome();
            biomeSource = new FixedBiomeSource(biomeRegistry().getOrThrow(fixed));
            biomeLabel = "fixed:" + fixed.identifier();
        }

        ChunkGenerator generator = special.createGenerator(server, spec, biomeSource);
        LevelStem stem = new LevelStem(holder, generator);
        ServerLevel level = ServerLevelFactory.create(server, levelKey(id), stem, spec.generatorSeed());
        builtById.put(id, level);
        long levelAt = System.nanoTime();

        BlockPos spawn = null;
        if (computeSpawn) {
            spawn = special.spawn();
            if (spawn != null) {
                if (special.platformAtSpawn()) {
                    placePlatform(level, spawn, special.platformBlock());
                }
                spawnById.put(id, spawn);
            } else {
                spawn = safeSpawn(level, id);
            }
        }
        long spawnAt = System.nanoTime();

        InfinityMod.LOGGER.info(
                "[create] special level {} built (id={}, special={}, generator={}, holes={}, "
                        + "genSeed={}, biomes=[{}], spawn={})",
                level.dimension().identifier(), id, special.name(), generatorName(generator),
                special.holes(), spec.generatorSeed(), biomeLabel, formatPos(spawn));
        // Build timing: a special dimension that uses the _generated biomes still runs the 32 random
        // features, so it gets a cost estimate too; a fixed-biome one does not and passes null.
        PerformanceLog.levelBuilt(id, server.getTickCount(), startedAt, levelAt, spawnAt,
                biomePlan(spec).keys().size(),
                special.usesGeneratedBiomes() ? spec : null);
        return level;
    }

    /** A 3×3 platform under {@code spawn}, for dimensions whose fixed spawn is in the air. */
    private static void placePlatform(ServerLevel level, BlockPos spawn, BlockState platform) {
        int y = spawn.getY() - 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(spawn.getX() + dx, y, spawn.getZ() + dz), platform);
            }
        }
    }

    /**
     * Clears the two landing rows (feet and head, 3×3) to air.
     *
     * <p><b>M40 review R1 (finding H1):</b> a platform pad alone does not guarantee that the player
     * arrives in air — a random shape/feature can occupy the two rows above the pad. Only
     * <b>non-air, non-fluid</b> blocks are replaced ({@link SpawnSearchMath#needsLandingClear}), so
     * an existing water/lava column keeps its fluid (the port's "never dig a fluid column open"
     * rule); a fluid covered column is handled by the raise/refuse decision, not by clearing.
     */
    private static void clearLandingRows(ServerLevel level, int x, int feetY, int z) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockState state = level.getBlockState(cursor.set(x + dx, feetY + dy, z + dz));
                    if (SpawnSearchMath.needsLandingClear(state.isAir(),
                            !state.getFluidState().isEmpty())) {
                        level.setBlockAndUpdate(cursor, air);
                    }
                }
            }
        }
    }

    /** {@code SURFACE} / {@code CAVES} / … for our generator, the class name for anything else. */
    private static String generatorName(ChunkGenerator generator) {
        if (generator instanceof InfinityChunkGenerator infinity) {
            return infinity.typeName();
        }
        return generator.getClass().getSimpleName();
    }

    /**
     * Wall-clock budget of the boot-time pre-build (M36.4).
     *
     * <p>Each restored level costs a chunk generation and the whole loop runs inside one
     * {@code SERVER_STARTED} callback, i.e. inside one server tick. The vanilla watchdog allows
     * 120 s for one tick; 25 s leaves plenty of margin for the rest of the boot while still
     * pre-building every dimension that matters in practice.
     */
    public static final long RESTORE_BUDGET_MS = 25_000L;

    private ServerLevel build(int id) {
        return build(id, true);
    }

    /** Use the regular biome, feature and structure registries without marking a numeric ID visited. */
    ChunkGenerator sampleGenerator(String preset, int minY, int height) {
        int id = DimHash.hash("test_dimension:" + preset);
        DimensionSpec spec = DimensionSpec.from(id);
        ResolvedPlan shape = ResolvedPlanResolver.weighted(spec).withTerrain(preset, minY, height);
        BiomePlan base = biomePlan(spec);
        if (shape.megastructure() && !shape.singleBiome()) base = megastructureSampleBiomes(base);
        BiomePlan palette = ensureGeneratedBiomes(spec, base);
        registerGeneratedStructures(palette);
        return RandomWorldPlan.create(server.registryAccess(), spec, GeneratorSpec.from(spec),
                BiomeClimatePlan.from(id), palette.keys(), palette.oldIds(), shape).generator();
    }

    /**
     * The named test seed has a single generated biome with no structure rolls. Its climate
     * point loses to snowy slopes across the entire starting mountain range. Give the sample
     * three more seeded regions, using the regular climate and feature pipeline. This never
     * changes the palette, draw order or biome IDs of a numeric dimension.
     */
    static BiomePlan megastructureSampleBiomes(BiomePlan base) {
        if (!RandomBiomeRegistry.generatedEnabled()) return base;
        var keys = new ArrayList<>(base.keys());
        var ids = new ArrayList<>(base.oldIds());
        // These three climate seeds keep the first pass open, with populated side valleys.
        // Do not roll on entry: already generated chunks must meet their neighbours.
        for (int region : new int[] {135, 257, 392}) {
            int id = DimHash.hash("test_dimension:megastructure:biome:" + region);
            ResourceKey<Biome> key = planKeyFor(id);
            if (keys.contains(key)) continue;
            keys.add(key);
            ids.add(id);
        }
        return new BiomePlan(List.copyOf(keys), List.copyOf(ids));
    }

    /**
     * Builds the level, optionally skipping the arrival-point search.
     *
     * <p><b>M36.4:</b> the boot-time pre-build ({@link #restoreRecentLevels(int)}) used to run the
     * full {@code safeSpawn} search for <i>every</i> recently-visited dimension inside one
     * {@code SERVER_STARTED} callback. That search generates chunk {@code [0,0]} synchronously, and
     * with the M36 decoration/structure load (plus the aligned 384-block floating shape) a dozen
     * recent dimensions exceeded the 120 s watchdog budget, so the server was killed on boot
     * (crash-2026-11-21_18.02.17). Restoring a level does not need the position: {@link #spawnFor}
     * computes and caches it lazily the first time a player actually arrives.
     *
     * @param computeSpawn {@code false} for the boot pre-build, {@code true} for every on-demand
     *                     creation (the caller is about to teleport a player there)
     */
    private ServerLevel build(int id, boolean computeSpawn) {
        regionClose.awaitReopen(id);
        SpecialDimension special = SpecialDimensions.forId(id);
        if (special != null) {
            return buildSpecial(id, special, computeSpawn);
        }
        long startedAt = System.nanoTime();
        DimensionSpec spec = DimensionSpec.from(id);
        GeneratorSpec generatorSpec = GeneratorSpec.from(spec);
        // M39: one plan for the whole build (dimension type, generator, decoration, spawn policy).
        ResolvedPlan resolvedPlan = planFor(id);
        Holder.Reference<DimensionType> holder = ensureType(id, true, resolvedPlan);

        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            throw new IllegalStateException(
                    "[infinity] cannot create " + dimensionName(id) + ": overworld level is null");
        }

        // Per-dimension generator: biome source first (it logs unknown biomes), then the generator.
        // M4a: the generated biomes of this dimension must exist in the biome registry *before* the
        // source is bound, otherwise the source would resolve them to the plains fallback.
        BiomePlan biomePlan = ensureGeneratedBiomes(spec, biomePlan(spec));
        // M4c: wrapper structures per generated biome, before the level (and therefore before
        // ChunkGenerator#createState) exists.
        // M40: a packed dimension instead gets exactly one packed structure (its own single type),
        // with the same timing. Skipping the per-biome wrappers is what keeps the dimension "one
        // structure type only"; the state filter in RandomNoiseChunkGenerator then hides every other
        // set from the level. The packed registration happens after the generator is built (below),
        // because its biome gate must be the *actual* BiomeSource#possibleBiomes of the level.
        if (!resolvedPlan.packedVoid()) {
            registerGeneratedStructures(biomePlan);
        }

        // M9: the default path is vanilla noise terrain (see RandomWorldPlan); the legacy
        // InfinityChunkGenerator stays available for A/B via -Dinfinity.generator.legacy=true.
        BiomeSource biomeSource;
        ChunkGenerator generator;
        String generatorInfo;
        if (RandomWorldPlan.legacyEnabled()) {
            InfinityBiomeSource legacySource =
                    new InfinityBiomeSource(biomePlan.keys(), biomePlan.oldIds(),
                            spec.biomeSettingsSeed()).bind(biomeRegistry());
            InfinityChunkGenerator legacy = new InfinityChunkGenerator(
                    legacySource, spec.generatorSeed(), spec.generatorType(), generatorSpec,
                    spec.biomeSettingsSeed(), false);
            biomeSource = legacySource;
            generator = legacy;
            generatorInfo = "generator=" + legacy.typeName() + " (legacy InfinityChunkGenerator)"
                    + " genSeed=" + spec.generatorSeed()
                    + " seaLevel=" + generatorSpec.seaLevel()
                    + " ground=" + BlockMapper.display(generatorSpec.groundBlock())
                    + " liquid=" + BlockMapper.display(generatorSpec.liquidBlock())
                    + " (" + generatorSpec.liquidKind() + ")";
        } else {
            RandomWorldPlan plan = RandomWorldPlan.create(server.registryAccess(), spec,
                    generatorSpec, BiomeClimatePlan.from(id), biomePlan.keys(), biomePlan.oldIds(),
                    resolvedPlan);
            biomeSource = plan.biomeSource();
            generator = plan.generator();
            generatorInfo = plan.describe();
        }
        if (resolvedPlan.packedVoid()) {
            // M40: register before ServerLevelFactory.create (the StructureManager/ChunkMap of the
            // new level must find the structure key, and createState runs inside the constructor).
            PackedStructures.ensure(server, id, resolvedPlan.packedStructureId(),
                    packedBiomes(biomePlan, biomeSource));
        }
        LevelStem stem = new LevelStem(holder, generator);

        ServerLevel level = ServerLevelFactory.create(server, levelKey(id), stem, spec.generatorSeed());
        builtById.put(id, level);
        long levelAt = System.nanoTime();

        // Cache the arrival point before anyone can teleport there (chunk [0,0] is generated here).
        // M36.4: skipped for the boot-time pre-build, where the chunk generation is the expensive part
        // and no player is arriving yet; spawnFor(id) fills the cache on first actual use.
        BlockPos spawn = null;
        if (computeSpawn) {
            var cached = spawnById.get(id);
            if (cached != null && SpawnFinder.isLandingSafe(level, cached)) {
                spawn = cached;
            } else if (resolvedPlan.voidPreset()) {
                // Void preset (M17): no terrain, but the random shapes/features are real blocks, so
                // the arrival search runs here too (a player standing on a shape beats a stone pad).
                // Chunk [0,0] must be generated first: the search only inspects loaded chunks.
                level.getChunk(0, 0);
                spawn = voidArrival(level, id);
                spawnById.put(id, spawn);
            } else {
                spawn = safeSpawn(level, id);
            }
        }
        long spawnAt = System.nanoTime();

        String biomeLabel = biomeSource instanceof ClimateBiomeSource climate
                ? climate.describe()
                : biomeSource instanceof InfinityBiomeSource infinity
                        ? infinity.describe()
                        : biomeSource.toString();
        InfinityMod.LOGGER.info(
                "[create] level {} built (id={}, {}, spawn={}, biomes=[{}], generated=[{}])",
                level.dimension().identifier(), id, generatorInfo, formatPos(spawn), biomeLabel,
                describeGenerated(biomePlan));
        // Build timing + per-dimension feature cost estimate (see PerformanceLog). The sweep between
        // startedAt and levelAt covers biomes/generator/ServerLevel; safeSpawn (which generates chunk
        // [0,0]) is measured separately because it is usually the dominant cost of a build.
        PerformanceLog.levelBuilt(id, server.getTickCount(), startedAt, levelAt, spawnAt,
                biomePlan.keys().size(), spec);
        return level;
    }

    /** {@code _generated:<id>=<oldId>, ...} for the create log; {@code none} when everything is vanilla. */
    private static String describeGenerated(BiomePlan plan) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < plan.keys().size(); i++) {
            ResourceKey<Biome> key = plan.keys().get(i);
            if (RandomBiomeRegistry.isGeneratedKey(key)) {
                names.add(key.identifier() + "=" + plan.oldIds().get(i));
            }
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    /** Queue only. All registry changes run on this server's thread after the level loop. */
    public void requestWarmup(int id) { warmups.request(id); }
    public boolean warmupReady(int id) { return warmups.ready(id); }
    public boolean warmupFailed(int id) { return warmups.failed(id); }
    public void cancelWarmup(int id) { warmups.cancel(id); }
    public void beginWarmupTick() { warmups.beginTick(); }
    public void tickWarmups() { warmups.tick(); }

    // Registration and insertion must never happen in chunk workers. Limit each batch
    // of generated biomes, including their wrapper structures and client updates.
    List<Integer> warmupBiomes(int id) {
        ensureType(id);
        SpecialDimension special = SpecialDimensions.forId(id);
        if (!RandomBiomeRegistry.generatedEnabled()
                || (special != null && !special.usesGeneratedBiomes())) {
            return List.of();
        }
        return biomePlan(DimensionSpec.from(id)).generatedOldIds();
    }

    void warmupBatch(int id, List<Integer> ids) {
        broadcastBiomes(generatedBiomes.ensureAll(ids));
        if (generatedStructures != null && GeneratedStructureRegistry.enabled()
                && !planFor(id).packedVoid()) {
            for (int oldId : ids) {
                Holder.Reference<Biome> biome = generatedBiomes.lookup(oldId);
                if (biome != null) generatedStructures.ensure(oldId, biome);
            }
        }
    }

    ServerLevel openForWarmup(int id) {
        ServerLevel level = levelDirect(id);
        if (level == null) {
            level = build(id, false);
            insertIntoLevels(level);
            if (SpecialDimensions.forId(id) == null) prewarmed.add(id);
        }
        // Only the eventual getOrCreateNow on transfer updates visited history.
        return level;
    }

    BlockPos warmupOrigin(int id) {
        BlockPos cached = spawnById.get(id);
        if (cached != null) return cached;
        SpecialDimension special = SpecialDimensions.forId(id);
        return special != null && special.spawn() != null ? special.spawn() : BlockPos.ZERO;
    }

    ArrivalPortal.LandingScan warmupScan(ServerLevel level, int id, BlockPos origin) {
        if (level.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator generator
                && generator.inverted()) {
            spawnById.put(id, net.jhjack.infinity.worldgen.random.InvertedSamplePlacement.arrival(level, 0, 0));
            return null;
        }
        SpecialDimension special = SpecialDimensions.forId(id);
        if (special != null && special.spawn() != null) {
            if (special.platformAtSpawn() && !spawnById.containsKey(id)) {
                placePlatform(level, origin, special.platformBlock());
            }
            if (SpawnFinder.isLandingSafe(level, origin)) {
                spawnById.put(id, origin);
                return null;
            }
        }
        if (spawnById.containsKey(id) && SpawnFinder.isLandingSafe(level, origin)) return null;
        ArrivalHeight.Kind kind = arrivalKindFor(id, level);
        int target = arrivalTargetY(level, id, kind);
        return new ArrivalPortal.LandingScan(level, new BlockPos(origin.getX(), target, origin.getZ()), kind);
    }

    void finishWarmup(ServerLevel level, int id, ArrivalPortal.LandingScan scan) {
        BlockPos feet = scan.best();
        if (feet == null || !SpawnFinder.isLandingSafe(level, feet)) {
            BlockPos anchor = scan.anchor();
            feet = SpawnFinder.safeLanding(level, anchor);
            if (feet == null || !SpawnFinder.isLandingSafe(level, feet)) {
                feet = carveSpawn(level, anchor.getX(), anchor.getZ(), anchor.getY());
            }
        }
        if (!SpawnFinder.isLandingSafe(level, feet)) {
            throw new IllegalStateException("no safe landing for " + dimensionName(id));
        }
        spawnById.put(id, feet);
    }

    /** The level if this manager or {@code MinecraftServer.levels} already has it; never calls getLevel. */
    private ServerLevel levelDirect(int id) {
        ServerLevel local = builtById.get(id);
        if (local != null) {
            return local;
        }
        return ServerLevelFactory.levels(server).get(levelKey(id));
    }

    /** Publishes a freshly built level in {@code MinecraftServer.levels}. */
    private void insertIntoLevels(ServerLevel level) {
        Map<ResourceKey<Level>, ServerLevel> levels = ServerLevelFactory.levels(server);
        ServerLevel previous = levels.putIfAbsent(level.dimension(), level);
        if (previous == null) {
            InfinityMod.LOGGER.info("[create-now] {} inserted into levels immediately; levels.size={} ({})",
                    level.dimension().identifier(), levels.size(), describeLevels(levels));
        } else {
            InfinityMod.LOGGER.warn("[create-now] {} was already in levels; keeping the existing instance",
                    level.dimension().identifier());
        }
    }

    private int countLevels() {
        return ServerLevelFactory.levels(server).size();
    }

    /** Observation only. Periodic checks must never trigger a landing search or load chunks. */
    public @org.jspecify.annotations.Nullable BlockPos cachedSpawn(int id) {
        return spawnById.get(id);
    }

    /**
     * The cached safe spawn of {@code id}, computing it on first use.
     *
     * <p>26.3 has no per-level spawn setter (see the class comment), so this cache is what
     * {@code /infinity goto} uses instead of the vanilla heightmap.
     *
     * <p><b>M40 item 1:</b> the cache is session state computed at build time, but the player can
     * flood the arrival point with water/lava (or mine the floor away) between two visits. A relay
     * hop then used that stale point and the 3×3 platform ended up in lava. The cache-hit path
     * therefore re-validates <b>once per actual arrival</b> (never per tick): an unsafe point is
     * dropped and recomputed through {@link #safeSpawn}, logging the invalidation.
     */
    public BlockPos spawnFor(int id) {
        BlockPos cached = spawnById.get(id);
        ServerLevel level = levelIfPresent(id);
        if (cached != null && level != null && !SpawnFinder.isLandingSafe(level, cached)) {
            InfinityMod.LOGGER.warn("[spawn] {} cached arrival point {} is no longer a dry landing "
                            + "(fluid at/next to the feet or the floor is gone); cache invalidated and "
                            + "recomputed", level.dimension().identifier(), formatPos(cached));
            spawnById.remove(id);
            cached = null;
        }
        if (cached != null || level == null) {
            return cached;
        }
        return safeSpawn(level, id);
    }

    /**
     * Whether the arrival position of a random dimension is found by 20w14's portal-frame search
     * instead of the old safe-point search ({@code -Dinfinity.arrivalPortalSearch=false} restores the
     * pre-fix behaviour for A/B tests).
     *
     * <p>The search is <b>read-only</b>: it never places a portal. Only a real portal trip builds one
     * (see {@code ReturnPortal#arrive}).
     */
    public static boolean arrivalPortalSearchEnabled() {
        return InfinityConfig.arrivalPortalSearch();
    }

    /** Runs {@link SpawnFinder}, never letting a broken dimension abort level creation. */
    private BlockPos safeSpawn(ServerLevel level, int id) {
        if (level.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator generator
                && generator.inverted()) {
            BlockPos ledge = net.jhjack.infinity.worldgen.random.InvertedSamplePlacement.arrival(level, 0, 0);
            spawnById.put(id, ledge);
            return ledge;
        }
        BlockPos spawn = null;
        // 20w14's arrival position: where the portal of the corresponding position would be
        // (reference ServerPlayer#changeDimension lines 673-676). Read-only — a command must not
        // leave a portal behind, only a real portal trip builds one.
        if (arrivalPortalSearchEnabled()) {
            try {
                ArrivalHeight.Kind kind = arrivalKindFor(id, level);
                int targetY = arrivalTargetY(level, id, kind);
                spawn = ArrivalPortal.search(level, new BlockPos(0, targetY, 0), Direction.Axis.X,
                        kind);
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[arrival] portal-frame search failed in dimension {} (id {}); "
                        + "falling back to the safe-point search: {}",
                        level.dimension().identifier(), id, t.toString(), t);
                spawn = null;
            }
        }
        if (spawn == null) {
            try {
                spawn = SpawnFinder.find(level, 0, 0);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[spawn] spawn search failed in dimension {} (id {}); "
                        + "falling back to (0, 100, 0)", level.dimension().identifier(), id, t);
                spawn = new BlockPos(0, 100, 0);
            }
        }
        if (spawn.getY() >= level.getMaxY() - 2) {
            BlockPos below = findGroundBelow(level, spawn.getX(), spawn.getZ(),
                    level.getMaxY() - 3);
            if (below != null) {
                spawn = below;
            } else {
                int y = Math.max(level.getMinY() + 2, Math.min(level.getMaxY() - 3, 64));
                spawn = carveSpawn(level, spawn.getX(), spawn.getZ(), y);
            }
        }
        // M40 item 1: the contract handed to gameplay/relay is "two passable feet/head blocks over a
        // standable floor + a dry 5x5 neighbourhood". Every path above (portal-frame search, the
        // finder, the top clamp, the carve) goes through this final gate, so an arrival point can
        // never be a fluid column even when a search step mis-selected one.
        if (!SpawnFinder.isLandingSafe(level, spawn)) {
            BlockPos repaired = SpawnFinder.safeLanding(level, spawn);
            if (repaired != null) {
                InfinityMod.LOGGER.warn("[spawn] {} arrival point {} is not a dry landing; repaired "
                        + "to {}", level.dimension().identifier(), formatPos(spawn),
                        formatPos(repaired));
                spawn = repaired;
            } else {
                // M40 review R1/R2 (findings H1/L3): never hand an unsafe point to gameplay/relay.
                // Fell back to a deterministic dry 3x3 pad: raise above the 5x5 neighbourhood fluid,
                // write the stone pad and clear its two rows (carvePad does exactly that).
                Integer platformY = SpawnFinder.safePlatformY(level, spawn.getX(), spawn.getZ(),
                        spawn.getY() - 1);
                int padY = platformY == null
                        ? Math.max(level.getMinY() + 2, level.getMaxY() - 3) : platformY;
                BlockPos pad = new BlockPos(spawn.getX(), padY + 1, spawn.getZ());
                carvePad(level, pad.getX(), pad.getZ(), pad.getY());
                InfinityMod.LOGGER.error("[spawn] {} arrival point {} is not a dry landing and "
                        + "safeLanding found no place; fell back to a deterministic 3x3 stone platform "
                        + "at {}", level.dimension().identifier(), formatPos(spawn), formatPos(pad));
                spawn = pad;
                if (!SpawnFinder.isLandingSafe(level, spawn)) {
                    InfinityMod.LOGGER.error("[spawn] {} deterministic platform at {} still fails "
                            + "isLandingSafe (fully flooded column?)", level.dimension().identifier(),
                            formatPos(spawn));
                }
            }
        }
        spawnById.put(id, spawn);
        return spawn;
    }

    /**
     * The y the arrival search of {@code id} aims at.
     *
     * <p>With {@code arrivalRandomY} on (the default) it is drawn per dimension id from the preset's
     * band ({@link ArrivalHeight}): a caves dimension gets a height inside the cave volume instead of
     * the first floor under its roof, floating/noodle/void dimensions get the whole build height, and
     * a surface dimension a narrow band around its terrain. The draw is a pure function of the id, so
     * a dimension always arrives at the same height.
     *
     * <p>{@code arrivalRandomY=false} (A/B) returns the old fixed anchor: the roof for a caves
     * dimension, the surface (or sea level) otherwise.
     *
     * <p>M40: the {@code kind} is computed once by {@link #arrivalKindFor} from the dimension's
     * <b>plan</b> and passed in, so the drawn target and the {@link ArrivalPortal} scan window always
     * use the same family (a packed dimension is a VOID band even when its kind coin says
     * {@code caves}; a persisted plan keeps the kind it was built with).
     */
    private int arrivalTargetY(ServerLevel level, int id, ArrivalHeight.Kind kind) {
        if (!InfinityConfig.arrivalRandomY()) {
            return SpawnFinder.arrivalAnchorY(level);
        }
        try {
            ArrivalHeight.Band band = SpawnFinder.arrivalBand(level, kind);
            int target = ArrivalHeight.targetY(id, band);
            // One line per built dimension: which band the preset allows and which height this id
            // drew from it. The arrival search logs the feet it actually found next to it.
            InfinityMod.LOGGER.info("[arrival] {} target={} band=[{},{}] kind={}",
                    level.dimension().identifier(), target, band.low(), band.high(), kind);
            return target;
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[arrival] could not draw the arrival height of dimension {} "
                            + "(id {}); using the fixed anchor: {}",
                    level.dimension().identifier(), id, t.toString());
            return SpawnFinder.arrivalAnchorY(level);
        }
    }

    /**
     * M40: the arrival band kind of one dimension, taken from its <b>plan</b>.
     *
     * <p>The plan is the persisted authority, so a dimension keeps the arrival band it was built
     * with even when the current config (or today's id predicates) would resolve differently:
     *
     * <ul>
     *   <li>{@code noodle}/{@code linePlane}/{@code packedVoid}/{@code voidPreset} come straight from
     *       the plan (a packed dimension is air, so it uses the VOID band whatever its kind coin);</li>
     *   <li>otherwise the plan's {@code generatorType} maps to CAVES/FLOATING/SURFACE;</li>
     *   <li>the 43 hard-coded G dimensions keep {@link SpawnFinder#arrivalKind} (their generator, not
     *       the id predicate, decides their shape);</li>
     *   <li>a foreign generator (legacy A/B or a decoded stem) also falls back to
     *       {@link SpawnFinder#arrivalKind}, whose own packed fallback covers a decoded packed
     *       generator.</li>
     * </ul>
     */
    private ArrivalHeight.Kind arrivalKindFor(int id, ServerLevel level) {
        if (SpecialDimensions.forId(id) != null || SpecialDimensions.isKnown(id)) {
            return SpawnFinder.arrivalKind(level);
        }
        ResolvedPlan plan = planFor(id);
        if (plan.noodle()) {
            return ArrivalHeight.Kind.NOODLE;
        }
        if (plan.linePlane()) {
            return ArrivalHeight.Kind.LINE_PLANE;
        }
        if (plan.packedVoid() || plan.voidPreset()) {
            return ArrivalHeight.Kind.VOID;
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        if (generator instanceof RandomNoiseChunkGenerator noise) {
            // The plan is available for every random id; the runtime flags are only a fallback for a
            // generator that was built without one (a decoded stem), which the plan covers anyway.
            if (noise.noodle()) {
                return ArrivalHeight.Kind.NOODLE;
            }
            if (noise.linePlane()) {
                return ArrivalHeight.Kind.LINE_PLANE;
            }
            if (noise.packedVoid()) {
                return ArrivalHeight.Kind.VOID;
            }
            return switch (plan.generatorType()) {
                case DimensionSpec.GENERATOR_CAVES -> ArrivalHeight.Kind.CAVES;
                case DimensionSpec.GENERATOR_FLOATING -> ArrivalHeight.Kind.FLOATING;
                default -> ArrivalHeight.Kind.SURFACE;
            };
        }
        return SpawnFinder.arrivalKind(level);
    }

    /**
     * The arrival point of a void preset.
     *
     * <p>A void dimension has no terrain, but its random shapes/features are real blocks — landing on
     * one is what the player asked for. The search runs on the generated chunk {@code [0, 0]} (and
     * any other already-loaded chunk in the spiral) and never generates a chunk itself. Only when it
     * finds nothing at all does the old 3×3 stone platform come back, now at the drawn target height
     * instead of a fixed y=64.
     *
     * <p><b>M40 item 1:</b> the platform is raised above the void preset's bottom fluid. A void
     * dimension disables aquifers, so {@code NoiseBasedChunkGenerator}'s global fluid picker floods
     * every block below the settings sea level (forced to 0 for a void preset) with the dimension's
     * default fluid, and every block below y=-54 with lava regardless. In
     * {@code infinity:dim_1447498693} (default fluid = lava) that is a lava ocean up to y=-1, and
     * the pre-fix platform at the drawn target y=-8 put the player inside the lava (playtest 3,
     * 00:08:46 — see {@code docs/research/97-m40-arrival-lava.md}).
     */
    private BlockPos voidArrival(ServerLevel level, int id) {
        int targetY = VOID_ARRIVAL_Y; // A/B fallback: the pre-fix fixed platform height
        if (arrivalPortalSearchEnabled()) {
            ArrivalHeight.Kind kind = arrivalKindFor(id, level);
            targetY = arrivalTargetY(level, id, kind);
            try {
                BlockPos spawn = ArrivalPortal.search(level, new BlockPos(0, targetY, 0),
                        Direction.Axis.X, kind);
                if (spawn != null) {
                    // M40 review R1 (finding H1): a "shape/feature" spot can still have solid
                    // blocks in its feet/head rows (a shape roof over a pocket). Clear the two rows
                    // (non-air, non-fluid only) and then run the full gate; a wet decoration spot
                    // must fall through to the dry stone platform instead.
                    clearLandingRows(level, spawn.getX(), spawn.getY(), spawn.getZ());
                    if (SpawnFinder.isLandingSafe(level, spawn)) {
                        return spawn;
                    }
                    InfinityMod.LOGGER.warn("[arrival] void arrival {} in dimension {} is not a dry "
                            + "landing (fluid next to it or no real floor) even after clearing its two "
                            + "rows; using the dry stone platform instead", formatPos(spawn),
                            level.dimension().identifier());
                }
            } catch (Throwable t) {
                InfinityMod.LOGGER.warn("[arrival] void arrival search failed in dimension {} "
                                + "(id {}); placing a platform instead: {}",
                        level.dimension().identifier(), id, t.toString(), t);
            }
        }
        int fluidTop = SpawnFinder.fluidTopAround(level, 0, 0);
        Integer safeFeet = SpawnSearchMath.platformFeetY(targetY, fluidTop, level.getMinY(),
                level.getMaxY());
        int feetY;
        if (safeFeet != null) {
            feetY = safeFeet;
        } else {
            // The whole column is fluid: the top of the build box is the only dry place left.
            feetY = Math.max(level.getMinY() + 2, level.getMaxY() - 3);
            InfinityMod.LOGGER.warn("[spawn] {} void preset: no dry row for the platform (fluidTop={}); "
                            + "forcing it to the top of the build box y={}",
                    level.dimension().identifier(),
                    fluidTop == SpawnSearchMath.NO_FLUID ? "none" : Integer.toString(fluidTop), feetY);
        }
        BlockPos spawn = new BlockPos(0, feetY, 0);
        placePlatform(level, spawn, Blocks.STONE.defaultBlockState());
        clearLandingRows(level, 0, feetY, 0);
        int raises = 0;
        while (raises < VOID_PLATFORM_MAX_RAISES
                && !SpawnFinder.isPlatformAreaDry(level, 0, feetY - 1, 0)) {
            if (feetY >= level.getMaxY() - 3) {
                break;
            }
            feetY++;
            spawn = new BlockPos(0, feetY, 0);
            placePlatform(level, spawn, Blocks.STONE.defaultBlockState());
            clearLandingRows(level, 0, feetY, 0);
            raises++;
        }
        if (!SpawnFinder.isPlatformAreaDry(level, 0, feetY - 1, 0)) {
            InfinityMod.LOGGER.warn("[spawn] WARN {} void preset: the platform still sees a fluid at "
                    + "y={}; leaving it at the top of the build box", level.dimension().identifier(),
                    feetY - 1);
        }
        // M40 review R1 (finding H1): final gate. Even after raising above the fluid, a random
        // shape/feature can occupy the feet/head rows (cleared above, but the clearing may itself
        // have re-run a neighbour update / the pad may be inside a shape body). Never hand a "inside
        // a block" spawn to the caller: safeLanding repairs it, and when that finds nothing the
        // platform is raised once more and its two rows cleared again.
        if (!SpawnFinder.isLandingSafe(level, spawn)) {
            BlockPos repaired = SpawnFinder.safeLanding(level, spawn);
            if (repaired != null) {
                InfinityMod.LOGGER.warn("[spawn] {} void platform final gate: {} is not a landing; "
                        + "safeLanding repaired it to {}", level.dimension().identifier(),
                        formatPos(spawn), formatPos(repaired));
                spawn = repaired;
            } else {
                Integer raisedPlatformY = SpawnFinder.safePlatformY(level, 0, 0, spawn.getY() - 1);
                int platformY = raisedPlatformY == null
                        ? Math.max(level.getMinY() + 2, level.getMaxY() - 3) : raisedPlatformY;
                spawn = new BlockPos(0, platformY + 1, 0);
                placePlatform(level, spawn, Blocks.STONE.defaultBlockState());
                clearLandingRows(level, 0, spawn.getY(), 0);
                InfinityMod.LOGGER.warn("[spawn] {} void platform final gate: safeLanding found no "
                        + "place; raised the 3x3 pad to ({}, {}, {})",
                        level.dimension().identifier(), 0, platformY, 0);
                if (!SpawnFinder.isLandingSafe(level, spawn)) {
                    InfinityMod.LOGGER.error("[spawn] {} void platform at {} still fails the final "
                            + "gate (fully flooded column?)", level.dimension().identifier(),
                            formatPos(spawn));
                }
            }
        }
        InfinityMod.LOGGER.info("[spawn] {} void preset: no shape/feature to stand on; placed a 3x3 "
                        + "stone platform at ({}, {}, {}) [target={}, fluidTop={}, raised={}]",
                level.dimension().identifier(), spawn.getX(), spawn.getY(), spawn.getZ(), targetY,
                fluidTop == SpawnSearchMath.NO_FLUID ? "none" : Integer.toString(fluidTop),
                feetY - 1 != targetY);
        return spawn;
    }

    /** How many times a void platform may be raised when the post-placement fluid check fails. */
    private static final int VOID_PLATFORM_MAX_RAISES = 3;

    /**
     * First feet position below {@code fromY} with two air blocks and solid support.
     *
     * <p>M40 item 1: "solid support" is the strict {@link SpawnFinder#isRealFloor} test (non-empty
     * collision shape), not {@code !isAir()}. The old test accepted a water surface (a fluid is not
     * air) and a sculk-vein/glow-lichen decoration (solid by 26.3's {@code forceSolidOn} but
     * collidable by nothing), both of which drop the player into the fluid underneath.
     */
    private static BlockPos findGroundBelow(ServerLevel level, int x, int z, int fromY) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = Math.min(fromY, level.getMaxY() - 2); y > level.getMinY() + 1; y--) {
            if (!level.getBlockState(cursor.set(x, y, z)).isAir()) {
                continue;
            }
            if (!level.getBlockState(cursor.set(x, y + 1, z)).isAir()) {
                continue;
            }
            BlockState below = level.getBlockState(cursor.set(x, y - 1, z));
            if (SpawnFinder.isRealFloor(below, level, cursor)) {
                return new BlockPos(x, y, z);
            }
        }
        return null;
    }

    /**
     * Carves a 3x3 stone pad with two air blocks above it (solid ceiling fallback) and returns the
     * resulting feet position.
     *
     * <p>M40 item 1: the pad height is raised above the 5x5 neighbourhood fluid (the void preset's
     * bottom fluid, a lava sea under a low ceiling, …) and the pad is verified after the carve. A
     * fluid adjacent to the pad would be flowed onto it, which is exactly the "3x3 platform inside
     * the lava" playtest bug.
     */
    private static BlockPos carveSpawn(ServerLevel level, int x, int z, int y) {
        int fluidTop = SpawnFinder.fluidTopAround(level, x, z);
        Integer safeFeet = SpawnSearchMath.platformFeetY(y, fluidTop, level.getMinY(),
                level.getMaxY());
        int feetY = safeFeet == null ? y : safeFeet;
        carvePad(level, x, z, feetY);
        // M40 review R1: the same full gate as every other path, so a carved pad inside a shape/fluid
        // is caught here instead of by the caller.
        if (safeFeet == null || !SpawnFinder.isLandingSafe(level, new BlockPos(x, feetY, z))) {
            InfinityMod.LOGGER.warn("[spawn] carved spawn pad at ({}, {}, {}) does not pass the "
                    + "landing gate (fluidTop={}); the caller's final gate will repair it", x, feetY, z,
                    fluidTop == SpawnSearchMath.NO_FLUID ? "none" : Integer.toString(fluidTop));
        }
        return new BlockPos(x, feetY, z);
    }

    /** Writes the 3x3 stone pad at {@code feetY - 1} and clears the two rows above it. */
    private static void carvePad(ServerLevel level, int x, int z, int feetY) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(x + dx, feetY - 1, z + dz),
                        Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(x + dx, feetY, z + dz),
                        Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(x + dx, feetY + 1, z + dz),
                        Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** The server's biome registry; 26.3 keeps biomes out of {@code BuiltInRegistries}. */
    public Registry<Biome> biomeRegistry() {
        return server.registryAccess().lookupOrThrow(Registries.BIOME);
    }

    /**
     * The 26.3 biome keys of {@code spec}.
     *
     * <p>{@link DimensionSpec#biomeIds()} holds arbitrary 1.16 {@code int}s. Two cases:
     *
     * <ul>
     *   <li>ids {@link BiomeMap} knows (the 176 vanilla ones) keep their vanilla biome — the original
     *       {@code GeneratingRegistry} also returned the registered entry for those;</li>
     *   <li>every other id becomes {@code _generated:<id>}, i.e. a real generated biome registered by
     *       {@link RandomBiomeRegistry} — exactly what {@code magicize(id)} did on demand.</li>
     * </ul>
     *
     * <p>With {@code -Dinfinity.biomes.generated=false} the old behaviour is restored: unknown ids pick
     * a deterministic vanilla biome through {@link BiomeMap#keyFor(int)}.
     */
    public static List<ResourceKey<Biome>> biomeKeysFor(DimensionSpec spec) {
        return biomePlan(spec).keys();
    }

    /**
     * The biome keys of a dimension together with the 1.16 ids they came from, index-aligned.
     *
     * <p>The ids are what seeds {@code RandomFeatureFactory} (the 20w14 random decoration of a
     * biome). They have to be deduplicated exactly like the keys, otherwise a dimension whose ids
     * collapse onto one 26.3 biome would decorate with the wrong id.
     *
     * <p>When {@link DimensionSpec#biomeIds()} is empty the original still has biomes: after the
     * {@code nextInt(15)} draw it appends random vanilla biomes in a {@code while (nextBoolean())}
     * loop. Those picks are not recorded (their registry order is the 1.16 {@code VANILLA_BIOMES}
     * list), so the port synthesises one id from {@link DimensionSpec#biomeSettingsSeed()} — every
     * such dimension still gets its own deterministic, unique generated biome instead of all of them
     * collapsing onto plains.
     */
    public static BiomePlan biomePlan(DimensionSpec spec) {
        return biomePlan(spec, Set.of());
    }

    /**
     * As {@link #biomePlan(DimensionSpec)}, but treating {@code forceVanilla} ids as "use the vanilla
     * mapping": the fallback path when a generated biome could not be registered.
     */
    public static BiomePlan biomePlan(DimensionSpec spec, Set<Integer> forceVanilla) {
        java.util.LinkedHashMap<ResourceKey<Biome>, Integer> byKey = new java.util.LinkedHashMap<>();
        for (int oldId : spec.biomeIds()) {
            byKey.putIfAbsent(planKey(oldId, forceVanilla), oldId);
        }
        if (byKey.isEmpty()) {
            // Non-negative on purpose: a negative id is the "unknown" marker of
            // InfinityBiomeSource#oldIdFor, and would silently disable the random decoration.
            int synthetic = spec.biomeSettingsSeed() & 0x7FFFFFFF;
            byKey.put(planKey(synthetic, forceVanilla), synthetic);
        }
        return new BiomePlan(List.copyOf(byKey.keySet()), List.copyOf(byKey.values()));
    }

    /** The key one 1.16 biome id maps to (vanilla biome or {@code _generated:<id>}). */
    private static ResourceKey<Biome> planKey(int oldId, Set<Integer> forceVanilla) {
        boolean generated = RandomBiomeRegistry.generatedEnabled()
                && !forceVanilla.contains(oldId)
                && !BiomeMap.isMapped(oldId);
        if (generated) {
            return RandomBiomeRegistry.keyFor(oldId);
        }
        return ResourceKey.create(Registries.BIOME, Identifier.parse(BiomeMap.keyFor(oldId)));
    }

    /**
     * The key the plan would use for a bare id — the same rule {@link #biomePlan(DimensionSpec)} uses,
     * exposed because "mapped id keeps its vanilla biome, unmapped id becomes {@code _generated}" is
     * the contract the client and the save format depend on.
     */
    public static ResourceKey<Biome> planKeyFor(int oldId) {
        return planKey(oldId, Set.of());
    }

    /** Keys + source ids of a dimension's biomes; see {@link #biomePlan(DimensionSpec)}. */
    public record BiomePlan(List<ResourceKey<Biome>> keys, List<Integer> oldIds) {

        /** The ids that must be registered in {@code Registries.BIOME} (the {@code _generated} ones). */
        public List<Integer> generatedOldIds() {
            List<Integer> ids = new ArrayList<>(keys.size());
            for (int i = 0; i < keys.size(); i++) {
                if (RandomBiomeRegistry.isGeneratedKey(keys.get(i))) {
                    ids.add(oldIds.get(i));
                }
            }
            return List.copyOf(ids);
        }

        /** True when this plan needs {@link RandomBiomeRegistry#ensureAll}. */
        public boolean usesGenerated() {
            return !generatedOldIds().isEmpty();
        }
    }

    // ---------------------------------------------------------------------------------------
    // M4a: generated biomes
    // ---------------------------------------------------------------------------------------

    /**
     * Registers the dimension's {@code _generated} biomes and tells online players about the new ones.
     *
     * <p>If a biome fails to register (codec error, frozen registry, …), the plan is rebuilt with that
     * id forced onto the vanilla mapping: the dimension loses its unique look but stays playable, and
     * the client never learns about a biome the server does not have.
     */
    private BiomePlan ensureGeneratedBiomes(DimensionSpec spec, BiomePlan plan) {
        if (!RandomBiomeRegistry.generatedEnabled() || !plan.usesGenerated()) {
            return plan;
        }
        List<Integer> generated = plan.generatedOldIds();
        List<RandomBiomeRegistry.Registration> created = generatedBiomes.ensureAll(generated);
        broadcastBiomes(created);

        Set<Integer> failed = new LinkedHashSet<>();
        for (int oldId : generated) {
            if (generatedBiomes.hasFailed(oldId)) {
                failed.add(oldId);
            }
        }
        if (failed.isEmpty()) {
            return plan;
        }
        InfinityMod.LOGGER.warn("[biome] {} generated biome(s) could not be registered ({}); "
                + "rebuilding the plan with the vanilla mapping for them", failed.size(), failed);
        return biomePlan(spec, failed);
    }

    /** Sends one payload per newly created biome to every online player (registration order). */
    private int broadcastBiomes(List<RandomBiomeRegistry.Registration> created) {
        if (created.isEmpty()) {
            return 0;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        int sent = 0;
        for (ServerPlayer player : players) {
            if (!ServerPlayNetworking.canSend(player, BiomeAddPayload.TYPE)) {
                // Still in the configuration phase: its registry sync has already run, so this biome
                // will not be known client-side. Only reachable when a level is built during login for
                // a dimension that was *not* pre-registered at SERVER_STARTED (see restoreVisited).
                InfinityMod.LOGGER.warn("[broadcast] {} cannot receive {} yet — it may not know biome(s) {}",
                        player.getScoreboardName(), BiomeAddPayload.TYPE.id(),
                        created.stream().map(RandomBiomeRegistry.Registration::key).toList());
                continue;
            }
            for (RandomBiomeRegistry.Registration registration : created) {
                ServerPlayNetworking.send(player, new BiomeAddPayload(registration.key(),
                        registration.oldId(), registration.registryId()));
                sent++;
            }
        }
        List<String> names = new ArrayList<>(created.size());
        for (RandomBiomeRegistry.Registration registration : created) {
            names.add(registration.key() + "=" + registration.registryId());
        }
        InfinityMod.LOGGER.info("[broadcast] sent {} generated biome(s) to {} player(s): {}",
                created.size(), players.size(), names);
        return sent;
    }

    // ---------------------------------------------------------------------------------------
    // M4c: per-biome structures
    // ---------------------------------------------------------------------------------------

    /** Registers the wrapper structures/sets of every generated biome of this dimension. */
    private void registerGeneratedStructures(BiomePlan plan) {
        if (generatedStructures == null || !GeneratedStructureRegistry.enabled()) {
            return;
        }
        generatedStructures.ensureUnderground(biomeRegistry());
        for (int i = 0; i < plan.keys().size(); i++) {
            ResourceKey<Biome> key = plan.keys().get(i);
            if (!RandomBiomeRegistry.isGeneratedKey(key)) {
                continue;
            }
            int oldId = plan.oldIds().get(i);
            Holder.Reference<Biome> biome = generatedBiomes.lookup(oldId);
            if (biome == null) {
                InfinityMod.LOGGER.warn("[structure] biome {} has no registered holder; skipping its "
                        + "structure wrappers", key.identifier());
                continue;
            }
            generatedStructures.ensure(oldId, biome);
        }
    }

    /**
     * M40: the biome holders of a packed dimension's structure ({@code PackedStructure#biomes()}).
     *
     * <p>The gate must be exactly the level's {@link BiomeSource#possibleBiomes()} — the same rule
     * {@code GeneratedStructureRegistry#biomeGate} documents for the per-biome wrappers, and the
     * reason the packed registration runs <b>after</b> the generator is built: the possible set is
     * the plan's base biome table <i>plus</i> the modern 26.3 biome suffix, and a gate built from the
     * base table alone would silently reject every structure stub whose column resolves to a modern
     * biome (measured: a biomeSet of 1/4 produced 0 of 1444 chunks with a start; the stronghold never
     * generated). A direct holder set instead of the whole BIOME registry keeps another dimension's
     * {@code createForNormal} biome prefilter from picking the packed set up.
     *
     * <p>The {@code plan-keys} fallback is only for the legacy A/B generator path (where the packed
     * structure never generates anyway, because its gate requires the noise wrapper); the registration
     * still happens there so old chunk NBT keys keep resolving.
     */
    private HolderSet<Biome> packedBiomes(BiomePlan plan, BiomeSource source) {
        if (source != null) {
            Set<Holder<Biome>> possible = source.possibleBiomes();
            if (!possible.isEmpty()) {
                return HolderSet.direct(List.copyOf(possible));
            }
        }
        List<Holder<Biome>> holders = new ArrayList<>(plan.keys().size());
        for (int i = 0; i < plan.keys().size(); i++) {
            ResourceKey<Biome> key = plan.keys().get(i);
            Holder.Reference<Biome> holder;
            if (RandomBiomeRegistry.isGeneratedKey(key)) {
                holder = generatedBiomes.lookup(plan.oldIds().get(i));
            } else {
                holder = biomeRegistry().get(key).orElse(null);
            }
            if (holder == null) {
                InfinityMod.LOGGER.warn("[packed] biome {} has no registered holder; leaving it out "
                        + "of the packed structure's biome gate", key.identifier());
                continue;
            }
            holders.add(holder);
        }
        return HolderSet.direct(holders);
    }

    /**
     * Inserts every level created during this tick into {@code MinecraftServer.levels}.
     *
     * @return the number of levels inserted
     */
    public int flushPending() {
        if (pendingLevels.isEmpty()) {
            return 0;
        }
        Map<ResourceKey<Level>, ServerLevel> levels = ServerLevelFactory.levels(server);
        int inserted = 0;
        for (ServerLevel level : pendingLevels) {
            if (levels.putIfAbsent(level.dimension(), level) == null) {
                inserted++;
            }
        }
        InfinityMod.LOGGER.info("[flush] inserted {} pending level(s); levels.size={} ({})",
                inserted, levels.size(), describeLevels(levels));
        pendingLevels.clear();
        return inserted;
    }

    public int retiredCount() { return retiredCount; }

    public boolean existedAtStartup(ResourceKey<Level> key) {
        return existingAtStartup.contains(idFromKey(key));
    }

    /** Computed once when restoring the save, never in the hot chunk-load path. */
    public boolean mayNeedLegacySurfaceRepair(ResourceKey<Level> key) {
        return historicalSurfaceIds.contains(idFromKey(key));
    }

    static boolean inactiveForRetirement(ServerLevel level) {
        if (level == null || !level.players().isEmpty() || level.noSave() || level.isHandlingTick()) return false;
        var chunks = level.getChunkSource();
        return level.getForceLoadedChunks().isEmpty() && !chunks.hasActiveTickets()
                && chunks.getLoadedChunksCount() == 0 && chunks.getPendingTasksCount() == 0
                && !chunks.chunkMap.hasWork() && !level.getAllEntities().iterator().hasNext();
    }

    /**
     * END_SERVER_TICK only. Never detach a live level to force it to stop ticking. Normal unloading
     * must have finished first. A quiescent C2ME world still holds several I/O threads until close().
     * Only worlds created by the relay warmup are candidates, and at most one is closed per second.
     * The dimension/type/biome keys, persisted plan, chunks and spawn stay available for reopening.
     */
    public void retireIdleLevel() {
        if (retirementBlocked || server.getTickCount() % 20 != 11 || !server.isRunning() || !regionClose.ready()
                || !server.isSameThread() || warmups.hasJobs() || !pendingLevels.isEmpty()
                || server.getAverageTickTimeNanos() > 42_000_000L) return;
        int keep = InfinityConfig.idleDimensionLimit();
        if (keep <= 0 || prewarmed.size() <= keep) return;
        var levels = ServerLevelFactory.levels(server);
        int idle = 0, longest = -1, candidate = NO_ID;
        for (int id : prewarmed) {
            var level = builtById.get(id);
            if (level == null || !level.players().isEmpty() || portalRequests.contains(id)) {
                retirementWrites.remove(id);
                continue;
            }
            idle++;
            int ticks = IdleTicketReleaser.emptyTicks(level);
            if (ticks > longest && ticks >= 1200 && levels.get(level.dimension()) == level
                    && inactiveForRetirement(level)) {
                candidate = id;
                longest = ticks;
            }
        }
        if (idle <= keep || candidate == NO_ID) return;
        ServerLevel level = builtById.get(candidate);
        long started = System.nanoTime();
        try {
            var flush = retirementWrites.get(candidate);
            if (flush == null) {
                // Use vanilla's storage workers to start the flush. Do not wait in this tick.
                // The next pass runs all the safety checks again, including players and tickets.
                var chunks = level.getChunkSource();
                retirementWrites.put(candidate, java.util.concurrent.CompletableFuture.allOf(
                        chunks.getDataStorage().scheduleSave(), chunks.chunkMap.synchronize(true)));
                return;
            }
            if (!flush.isDone()) return;
            flush.join(); // Propagate write failures before detaching a level.
            retirementWrites.remove(candidate);
            try {
                // All world work and save callbacks stay on the server thread. Only the final
                // disk waits and detached file handles are eligible for background work.
                regionClose.close(candidate, level.getChunkSource().getDataStorage(), level::close);
            } finally {
                // Never leave a half-closed chunk source in the tick loop.
                levels.remove(level.dimension(), level);
                builtById.remove(candidate, level);
                prewarmed.remove(candidate);
                IdleTicketReleaser.forget(level.dimension());
            }
            retiredCount++;
            InfinityMod.LOGGER.info("[idle] detached {} after {} empty ticks in {} ms ({} open, {} closed)",
                    level.dimension().identifier(), longest, (System.nanoTime() - started) / 1_000_000,
                    levels.size(), retiredCount);
        } catch (Exception ex) {
            retirementBlocked = true;
            InfinityMod.LOGGER.error("[idle] could not save or close {}. Automatic closing disabled for this session",
                    level.dimension().identifier(), ex);
        }
    }

    public int pendingCount() {
        return pendingLevels.size();
    }

    /** Clears per-server state; called on {@code SERVER_STOPPING} after the store is flushed. */
    public void shutdown() {
        regionClose.awaitShutdown();
        net.jhjack.infinity.server.LightWorkQueue.releaseBuffers();
        warmups.clear();
        // M39: a plan recorded but not yet persisted (e.g. a level that failed between the plan
        // record and the visit save) is flushed here; store.save() always writes the whole v3 file.
        persistPlans();
        store.save();
        // M40: the packed set cache is per-server state (the registries it points into are the ones
        // of this server); a restart in the same JVM must rebuild it from the persisted plans.
        PackedStructures.clear();
        pendingLevels.clear();
        portalRequests.clear();
        builtById.clear();
        prewarmed.clear();
        retirementWrites.clear();
        existingAtStartup = Set.of();
        historicalSurfaceIds.clear();
        spawnById.clear();
        registeredIds.clear();
        resolvedPlans.clear();
        planSources.clear();
        CREATING.remove();
    }

    private static String formatPos(BlockPos pos) {
        // M36.4: the boot-time pre-build skips the arrival search, so `pos` may legitimately be null.
        return pos == null
                ? "<pending>"
                : String.format(Locale.ROOT, "(%d, %d, %d)", pos.getX(), pos.getY(), pos.getZ());
    }

    private static String describeLevels(Map<ResourceKey<Level>, ServerLevel> levels) {
        List<String> names = new ArrayList<>(levels.size());
        for (ResourceKey<Level> key : levels.keySet()) {
            names.add(key.identifier().toString());
        }
        return String.format(Locale.ROOT, "%s", String.join(", ", names));
    }
}
