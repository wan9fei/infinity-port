package net.jhjack.infinity.world;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import net.jhjack.infinity.registry.Reflect;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;

/**
 * Creates a {@link ServerLevel} for an already registered {@code LevelStem}.
 *
 * <p>The {@link ServerLevel} constructor needs three things that {@link MinecraftServer} keeps
 * private ({@code executor}, {@code storageSource}, {@code levels}), so those are read
 * reflectively. Everything else is public API.
 *
 * <p><b>Insertion into {@code MinecraftServer.levels} is deliberately not done here.</b> The map is
 * iterated during the server tick; inserting into it from a command handler (which runs while that
 * iteration is in progress for player-driven commands) would throw
 * {@link java.util.ConcurrentModificationException}. {@link DimensionManager} therefore queues the
 * level and drains the queue from {@code ServerTickEvents.END_SERVER_TICK}.
 */
public final class ServerLevelFactory {

    private ServerLevelFactory() {}

    /**
     * @param biomeZoomSeed seed handed to the level's {@code BiomeManager}; the generator seed of
     *                      the spec is used so the choice is deterministic per dimension
     */
    public static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, LevelStem stem,
                                     long biomeZoomSeed) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            throw new IllegalStateException("[infinity] cannot create " + key.identifier()
                    + ": the overworld ServerLevel is not loaded yet");
        }

        // Match WorldGenRegion and the client's respawn packet at the fuzzy biome boundary.
        // The climate table and buildings themselves still use the dimension's own seeds.
        if (stem.generator() instanceof RandomNoiseChunkGenerator g && g.megastructure()) {
            biomeZoomSeed = BiomeManager.obfuscateSeed(overworld.getSeed());
        }
        WorldData worldData = server.getWorldData();
        DerivedLevelData levelData = new DerivedLevelData(worldData, worldData.overworldData());

        Executor executor = Reflect.get(server, "executor");
        LevelStorageSource.LevelStorageAccess storageSource = Reflect.get(server, "storageSource");

        return new ServerLevel(
                server,
                executor,
                storageSource,
                levelData,
                key,
                stem,
                false,          // isDebug
                biomeZoomSeed,
                List.of(),      // customSpawners
                true);          // tickTime
    }

    /** The live {@code MinecraftServer.levels} map (private field, hence reflection). */
    @SuppressWarnings("unchecked")
    public static Map<ResourceKey<Level>, ServerLevel> levels(MinecraftServer server) {
        return Reflect.get(server, "levels");
    }

    /** The server's level storage, needed to resolve a dimension's region directory. */
    public static LevelStorageSource.LevelStorageAccess storage(MinecraftServer server) {
        return Reflect.get(server, "storageSource");
    }
}
