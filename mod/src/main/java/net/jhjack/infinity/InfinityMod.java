package net.jhjack.infinity;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.jhjack.infinity.command.InfinityCommands;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.content.ModItems;
import net.jhjack.infinity.portal.PendingTeleports;
import net.jhjack.infinity.registry.BiomeAddPayload;
import net.jhjack.infinity.registry.DimensionTypeAddPayload;
import net.jhjack.infinity.server.DimensionAttributes;
import net.jhjack.infinity.server.DimensionTime;
import net.jhjack.infinity.server.IdleTicketReleaser;
import net.jhjack.infinity.server.PerformanceGuard;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.server.WaterDiscovery;
import net.jhjack.infinity.worldgen.spawn.Herds;
import net.jhjack.infinity.server.SpawnCensus;
import net.jhjack.infinity.server.LegacySurfaceRepair;
import net.jhjack.infinity.server.PlayerRespawnPoints;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.InfinityStore;
import net.jhjack.infinity.worldgen.InfinityBiomeSource;
import net.jhjack.infinity.worldgen.InfinityChunkGenerator;
import net.jhjack.infinity.worldgen.random.ClimateBiomeSource;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.feature.glyph.CharFeature;
import net.jhjack.infinity.worldgen.feature.glyph.WatermarkFeature;
import net.jhjack.infinity.world.special.G06ShapesGenerator;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common (server + client) entry point for the 20w14infinity port.
 *
 * <p>M1 wired exactly four things:
 *
 * <ol>
 *   <li>the dimension-type S2C payload type (clientbound play channel),</li>
 *   <li>the {@code /infinity} command tree,</li>
 *   <li>server lifecycle hooks: {@code SERVER_STARTED} restores the {@code DimensionType}s of every
 *       previously visited id <i>before</i> anyone can log in, and {@code SERVER_STOPPING} flushes
 *       {@code world/infinity/dimensions.json},</li>
 *   <li>the end-of-tick hook that drains deferred {@code ServerLevel} insertions (inserting a level
 *       into {@code MinecraftServer.levels} from inside a command would risk a
 *       {@link java.util.ConcurrentModificationException}).</li>
 * </ol>
 *
 * <p>M2b adds a fifth: {@code SERVER_STARTED} also pre-builds the {@code infinity.restoreLevels}
 * most recently seen levels ({@link InfinityConfig}), and {@code MinecraftServerMixin} creates any
 * other {@code infinity:dim_<id>} level on demand when vanilla asks {@code getLevel} for it.
 *
 * <p>M3b adds the tick-end teleport flush: a portal whose destination level does not exist yet is
 * queued by the block entity's block ({@link PendingTeleports}) and teleported from
 * {@code END_SERVER_TICK}, in the same tick, instead of requiring a second walk-in.
 */
public final class InfinityMod implements ModInitializer {

    public static final String MOD_ID = "infinity";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static volatile DimensionManager manager;

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    /** The live manager, or {@code null} before {@code SERVER_STARTED}. */
    public static DimensionManager manager() {
        return manager;
    }

    /** The live manager; throws a readable error when no server is running. */
    public static DimensionManager requireManager() {
        DimensionManager current = manager;
        if (current == null) {
            throw new IllegalStateException("[infinity] the server has not finished starting yet");
        }
        return current;
    }

    @Override
    public void onInitialize() {
        // M3: the Funky Portal block + its block entity type. Both sides need the block, because
        // the client renders the portal plane and reads the block entity for its tint.
        ModBlocks.register();
        // M6a: items (including the BlockItems of every M6a block) and creative-tab entries.
        // Must run after ModBlocks.register().
        ModItems.register();

        // Must happen before any receiver is registered and on both physical sides.
        PayloadTypeRegistry.clientboundPlay().register(
                DimensionTypeAddPayload.TYPE, DimensionTypeAddPayload.CODEC);
        // M4a: hot-created _generated:<id> biomes. A joining player gets them through vanilla's login
        // sync (BIOME is a synchronised registry); this payload covers a biome created *while* the
        // player is already online, which is the same split DimensionTypeAddPayload exists for.
        PayloadTypeRegistry.clientboundPlay().register(
                BiomeAddPayload.TYPE, BiomeAddPayload.CODEC);

        // Worldgen: both codecs are looked up by name from the level stem / generator codecs, so they
        // have to be registered before any ServerLevel is built (M2a-2).
        InfinityBiomeSource.register();
        InfinityChunkGenerator.register();
        // M9: the random-dimension biome source and chunk generator (vanilla noise terrain + 20w14
        // climate biomes). Their codecs are only needed if a level stem is ever encoded, but the
        // registry freezes right after mod init, so they are registered here with the others.
        ClimateBiomeSource.register();
        Registry.register(BuiltInRegistries.DENSITY_FUNCTION_TYPE, id("mountain_height"),
                net.jhjack.infinity.worldgen.random.MountainHeight.CODEC);
        RandomNoiseChunkGenerator.register();
        // G06's void generator (the shapes dimension) has its own CHUNK_GENERATOR codec.
        G06ShapesGenerator.register();
        // M4b: 20w14's custom SHAPE feature (sphere / octahedron / cube). 26.3 registers features by
        // *type codec*, so this is what lets a ShapeFeature survive a codec round trip; placement
        // itself works with direct holders (see RandomFeatureFactory).
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("shape"), ShapeFeature.CODEC);
        Registry.register(BuiltInRegistries.RULE_TEST, id("decoration_target"),
                net.jhjack.infinity.worldgen.feature.DecorationTargetTest.TYPE);
        LOGGER.info("[infinity] registered feature type {}", id("shape"));
        // M11: 20w14's `char` feature (8x8 bitmap glyphs); 26.3 has no such feature, so it is one of
        // the five feature types this port provides itself.
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("char"), CharFeature.CODEC);
        LOGGER.info("[infinity] registered feature type {}", id("char"));
        // M19 watermark: multi-glyph strings JH / ∞ / Inf / Infinity, same random char slot.
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("watermark"), WatermarkFeature.CODEC);
        LOGGER.info("[infinity] registered feature type {}", id("watermark"));
        // M37: the two content features of a random dimension. Both are used through direct holders
        // (the palette / FeatureIntegration build them at level-construction time), so registering the
        // types is not strictly required for them to run; it keeps a level/structure dump honest about
        // which feature type produced a block, exactly like shape/char/watermark above. The line/plane
        // feature needs no type: it is a plain air-world geometry writer with a unit codec.
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("random_ore"),
                net.jhjack.infinity.worldgen.feature.RandomOreFeature.CODEC);
        LOGGER.info("[infinity] registered feature type {}", id("random_ore"));
        // M40: the user-reported shape/randomisation fix. A vanilla OreFeature-shaped vein
        // (ellipsoid chain, copied line by line in OreShape) whose every block is drawn from the
        // dimension's own ground pool. Default; `ore.veinModel=legacy` keeps random_ore above as the
        // documented fallback. Registered for the same reason as the other runtime features: a level
        // dump stays honest about which feature type produced a block.
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("vanilla_ore"),
                net.jhjack.infinity.worldgen.feature.VanillaShapeOreFeature.CODEC);
        LOGGER.info("[infinity] registered feature type {}", id("vanilla_ore"));
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id("random_fossil"),
                net.jhjack.infinity.worldgen.feature.PortFossilFeature.CODEC);
        LOGGER.info("[infinity] registered feature type {}", id("random_fossil"));
        // M37: the surface-relative placement modifier of the random-ore pass. The runtime path
        // builds the modifier directly (a direct PlacedFeature is never serialised), so this only
        // keeps a level/structure dump able to decode what produced a block.
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, id("surface_relative_y"),
                net.jhjack.infinity.worldgen.feature.SurfaceRelativeY.CODEC);
        LOGGER.info("[infinity] registered placement modifier type {}",
                id("surface_relative_y"));
        // M4c: the structure type of the per-biome wrapper structures. Registering the type (rather
        // than reusing the delegate's) keeps a serialised structure registry honest about what the
        // entry is; the runtime path registers wrappers directly, this only serves codecs/dumps.
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, id("biome_wrapper"),
                BiomeWrapperStructure.TYPE);
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, id("underground_landmark"),
                net.jhjack.infinity.worldgen.structure.UndergroundLandmark.TYPE);
        LOGGER.info("[infinity] registered structure type {}", id("biome_wrapper"));
        // M40: the packed-void sample structure type (its wrapper instances are registered per
        // dimension at build time, this only keeps a structure/level dump able to decode the type).
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, id("packed"),
                net.jhjack.infinity.worldgen.structure.PackedStructure.TYPE);
        LOGGER.info("[infinity] registered structure type {}", id("packed"));

        // G-series generator codecs must be registered before BuiltInRegistries is frozen; the
        // dimensions' own register() methods only run when the level is created, which is too late
        // ("Registry is already frozen", observed for g20/g21/g23/g24/g25/g26). Each generator's
        // register() is idempotent (containsKey/AtomicBoolean), so this is also safe for the ones
        // SpecialDimensions.bootstrap() registers below.
        registerSpecialGenerators();

        // G-series: load the 43 hard-coded special dimensions. Missing batch classes are skipped
        // (DEBUG), so this is safe while the batches are still being written; every class that exists
        // registers its instances itself (see SpecialDimension / SpecialDimensions).
        SpecialDimensions.bootstrap();

        CommandRegistrationCallback.EVENT.register(InfinityCommands::register);
        // Entity.getOnPos otherwise reads the previous world's supporting block in the new
        // level on the first movement tick, forcing a FULL chunk far outside the arrival pad.
        WaterDiscovery.register();
        ServerTickEvents.END_LEVEL_TICK.register(Herds::tick);
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> {
            WaterDiscovery.sync(player);
            if (from != to && (RandomDimensions.isRandomDimension(from) || RandomDimensions.isRandomDimension(to))) {
                player.mainSupportingBlockPos = java.util.Optional.empty();
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(InfinityMod::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(InfinityMod::onServerStopping);
        // M3: portals queue missing destination levels; this runs before tickChildren iterates
        // MinecraftServer.levels, so the immediate insert is safe there.
        ServerTickEvents.START_SERVER_TICK.register(InfinityMod::onStartServerTick);
        ServerTickEvents.END_SERVER_TICK.register(InfinityMod::onEndServerTick);
        // Performance escape hatch: measures the tick duration and moves players out of a dimension
        // that keeps the server below 20 TPS (see PerformanceGuard). Registered here, next to the
        // other server hooks; the guard itself holds no static config state beyond the session.
        ServerTickEvents.END_SERVER_TICK.register(PerformanceGuard::onEndServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(PerformanceGuard::onServerStopping);
        // M41-A: debug-gated cumulative spawn census (-Dinfinity.debug.spawnCensus=true). Auto-dumps
        // world/infinity/spawn-census.json every 5 minutes and once at shutdown; when the property is
        // absent both hooks return on the first line (see SpawnCensus).
        ServerTickEvents.END_SERVER_TICK.register(SpawnCensus::onEndServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(SpawnCensus::onServerStopping);
        // M38: release the permanent forced-chunk tickets of a random dimension once nobody is
        // inside it. Legacy builds permanently pinned the landing chunk. Without releasing
        // that ticket, each visited dimension keeps a 27x27 block of ChunkHolders
        // (729 holders, full-height section arrays) alive for the whole session - measured on
        // 2026-11-23 as ~105 MB per visited dimension, a hard ceiling at 75-80 dimensions for an 8 GB
        // heap. See docs/research/80-idle-dimension-chunk-retention.md.
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> IdleTicketReleaser.reset());
        // M18: per-dimension day/night cycles (fixed time, Gaussian day length). The shared 26.3
        // clock is never written; see DimensionTime for the per-level attribute layers and the
        // per-player clock packet this installs. `-Dinfinity.randomTime=false` disables it.
        ServerTickEvents.START_LEVEL_TICK.register(DimensionTime::onStartWorldTick);
        ServerTickEvents.END_SERVER_TICK.register(DimensionTime::onEndServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(DimensionTime::onServerStopping);
        LOGGER.info("[infinity] random-dimension clocks {} (-Dinfinity.randomTime=false disables)",
                DimensionTime.enabled() ? "enabled" : "disabled");
        // M18: per-dimension base attributes for random infinity:dim_<id> dimensions. Registers its
        // own Fabric API events (join, respawn, disconnect, end-of-tick) so the shared wiring here
        // stays a single call; -Dinfinity.randomAttributes=false disables it.
        DimensionAttributes.registerEvents();
        // M25: the personal respawn point of a random dimension. Same wiring idea (level change, join,
        // respawn, one-second reconcile); -Dinfinity.randomRespawn=false disables it. This is what
        // keeps a death inside infinity:dim_<id> from sending the player back to the overworld, which
        // the bed rules alone cannot do (beds must explode there, see DimensionTypeFactory).
        PlayerRespawnPoints.registerEvents();
        // M27.2 follow-up: already-generated random-dimension chunks get their model-heavy surface
        // repaired on chunk load, so an existing user world heals while it is explored.
        // -Dinfinity.repairLegacyModelSurfaces=false disables it.
        LegacySurfaceRepair.registerEvents();
        LOGGER.info("[infinity] soundscape: dimension audio {}, ambient pool {}",
                InfinityConfig.randomSoundscape() ? "enabled" : "disabled (-Dinfinity.randomSoundscape=false)",
                InfinityConfig.randomAmbientSoundPool() ? "full registry" : "legacy 13 ambient");
        LOGGER.info("[infinity] mob variants: {} (-Dinfinity.randomMobVariants=false disables)",
                InfinityConfig.randomMobVariants() ? "enabled" : "disabled");
        LOGGER.info("[infinity] structure pool: {} feature pool: {} "
                        + "(structurePool=all|legacy, featurePool=all|legacy)",
                InfinityConfig.structurePool(), InfinityConfig.featurePool());
        // M37: the two new template kinds and the three random-dimension content passes. Logged once
        // at startup so a support report shows exactly which world content is active, and so the
        // "generate only 20w14∞'s own presets" configuration is verifiable from the log.
        LOGGER.info("[infinity] template kinds: noodle={} linePlane={} "
                        + "(config/infinity.properties; both false = only the 20w14∞ presets)",
                InfinityConfig.noodleDimensions(), InfinityConfig.linePlaneDimensions());
        LOGGER.info("[infinity] random-dimension content: ores={} fossilFloating={} "
                        + "fossilDiamonds={} chorusOnEndStone={}",
                InfinityConfig.randomDimensionOres(), InfinityConfig.fossilFloating(),
                InfinityConfig.fossilDiamonds(), InfinityConfig.chorusOnEndStone());

        LOGGER.info("[infinity] initialised (mod id {}, payload {}, worldgen {}/{})",
                MOD_ID, DimensionTypeAddPayload.TYPE.id(),
                InfinityChunkGenerator.ID, InfinityBiomeSource.ID);
    }

    /**
     * Registers every G-series {@code CHUNK_GENERATOR} codec at mod-init time (registry unfrozen).
     *
     * <p>Named by FQCN instead of imports so this list stays the single place to add a generator; each
     * class's {@code register()} is idempotent and guarded (containsKey / AtomicBoolean). G06 is
     * registered explicitly above and therefore not listed here.
     */
    private static void registerSpecialGenerators() {
        String[] generators = {
                "g01.G01Generator", "g02.G02Generator", "g03.G03FleetGenerator",
                "g05.G05SpongeGenerator", "g07.G07Generator", "g12.G12Generator",
                "g19.G19BridgesGenerator", "g20.G20RetroGenerator", "g21.G21TerminalGenerator",
                "g23.G23SkyGridGenerator", "g24.G24GalleryGenerator",
                "g26.G26NotesGenerator", "g27.G27Generator", "g31.G31SpiralGenerator",
                "g32.G32TunnelsGenerator", "g36.G36Generator",
        };
        int registered = 0;
        for (String simpleName : generators) {
            String className = "net.jhjack.infinity.world.special." + simpleName;
            try {
                Class<?> type = Class.forName(className);
                type.getMethod("register").invoke(null);
                registered++;
            } catch (ClassNotFoundException e) {
                LOGGER.debug("[worldgen] {} is not present yet", className);
            } catch (Throwable t) {
                LOGGER.warn("[worldgen] could not register {}: {}", className, t.toString());
            }
        }
        LOGGER.info("[worldgen] registered {}/{} G-series generator codec(s)", registered,
                generators.length);
    }

    private static void onServerStarted(MinecraftServer server) {
        // M39: write every tuning key (with its documented default) into config/infinity.properties
        // before anything reads it, so a production config lists the whole M39 surface even when a
        // feature is disabled. Must run before the plan log below (that one reads keys).
        materialiseTuning();
        DimensionManager created = new DimensionManager(server, InfinityStore.inWorld(server));
        // Publish before restoring: level construction calls back into MinecraftServer#getLevel,
        // and the M2b lazy hook must already see this manager.
        manager = created;
        created.restoreVisited();
        // M39: one line with the active plan/content tuning, printed *after* the restore so the
        // migration's own `[plan]` log lines come first in the support log.
        LOGGER.info("[infinity] plan: {}", net.jhjack.infinity.worldgen.random.PlanTuning.describe());

        // M2b: pre-build the levels a returning player most likely needs, so the vanilla
        // PrepareSpawnTask (configuration phase) finds them via MinecraftServer#getLevel instead of
        // silently falling back to the overworld. 0 disables it and leaves everything to the mixin.
        int restoreLevels = InfinityConfig.restoreLevels();
        LOGGER.info("[infinity] restoreLevels={} (config: {} / -D{})", restoreLevels,
                InfinityConfig.configFile(), InfinityConfig.RESTORE_LEVELS_PROPERTY);
        if (restoreLevels > 0) {
            created.restoreRecentLevels(restoreLevels);
        } else {
            LOGGER.info("[infinity] restoreLevels=0: every level is created on demand by getLevel");
        }

        LOGGER.info(
                "[infinity] server started: {} dimension type(s) registered, store={}",
                created.registeredIds().size(), created.store().file());
    }

    /**
     * The M39 tuning classes, in load order. {@code TuningSupport#define} runs in each class's static
     * initializer; a class is only loaded when something touches it, so a feature that stays
     * disabled would otherwise never write its keys to the config file. Force-loading them here
     * (then {@link net.jhjack.infinity.config.TuningSupport#materialise}) makes the file complete.
     */
    private static final String[] TUNING_CLASSES = {
            "net.jhjack.infinity.worldgen.random.PlanTuning",
            "net.jhjack.infinity.server.GuardTuning",
            "net.jhjack.infinity.worldgen.feature.OreTuning",
            "net.jhjack.infinity.worldgen.ContentTuning",
            "net.jhjack.infinity.worldgen.random.LinePlaneTuning",
            "net.jhjack.infinity.worldgen.loot.LootTuning",
            "net.jhjack.infinity.server.ExplosionTuning",
    };

    private static void materialiseTuning() {
        int loaded = 0;
        for (String className : TUNING_CLASSES) {
            try {
                Class.forName(className, true, InfinityMod.class.getClassLoader());
                loaded++;
            } catch (Throwable t) {
                LOGGER.warn("[infinity] tuning class {} could not be loaded: {}", className, t.toString());
            }
        }
        try {
            net.jhjack.infinity.config.TuningSupport.materialise();
        } catch (Throwable t) {
            LOGGER.warn("[infinity] tuning materialisation failed: {}", t.toString());
        }
        LOGGER.info("[infinity] tuning: {}/{} class(es) loaded, {} key(s) registered; see {}",
                loaded, TUNING_CLASSES.length,
                net.jhjack.infinity.config.TuningSupport.definedKeyCount(),
                InfinityConfig.configFile());
    }

    private static void onStartServerTick(MinecraftServer server) {
        DimensionManager current = manager;
        if (current == null || current.server() != server) {
            return;
        }
        current.beginWarmupTick();
        current.flushPortalRequests();
    }

    private static void onEndServerTick(MinecraftServer server) {
        DimensionManager current = manager;
        if (current == null || current.server() != server) {
            return;
        }
        current.flushPending();
        // M3b: a portal whose destination level was still missing queued the entity during this
        // tick. Now that tickChildren has finished iterating MinecraftServer.levels, creating the
        // level synchronously and teleporting the entity is safe (and happens in this same tick).
        PendingTeleports.flush(server);
        current.tickWarmups();
    }

    private static void onServerStopping(MinecraftServer server) {
        DimensionManager current = manager;
        if (current == null || current.server() != server) {
            return;
        }
        LOGGER.info("[infinity] server stopping: flushing visited ids to {}",
                current.store().file());
        PendingTeleports.clear();
        current.shutdown();
        manager = null;
    }
}
