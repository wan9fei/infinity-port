package net.jhjack.gameplay.tutorial;

import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.mixin.tutorial.TutorialDimensionAccess;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.ServerLevelFactory;
import net.jhjack.infinity.worldgen.random.BiomeClimatePlan;
import net.jhjack.infinity.worldgen.random.PlanTuning;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import org.jspecify.annotations.Nullable;

/** One permanent set of training chunks per save. No numbered-world tickets, portals or history. */
public final class TutorialWorld {
    public static final int ID = 1_023_404_929;
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("infinity_gameplay", "tutorial_v1"));
    private static final ResourceKey<DimensionType> TYPE =
            ResourceKey.create(Registries.DIMENSION_TYPE, KEY.identifier());
    private static final ChunkPos CENTER = new ChunkPos(0, 0);
    // A FULL border around the 3x3 landing keeps all nine chunks sendable on 26.3.
    private static final int RADIUS = 2;
    private static @Nullable ServerLevel world;
    private static boolean ticket;
    private static int renewed;

    private TutorialWorld() {}

    public static boolean isTutorial(ServerLevel level) {
        return level != null && KEY.equals(level.dimension());
    }

    // Freeze the normal Gameplay roll for this ID so a later weight change cannot
    // turn an existing floating-island course into a cave or a void. The underlying
    // noise and structures still use the save's world seed like other dimensions.
    private static ResolvedPlan plan(DimensionSpec spec) {
        int size = PlanTuning.pick(new int[]{256, 512}, spec.biomeSettingsSeed(), PlanTuning.BIOME_SIZE_SALT);
        return new ResolvedPlan(ResolvedPlan.VERSION, DimensionSpec.GENERATOR_FLOATING,
                false, false, false, false, false, true, false, true, false,
                128, -64, 384, 384, -1, true, size, 32, true, true,
                RandomWorldPlan.modernFeatureIdsLegacy(spec.generatorSeed()),
                RandomWorldPlan.modernBiomeKeysLegacy(spec.generatorSeed()).stream()
                        .map(key -> key.identifier().toString()).toList());
    }

    private static ServerLevel create(MinecraftServer server) {
        var levels = ServerLevelFactory.levels(server);
        if (levels.containsKey(KEY)) throw new IllegalStateException("Tutorial dimension key already in use");
        var manager = InfinityMod.requireManager();
        if (manager.server() != server) throw new IllegalStateException("Wrong server for tutorial");
        var access = (TutorialDimensionAccess) (Object) manager;
        var spec = DimensionSpec.from(ID);
        var plan = plan(spec);
        // A separate type key also avoids pinning a plan for the real dim_1023404929.
        var types = manager.dimensionTypeRegistry();
        if (!types.containsKey(TYPE)) {
            var type = DimensionTypeFactory.create(types, spec, plan);
            var packet = access.gameplay$encodeTutorialType(type, ID);
            var holder = RegistryBridge.register(types, TYPE, type);
            access.gameplay$broadcastTutorialType(TYPE.identifier(), packet, types.getId(holder.value()));
        }
        var palette = access.gameplay$ensureTutorialBiomes(spec, DimensionManager.biomePlan(spec));
        access.gameplay$registerTutorialStructures(palette);
        var terrain = RandomWorldPlan.create(server.registryAccess(), spec, GeneratorSpec.from(spec),
                BiomeClimatePlan.from(ID), palette.keys(), palette.oldIds(), plan);
        var stem = new LevelStem(types.getOrThrow(TYPE), terrain.generator());
        var level = ServerLevelFactory.create(server, KEY, stem, spec.generatorSeed());
        levels.put(KEY, level);
        GameplayMod.LOGGER.info("[tutorial] created {} from #{} {}", KEY.identifier(), ID, terrain.describe());
        return level;
    }

    /** Poll on END_SERVER_TICK, outside vanilla's level iteration. Never force a chunk future. */
    public static @Nullable ServerLevel prepare(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Prepare tutorial on server thread");
        if (world == null) {
            // A client between vanilla registry sync and PLAY cannot receive the hot
            // registration packets yet. Let it join first, then register in ID order.
            var connections = server.getConnection().getConnections();
            synchronized (connections) {
                for (var connection : connections) {
                    if (connection.isConnected()
                            && connection.getPacketListener() instanceof ServerConfigurationPacketListener)
                        return null;
                }
            }
            world = create(server);
        }
        if (world.getServer() != server) throw new IllegalStateException("Stale tutorial world");
        var chunks = world.getChunkSource();
        int tick = server.getTickCount();
        if (!ticket || tick - renewed >= 8) {
            chunks.addTicketWithRadius(TicketType.PLAYER_SPAWN, CENTER, RADIUS);
            renewed = tick;
            ticket = true;
        }
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (chunks.chunkMap.getChunkToSend(ChunkPos.pack(x, z)) == null) return null;
            }
        }
        return world;
    }

    public static void release(MinecraftServer server) {
        if (ticket && world != null && world.getServer() == server) {
            world.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SPAWN, CENTER, RADIUS);
            ticket = false;
        }
    }

    /** Vanilla owns the published level and its close/save lifecycle. */
    public static void reset() {
        world = null;
        ticket = false;
        renewed = 0;
    }
}
