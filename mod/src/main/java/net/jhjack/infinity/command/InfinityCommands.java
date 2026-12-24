package net.jhjack.infinity.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.server.DimensionTime;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.server.PerformanceGuard;
import net.jhjack.infinity.server.ArrivalTickets;
import net.jhjack.infinity.server.SpawnCensus;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.PackedTestDimensions;
import net.jhjack.infinity.world.TestDimensions;
import net.jhjack.infinity.world.SampleArrival;
import net.jhjack.infinity.worldgen.random.SampleDimensions;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.GeneratedStructureRegistry;
import net.jhjack.infinity.worldgen.InfinityBiomeSource;
import net.jhjack.infinity.worldgen.InfinityChunkGenerator;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomMobVariants;
import net.jhjack.infinity.worldgen.RandomSpawnerFactory;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.worldgen.TerrainProvider;
import net.jhjack.infinity.worldgen.random.ClimateBiomeSource;
import net.jhjack.infinity.worldgen.random.NoodleDimensions;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * {@code /infinity goto|warp|info|list|palette|sample|escape} plus the single-character {@code /x}.
 *
 * <p>Requires {@link Permissions#COMMANDS_GAMEMASTER} (level 2), matching the rest of the
 * world-editing command surface 鈥?except {@code /x}, which is open to every player because it is the
 * escape hatch for a dimension that is lagging the server (see
 * {@link PerformanceGuard}). All work happens on the server thread.
 */
public final class InfinityCommands {

    private static final SimpleCommandExceptionType ERROR_NO_TARGET =
            new SimpleCommandExceptionType(Component.literal("A dimension id or a text is required"));

    private InfinityCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                CommandBuildContext buildContext,
                                Commands.CommandSelection selection) {
        dispatcher.register(Commands.literal("infinity")
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                .then(Commands.literal("goto")
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .executes(InfinityCommands::gotoDimension)))
                .then(Commands.literal("warp")
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .executes(InfinityCommands::gotoDimension)))
                .then(Commands.literal("info")
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .executes(InfinityCommands::info))
                        .executes(InfinityCommands::infoCurrent))
                .then(Commands.literal("list").executes(InfinityCommands::list))
                .then(Commands.literal("perf")
                        // M39: plan/weight overview. One line so a 200-dimension stress run can grep
                        // `planMode=`/`planSource=`/`allocation=` and see the active tuning without
                        // dumping the whole config.
                        .then(Commands.literal("plan")
                                .executes(InfinityCommands::planReport))
                        .then(Commands.literal("blockentities")
                                .executes(InfinityCommands::blockEntityReport))
                        // M37: the entity-aware guard. Shows whether the cleanup branch is armed, how
                        // often it fired and what the last cleanup found, so a support report can tell
                        // "the guard cleaned items" from "the guard moved the players out".
                        .then(Commands.literal("guard")
                                .executes(InfinityCommands::guardReport))
                        // M37: the random-ore pass counters. They are what tells "the pass never ran"
                        // apart from "it ran and every origin was rejected": a `fill` command that
                        // reports hits can be produced by 20w14's own legacy random-block ore
                        // features, so it proves nothing on its own.
                        .then(Commands.literal("ores")
                                .executes(InfinityCommands::oreReport))
                        // M37: the fossil counters (palette index 33 is rare, so a `fill` scan cannot
                        // tell "never ran" from "rejected" - see PortFossilFeature#describeCounters).
                        .then(Commands.literal("fossils")
                                .executes(InfinityCommands::fossilReport))
                        // M39: the loot-chest swap (default off). One line per dimension is logged
                        // when the feature is enabled, this is the cumulative view.
                        .then(Commands.literal("loot")
                                .executes(InfinityCommands::lootReport)))
                // Performance escape hatch (discoverable alias of the one-character /x): move the
                // caller to the overworld spawn when a dimension is dragging the server down.
                .then(Commands.literal("escape").executes(InfinityCommands::escape))
                // M17.10: built-in vanilla-style test dimensions. M18 adds test-only deep-noise
                // modifiers and explicit list/remove so an existing key can be rebuilt safely.
                .then(Commands.literal("test")
                        .then(Commands.literal("list").executes(InfinityCommands::testList))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("dimension",
                                                net.minecraft.commands.arguments.IdentifierArgument.id())
                                        .executes(ctx -> testRemove(ctx, true))
                                        .then(Commands.literal("keep")
                                                .executes(ctx -> testRemove(ctx, false)))))
                        .then(Commands.literal("scan")
                                .then(Commands.argument("dimension",
                                                net.minecraft.commands.arguments.IdentifierArgument.id())
                                        .executes(ctx -> testScan(ctx, 32, 4, 0, 0))
                                        .then(Commands.argument("radius",
                                                        IntegerArgumentType.integer(8, 96))
                                                .executes(ctx -> testScan(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radius"), 4,
                                                        0, 0))
                                                .then(Commands.argument("step",
                                                                IntegerArgumentType.integer(1, 16))
                                                        .executes(ctx -> testScan(ctx,
                                                                IntegerArgumentType.getInteger(ctx,
                                                                        "radius"),
                                                                IntegerArgumentType.getInteger(ctx,
                                                                        "step"), 0, 0))
                                                        .then(Commands.argument("centerX",
                                                                        IntegerArgumentType.integer())
                                                                .then(Commands.argument("centerZ",
                                                                                IntegerArgumentType.integer())
                                                                        .executes(ctx -> testScan(ctx,
                                                                                IntegerArgumentType.getInteger(ctx,
                                                                                        "radius"),
                                                                                IntegerArgumentType.getInteger(ctx,
                                                                                        "step"),
                                                                                IntegerArgumentType.getInteger(ctx,
                                                                                        "centerX"),
                                                                                IntegerArgumentType.getInteger(ctx,
                                                                                        "centerZ")))))))))
                        .then(Commands.argument("preset", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    for (String preset : TestDimensions.presets()) {
                                        builder.suggest(preset);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> testDimension(ctx, "normal", null))
                                .then(Commands.argument("offset", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            if (SampleDimensions.MEGASTRUCTURE.equals(
                                                    StringArgumentType.getString(context, "preset"))) {
                                                for (SampleArrival.Stop stop : SampleArrival.Stop.values()) builder.suggest(stop.command);
                                                return builder.buildFuture();
                                            }
                                            for (String name : new String[]{"normal", "smooth",
                                                    "steep", "extreme", "0.01", "0.02", "0.05"}) {
                                                builder.suggest(name);
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> testDimension(ctx,
                                                StringArgumentType.getString(ctx, "offset"), null))
                                        // greedyString: modifier values contain '=' and ',' which
                                        // Brigadier's word() deliberately rejects.
                                        .then(Commands.argument("modifiers", StringArgumentType.greedyString())
                                                .suggests((context, builder) -> {
                                                    for (String name : new String[]{"plain", "caves",
                                                            "caves=1.8", "shelf", "shelf=0.10", "rough",
                                                            "rough=0.04", "gentle=0.45", "gentle=0.8",
                                                            "relief=0.5", "sharp=2.0", "freq=0.7",
                                                            "cells=2:4", "yscale=2.0", "smooth", "spiky", "all"}) {
                                                        builder.suggest(name);
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> testDimension(ctx,
                                                        StringArgumentType.getString(ctx, "offset"),
                                                        StringArgumentType.getString(ctx, "modifiers")))))))
                // M42-D: packed test dimensions. One void dimension per packed structure type, so the
                // MSPT of a trial/stronghold/mineshaft column can be measured (and its parameters
                // A/B-tuned) without touching the persistent random-dimension table of the world.
                .then(Commands.literal("packedtest")
                        .then(Commands.literal("list").executes(InfinityCommands::packedTestList))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("target", StringArgumentType.word())
                                        .executes(ctx -> packedTestRemove(ctx, true))
                                        .then(Commands.literal("keep")
                                                .executes(ctx -> packedTestRemove(ctx, false)))))
                        .then(Commands.literal("info")
                                .then(Commands.argument("target", StringArgumentType.word())
                                        .executes(InfinityCommands::packedTestInfo)))
                        .then(Commands.literal("stats")
                                .then(Commands.argument("target", StringArgumentType.word())
                                        .executes(ctx -> packedTestStats(ctx, 0))
                                        .then(Commands.argument("ticks",
                                                        IntegerArgumentType.integer(1, 12000))
                                                .executes(ctx -> packedTestStats(ctx,
                                                        IntegerArgumentType.getInteger(ctx,
                                                                "ticks"))))))
                        .then(Commands.literal("tp")
                                .then(Commands.argument("target", StringArgumentType.word())
                                        .executes(InfinityCommands::packedTestTp)))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("target", StringArgumentType.word())
                                        .executes(InfinityCommands::packedTestReset)))
                        .then(Commands.literal("tune")
                                .then(Commands.argument("setting", StringArgumentType.greedyString())
                                        .executes(InfinityCommands::packedTestTune)))
                        .then(Commands.argument("structure", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    for (String structure : PackedTestDimensions.defaultStructures()) {
                                        builder.suggest(structure);
                                    }
                                    for (String option : new String[]{"list", "remove", "info",
                                            "stats", "tp", "reset", "tune"}) {
                                        builder.suggest(option);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(InfinityCommands::packedTestCreate)))
                // Compare the generated columns of two test dimensions (factor 1.0 vs 2.5 etc.).
                .then(Commands.literal("height")
                        .then(Commands.argument("dimension",
                                        net.minecraft.commands.arguments.IdentifierArgument.id())
                                .executes(ctx -> height(ctx, 0, 0))
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(ctx -> height(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                        IntegerArgumentType.getInteger(ctx, "z")))))))
                // M17 diagnostics: histogram of the blocks in the loaded chunks around the source.
                // Counting uses PalettedContainer#count, so it is O(sections) and cheap enough to run
                // on the server thread; it answers "why is this dimension's client mesh so heavy?"
                .then(Commands.literal("count")
                        .executes(ctx -> countBlocks(ctx, 2))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, 8))
                                .executes(ctx -> countBlocks(ctx,
                                        IntegerArgumentType.getInteger(ctx, "radius")))))
                // M17 cleanup: legacy item piles from builds that predate the drop fix are not
                // removed by the fix (they are already saved in the chunks), so a dimension can
                // still contain thousands of old item entities. This command clears them on demand.
                .then(Commands.literal("cleanup")
                        .then(Commands.literal("items")
                                .executes(ctx -> cleanupItems(ctx, 128))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 512))
                                        .executes(ctx -> cleanupItems(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radius")))))
                        .then(Commands.literal("modelheavy")
                                .executes(ctx -> cleanupModelHeavy(ctx, 8, false))
                                .then(Commands.argument("radiusChunks",
                                                IntegerArgumentType.integer(1, 16))
                                        .executes(ctx -> cleanupModelHeavy(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radiusChunks"),
                                                false))
                                        .then(Commands.literal("dryRun")
                                                .executes(ctx -> cleanupModelHeavy(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radiusChunks"),
                                                        true)))))
                        .then(Commands.literal("blockentities")
                                .executes(ctx -> cleanupBlockEntities(ctx, 8, false))
                                .then(Commands.argument("radiusChunks",
                                                IntegerArgumentType.integer(1, 32))
                                        .executes(ctx -> cleanupBlockEntities(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radiusChunks"),
                                                false))
                                        .then(Commands.literal("dryRun")
                                                .executes(ctx -> cleanupBlockEntities(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radiusChunks"),
                                                        true))))))
                // Acceptance helper for the random-decoration port: prints the 32 draws of one
                // biome id (step, 20w14 feature index, 26.3 class, decorator index, placement size).
                .then(Commands.literal("palette")
                        .executes(InfinityCommands::paletteCurrent)
                        .then(Commands.argument("target", StringArgumentType.word())
                                .executes(InfinityCommands::paletteTarget)))
                // 闅忔満缁村害鐢熺墿鐢熸垚璇婃柇锛氭墦鍗板綋鍓?鎸囧畾浣嶇疆缇ょ郴鐨?natural_mob_spawns 琛ㄣ€?
                // generator.getMobsAt 鐨勮В鏋愮粨鏋滐紙缁撴瀯瑕嗙洊鍚庯級浠ュ強缁村害鐨勬€墿鍏夌収璁剧疆銆?
                // 鐢ㄦ硶锛?infinity spawns [dimension] [x z]
                .then(Commands.literal("spawns")
                        .executes(ctx -> spawnsReport(ctx, null, Integer.MIN_VALUE, Integer.MIN_VALUE))
                        .then(Commands.argument("dimension",
                                        net.minecraft.commands.arguments.IdentifierArgument.id())
                                .executes(ctx -> spawnsReport(ctx,
                                        net.minecraft.commands.arguments.IdentifierArgument
                                                .getId(ctx, "dimension"),
                                        Integer.MIN_VALUE, Integer.MIN_VALUE))
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(ctx -> spawnsReport(ctx,
                                                        net.minecraft.commands.arguments
                                                                .IdentifierArgument.getId(ctx,
                                                                        "dimension"),
                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                        IntegerArgumentType.getInteger(ctx, "z")))))))
                // M27 test helper: one compact line with the level's pending fluid/block ticks, item
                // and entity totals and a per-type entity histogram. The long fluid and spawn probes
                // are driven over RCON; this is their only in-game measuring stick.
                .then(Commands.literal("fluidstats").executes(InfinityCommands::fluidStats))
                // M41-A: cumulative spawn census (debug-gated by -Dinfinity.debug.spawnCensus=true).
                // status = one summary line, dump = write world/infinity/spawn-census.json and echo
                // its path, reset = clear every counter. The JSON is the input of the M41 analysis
                // script; it exists because the relay/Bingo survey only keeps a dimension for 60 s,
                // so instantaneous fluidstats snapshots systematically under-count spawns.
                .then(Commands.literal("spawncensus")
                        .executes(InfinityCommands::spawnCensusStatus)
                        .then(Commands.literal("status")
                                .executes(InfinityCommands::spawnCensusStatus))
                        .then(Commands.literal("dump")
                                .executes(InfinityCommands::spawnCensusDump))
                        .then(Commands.literal("reset")
                                .executes(InfinityCommands::spawnCensusReset)))
                // M34/M35 debug helper (not part of the player-facing surface): summon any entity of
                // the data-driven variant table (data/infinity/mob_variants.json) in a random
                // dimension, run the SAME RandomMobVariants.apply chain the natural-spawn mixin uses,
                // and print every group's mode + the applied-state readback (the real variant id /
                // flag / size / baby state). It exists because waiting for a natural spawn of a
                // specific entity in a specific dimension can take minutes; the decision itself is
                // deterministic.
                .then(Commands.literal("varianttest")
                        .then(Commands.argument("dimension", IntegerArgumentType.integer(0))
                                .then(Commands.argument("entity",
                                                net.minecraft.commands.arguments.IdentifierArgument.id())
                                        .executes(InfinityCommands::variantTest))))
                // M2a-2 acceptance helper: reads the generated column back instead of trusting the
                // generator's own maths. Mirrors the `execute if block` checks a human would run.
                .then(Commands.literal("sample")
                        .then(Commands.argument("target", StringArgumentType.word())
                                .executes(ctx -> sample(ctx, Integer.MIN_VALUE, Integer.MIN_VALUE))
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(ctx -> sample(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                        IntegerArgumentType.getInteger(ctx, "z"))))))));
        // One-character escape hatch. Deliberately outside the /infinity tree (and without a
        // permission requirement): an ordinary player stuck in a lagging random dimension must be able
        // to type `x` and get out. It only moves the caller to the overworld spawn.
        dispatcher.register(Commands.literal("x").executes(InfinityCommands::escape));
        InfinityMod.LOGGER.info("[command] /infinity command tree registered "
                + "(including the single-character /x escape hatch)");
    }

    // ---------------------------------------------------------------------------------------
    // /infinity goto | warp
    // ---------------------------------------------------------------------------------------

    private static int gotoDimension(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        String raw = StringArgumentType.getString(ctx, "target");
        int id = resolveTarget(raw, source);
        DimensionManager manager = InfinityMod.requireManager();

        try {
            // The manual path is the documented way back into a dimension the performance guard
            // quarantined; it works, but says so and lifts the quarantine (the guard will not fire for
            // this id again in this session, see PerformanceGuard#releaseQuarantine).
            if (PerformanceGuard.releaseQuarantine(id)) {
                String warning = "infinity: WARNING - dimension " + id + " was quarantined by the "
                        + "performance guard (it kept the server below 20 TPS); entering it manually";
                InfinityMod.LOGGER.warn("[goto] manual entry into quarantined dimension {} (text '{}')",
                        id, raw);
                success(source, warning);
            }

            ServerLevel target = manager.getOrCreate(id);

            // A quarantined level was taken out of MinecraftServer.levels (the tick loop). Put it back
            // at the end of this tick: the command may be running from a command block, i.e. while
            // tickChildren iterates that map, so the insert is deferred like a fresh level's is.
            PerformanceGuard.ensurePublished(source.getServer(), target);

            if (!(source.getEntity() instanceof ServerPlayer player)) {
                target.setChunkForced(0, 0, true);
                // Console / command block: there is nobody to teleport, so this behaves as
                // "make sure the dimension exists and is reachable". The G3 gate relies on it.
                String message = "infinity: created " + target.dimension().identifier()
                        + " (id=" + id + ", no player in source; level created and chunk [0,0] forced)";
                InfinityMod.LOGGER.info("[goto] id={} text='{}' {}", id, raw, message);
                success(source, message);
                return 1;
            }

            Vec3 position = spawnPosition(manager, target, id);
            ArrivalTickets.hold(target, BlockPos.containing(position));
            TeleportTransition transition = new TeleportTransition(
                    target,
                    position,
                    Vec3.ZERO,
                    player.getYRot(),
                    player.getXRot(),
                    TeleportTransition.PLAY_PORTAL_SOUND);
            ServerPlayer moved = player.teleport(transition);

            String message = "infinity: " + player.getScoreboardName() + " -> "
                    + target.dimension().identifier() + " (" + format(position) + ")"
                    + (moved == null ? " [teleport returned null]" : "");
            InfinityMod.LOGGER.info("[goto] id={} text='{}' {}", id, raw, message);
            success(source, message);
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[goto] FAILED for id {} (text '{}')", id, raw, t);
            failure(source, "infinity goto failed: " + t);
            return 0;
        }
    }

    /**
     * Picks the arrival position.
     *
     * <p>Since M2a-2 every dimension has its own generator, so the vanilla
     * {@code MOTION_BLOCKING_NO_LEAVES} height is no longer a safe answer (a floating dimension can
     * be void, a lava sea puts the solid ground under the lava). {@link DimensionManager#spawnFor}
     * returns the {@code SpawnFinder} position cached when the level was created 閳?including a 3鑴?
     * platform for void dimensions.
     */
    private static Vec3 spawnPosition(DimensionManager manager, ServerLevel level, int id) {
        BlockPos spawn = manager.spawnFor(id);
        if (spawn != null) {
            return new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        }
        // No cached spawn (should not happen for a level this manager created): fall back to the
        // heightmap, then to y=100 like M1 did.
        try {
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
            if (y > level.getMinY()) {
                return new Vec3(0.5, y, 0.5);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[goto] heightmap lookup failed in {}: {}",
                    level.dimension().identifier(), t.toString());
        }
        return new Vec3(0.5, 100.0, 0.5);
    }

    // ---------------------------------------------------------------------------------------
    // /x and /infinity escape
    // ---------------------------------------------------------------------------------------

    /**
     * The one-character escape hatch: send the executing player to the overworld spawn.
     *
     * <p>Registered twice on purpose:
     *
     * <ul>
     *   <li>{@code /x} as a root literal with <b>no</b> permission requirement 鈥?an ordinary player
     *       trapped in a dimension that is dragging the MSPT down must be able to type it,</li>
     *   <li>{@code /infinity escape} inside the existing tree, where the gamemaster permission of that
     *       tree applies; it exists so the action is discoverable in tab completion and attributable
     *       in the logs.</li>
     * </ul>
     *
     * <p>Unlike the guard this never touches the dimension: it just moves the player, and the guard
     * keeps watching for the sustained-lag condition. Logged as {@code [escape]}.
     */
    private static int escape(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            failure(source, "infinity escape: only a player can use this (there is no player in the "
                    + "command source)");
            return 0;
        }
        MinecraftServer server = source.getServer();
        String from = player.level().dimension().identifier().toString();
        boolean moved = PerformanceGuard.teleportToOverworldSpawn(server, player, "escape command");
        if (!moved) {
            failure(source, "infinity escape: could not teleport you out of " + from);
            return 0;
        }
        String message = "infinity: escaped " + from + " -> "
                + player.level().dimension().identifier() + " (" + format(player.position()) + ")";
        InfinityMod.LOGGER.info("[escape] {} {}", player.getScoreboardName(), message);
        success(source, message);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // /infinity height and helpers
    // ---------------------------------------------------------------------------------------
    private static int height(CommandContext<CommandSourceStack> ctx, int x, int z) {
        CommandSourceStack source = ctx.getSource();
        try {
            Identifier id = net.minecraft.commands.arguments.IdentifierArgument
                    .getId(ctx, "dimension");
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
            ServerLevel level = source.getServer().getLevel(key);
            if (level == null) {
                failure(source, "infinity height: " + id + " is not loaded (use /infinity test "
                        + "first, or /execute in it)");
                return 0;
            }
            level.getChunk(x >> 4, z >> 4);
            int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            int motion = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockState top = level.getBlockState(new BlockPos(x, surface - 1, z));
            Identifier topId = BuiltInRegistries.BLOCK.getKey(top.getBlock());
            // M18: a column scan makes noise caves visible in a headless test. `airPockets` counts
            // enclosed air runs strictly below the highest solid block (carver or noise caves).
            int minY = level.getMinY();
            int maxY = minY + level.getHeight() - 1;
            int air = 0;
            int solid = 0;
            int airAbove240 = 0;
            int solidAbove240 = 0;
            int runStart = -1;
            int runLength = 0;
            List<int[]> airRuns = new ArrayList<>();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int y = minY; y <= maxY; y++) {
                if (level.getBlockState(cursor.set(x, y, z)).isAir()) {
                    air++;
                    if (y >= 240) {
                        airAbove240++;
                    }
                    if (runLength == 0) {
                        runStart = y;
                    }
                    runLength++;
                } else {
                    solid++;
                    if (y >= 240) {
                        solidAbove240++;
                    }
                    if (runLength > 0) {
                        airRuns.add(new int[]{runStart, runLength});
                        runLength = 0;
                    }
                }
            }
            if (runLength > 0) {
                airRuns.add(new int[]{runStart, runLength});
            }
            int topSolidY = solid == 0 ? Integer.MIN_VALUE : surface - 1;
            int airPockets = 0;
            int longestAirRun = 0;
            for (int[] run : airRuns) {
                if (run[0] < topSolidY) {
                    airPockets++;
                    longestAirRun = Math.max(longestAirRun, run[1]);
                }
            }
            String message = "infinity height: " + id + " (" + x + "," + z + ")"
                    + " worldSurface=" + surface
                    + " motionBlocking=" + motion
                    + " top=" + topId
                    + " seaLevel=" + level.getSeaLevel()
                    + " solid=" + solid + " air=" + air
                    + " airPockets=" + airPockets + " longestAirRun=" + longestAirRun
                    + " solidAbove240=" + solidAbove240 + " airAbove240=" + airAbove240;
            InfinityMod.LOGGER.info("[height] {}", message);
            success(source, message);
            return 1;
        } catch (Throwable t) {
            failure(source, "infinity height: " + t);
            return 0;
        }
    }

    /** {@code /infinity test <preset> [offset] [modifiers]}: thin wrapper over {@link TestDimensions}. */
    private static int testDimension(CommandContext<CommandSourceStack> ctx, String offsetArg,
                                     String modifiersArg) {
        CommandSourceStack source = ctx.getSource();
        String preset = StringArgumentType.getString(ctx, "preset");
        try {
            if (SampleDimensions.MEGASTRUCTURE.equals(preset) && modifiersArg == null) {
                SampleArrival.Stop stop = SampleArrival.Stop.parse(offsetArg);
                if (stop != null) return TestDimensions.request(source, preset, null, stop);
            }
            net.jhjack.infinity.world.TestOptions options =
                    TestDimensions.parseOptions(preset, offsetArg, modifiersArg);
            return TestDimensions.request(source, preset, options);
        } catch (IllegalArgumentException e) {
            failure(source, "infinity test: " + e.getMessage());
            return 0;
        }
    }

    /** {@code /infinity test list}: loaded test dimensions and their creation parameters. */
    private static int testList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            return TestDimensions.list(source);
        } catch (IllegalArgumentException e) {
            failure(source, "infinity test list: " + e.getMessage());
            return 0;
        }
    }

    /** {@code /infinity test remove <dimension> [keep]}: unload, optionally keeping region files. */
    private static int testRemove(CommandContext<CommandSourceStack> ctx, boolean deleteFiles) {
        CommandSourceStack source = ctx.getSource();
        try {
            Identifier id = net.minecraft.commands.arguments.IdentifierArgument
                    .getId(ctx, "dimension");
            return TestDimensions.remove(source, id, deleteFiles);
        } catch (IllegalArgumentException e) {
            failure(source, "infinity test remove: " + e.getMessage());
            return 0;
        }
    }

    // ---------------------------------------------------------------------------------------
    // /infinity packedtest  (M42-D: packed structure test dimensions + MSPT measurement)
    // ---------------------------------------------------------------------------------------

    /**
     * {@code /infinity packedtest <structure>}: creates (or reuses) the void test dimension
     * {@code infinity:test_packed_<structure>} and teleports the command source's player into it.
     */
    private static int packedTestCreate(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String structure = StringArgumentType.getString(ctx, "structure");
        try {
            return PackedTestDimensions.request(source, structure);
        } catch (IllegalArgumentException e) {
            failure(source, "infinity packedtest: " + e.getMessage());
            return 0;
        } catch (Throwable t) {
            failure(source, "infinity packedtest: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest list}: live/pending/on-disk packed test dimensions. */
    private static int packedTestList(CommandContext<CommandSourceStack> ctx) {
        try {
            return PackedTestDimensions.list(ctx.getSource());
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest list: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest remove <target> [keep]}: unload, optionally deleting region files. */
    private static int packedTestRemove(CommandContext<CommandSourceStack> ctx, boolean deleteFiles) {
        try {
            String target = StringArgumentType.getString(ctx, "target");
            return PackedTestDimensions.remove(ctx.getSource(), target, deleteFiles);
        } catch (IllegalArgumentException e) {
            failure(ctx.getSource(), "infinity packedtest remove: " + e.getMessage());
            return 0;
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest remove: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest info <target>}: multi-line structure/dimension description. */
    private static int packedTestInfo(CommandContext<CommandSourceStack> ctx) {
        try {
            return PackedTestDimensions.info(ctx.getSource(),
                    StringArgumentType.getString(ctx, "target"));
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest info: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest stats <target> [ticks]}: one grep-able MSPT/component line. */
    private static int packedTestStats(CommandContext<CommandSourceStack> ctx, int lastTicks) {
        try {
            return PackedTestDimensions.stats(ctx.getSource(),
                    StringArgumentType.getString(ctx, "target"), lastTicks);
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest stats: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest tp <target>}: re-enter the loaded test dimension. */
    private static int packedTestTp(CommandContext<CommandSourceStack> ctx) {
        try {
            return PackedTestDimensions.teleportBack(ctx.getSource(),
                    StringArgumentType.getString(ctx, "target"));
        } catch (IllegalArgumentException e) {
            failure(ctx.getSource(), "infinity packedtest tp: " + e.getMessage());
            return 0;
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest tp: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest reset <target>}: clears the sampler/counters (measurement window). */
    private static int packedTestReset(CommandContext<CommandSourceStack> ctx) {
        try {
            return PackedTestDimensions.reset(ctx.getSource(),
                    StringArgumentType.getString(ctx, "target"));
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest reset: " + t);
            return 0;
        }
    }

    /** {@code /infinity packedtest tune <key>=<value>|clear}: runtime (non-persisted) tuning override. */
    private static int packedTestTune(CommandContext<CommandSourceStack> ctx) {
        try {
            return PackedTestDimensions.tune(ctx.getSource(),
                    StringArgumentType.getString(ctx, "setting"));
        } catch (IllegalArgumentException e) {
            failure(ctx.getSource(), "infinity packedtest tune: " + e.getMessage());
            return 0;
        } catch (Throwable t) {
            failure(ctx.getSource(), "infinity packedtest tune: " + t);
            return 0;
        }
    }

    /**
     * {@code /infinity test scan <dimension> [radius] [step]}: surface-height statistics.
     *
     * <p>Compares two test dimensions quantitatively instead of by screenshot: mean/min/max and the
     * 90th percentile height show whether the mountains really got lower, and the mean slope in
     * blocks per block shows whether the surface got smoother. It generates the chunks it samples,
     * so the radius is capped at 96 blocks (13x13 chunks).
     */
    private static int testScan(CommandContext<CommandSourceStack> ctx, int radius, int step,
                                int centerX, int centerZ) {
        CommandSourceStack source = ctx.getSource();
        Identifier id = net.minecraft.commands.arguments.IdentifierArgument
                .getId(ctx, "dimension");
        ServerLevel level = source.getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) {
            failure(source, "infinity test scan: " + id
                    + " is not loaded; create it with /infinity test first");
            return 0;
        }
        int n = radius / step * 2 + 1;
        int[][] grid = new int[n][n];
        int[] all = new int[n * n];
        long sum = 0L;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int count = 0;
        for (int ix = 0; ix < n; ix++) {
            for (int iz = 0; iz < n; iz++) {
                int x = centerX - radius + ix * step;
                int z = centerZ - radius + iz * step;
                level.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
                int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                grid[ix][iz] = height;
                all[count++] = height;
                sum += height;
                min = Math.min(min, height);
                max = Math.max(max, height);
            }
        }
        java.util.Arrays.sort(all);
        long dx = 0L;
        long dz = 0L;
        int slopeSamples = 0;
        for (int ix = 0; ix < n; ix++) {
            for (int iz = 0; iz < n; iz++) {
                if (ix + 1 < n) {
                    dx += Math.abs(grid[ix][iz] - grid[ix + 1][iz]);
                    slopeSamples++;
                }
                if (iz + 1 < n) {
                    dz += Math.abs(grid[ix][iz] - grid[ix][iz + 1]);
                }
            }
        }
        int seaLevel = level.getSeaLevel();
        int above = 0;
        int below = 0;
        for (int height : all) {
            if (height > seaLevel + 40) {
                above++;
            }
            if (height <= seaLevel) {
                below++;
            }
        }
        String message = String.format(java.util.Locale.ROOT,
                "infinity scan: %s samples=%d center=%d,%d radius=%d step=%d mean=%.1f min=%d"
                        + " max=%d p50=%d p90=%d slopeX=%.3f slopeZ=%.3f aboveSea+40=%.2f"
                        + " belowSea=%.2f",
                id, count, centerX, centerZ, radius, step, sum / (double) count, min, max,
                all[count / 2], all[Math.min(count - 1, (int) Math.round(count * 0.90D))],
                dx / (double) Math.max(1, slopeSamples) / step,
                dz / (double) Math.max(1, slopeSamples) / step,
                above / (double) count, below / (double) count);
        success(source, message);
        return 1;
    }

    /**
     * Replaces the model-heavy blocks of the loaded chunks around the source with their
     * deterministic opaque fallback.
     *
     * <h2>Why</h2>
     * Random dimensions generated before M27.2 may contain the surface/ground material drawn from
     * the 1.16 SAFE/GROUND pool as a model-heavy block (potted plants, glass panes, walls, stairs,
     * slabs, fences, ...). Those blocks do not occlude, so the client draws every one of them and
     * a single dimension can hold millions (measured: 3 758 360 potted tulips in one dimension,
     * 1 032 per chunk). The generator fix only affects <b>new</b> chunks, because the saved chunks
     * are blocks, not regenerated. This command is the on-demand migration for an existing world.
     *
     * <h2>Scope and safety</h2>
     * <ul>
     *   <li>random {@code infinity:dim_&lt;id&gt;} dimensions only - the overworld, the nether, the
     *       end and the 43 hard-coded dimensions are rejected;</li>
     *   <li>only <b>already loaded</b> chunks are processed (the command never generates new
     *       chunks); run it while standing in the area, or {@code /forceload} a region first;</li>
     *   <li>{@code dryRun} only counts, so the user can preview the impact before writing;</li>
     *   <li>blocks with a block entity are skipped so the rewrite cannot leave a stale DUMMY
     *       block entity behind;</li>
     *   <li>the replacement is {@link ShapeMaterial#solidFallback}, i.e. deterministic, opaque and
     *       already used by the generator, so it is stable between runs;</li>
     *   <li>neighbour updates are suppressed ({@code Block.UPDATE_CLIENTS} only) so the rewrite
     *       cannot cascade into a chain of shape updates / item spawns; the chunk is marked unsaved,
     *       and the caller should run {@code /save-all flush} afterwards. A relog/reload relights
     *       the chunks.</li>
     * </ul>
     *
     * <p><b>Trade-off:</b> this also rewrites model-heavy blocks a player or a structure placed
     * (e.g. a wall a player built). That is the documented price of rescuing an already-generated
     * dimension; make a backup first. The command prints the top replaced block types and the
     * elapsed time.
     *
     * @param radiusChunks chunk radius around the source, 1..16
     * @param dryRun       true = only count, write nothing
     */
    /**
     * M36.10: rewrites block-entity blocks in the loaded chunks around the source with the same
     * deterministic opaque fallback the shape generator now uses.
     *
     * <p>Why a separate command: the generator fix only affects newly generated chunks. A dimension
     * created before it can still hold a dense bell/beehive/jukebox/enchanting-table shape (the live
     * server measured 996,781 bells in loaded chunks on 2026-11-22). Those blocks are not model-heavy
     * in the vanilla sense, so {@code cleanup modelheavy} skips them. This scans the palette first, so
     * a chunk without a block-entity block costs almost nothing.
     */
    private static int cleanupBlockEntities(CommandContext<CommandSourceStack> ctx, int radiusChunks,
                                            boolean dryRun) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!RandomDimensions.isRandomDimension(level)) {
            failure(source, "infinity cleanup blockentities: " + level.dimension().identifier()
                    + " is not a random infinity dimension");
            return 0;
        }
        Vec3 position = source.getPosition();
        int centerX = (int) Math.floor(position.x) >> 4;
        int centerZ = (int) Math.floor(position.z) >> 4;
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        long startedAt = System.nanoTime();
        int scannedChunks = 0;
        int candidateBlocks = 0;
        int replacedBlocks = 0;
        Map<String, Integer> replacedBy = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                int cx = centerX + dx;
                int cz = centerZ + dz;
                var chunk = level.getChunk(cx, cz,
                        net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
                if (chunk == null) {
                    continue;
                }
                scannedChunks++;
                int chunkMinX = cx << 4;
                int chunkMinZ = cz << 4;
                var sections = chunk.getSections();
                int minSectionY = chunk.getMinSectionY();
                for (int i = 0; i < sections.length; i++) {
                    var section = sections[i];
                    if (section == null || section.hasOnlyAir()) {
                        continue;
                    }
                    boolean[] hasBlockEntity = {false};
                    section.getStates().count((state, count) -> {
                        if (!hasBlockEntity[0] && !state.isAir() && state.hasBlockEntity()) {
                            hasBlockEntity[0] = true;
                        }
                    });
                    if (!hasBlockEntity[0]) {
                        continue;
                    }
                    int baseY = (minSectionY + i) << 4;
                    for (int ly = 0; ly < 16; ly++) {
                        int y = baseY + ly;
                        if (y < minY || y > maxY) {
                            continue;
                        }
                        for (int lz = 0; lz < 16; lz++) {
                            for (int lx = 0; lx < 16; lx++) {
                                pos.set(chunkMinX + lx, y, chunkMinZ + lz);
                                BlockState state = chunk.getBlockState(pos);
                                if (state.isAir() || !state.hasBlockEntity()) {
                                    continue;
                                }
                                candidateBlocks++;
                                String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                                replacedBy.merge(id, 1, Integer::sum);
                                if (dryRun) {
                                    continue;
                                }
                                BlockState fallback = ShapeMaterial.solidFallback(state);
                                if (fallback == state) {
                                    continue;
                                }
                                // 2 = UPDATE_CLIENTS; no neighbour/shape updates (2|16 also marks
                                // the write as a known shape). setBlockState removes the block entity.
                                level.setBlock(pos, fallback, 2 | 16);
                                replacedBlocks++;
                            }
                        }
                    }
                }
            }
        }
        long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;
        String top = replacedBy.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .reduce((a, b) -> a + ", " + b)
                .orElse("none");
        String message = (dryRun ? "dryRun: " : "")
                + "blockentity cleanup scanned " + scannedChunks + " chunk(s), found "
                + candidateBlocks + " block-entity block(s), replaced " + replacedBlocks
                + " in " + elapsedMs + " ms; top=" + top;
        InfinityMod.LOGGER.info("[cleanup] {}", message);
        success(source, message);
        return 1;
    }

    private static int cleanupModelHeavy(CommandContext<CommandSourceStack> ctx, int radiusChunks,
                                         boolean dryRun) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!RandomDimensions.isRandomDimension(level)) {
            failure(source, "infinity cleanup modelheavy: " + level.dimension().identifier()
                    + " is not a random infinity dimension");
            return 0;
        }
        Vec3 position = source.getPosition();
        int centerX = (int) Math.floor(position.x) >> 4;
        int centerZ = (int) Math.floor(position.z) >> 4;
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        long startedAt = System.nanoTime();
        int scannedChunks = 0;
        int scannedSections = 0;
        int candidateBlocks = 0;
        int replacedBlocks = 0;
        Map<String, Integer> replacedBy = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                int cx = centerX + dx;
                int cz = centerZ + dz;
                var chunk = level.getChunk(cx, cz,
                        net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
                if (chunk == null) {
                    continue;
                }
                scannedChunks++;
                int chunkMinX = cx << 4;
                int chunkMinZ = cz << 4;
                var sections = chunk.getSections();
                int minSectionY = chunk.getMinSectionY();
                for (int i = 0; i < sections.length; i++) {
                    var section = sections[i];
                    if (section == null || section.hasOnlyAir()) {
                        continue;
                    }
                    // Palette-level probe first: if no entry is model-heavy this whole 16x16x16
                    // section is skipped without touching a single position.
                    boolean[] heavy = {false};
                    section.getStates().count((state, count) -> {
                        if (!heavy[0] && !state.isAir() && ShapeMaterial.isModelHeavy(state)
                                && state.getFluidState().isEmpty()) {
                            heavy[0] = true;
                        }
                    });
                    if (!heavy[0]) {
                        continue;
                    }
                    scannedSections++;
                    int baseY = (minSectionY + i) << 4;
                    for (int ly = 0; ly < 16; ly++) {
                        int y = baseY + ly;
                        if (y < minY || y > maxY) {
                            continue;
                        }
                        for (int lz = 0; lz < 16; lz++) {
                            for (int lx = 0; lx < 16; lx++) {
                                pos.set(chunkMinX + lx, y, chunkMinZ + lz);
                                BlockState state = chunk.getBlockState(pos);
                                if (state.isAir() || !ShapeMaterial.isModelHeavy(state)
                                        || !state.getFluidState().isEmpty()
                                        || state.hasBlockEntity()) {
                                    continue;
                                }
                                candidateBlocks++;
                                if (dryRun) {
                                    continue;
                                }
                                BlockState fallback = ShapeMaterial.solidFallback(state);
                                if (fallback == state) {
                                    continue;
                                }
                                level.setBlock(pos, fallback,
                                        net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                                replacedBlocks++;
                                Identifier key =
                                        BuiltInRegistries.BLOCK.getKey(state.getBlock());
                                replacedBy.merge(key == null ? "unknown" : key.toString(),
                                        1, Integer::sum);
                            }
                        }
                    }
                }
                chunk.markUnsaved();
                if (scannedChunks % 64 == 0) {
                    InfinityMod.LOGGER.info(
                            "[cleanup] modelheavy {}: {} chunk(s) scanned, {} candidate block(s), "
                                    + "{} replaced, {} ms",
                            level.dimension().identifier(), scannedChunks, candidateBlocks,
                            replacedBlocks, (System.nanoTime() - startedAt) / 1_000_000L);
                }
            }
        }
        long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;
        List<Map.Entry<String, Integer>> top = new ArrayList<>(replacedBy.entrySet());
        top.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                .reversed());
        StringBuilder detail = new StringBuilder();
        for (int i = 0; i < Math.min(8, top.size()); i++) {
            Map.Entry<String, Integer> entry = top.get(i);
            detail.append(i == 0 ? "" : ", ").append(entry.getKey()).append(':')
                    .append(entry.getValue());
        }
        String message = "infinity cleanup modelheavy" + (dryRun ? " (dryRun)" : "")
                + ": dim=" + level.dimension().identifier()
                + " center=(" + centerX + ',' + centerZ + ") radius=" + radiusChunks
                + " scannedChunks=" + scannedChunks + " heavySections=" + scannedSections
                + " candidateBlocks=" + candidateBlocks
                + " replaced=" + (dryRun ? 0 : replacedBlocks)
                + " ms=" + elapsedMs
                + (detail.isEmpty() ? "" : " top=" + detail)
                + (dryRun ? " (nothing written; rerun without dryRun to apply)" : "");
        InfinityMod.LOGGER.info("[cleanup] {}", message);
        success(source, message);
        return 1;
    }

    /**
     * Removes legacy item entities around the source in a random dimension.
     *
     * <p>An item pile that a dimension generated before the M16/M17 fixes is saved in its chunks and
     * comes back every time they load; the drop fix only prevents new ones. This command is the safe
     * way to clear such a pile (it is dimension-scoped, radius-bounded, and only available in random
     * dimensions so it cannot be used to wipe the overworld by accident).
     */
    /**
     * M36.10 diagnostics: per random-dimension block-entity ticker counts.
     *
     * <p>The 2026-11-22 live server had ~1M bell block entities in loaded chunks; this command maps
     * the ticker list ({@code Level.blockEntityTickers}) back to a dimension id and shows the top
     * block-entity types, so {@code /infinity cleanup blockentities} can be pointed at the right
     * dimension.
     */
    /**
     * M39 {@code /infinity perf plan}: the plan/tuning overview for a stress run (200 dimensions).
     *
     * <p>One line, stable field names: {@code planMode=}, the plan weights, the box/content clamps,
     * the persisted plan count and the per-kind distribution of the recorded plans, plus the
     * {@code allocation=} marker (all M39 tuning keys resolve through the memoised
     * {@code TuningSupport} cache, so the plan phase adds no per-chunk file read or allocation).
     */
    private static int planReport(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        DimensionManager manager = InfinityMod.manager();
        Map<String, Integer> kinds = new java.util.TreeMap<>();
        int plans = 0;
        String storeText = "<no manager>";
        if (manager != null && manager.server() == source.getServer()) {
            plans = manager.store().plans().size();
            String official = "visited=" + manager.store().visited().size()
                    + " plans=" + plans
                    + " legacyFile=" + manager.store().legacyFile()
                    + " fileVersion=" + manager.store().loadedVersion();
            storeText = official;
            for (var entry : manager.store().plans().entrySet()) {
                String style = entry.getValue().styleName();
                kinds.merge(style, 1, Integer::sum);
            }
        }
        String message = "infinity perf plan: planMode="
                + net.jhjack.infinity.worldgen.random.PlanTuning.planMode()
                + " " + net.jhjack.infinity.worldgen.random.PlanTuning.describe()
                + " allocation=memoised(zero per-chunk reads)"
                + " " + storeText
                + " persistedKinds=" + kinds;
        InfinityMod.LOGGER.info("[perf] {}", message);
        success(source, message);
        return 1;
    }

    private static int blockEntityReport(CommandContext<CommandSourceStack> ctx) {        // The manager's own map (see DimensionManager#builtLevels): a freshly built level is missing
        // from MinecraftServer.levels until the deferred end-of-tick flush, so reflecting the vanilla
        // map here silently hid exactly the dimensions this diagnostic exists for.
        Map<ResourceKey<Level>, ServerLevel> levels = new java.util.LinkedHashMap<>();
        DimensionManager perfManager = InfinityMod.manager();
        if (perfManager != null && perfManager.server() == ctx.getSource().getServer()) {
            for (ServerLevel built : perfManager.builtLevels()) {
                levels.put(built.dimension(), built);
            }
        }
        List<String> rows = new ArrayList<>();
        for (Map.Entry<ResourceKey<Level>, ServerLevel> entry : levels.entrySet()) {
            ServerLevel level = entry.getValue();
            if (level == null || !RandomDimensions.isRandomDimension(level)) {
                continue;
            }
            int tickers = 0;
            Map<String, Integer> byType = new HashMap<>();
            try {
                List<?> list = net.jhjack.infinity.registry.Reflect.get(level, "blockEntityTickers");
                tickers = list == null ? 0 : list.size();
                if (list != null) {
                    for (Object object : list) {
                        if (object instanceof net.minecraft.world.level.block.entity.TickingBlockEntity ticker) {
                            byType.merge(ticker.getType(), 1, Integer::sum);
                        }
                    }
                }
            } catch (Throwable t) {
                rows.add(level.dimension().identifier() + " = <unreadable: " + t + ">");
                continue;
            }
            String top = byType.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(4)
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("none");
            int emptyTime = 0;
            try {
                emptyTime = net.jhjack.infinity.registry.Reflect.get(level, "emptyTime");
            } catch (Throwable ignored) {
                // diagnostics only
            }
            rows.add(level.dimension().identifier() + " players=" + level.players().size()
                    + " chunks=" + level.getChunkSource().getLoadedChunksCount()
                    + " forced=" + level.getForceLoadedChunks().size()
                    + " emptyTime=" + emptyTime
                    + " idleReleased="
                    + net.jhjack.infinity.server.IdleTicketReleaser.alreadyReleased(level)
                    + " idleTicks="
                    + net.jhjack.infinity.server.IdleTicketReleaser.emptyTicks(level)
                    + " tickers=" + tickers + " top=" + top);
        }
        rows.sort((a, b) -> {
            int ta = tickerCount(a);
            int tb = tickerCount(b);
            return Integer.compare(tb, ta);
        });
        int forcedTotal = 0;
        for (Map.Entry<ResourceKey<Level>, ServerLevel> entry : levels.entrySet()) {
            ServerLevel level = entry.getValue();
            if (level != null && RandomDimensions.isRandomDimension(level)) {
                forcedTotal += level.getForceLoadedChunks().size();
            }
        }
        String message = "infinity perf blockentities (" + rows.size() + " random level(s), "
                + "forcedTickets=" + forcedTotal
                + " releasedByM38=" + net.jhjack.infinity.server.IdleTicketReleaser.releasedTotal()
                + " closedIdle=" + InfinityMod.requireManager().retiredCount()
                + " gravityFrozenByDistance="
                + net.jhjack.infinity.server.GravityFreezeRadius.frozenByDistance()
                + " freezeRadius=" + InfinityConfig.gravityFreezeRadius()
                + " shapeFrozen=" + net.jhjack.infinity.server.WorldgenUpdateFreeze.shapeFrozen()
                + " fluidFrozen=" + net.jhjack.infinity.server.WorldgenUpdateFreeze.fluidFrozen()
                + " coralFrozen=" + net.jhjack.infinity.server.WorldgenUpdateFreeze.coralFrozen()
                + " copperFrozen=" + net.jhjack.infinity.server.WorldgenUpdateFreeze.copperFrozen()
                + " fireDeferred=" + net.jhjack.infinity.server.FireSpreadBudget.deferred()
                + " lavaChecksSkipped=" + net.jhjack.infinity.server.FireSpreadBudget.ignitionsSkipped()
                + " worldgenFreezeRadius=" + InfinityConfig.worldgenFreezeRadius()
                + " releaseEnabled=" + InfinityConfig.releaseIdleForcedChunks()
                + " releaseThreshold=" + InfinityConfig.idleForcedChunkReleaseTicks()
                + " idleFreezeCalls=" + net.jhjack.infinity.server.IdleFreezeStats.calls()
                + " idleFreezeSkips=" + net.jhjack.infinity.server.IdleFreezeStats.skips()
                + "):\n" + String.join("\n", rows);
        InfinityMod.LOGGER.info("[perf] {}", message);
        success(ctx.getSource(), message);
        return 1;
    }

    /**
     * M37 diagnostics of the entity-aware performance guard.
     *
     * <p>Three states matter when reading a support report: whether the cleanup branch is armed at
     * all ({@code performanceGuardEntityCleanup} plus a positive
     * {@code performanceGuardEntityThreshold}), whether it ever fired, and what the last cleanup did
     * (counts, removed, kept). A dimension whose lag was caused by bulk entities no longer quarantines,
     * so {@code /infinity info <id>} can legitimately show {@code quarantined=false} for a world the
     * guard already acted on — this command is how that becomes visible.
     */
    /**
     * M37 diagnostics of the random-dimension ore pass.
     */
    private static int oreReport(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String model = net.jhjack.infinity.worldgen.feature.OreTuning.veinModel()
                == net.jhjack.infinity.worldgen.feature.OreTuning.VeinModel.VANILLA
                ? "vanilla" : "legacy";
        String message = "infinity perf ores: enabled=" + InfinityConfig.randomDimensionOres()
                + " model=" + model
                + " vanilla=[" + net.jhjack.infinity.worldgen.feature.VanillaShapeOreFeature
                .describeCounters() + "]"
                + " legacy=[" + net.jhjack.infinity.worldgen.feature.RandomOreFeature
                .describeCounters() + "]"
                + " (placements=0 means the pass is NOT attached to any loaded biome; "
                + "rejectedNotUnderground high means the surface/depth rule rejects the origins)";
        InfinityMod.LOGGER.info("[perf] {}", message);
        success(source, message);
        return 1;
    }

    /**
     * M40: random-dimension bonus chest diagnostics (default off). The line comes from
     * {@code LootSwap.describe()}: switch state, bonus-only semantics, per-biome loot plans,
     * single-item share and pool size, and the {@code genScopes}/{@code bonusChests} wiring counters.
     */
    private static int lootReport(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String message = "infinity perf loot: "
                + net.jhjack.infinity.worldgen.loot.LootSwap.describe();
        InfinityMod.LOGGER.info("[perf] {}", message);
        success(source, message);
        return 1;
    }

    /** M37 diagnostics of the fossil feature. */
    private static int fossilReport(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String message = "infinity perf fossils: floating=" + InfinityConfig.fossilFloating()
                + " diamonds=" + InfinityConfig.fossilDiamonds() + " "
                + net.jhjack.infinity.worldgen.feature.PortFossilFeature.describeCounters()
                + " (placements=0 means the feature was never drawn by any loaded biome's palette)";
        InfinityMod.LOGGER.info("[perf] {}", message);
        success(source, message);
        return 1;
    }

    private static int guardReport(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean configured = InfinityConfig.performanceGuardEntityCleanup();
        int threshold = InfinityConfig.performanceGuardEntityThreshold();
        int keepRadius = InfinityConfig.performanceGuardEntityKeepRadius();
        boolean armed = net.jhjack.infinity.server.GuardEntityMath.armed(configured, threshold);
        List<String> rows = new ArrayList<>();
        rows.add("enabled=" + PerformanceGuard.isEnabled()
                + " entityCleanup=" + configured
                + " threshold=" + threshold
                + " keepRadius=" + keepRadius
                + " armed=" + armed
                + " cleanups=" + PerformanceGuard.entityCleanups()
                + " quarantined=" + PerformanceGuard.quarantined()
                + " avgMspt=" + String.format(java.util.Locale.ROOT, "%.1f",
                        PerformanceGuard.averageMillis()));
        String last = PerformanceGuard.describeLastEntityCleanup();
        rows.add(last == null ? "lastCleanup=<none this session>" : last);
        rows.add(net.jhjack.infinity.server.GuardEntityMath.describePolicy(configured, threshold,
                keepRadius));
        // M39: the per-dimension attribution + burst detector lines. These are what a 2-team
        // stress report reads to decide whether the guard acted on the dimension that was actually
        // costing the MSPT (instead of moving the players of a healthy one).
        rows.add(PerformanceGuard.describeLevelTimings());
        rows.add(PerformanceGuard.describeAttribution());
        String burst = PerformanceGuard.describeLastFallingBurst();
        rows.add(burst == null ? "lastFallingBurst=<none this session>" : burst);
        String itemBurst = PerformanceGuard.describeLastItemCleanup();
        rows.add(itemBurst == null ? "lastItemCleanup=<none this session>" : itemBurst);
        rows.add(PerformanceGuard.describeGuardDiagnostics());
        String message = "infinity perf guard:\n" + String.join("\n", rows);
        InfinityMod.LOGGER.info("[perf] {}", message.replace("\n", " | "));
        success(source, message);
        return 1;
    }

    private static int tickerCount(String row) {
        int i = row.indexOf("tickers=");
        if (i < 0) {
            return 0;
        }
        int start = i + "tickers=".length();
        int end = start;
        while (end < row.length() && Character.isDigit(row.charAt(end))) {
            end++;
        }
        try {
            return Integer.parseInt(row.substring(start, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int cleanupItems(CommandContext<CommandSourceStack> ctx, int radius) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!RandomDimensions.isRandomDimension(level)) {
            failure(source, "infinity cleanup: " + level.dimension().identifier()
                    + " is not a random infinity dimension");
            return 0;
        }
        Vec3 position = source.getPosition();
        AABB box = new AABB(position, position).inflate(radius);
        int killed = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) {
            item.discard();
            killed++;
        }
        String message = "infinity: removed " + killed + " item entities within " + radius
                + " blocks in " + level.dimension().identifier();
        InfinityMod.LOGGER.info("[cleanup] {}", message);
        success(source, message);
        return 1;
    }

    /**
     * Histogram of the non-air blocks in the loaded chunks around the source.
     *
     * <p>Motivation: a 20w14 dimension can put an extreme density of model-heavy blocks (plants,
     * pots, panes, walls) into the world, and the client then meshes millions of quads - the
     * symptom is a GPU-bound client (100 % GPU, several GB of vertex buffers, 1-3 FPS) with a
     * perfectly healthy server. This command measures the server-side truth so the generator can be
     * fixed instead of guessing from a screenshot.
     *
     * <p>The scan uses {@code LevelChunkSection#getStates().count(...)}, which walks the palette of a
     * 16鲁 section instead of its 4096 positions, so one invocation is microseconds per section.
     */
    private static int countBlocks(CommandContext<CommandSourceStack> ctx, int radiusChunks) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!RandomDimensions.isRandomDimension(level)) {
            failure(source, "infinity count: " + level.dimension().identifier()
                    + " is not a random infinity dimension");
            return 0;
        }
        Vec3 position = source.getPosition();
        int centerX = (int) Math.floor(position.x) >> 4;
        int centerZ = (int) Math.floor(position.z) >> 4;
        Map<net.minecraft.world.level.block.Block, Integer> counts = new HashMap<>();
        int[] totals = new int[2]; // [0] = non-air blocks, [1] = non-empty sections
        int scanned = 0;
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                var chunk = level.getChunk(centerX + dx, centerZ + dz,
                        net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
                if (chunk == null) {
                    continue;
                }
                scanned++;
                for (var section : chunk.getSections()) {
                    if (section == null || section.hasOnlyAir()) {
                        continue;
                    }
                    totals[1]++;
                    section.getStates().count((state, count) -> {
                        if (state.isAir()) {
                            return;
                        }
                        totals[0] += count;
                        counts.merge(state.getBlock(), count, Integer::sum);
                    });
                }
            }
        }
        if (scanned == 0) {
            failure(source, "infinity count: no loaded chunks around " + position);
            return 0;
        }
        List<Map.Entry<net.minecraft.world.level.block.Block, Integer>> top =
                new ArrayList<>(counts.entrySet());
        top.sort(Comparator.<Map.Entry<net.minecraft.world.level.block.Block, Integer>>comparingInt(
                Map.Entry::getValue).reversed());
        StringBuilder builder = new StringBuilder();
        builder.append("infinity count: dim=").append(level.dimension().identifier())
                .append(" chunks=").append(scanned)
                .append(" nonEmptySections=").append(totals[1])
                .append(" nonAir=").append(totals[0]).append(" top=");
        int shown = Math.min(12, top.size());
        for (int i = 0; i < shown; i++) {
            var entry = top.get(i);
            Identifier key = BuiltInRegistries.BLOCK.getKey(entry.getKey());
            builder.append(i == 0 ? "" : ", ")
                    .append(key == null ? "unknown" : key.toString())
                    .append(':').append(entry.getValue());
        }
        InfinityMod.LOGGER.info("[count] {}", builder);
        success(source, builder.toString());
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // /infinity info
    // ---------------------------------------------------------------------------------------

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        String raw = StringArgumentType.getString(ctx, "target");
        // M42-D: a packed test dimension has no integer id; route the test key to the packed-test
        // reporter so /infinity info shows its packedStructure/params/tick data.
        if (isPackedTestTarget(raw)) {
            try {
                return PackedTestDimensions.info(source, raw);
            } catch (Throwable t) {
                failure(source, "infinity info: " + t);
                return 0;
            }
        }
        int id = resolveTarget(raw, source);
        return reportInfo(source, id);
    }

    /** True for a {@code test_packed_*} / {@code infinity:test_packed_*} argument. */
    private static boolean isPackedTestTarget(String raw) {
        String trimmed = raw == null ? "" : raw.strip();
        if (trimmed.isEmpty()) {
            return false;
        }
        int colon = trimmed.indexOf(':');
        String path = colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
        return path.startsWith(net.jhjack.infinity.worldgen.structure.PackedTesting.TEST_PREFIX);
    }

    /** {@code /infinity info} without an argument reports the dimension the source is standing in. */
    private static int infoCurrent(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String path = source.getLevel().dimension().identifier().getPath();
        if (PackedTestDimensions.isTestKey(source.getLevel().dimension())) {
            try {
                return PackedTestDimensions.info(source, path);
            } catch (Throwable t) {
                failure(source, "infinity info: " + t);
                return 0;
            }
        }
        if (!path.startsWith(DimensionManager.DIMENSION_PREFIX)) {
            failure(source, "infinity: you are in " + source.getLevel().dimension().identifier()
                    + ", which is not an infinity dimension; pass an id or text instead");
            return 0;
        }
        int id;
        try {
            id = Integer.parseInt(path.substring(DimensionManager.DIMENSION_PREFIX.length()));
        } catch (NumberFormatException e) {
            failure(source, "infinity: cannot parse an id out of " + path);
            return 0;
        }
        return reportInfo(source, id);
    }

    // ---------------------------------------------------------------------------------------
    // /infinity palette
    // ---------------------------------------------------------------------------------------

    private static int paletteTarget(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        int id = resolveTarget(StringArgumentType.getString(ctx, "target"), source);
        return reportPalette(source, id);
    }

    private static int paletteCurrent(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String path = source.getLevel().dimension().identifier().getPath();
        if (!path.startsWith(DimensionManager.DIMENSION_PREFIX)) {
            failure(source, "infinity: you are in " + source.getLevel().dimension().identifier()
                    + ", which is not an infinity dimension; pass an id or text instead");
            return 0;
        }
        try {
            return reportPalette(source, Integer.parseInt(
                    path.substring(DimensionManager.DIMENSION_PREFIX.length())));
        } catch (NumberFormatException e) {
            failure(source, "infinity: cannot parse an id out of " + path);
            return 0;
        }
    }

    /**
     * Prints the 32 draws of one biome id.
     *
     * <p>This is the human-readable form of {@code RandomFeatureFactory.plan(int)}: the 20w14
     * feature index, the 26.3 class it was mapped to, the 20w14 decorator index and how many
     * placement modifiers that decorator produced. It is the fastest way to confirm that a random
     * dimension really uses the whole palette instead of a handful of fallbacks.
     */
    private static int reportPalette(CommandSourceStack source, int id) {
        try {
            List<net.jhjack.infinity.worldgen.RandomFeatureFactory.Prepared> plan =
                    net.jhjack.infinity.worldgen.RandomFeatureFactory.plan(id);
            java.util.Map<Integer, Integer> features = new java.util.TreeMap<>();
            java.util.Map<Integer, Integer> decorators = new java.util.TreeMap<>();
            int emptyPlacement = 0;
            for (var prepared : plan) {
                features.merge(prepared.featureIndex(), 1, Integer::sum);
                decorators.merge(prepared.decoratorIndex(), 1, Integer::sum);
                if (prepared.feature().placement().isEmpty()) {
                    emptyPlacement++;
                }
            }
            success(source, "infinity palette | id=" + id + " draws=" + plan.size()
                    + " distinctFeatures=" + features.size() + " distinctDecorators=" + decorators.size()
                    + " emptyPlacement=" + emptyPlacement);
            for (int i = 0; i < plan.size(); i++) {
                var prepared = plan.get(i);
                String codec = prepared.feature().feature().value().getClass().getSimpleName();
                success(source, "infinity palette | #" + i
                        + " step=" + prepared.step().getName()
                        + " feature=" + prepared.featureIndex() + "(" + codec + ")"
                        + " decorator=" + prepared.decoratorIndex()
                        + " modifiers=" + prepared.feature().placement().size());
            }
            if (source.getEntity() instanceof ServerPlayer) {
                InfinityMod.LOGGER.info("[palette] id={} features={} decorators={}",
                        id, features, decorators);
            }
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[palette] FAILED for id {}", id, t);
            failure(source, "infinity palette failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------------------------------
    // /infinity spawns  锛堥殢鏈虹淮搴︾敓鐗╃敓鎴愯瘖鏂級
    // ---------------------------------------------------------------------------------------

    /** 璇婃柇鏃舵€绘槸鎶ュ憡鐨勫垎绫伙紝椤哄簭鍥哄畾锛屼究浜庡拰鍘熺増缇ょ郴瀵圭収銆?*/
    private static final MobCategory[] REPORT_CATEGORIES = {
            MobCategory.CREATURE,
            MobCategory.MONSTER,
            MobCategory.AMBIENT,
            MobCategory.WATER_CREATURE,
            MobCategory.WATER_AMBIENT,
            MobCategory.AXOLOTLS,
            MobCategory.UNDERGROUND_WATER_CREATURE
    };

    /** 姣忎釜鍒嗙被鏈€澶氬垪鍑哄灏戞潯 spawn 鏉＄洰锛堥殢鏈鸿〃鏈€澶?31 鏉★紝鍏ㄥ垪浼氬埛灞忥級銆?*/
    private static final int SPAWN_ENTRY_LIMIT = 12;

    /**
     * {@code /infinity spawns [dimension] [x z]}锛氶殢鏈虹淮搴︾敓鐗╃敓鎴愮殑涓€娆℃€ц瘖鏂€?
     *
     * <p>瀹冨洖绛斾笁涓棶棰橈紝姝ｅソ鏄€岄殢鏈虹淮搴﹀嚑涔庢病鏈夎鍔ㄧ敓鐗?/ 浠庢病瑙佽繃鐑堢劙浜恒€嶈繖鏉″弽棣堢殑涓夊眰鍘熷洜锛?
     *
     * <ol>
     *   <li><b>琛ㄩ噷鏈夊悧</b>锛歿@code minecraft:gameplay/natural_mob_spawns} 鐜灞炴€у湪鐩爣浣嶇疆鐨勮В鏋愬€?
     *       锛堢淮搴﹀眰 + 缇ょ郴灞?overlay 涔嬪悗鐨?{@link MobSpawnSettings}锛夛紝閫愮被鍒垪鍑?
     *       entity / weight / min..max 鍜屾潯鐩€绘暟锛涘鏋滆缇ょ郴鏄?{@code _generated:<id>}锛岃繕浼氬拰
     *       {@link RandomSpawnerFactory#spawnsFor(int)} 鐨勬湡鏈涘€奸€愮被鍒瘮瀵癸紝杩欐牱銆岀敓鎴愯〃鍐欓敊浜嗐€?
     *       鍜屻€岃〃娌￠棶棰樸€佸彧鏄埛涓嶅嚭鏉ャ€嶈兘涓€鐪煎垎寮€銆?/li>
     *   <li><b>缁撴瀯瑕嗙洊浜嗗悧</b>锛歿@code generator.getMobsAt(level, structureManager, category, pos)}
     *       鐨勫師鏍风粨鏋溿€傚畠鍜?(1) 涓嶄竴鑷村氨璇存槑缁撴瀯 spawn override锛堜緥濡傚牎鍨掔殑
     *       {@code FORTRESS_ENEMIES}锛夋帴绠′簡杩欎釜浣嶇疆锛涘悓鏃舵墦鍗拌浣嶇疆钀藉湪鍝簺缁撴瀯閲屻€?/li>
     *   <li><b>鍏夌収杩囨护浜嗗悧</b>锛歿@code dimensionType().monsterSettings()} 鐨?
     *       {@code monsterSpawnLightTest} / {@code monsterSpawnBlockLightLimit}銆亄@code hasCeiling}銆?
     *       {@code hasSkyLight}锛屼互鍙婅浣嶇疆瀹炴椂鐨?minecraft:light锛坮aw/block/sky锛夈€傜儓鐒颁汉杩欑被
     *       {@code Monster} 璧?{@code Monster.isDarkEnoughToSpawn}锛屽綋 block light limit 鏄?0锛堝ぇ
     *       澶氭暟闅忔満缁村害澶嶅埗鐨勬槸涓讳笘鐣岃缃級鏃讹紝韬竟浠讳綍涓€鐐规柟鍧楀厜閮戒細鎶婂埛鎬叏閮ㄦ尅鎺夈€?/li>
     * </ol>
     *
     * <p>鍙锛氫細鎸夐渶鐢熸垚鐩爣浣嶇疆鐨勫尯鍧楋紙鍜?{@code /infinity sample} 涓€鏍凤級锛屼絾涓嶆敼涓栫晫銆佷笉钀界洏銆?
     */
    private static int spawnsReport(CommandContext<CommandSourceStack> ctx,
                                    @Nullable Identifier dimension, int requestedX, int requestedZ) {
        CommandSourceStack source = ctx.getSource();
        try {
            ServerLevel level;
            if (dimension == null) {
                level = source.getLevel();
            } else {
                level = source.getServer().getLevel(
                        ResourceKey.create(Registries.DIMENSION, dimension));
                if (level == null) {
                    failure(source, "infinity spawns: " + dimension + " 杩樻病鏈夎鍒涘缓/鍔犺浇锛涘厛鐢?"
                            + "/infinity goto " + dimension + " 杩涗竴娆★紝"
                            + "鎴?/execute in " + dimension + " run infinity spawns");
                    return 0;
                }
            }

            BlockPos pos;
            if (requestedX == Integer.MIN_VALUE && level == source.getLevel()) {
                pos = BlockPos.containing(source.getPosition());
            } else {
                // 鏄惧紡鍧愭爣锛屾垨浠庡埆鐨勭淮搴?鎺у埗鍙版煡璇細鐢ㄨ鍧愭爣锛堢己鐪?0,0锛夌殑琛ㄩ潰楂樺害
                int x = requestedX == Integer.MIN_VALUE ? 0 : requestedX;
                int z = requestedZ == Integer.MIN_VALUE ? 0 : requestedZ;
                level.getChunk(x >> 4, z >> 4);
                pos = new BlockPos(x, Math.max(level.getMinY(),
                        level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)), z);
            }
            // 鐩爣鍖哄潡蹇呴』鏄姞杞界殑锛実etBiome / getMobsAt 鎵嶆湁鎰忎箟锛堝拰 /infinity sample 鍚屼竴绾﹀畾锛夈€?
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);

            Holder<Biome> biomeHolder = level.getBiome(pos);
            String biome = biomeHolder.unwrapKey()
                    .map(key -> key.identifier().toString()).orElse("?");
            boolean biomeHasAttribute = biomeHolder.value().getAttributes()
                    .contains(EnvironmentAttributes.NATURAL_MOB_SPAWNS);
            int generatedId = generatedBiomeId(biomeHolder);
            MobSpawnSettings table = level.environmentAttributes()
                    .getValue(EnvironmentAttributes.NATURAL_MOB_SPAWNS, pos);

            ChunkGenerator generator = level.getChunkSource().getGenerator();
            DimensionType type = level.dimensionType();
            DimensionType.MonsterSettings monsters = type.monsterSettings();
            boolean random = RandomDimensions.isRandomDimension(level);

            List<String> lines = new ArrayList<>();
            lines.add("spawns | dim=" + level.dimension().identifier()
                    + " random=" + random
                    + " pos=" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                    + " biome=" + biome
                    + " generated=" + (generatedId != Integer.MIN_VALUE)
                    + " biomeHasNaturalMobSpawns=" + biomeHasAttribute);

            lines.add("spawns | table total=" + countEntries(table)
                    + " byCategory=" + describeCategories(table)
                    + " (natural_mob_spawns 鍦?" + biome + " 鐨勮В鏋愬€?");
            for (MobCategory category : REPORT_CATEGORIES) {
                lines.add("spawns |   " + category.getSerializedName()
                        + "(" + table.getMobsToSpawn(category).unwrap().size() + "): "
                        + describeSpawns(table.getMobsToSpawn(category)));
            }

            if (generatedId != Integer.MIN_VALUE) {
                MobSpawnSettings expected = RandomSpawnerFactory.spawnsFor(generatedId);
                boolean matches = tableSignature(table).equals(tableSignature(expected));
                lines.add("spawns | expected(RandomSpawnerFactory _generated:" + generatedId + ")"
                        + " total=" + countEntries(expected)
                        + " byCategory=" + describeCategories(expected)
                        + " matches=" + matches);
                if (!matches) {
                    // 鍙湪涓嶄竴鑷存椂鍒楀嚭宸鏂瑰悜锛屾甯告儏鍐典笉鍒峰睆銆?
                    for (MobCategory category : REPORT_CATEGORIES) {
                        String actual = describeSpawns(table.getMobsToSpawn(category));
                        String want = describeSpawns(expected.getMobsToSpawn(category));
                        if (!actual.equals(want)) {
                            lines.add("spawns |   != " + category.getSerializedName()
                                    + " actual=[" + actual + "] expected=[" + want + "]");
                        }
                    }
                }
            }

            // (2) 缁撴瀯瑕嗙洊涔嬪悗鐨勭湡瀹炵粨鏋滐細getMobsAt 灏辨槸 NaturalSpawner 鐢ㄧ殑閭ｄ釜璋冪敤銆?
            for (MobCategory category : REPORT_CATEGORIES) {
                var resolved = generator.getMobsAt(level, level.structureManager(), category, pos);
                boolean overridden = !tableSignature(resolved).equals(
                        tableSignature(table.getMobsToSpawn(category)));
                String structures = structuresAt(level, pos);
                lines.add("spawns | resolved " + category.getSerializedName()
                        + "(" + resolved.unwrap().size() + "): " + describeSpawns(resolved)
                        + (overridden ? " [structureOverride]" : ""));
                if (overridden && structures != null && !structures.equals("[]")) {
                    lines.add("spawns |   structuresAtPos=" + structures);
                }
            }

            // (3) 鎬墿鍏夌収璁剧疆 + 璇ヤ綅缃疄鏃跺厜鐓э細瑙ｉ噴鐑堢劙浜?鎬墿涓轰粈涔堝埛涓嶅嚭鏉ャ€?
            lines.add("spawns | dimType monsterLightTest=" + describeLightTest(
                            monsters.monsterSpawnLightTest())
                    + " monsterBlockLightLimit=" + monsters.monsterSpawnBlockLightLimit()
                    + " hasCeiling=" + type.hasCeiling()
                    + " skyLight=" + type.hasSkyLight()
                    + " ambientLight=" + type.ambientLight()
                    + " lightAtPos raw=" + level.getRawBrightness(pos, 0)
                    + " block=" + level.getBrightness(LightLayer.BLOCK, pos)
                    + " sky=" + level.getBrightness(LightLayer.SKY, pos));
            lines.add("spawns | config animalsAnyGround=" + InfinityConfig.animalsAnyGround()
                    + " (randomMobs.animalsAnyGround; randomDimension=" + random
                    + (random && !InfinityConfig.animalsAnyGround()
                            ? "锛屽紑鍏冲叧闂細鎸夊師鐗?animals_spawnable_on tag 鍒ゅ畾"
                            : "")
                    + ")");

            for (String line : lines) {
                InfinityMod.LOGGER.info("[spawns] {}", line);
                source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.AQUA), false);
            }
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[spawns] FAILED for dimension {} at ({}, {})",
                    dimension, requestedX, requestedZ, t);
            failure(source, "infinity spawns failed: " + t);
            return 0;
        }
    }

    /** {@code _generated:<id>} 鐨?1.16 id锛屽叾浠栫兢绯昏繑鍥?{@link RandomBiomeRegistry#UNKNOWN_OLD_ID}銆?*/
    private static int generatedBiomeId(Holder<Biome> biome) {
        return biome.unwrapKey()
                .filter(RandomBiomeRegistry::isGeneratedKey)
                .map(RandomBiomeRegistry::oldIdOf)
                .orElse(RandomBiomeRegistry.UNKNOWN_OLD_ID);
    }

    /** 琛ㄩ噷鎵€鏈夊垎绫荤殑鏉＄洰鎬绘暟銆?*/
    private static int countEntries(MobSpawnSettings settings) {
        int total = 0;
        for (MobCategory category : REPORT_CATEGORIES) {
            total += settings.getMobsToSpawn(category).unwrap().size();
        }
        return total;
    }

    /** {@code creature=3,monster=6,water_ambient=1}锛氬浐瀹氶『搴忥紝绌虹被鍒渷鐣ャ€?*/
    private static String describeCategories(MobSpawnSettings settings) {
        StringBuilder builder = new StringBuilder();
        for (MobCategory category : REPORT_CATEGORIES) {
            int size = settings.getMobsToSpawn(category).unwrap().size();
            if (size == 0) {
                continue;
            }
            builder.append(builder.isEmpty() ? "" : ",")
                    .append(category.getSerializedName()).append('=').append(size);
        }
        return builder.isEmpty() ? "<empty>" : builder.toString();
    }

    /** {@code minecraft:cow w10 2..4, minecraft:pig w7 0..3, 鈥锛堟渶澶?{@value #SPAWN_ENTRY_LIMIT} 鏉★級銆?*/
    private static String describeSpawns(WeightedList<MobSpawnSettings.SpawnerData> list) {
        if (list.isEmpty()) {
            return "<empty>";
        }
        List<net.minecraft.util.random.Weighted<MobSpawnSettings.SpawnerData>> entries = list.unwrap();
        StringBuilder builder = new StringBuilder();
        int shown = Math.min(entries.size(), SPAWN_ENTRY_LIMIT);
        for (int i = 0; i < shown; i++) {
            var weighted = entries.get(i);
            MobSpawnSettings.SpawnerData data = weighted.value();
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(data.type());
            builder.append(i == 0 ? "" : ", ")
                    .append(id == null ? data.type().toString() : id.toString())
                    .append(" w").append(weighted.weight())
                    .append(' ').append(data.count().minInclusive())
                    .append("..").append(data.count().maxInclusive());
        }
        if (entries.size() > shown) {
            builder.append(", 鈥?").append(entries.size() - shown);
        }
        return builder.toString();
    }

    /**
     * 涓€寮?spawn 琛ㄧ殑绋冲畾鏂囨湰绛惧悕锛堢被鍒?+ 鏉冮噸 + 绫诲瀷 + 鏁伴噺锛夛紝鐢ㄤ簬姣旇緝銆岃В鏋愬€笺€嶅拰銆屾湡鏈涘€笺€嶃€?
     *
     * <p>{@code MobSpawnSettings} 娌℃湁閲嶅啓 {@code equals}锛屾墍浠ヤ笉鑳界洿鎺ユ瘮杈冨璞★紱閫愭潯鐩嫾瀛楃涓叉槸
     * 鏈€鐪佷簨鍙堣冻澶熺簿纭殑鍋氭硶锛堣〃鐨勮妯℃渶澶氬嚑鍗佹潯锛夈€?
     */
    private static String tableSignature(WeightedList<MobSpawnSettings.SpawnerData> list) {
        StringBuilder builder = new StringBuilder();
        for (var weighted : list.unwrap()) {
            MobSpawnSettings.SpawnerData data = weighted.value();
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(data.type());
            builder.append(id == null ? "?" : id.toString())
                    .append('/').append(data.type().getCategory().getSerializedName())
                    .append('/').append(weighted.weight())
                    .append('/').append(data.count().minInclusive())
                    .append("..").append(data.count().maxInclusive()).append(';');
        }
        return builder.toString();
    }

    /** 鏁村紶 {@link MobSpawnSettings} 鐨勭鍚嶏紙鎸夊浐瀹氱被鍒『搴忔嫾鎺ワ級銆?*/
    private static String tableSignature(MobSpawnSettings settings) {
        StringBuilder builder = new StringBuilder();
        for (MobCategory category : REPORT_CATEGORIES) {
            builder.append(category.getSerializedName()).append('=')
                    .append(tableSignature(settings.getMobsToSpawn(category))).append('|');
        }
        return builder.toString();
    }

    /** {@code monsterSpawnLightTest} 鐨勫彲璇诲舰寮忥細{@code constant(7)} / {@code uniform(0..7)}銆?*/
    private static String describeLightTest(net.minecraft.util.valueproviders.IntProvider test) {
        int min = test.minInclusive();
        int max = test.maxInclusive();
        return min == max ? "constant(" + min + ")" : "uniform(" + min + ".." + max + ")";
    }

    /**
     * Compact rendering of the live dimension's {@code gameplay/bed_rule} for {@code /infinity info}.
     *
     * <p>{@code can_set_spawn=NEVER} + {@code destroy_on_use=true} is 20w14's faithful "bed explodes";
     * {@code can_set_spawn=ALWAYS} is the {@code bedAndAnchorRespawn=true} opt-in.
     */
    private static String describeBedRule(BedRule rule) {
        if (rule == null) {
            return "null";
        }
        return "can_set_spawn=" + rule.canSetSpawn()
                + " can_sleep=" + rule.canSleep()
                + " destroy_on_use=" + rule.destroyOnUse();
    }

    /** 璇ヤ綅缃墍鍦ㄧ殑鍏ㄩ儴缁撴瀯 id锛坽@code []} 琛ㄧず涓嶅湪浠讳綍缁撴瀯閲岋級锛涚粨鏋勭鐞嗗櫒涓嶅彲鐢ㄦ椂杩斿洖 null銆?*/
    private static @Nullable String structuresAt(ServerLevel level, BlockPos pos) {
        try {
            var structures = level.structureManager().getAllStructuresAt(pos);
            if (structures.isEmpty()) {
                return "[]";
            }
            List<String> ids = new ArrayList<>();
            for (var structure : structures.keySet()) {
                Identifier key = level.registryAccess()
                        .lookupOrThrow(Registries.STRUCTURE)
                        .getKey(structure);
                if (key != null) {
                    ids.add(key.toString());
                }
            }
            return ids.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int reportInfo(CommandSourceStack source, int id) {        try {
            DimensionManager manager = InfinityMod.requireManager();
            DimensionSpec spec = DimensionSpec.from(id);
            // M39: the plan is the authority for the kind, height, content counts and switches. The
            // preview resolves the same priority the build path uses (persisted -> migrated legacy ->
            // current config) without recording anything.
            net.jhjack.infinity.worldgen.random.ResolvedPlanResolver.Resolution planResolution =
                    manager.previewPlan(id);
            net.jhjack.infinity.worldgen.random.ResolvedPlan plan = planResolution.plan();
            // M28: the noodle kind; M37: the line/plane kind. Both are now plan fields, so a
            // persisted (pre-M39) dimension keeps reporting what it really generated with.
            boolean noodle = plan.noodle();
            boolean linePlane = plan.linePlane();
            Registry<DimensionType> registry = manager.dimensionTypeRegistry();
            boolean registered = registry.containsKey(DimensionManager.typeKey(id));
            int registryId = -1;
            String typeLine = "<not registered>";
            DimensionType registeredType = null;
            if (registered) {
                Holder.Reference<DimensionType> holder = registry.getOrThrow(DimensionManager.typeKey(id));
                registryId = registry.getId(holder.value());
                DimensionType type = holder.value();
                registeredType = type;
                typeLine = "type[skyLight=" + type.hasSkyLight()
                        + " ceiling=" + type.hasCeiling()
                        + " fixedTime=" + type.hasFixedTime()
                        + " ambientLight=" + type.ambientLight()
                        + " skybox=" + type.skybox()
                        + " minY=" + type.minY()
                        + " height=" + type.height()
                        // 鎬墿鍏夌収锛氶殢鏈?nether 鍨嬬淮搴︾敤涓嬬晫鐨?constant(7)/15锛屽叾浣欑敤涓讳笘鐣岀殑
                        // uniform(0..7)/0銆傝 DimensionTypeFactory#randomMonsterSettings銆?
                        + " monsterLight=" + describeLightTest(
                                type.monsterSettings().monsterSpawnLightTest())
                                + "/" + type.monsterSettings().monsterSpawnBlockLightLimit()
                        + "]";
            }
            boolean levelBuilt = manager.isLevelBuilt(id);
            GeneratorSpec generator = GeneratorSpec.from(spec);
            // M36: the 26.3-only biome suffix of this dimension. Pure function of the generator seed
            // (the same one RandomWorldPlan#create appends to the climate table), so it can be shown
            // for an id whose level has never been built.
            List<ResourceKey<Biome>> modernBiomes =
                    RandomWorldPlan.activeModernBiomeKeys(spec.generatorSeed());

            // Live state of the per-dimension generator: the generator only exists once the level
            // does, so this block is skipped for dimensions nobody has visited yet.
            String worldgenLine = "infinity info | worldgen=<level not created>";
            ServerLevel live = manager.levelIfPresent(id);
            if (live != null) {
                BlockPos spawn = manager.spawnFor(id);
                String spawnText = spawn == null ? "<none>"
                        : spawn.getX() + "," + spawn.getY() + "," + spawn.getZ();
                ChunkGenerator liveGenerator = live.getChunkSource().getGenerator();
                if (liveGenerator instanceof RandomNoiseChunkGenerator noise) {
                    String biomes = noise.getBiomeSource() instanceof ClimateBiomeSource climate
                            ? climate.describe() : noise.getBiomeSource().toString();
                    worldgenLine = "infinity info | worldgen=NoiseBasedChunkGenerator "
                            + noise.typeName()
                            + " preset=" + noise.presetName()
                            + " style=" + (noise.noodle() ? NoodleDimensions.PRESET_NAME
                                    : RandomWorldPlan.styleName(spec))
                            + " noodle=" + noise.noodle()
                            + " linePlane=" + noise.linePlane()
                            + (noise.noodle() ? " shape=overworld(" + NoodleDimensions.MIN_Y + "/"
                                    + NoodleDimensions.HEIGHT + "/"
                                    + NoodleDimensions.LOGICAL_HEIGHT + ")" : "")
                            + " seed=" + noise.seed()
                            + " seaLevel=" + noise.getSeaLevel()
                            + " ground=" + blockId(noise.settings().defaultBlock())
                            + " fluid=" + blockId(noise.settings().defaultFluid())
                            + " aquifers=" + noise.settings().aquifers().isPresent()
                            + " surfaceRules=" + noise.settings().materialRule().value().getClass()
                                    .getSimpleName()
                            + " spawn=" + spawnText
                            + " biomes=[" + biomes + "]";
                } else {
                    InfinityChunkGenerator gen = terrainOf(liveGenerator);
                    if (gen != null) {
                        worldgenLine = "infinity info | worldgen=" + gen.typeName()
                                + " seed=" + gen.seed()
                                + " seaLevel=" + gen.getSeaLevel()
                                + " ground=" + gen.ground().getBlock()
                                + " liquid=" + gen.liquid().getBlock()
                                + " liquidKind=" + (gen.solidLiquid() ? "solid-liquid" : "fluid")
                                + " surface(0,0)=" + gen.surfaceHeight(0, 0)
                                + " spawn=" + spawnText
                                + " biomes=[" + (gen.getBiomeSource() instanceof InfinityBiomeSource src
                                        ? src.describe() : gen.getBiomeSource().toString()) + "]";
                    } else {
                        worldgenLine = "infinity info | worldgen="
                                + generator.getClass().getSimpleName()
                                + " spawn=" + spawnText;
                    }
                }
            }

            List<String> lines = List.of(
                    "infinity info | id=" + id + " key=" + DimensionManager.dimensionName(id)
                            + " registered=" + registered + " registryId=" + registryId
                            + " levelBuilt=" + levelBuilt
                            + " quarantined=" + PerformanceGuard.isQuarantined(id)
                            + " guardFired=" + PerformanceGuard.hasTriggered(id),
                    "infinity info | genSeed=" + spec.genSeed()
                            + " zoomer=" + spec.zoomer() + " (" + spec.zoomerName() + ")"
                            + " skyLight=" + spec.skyLight()
                            + " brightnessMix=" + spec.brightnessMix(),
                    // M39: the plan of this dimension. planSource tells whether the values came from
                    // the save file (persisted), the v1/v2 migration (legacy) or the current config
                    // (legacy/weighted); the kind/preset/box/content numbers all come from the same
                    // record the generator and the dimension type use.
                    "infinity info | plan planSource=" + planResolution.source().label()
                            + " kind=" + plan.styleName()
                            + " preset=" + plan.presetName()
                            + " generatorType=" + plan.generatorType()
                            + " planVersion=" + plan.planVersion()
                            + (plan.megastructure() ? " randomizedDistricts=" + plan.randomizedDistricts() : "")
                            + " minY=" + plan.minY()
                            + " height=" + plan.height()
                            + " logicalHeight=" + plan.logicalHeight()
                            + " ceiling=" + plan.caveCeiling()
                            + " seaLevel=" + plan.surfaceSeaLevel()
                            + " biomeSize=" + plan.biomeSizeBlocks()
                            + " featureCount=" + plan.featureCount()
                            + " dropToMinY=" + plan.dropToMinY()
                            + " linePlaneDecoration=" + plan.linePlaneDecoration()
                            + " linePlaneBiomeMaterials=" + plan.linePlaneBiomeMaterials()
                            + " noodleSurface="
                            + net.jhjack.infinity.worldgen.random.RandomWorldPlan
                                    .noodleSurfaceMode(plan)
                            + " modernFeatures=" + plan.modernFeatures().size(),
                    "infinity info | planFlags noodle=" + plan.noodle()
                            + " linePlane=" + plan.linePlane()
                            + " void=" + plan.voidPreset()
                            + " flat=" + plan.flatPreset()
                            + " amplified=" + plan.amplified()
                            + " lush=" + plan.lush()
                            + " singleBiome=" + plan.singleBiome()
                            + " skyIslands=" + plan.skyIslands()
                            + " overworldShape=" + plan.overworldShape(),
                    "infinity info | generator=" + spec.generatorType() + " ("
                            + spec.generatorTypeName() + ")"
                            + " generatorSeed=" + spec.generatorSeed()
                            + " cloudHeight=" + spec.cloudHeight()
                            + " noodle=" + noodle
                            + (noodle ? " kind=noodle shape=overworld" : "")
                            + " linePlane=" + linePlane
                            + (linePlane ? " kind=lineplane shape=overworld material="
                                    + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                                            net.jhjack.infinity.worldgen.shape.ShapeMaterial.solidFallback(
                                                    BlockMapper.resolve(generator.groundBlock()))
                                                    .getBlock())
                                    + " families="
                                    + net.jhjack.infinity.worldgen.random.LinePlaneGeometry
                                            .families(id).size()
                                    + " budget="
                                    + net.jhjack.infinity.worldgen.random.LinePlaneGeometry
                                            .MAX_BLOCKS_PER_CHUNK + "/chunk"
                                    : ""),
                    "infinity info | generatorSpec seaLevel=" + generator.seaLevel()
                            + " biomeSize=" + generator.biomeSize()
                            + " riverSize=" + generator.riverSize()
                            + " ground=" + BlockMapper.display(generator.groundBlock())
                            + " liquid=" + BlockMapper.display(generator.liquidBlock())
                            + " (" + generator.liquidKind() + ")",
                    // M65: the effective block palettes and their pool sizes. A fresh install and a
                    // config that does not mention the keys are "all" (the full 26.3 pools);
                    // -Dinfinity.palette=116 / palette.safe=116 restores the bit-faithful 1.16 pools.
                    "infinity info | " + InfinityConfig.paletteSummary()
                            + " groundPool=" + GeneratorSpec.groundPool().size()
                            + " safePool=" + GeneratorSpec.safePool().size(),
                    // M65: the per-generated-biome structures, legacy 16-type replay + modern-only
                    // supplement. Pure selection (no registry), so it also reports a dimension whose
                    // level was never built. The wrapper ids are infinity:gen_<oldId>_<structurePath>.
                    "infinity info | structurePool=" + InfinityConfig.structurePool()
                            + " featurePool=" + InfinityConfig.featurePool()
                            + " noodleDimensions=" + InfinityConfig.noodleDimensions()
                            + " linePlaneDimensions=" + InfinityConfig.linePlaneDimensions()
                            + " randomDimensionOres=" + InfinityConfig.randomDimensionOres()
                            + " fossilFloating=" + InfinityConfig.fossilFloating()
                            + " fossilDiamonds=" + InfinityConfig.fossilDiamonds()
                            + " chorusOnEndStone=" + InfinityConfig.chorusOnEndStone()
                            + " (structurePool: all = unified 0-6, legacy = 20w14 0-4;"
                            + " featurePool: all = 20w14 + modern, legacy = 20w14 only)",
                    "infinity info | structures=" + structureSummary(spec, live),
                    "infinity info | fogColor=" + DimensionTypeFactory.fogColorHex(spec)
                            + " fogB=" + java.util.Arrays.toString(spec.fogB())
                            + " foggy=" + spec.foggy()
                            + " ultraWarm=" + spec.ultraWarm()
                            + " waterEvaporates=" + (live == null
                                    ? net.jhjack.infinity.worldgen.WaterPolicy.evaporates(spec, plan)
                                    : live.environmentAttributes().getDimensionValue(
                                            net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES)
                                            && !net.jhjack.infinity.server.WaterDiscovery.wet(live))
                            + " endSky=" + spec.endSky()
                            + " hasCeiling=" + spec.hasCeiling(),
                    "infinity info | respawnRules=" + DimensionTypeFactory.respawnRules(id)
                            // Runtime value read back from the live level's attribute system, so the
                            // faithful/opt-in rules above are proven on the actual DimensionType.
                            + (live == null ? ""
                                    : " runtime[bed="
                                            + describeBedRule(live.environmentAttributes()
                                                    .getDimensionValue(EnvironmentAttributes.BED_RULE))
                                            + " anchor=" + live.environmentAttributes()
                                                    .getDimensionValue(
                                                            EnvironmentAttributes.RESPAWN_ANCHOR_WORKS)
                                            + "]")
                            + " randomRespawn="
                            + net.jhjack.infinity.server.PlayerRespawnPoints.enabled()
                            + " worldgenSilent=" + InfinityConfig.worldgenSilentUpdates(),
                    // M34: the dimension-level audio attributes, read back from the registered
                    // DimensionType (or shown as the pure plan when the id was never registered).
                    "infinity info | soundscape="
                            + DimensionTypeFactory.soundscape(id),
                    // M34: the three deterministic mob-variant modes of the biome the source stands
                    // in (or a pointer to /infinity varianttest when the source is not there).
                    "infinity info | mobVariants=" + variantSummary(source, live, id),
                    "infinity info | biomes=" + spec.biomeCount()
                            + " extraBiomes=" + spec.extraBiomes()
                            + " biomeSettingsSeed=" + spec.biomeSettingsSeed()
                            + " customShade=" + (spec.customShade() != null)
                            + " tintVariants=" + (spec.tintVariants() != null)
                            + " ticksPerDay=" + spec.ticksPerDay()
                            + " fixedTime=" + spec.fixedTime()
                            + " fixedTimeValue=" + spec.fixedTimeValue()
                            + " timeRule=" + DimensionTime.describe(spec)
                            // M28: a noodle dimension bypasses TerrainTuning and every preset coin
                            // (void/flat/amplified), so report them as "not applicable" instead of
                            // the coincidental votes of the dimension's spec.
                            + " deepNoise=" + (noodle
                                    ? "bypassed(noodle)"
                                    : linePlane
                                            ? "bypassed(lineplane)"
                                            : net.jhjack.infinity.worldgen.random.TerrainTuning
                                                    .forId(id))
                            + " void=" + (!noodle && RandomWorldPlan.voidDimension(spec))
                            + " flat=" + (!noodle && !linePlane && RandomWorldPlan.flatDimension(spec))
                            + " amplified=" + (!noodle && !linePlane
                                    && RandomWorldPlan.amplifiedFor(spec))
                            + " singleBiome=" + RandomWorldPlan.singleBiome(spec)
                            + " attrProfile="
                            + net.jhjack.infinity.server.DimensionAttributes.hasProfile(id)
                            + " flight=" + net.jhjack.infinity.server.DimensionAttributes.grantsFlight(id),
                    // M36/M39: the 26.3-only biomes appended to this dimension's climate table. The M39
                    // plan is authoritative (a persisted dimension keeps the suffix it was generated
                    // with), so the line lists the plan's keys instead of re-deriving from the current
                    // config.
                    "infinity info | modernBiomes=["
                            + String.join(", ", plan.modernBiomes())
                            + "] count=" + plan.modernBiomes().size()
                            + " enabled=" + RandomWorldPlan.modernBiomesEnabled()
                            + " oldIdBase=" + RandomWorldPlan.MODERN_OLD_ID_BASE,
                    "infinity info | " + typeLine,
                    worldgenLine,
                    "infinity info | registry size=" + registry.size()
                            + " frozen=" + net.jhjack.infinity.registry.RegistryBridge.isFrozen(registry)
                            + " levels=" + countLevels(manager));

            for (String line : lines) {
                InfinityMod.LOGGER.info("[info] {}", line);
                success(source, line);
            }
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[info] FAILED for id {}", id, t);
            failure(source, "infinity info failed: " + t);
            return 0;
        }
    }

    /** Show the installed grid plan, including vanilla biomes. An unbuilt level has only a draw preview. */
    private static String structureSummary(DimensionSpec spec, @Nullable ServerLevel live) {
        try {
            if (live != null && live.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator noise
                    && noise.regionalLandmarks() != null) {
                var regional = noise.regionalLandmarks();
                var lines = new java.util.TreeMap<String, String>();
                for (var biome : noise.getBiomeSource().possibleBiomes()) {
                    if (biome.unwrapKey().isEmpty()) continue;
                    var key = biome.unwrapKey().get();
                    var entries = new java.util.ArrayList<String>();
                    for (var rule : regional.rules(biome)) {
                        String mode = switch (rule.mode()) {
                            case SURFACE -> "地面";
                            case UNDERGROUND -> "地下";
                            case FLOATING -> "浮空";
                        };
                        entries.add(rule.type() + "/" + mode + "/" + rule.chance() + "%/"
                                + rule.spacing() + "区块" + (rule.dense() ? "（密铺）" : ""));
                    }
                    if (RandomBiomeRegistry.isGeneratedKey(key)
                            && GeneratedStructureRegistry.structureIds(Integer.parseInt(key.identifier().getPath()), true)
                            .contains("infinity:ship")) entries.add("infinity:ship");
                    if (!entries.isEmpty()) lines.put(key.identifier().toString(), entries.toString());
                }
                return lines.isEmpty() ? "<none>" : lines.toString();
            }
            DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < plan.keys().size() && i < plan.oldIds().size(); i++) {
                ResourceKey<Biome> key = plan.keys().get(i);
                int oldId = plan.oldIds().get(i);
                if (oldId < 0 || !RandomBiomeRegistry.isGeneratedKey(key)) {
                    continue;
                }
                if (text.length() > 0) {
                    text.append("; ");
                }
                text.append(key.identifier().getPath()).append('=')
                        .append(GeneratedStructureRegistry.structureIds(oldId, InfinityConfig.structurePoolAll()));
            }
            return text.length() == 0 ? "<none>" : (live == null ? "preview " : "") + text;
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[info] could not summarize the structures: {}", t.toString());
            return "<error: " + t + ">";
        }
    }

    private static int countLevels(DimensionManager manager) {
        int count = 0;
        for (Object ignored : manager.server().getAllLevels()) {
            count++;
        }
        return count;
    }

    // ---------------------------------------------------------------------------------------
    // /infinity list
    // ---------------------------------------------------------------------------------------

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            DimensionManager manager = InfinityMod.requireManager();
            List<Integer> visited = manager.store().visited();
            int restoreLevels = net.jhjack.infinity.InfinityConfig.restoreLevels();
            List<Integer> recent = manager.store().recent(restoreLevels);
            if (visited.isEmpty()) {
                success(source, "infinity: no dimension has been visited yet ("
                        + manager.store().file() + ")");
                return 1;
            }
            success(source, "infinity: " + visited.size() + " visited id(s): "
                    + visited.stream().map(String::valueOf).reduce((a, b) -> a + ", " + b).orElse(""));
            // M2b: the ids a restart pre-builds, newest first (what a returning player gets).
            success(source, "infinity: recent " + restoreLevels + " (pre-built at start) -> "
                    + (recent.isEmpty() ? "<none>" : recent));
            InfinityMod.LOGGER.info("[list] visited={} recent({})={} file={}",
                    visited, restoreLevels, recent, manager.store().file());
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[list] FAILED", t);
            failure(source, "infinity list failed: " + t);
            return 0;
        }
    }

    // ---------------------------------------------------------------------------------------
    // /infinity sample
    // ---------------------------------------------------------------------------------------

    /**
     * Reads a generated column back and reports it, for the acceptance table.
     *
     * <p>This exists because vanilla has no "get block" command: the alternative is a binary search
     * of {@code execute if block <pos> <block>} per y level. Sampling through the level also proves
     * the blocks really are what was written to disk/in memory, instead of echoing the generator's
     * own maths.
     *
     * <p><b>M9:</b> this no longer requires an {@code InfinityChunkGenerator}. Every generator is
     * sampled through {@code level.getBlockState}; the expected ground/fluid/sea level are read from
     * the generator when it exposes them ({@code InfinityChunkGenerator} for the legacy path,
     * {@code RandomNoiseChunkGenerator} for the noise path) and from the dimension's
     * {@code GeneratorSpec} otherwise. That is what makes {@code /infinity sample} usable as proof
     * that a random dimension is no longer "one block everywhere": the report includes the distinct
     * block histogram of the column.
     */
    private static int sample(CommandContext<CommandSourceStack> ctx, int requestedX, int requestedZ) {
        CommandSourceStack source = ctx.getSource();
        String raw = StringArgumentType.getString(ctx, "target");
        try {
            int id = resolveTarget(raw, source);
            DimensionManager manager = InfinityMod.requireManager();
            ServerLevel level = manager.getOrCreate(id);

            // No explicit column: sample where /infinity goto would put the player, so the row of the
            // acceptance table describes the arrival column.
            BlockPos spawn = manager.spawnFor(id);
            int x = requestedX == Integer.MIN_VALUE && spawn != null ? spawn.getX() : requestedX;
            int z = requestedZ == Integer.MIN_VALUE && spawn != null ? spawn.getZ() : requestedZ;
            if (requestedX == Integer.MIN_VALUE && spawn == null) {
                x = 0;
                z = 0;
            }
            // Same guarantee as /infinity goto: the column we are about to read is loaded.
            level.setChunkForced(x >> 4, z >> 4, true);

            ChunkGenerator generator = level.getChunkSource().getGenerator();
            DimensionSpec spec = DimensionSpec.from(id);
            GeneratorSpec generatorSpec = GeneratorSpec.from(spec);

            BlockState expectedGround = expectedGround(generator);
            BlockState expectedFluid = expectedFluid(generator);
            String expectedGroundId = expectedGround == null ? "<unknown>" : blockId(expectedGround);
            String expectedFluidId = expectedFluid == null ? "<unknown>" : blockId(expectedFluid);
            String specGroundId = BlockMapper.resolvedId(generatorSpec.groundBlock());
            String specFluidId = BlockMapper.resolvedId(generatorSpec.liquidBlock());
            int seaLevel = generator.getSeaLevel();
            int specSeaLevel = generatorSpec.seaLevel();

            int minY = level.getMinY();
            int top = minY + level.getHeight() - 1;
            int topSolidY = Integer.MIN_VALUE;
            String topSolid = "-";
            int topGroundY = Integer.MIN_VALUE;
            int air = 0;
            int solid = 0;
            int liquids = 0;
            // M28: a noodle column crosses several hollow stone ribbons. Record the contiguous solid
            // y spans so the acceptance report can show "solid at several different y bands"
            // explicitly instead of only a total solid count.
            boolean noodle = generator instanceof RandomNoiseChunkGenerator noiseGenerator
                    && noiseGenerator.noodle();
            java.util.List<int[]> bands = new java.util.ArrayList<>();
            int bandStart = Integer.MIN_VALUE;
            int lastSolidY = Integer.MIN_VALUE;
            java.util.Map<String, Integer> histogram = new java.util.LinkedHashMap<>();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int y = minY; y <= top; y++) {
                BlockState state = level.getBlockState(cursor.set(x, y, z));
                if (state.isAir()) {
                    air++;
                    continue;
                }
                String key = blockId(state);
                histogram.merge(key, 1, Integer::sum);
                if (state.isSolid()) {
                    solid++;
                    if (bandStart == Integer.MIN_VALUE) {
                        bandStart = y;
                    } else if (y != lastSolidY + 1) {
                        bands.add(new int[] {bandStart, lastSolidY});
                        bandStart = y;
                    }
                    lastSolidY = y;
                    topSolidY = y;
                    topSolid = key;
                    if (key.equals(expectedGroundId)) {
                        topGroundY = y;
                    }
                }
                if (!state.getFluidState().isEmpty()) {
                    liquids++;
                }
            }
            if (bandStart != Integer.MIN_VALUE) {
                bands.add(new int[] {bandStart, lastSolidY});
            }

            int worldSurface = safeHeight(level, Heightmap.Types.WORLD_SURFACE, x, z);
            int baseHeight = safeBaseHeight(generator, level);
            int probeY = topSolidY == Integer.MIN_VALUE ? Math.max(minY, seaLevel) : topSolidY;
            String probeBlock = blockId(level.getBlockState(cursor.set(x, probeY, z)));
            String biome = level.getBiome(cursor.set(x, probeY, z)).unwrapKey()
                    .map(key -> key.identifier().toString())
                    .orElse("?");

            boolean groundPresent = expectedGround != null && histogram.containsKey(expectedGroundId);
            boolean topIsGround = topSolid.equals(expectedGroundId);
            boolean multiBlock = histogram.size() >= 3;
            boolean fluidInColumn = expectedFluid != null && histogram.containsKey(expectedFluidId);
            boolean seaLevelMatches = spec.generatorType() != DimensionSpec.GENERATOR_SURFACE
                    || seaLevel == specSeaLevel;
            boolean groundMatchesSpec = expectedGround == null || expectedGroundId.equals(specGroundId);
            boolean fluidMatchesSpec = expectedFluid == null || expectedFluidId.equals(specFluidId);

            List<String> lines = new ArrayList<>(List.of(
                    "sample | id=" + id + " dim=" + level.dimension().identifier()
                            + " generator=" + describeGenerator(generator)
                            + " noodle=" + noodle
                            + " seaLevel=" + seaLevel + " biome=" + biome,
                    "sample | spec ground=" + specGroundId + " (expected " + expectedGroundId
                            + ") fluid=" + specFluidId + " (expected " + expectedFluidId + ")"
                            + " seaLevelSpec=" + specSeaLevel + " type=" + spec.generatorTypeName()
                            + " groundMatchesSpec=" + groundMatchesSpec
                            + " fluidMatchesSpec=" + fluidMatchesSpec
                            + " seaLevelMatches=" + seaLevelMatches,
                    "sample | column=(" + x + "," + z + ") minY=" + minY + " maxY=" + top
                            + " topSolidY=" + (topSolidY == Integer.MIN_VALUE ? "none" : topSolidY)
                            + " topBlock=" + topSolid
                            + " worldSurfaceHeight=" + worldSurface
                            + " baseHeight=" + baseHeight
                            + " solid=" + solid + " air=" + air + " liquids=" + liquids
                            + " distinctBlocks=" + histogram.size(),
                    "sample | blocks=" + describeHistogram(histogram, 10),
                    "sample | probe=(" + x + "," + probeY + "," + z + ") block=" + probeBlock
                            + " spawn=" + (spawn == null ? "<none>"
                                    : spawn.getX() + "," + spawn.getY() + "," + spawn.getZ()),
                    "sample | checks groundInColumn=" + groundPresent + " topIsGround=" + topIsGround
                            + " fluidInColumn=" + fluidInColumn + " multiBlock=" + multiBlock
                            + " solidAndAir=" + (solid > 0 && air > 0)
                            + " spawnAboveSea=" + (spawn != null && spawn.getY() > seaLevel)));
            if (noodle) {
                lines.add("sample | noodlebands=" + bands.size() + " " + describeBands(bands, 8)
                        + " (contiguous solid y spans in the column)");
            }

            for (String line : lines) {
                InfinityMod.LOGGER.info("[{}] {}", "sample", line);
                source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.AQUA), false);
            }
            return 1;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[sample] FAILED for '{}' at requested ({}, {})",
                    raw, requestedX, requestedZ, t);
            failure(source, "infinity sample failed: " + t);
            return 0;
        }
    }

    /** {@code NoiseBasedChunkGenerator SURFACE preset=overworld seed=閳ヮ洠 for the sample header. */
    private static String describeGenerator(ChunkGenerator generator) {
        if (generator instanceof RandomNoiseChunkGenerator noise) {
            return "NoiseBasedChunkGenerator " + noise.typeName()
                    + " preset=" + noise.presetName()
                    + " seed=" + noise.seed();
        }
        if (generator instanceof InfinityChunkGenerator infinity) {
            return infinity.typeName() + " (legacy InfinityChunkGenerator) seed=" + infinity.seed();
        }
        InfinityChunkGenerator terrain = terrainOf(generator);
        if (terrain != null) {
            return terrain.typeName() + " (" + generator.getClass().getSimpleName() + ") seed="
                    + terrain.seed();
        }
        return generator.getClass().getSimpleName();
    }

    /** The expected default block of a generator, or {@code null} when it is not ours. */
    private static BlockState expectedGround(ChunkGenerator generator) {
        if (generator instanceof RandomNoiseChunkGenerator noise) {
            return noise.settings().defaultBlock();
        }
        InfinityChunkGenerator terrain = terrainOf(generator);
        return terrain == null ? null : terrain.ground();
    }

    /** The expected default fluid of a generator, or {@code null} when it is not ours. */
    private static BlockState expectedFluid(ChunkGenerator generator) {
        if (generator instanceof RandomNoiseChunkGenerator noise) {
            return noise.settings().defaultFluid();
        }
        InfinityChunkGenerator terrain = terrainOf(generator);
        return terrain == null ? null : terrain.liquid();
    }

    /** {@code stone:812, water:120, 閳ヮ洠, the biggest {@code limit} entries first. */
    private static String describeHistogram(java.util.Map<String, Integer> histogram, int limit) {
        if (histogram.isEmpty()) {
            return "<empty>";
        }
        List<java.util.Map.Entry<String, Integer>> entries = new java.util.ArrayList<>(histogram.entrySet());
        entries.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<String> parts = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, Integer> entry : entries) {
            if (parts.size() >= limit) {
                parts.add("閳?+" + (entries.size() - limit) + " more");
                break;
            }
            parts.add(entry.getKey() + ":" + entry.getValue());
        }
        return String.join(", ", parts);
    }

    /** {@code getBaseHeight}, guarded: a foreign generator may not support it. */
    private static int safeBaseHeight(ChunkGenerator generator, ServerLevel level) {
        try {
            return generator.getBaseHeight(0, 0, Heightmap.Types.WORLD_SURFACE, level,
                    level.getChunkSource().randomState());
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
    }

    /**
     * {@code [a..b, c..d, …]} of the contiguous solid y spans of a sampled column.
     *
     * <p>M28's {@code /infinity sample} prints this for a noodle dimension: the whole point of the
     * noodle world is that solid stone appears in <b>several disjoint y bands</b> of one column
     * (hollow ribbons), which a single {@code solid=N} total cannot prove.
     */
    private static String describeBands(java.util.List<int[]> bands, int limit) {
        if (bands.isEmpty()) {
            return "<none>";
        }
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < bands.size() && i < limit; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(bands.get(i)[0]).append("..").append(bands.get(i)[1]);
        }
        if (bands.size() > limit) {
            builder.append(", +").append(bands.size() - limit).append(" more");
        }
        return builder.append(']').toString();
    }

    /** Unwraps a G-series generator that delegates to {@link InfinityChunkGenerator}. */
    private static InfinityChunkGenerator terrainOf(ChunkGenerator generator) {
        if (generator instanceof InfinityChunkGenerator infinity) {
            return infinity;
        }
        if (generator instanceof TerrainProvider provider) {
            return provider.terrainGenerator();
        }
        return null;
    }

    private static String blockId(BlockState state) {
        Identifier key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key == null ? state.toString() : key.toString();
    }

    /**
     * The {@code mobVariants=} half of {@code /infinity info} (M34/M35): the whole data-driven variant
     * table summarised for the biome the command source is standing in — how many of the
     * {@code data/infinity/mob_variants.json} groups are BASE / ALWAYS / MIXED in this biome, the
     * biome's climate bucket and a sample of the values that would be applied. When the source is not
     * inside that dimension there is no biome to describe, so the line only reports the switch, the
     * table size and points at {@code /infinity varianttest}.
     */
    private static String variantSummary(CommandSourceStack source, @Nullable ServerLevel live, int id) {
        String tableText = "randomMobVariants=" + InfinityConfig.randomMobVariants()
                + " table=" + RandomMobVariants.table().size() + " groups";
        if (live == null) {
            return tableText + " (biome-dependent; /infinity varianttest <id> <entity> prints the "
                    + "applied values)";
        }
        if (source.getEntity() instanceof ServerPlayer player && player.level() == live) {
            int oldBiomeId = RandomMobVariants.biomeOldId(live, player.blockPosition());
            if (oldBiomeId != RandomBiomeRegistry.UNKNOWN_OLD_ID) {
                return tableText + " here(_generated:" + oldBiomeId + ") "
                        + RandomMobVariants.describe(id, oldBiomeId);
            }
        }
        return tableText + " (biome-dependent; stand in the dimension or run "
                + "/infinity varianttest <id> <entity>)";
    }

    // ---------------------------------------------------------------------------------------
    // /infinity varianttest (M34 debug helper)
    // ---------------------------------------------------------------------------------------

    /**
     * {@code /infinity varianttest <dimensionId> <entity>}: summon one variant-capable mob in a
     * random dimension, run the SAME {@link RandomMobVariants#apply} chain the natural-spawn mixin
     * uses, and print the resolved group table + the applied-state readback of every group.
     *
     * <p><b>Debug command</b> (documented in {@code docs/research/63-mob-variants-full.md}).
     * Verifying the natural spawn path by waiting is slow, while the decision is a pure function of
     * {@code (dimension id, biome oldId, group id)} and the value selection is deterministic too, so
     * the interesting part can be exercised on demand. The entity is spawned with
     * {@code EntitySpawnReason.COMMAND}, which deliberately does <b>not</b> go through the
     * {@code NaturalSpawner} mixin; the command calls the same {@code apply} entry point, so the two
     * cannot drift. A group whose {@code entity_replace} fires adds the replacement instead (the
     * original is discarded, exactly as in the mixin), so the printed {@code type=} is the real
     * spawned type.
     *
     * <p>The readback part is what makes the command evidence: {@code state{...}} comes from the
     * entity itself — the datapack registry id written into {@code DATA_VARIANT_ID}, {@code isBaby},
     * the boolean flag, or the group's {@code readback} getters ({@code getVariant} /
     * {@code getMarkings} / {@code getSize} / {@code isTrap} / ...).
     *
     * @return the command result (1 when at least one group was applied, 0 otherwise)
     */
    private static int variantTest(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        int id = IntegerArgumentType.getInteger(ctx, "dimension");
        Identifier entityId = net.minecraft.commands.arguments.IdentifierArgument.getId(ctx, "entity");
        try {
            if (!InfinityConfig.randomMobVariants()) {
                failure(source, "infinity varianttest: randomMobVariants=false "
                        + "(-Dinfinity.randomMobVariants=true re-enables it)");
                return 0;
            }
            EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.getValue(entityId);
            if (entityType == null) {
                failure(source, "infinity varianttest: unknown entity " + entityId);
                return 0;
            }
            List<RandomMobVariants.Group> groups = RandomMobVariants.groupsFor(entityType);
            if (groups.isEmpty()) {
                failure(source, "infinity varianttest: " + entityId + " has no variant group "
                        + "(table: " + RandomMobVariants.table().size() + " groups from "
                        + RandomMobVariants.RESOURCE + "; e.g. minecraft:zombie, minecraft:pig, "
                        + "minecraft:horse, minecraft:axolotl)");
                return 0;
            }
            DimensionManager manager = InfinityMod.requireManager();
            ServerLevel level = manager.getOrCreate(id);
            level.setChunkForced(0, 0, true);
            BlockPos pos = variantTestPosition(source, manager, level, id);
            Entity entity = entityType.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if (!(entity instanceof net.minecraft.world.entity.Mob mob)) {
                failure(source, "infinity varianttest: " + entityId + " did not create a Mob");
                return 0;
            }
            mob.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0F, 0.0F);
            int oldBiomeId = RandomMobVariants.biomeOldId(level, mob.blockPosition());
            RandomMobVariants.Outcome outcome = oldBiomeId == RandomBiomeRegistry.UNKNOWN_OLD_ID
                    ? new RandomMobVariants.Outcome(mob, List.of())
                    : RandomMobVariants.apply(mob, id, oldBiomeId);
            Entity spawned = outcome.entity() == null ? mob : outcome.entity();
            boolean added = level.addFreshEntity(spawned);
            String applied = appliedActions(outcome);
            int skipped = outcome.actions().size() - countApplied(outcome);
            String message = "infinity varianttest: dim=" + DimensionManager.dimensionName(id)
                    + " entity=" + entityId
                    + " type=" + entityName(spawned)
                    + " uuid=" + spawned.getUUID()
                    + " pos=" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                    + " biomeOldId=" + (oldBiomeId == RandomBiomeRegistry.UNKNOWN_OLD_ID
                            ? "<unknown>" : "_generated:" + oldBiomeId)
                    + " summary[" + (oldBiomeId == RandomBiomeRegistry.UNKNOWN_OLD_ID
                            ? RandomMobVariants.formula() : RandomMobVariants.describe(id, oldBiomeId))
                    + "] applied[" + applied + "]"
                    + " baseGroups=" + skipped
                    + " added=" + added;
            InfinityMod.LOGGER.info("[varianttest] {}", message);
            for (RandomMobVariants.Action action : outcome.actions()) {
                InfinityMod.LOGGER.info("[varianttest] group={} mode={} value={} applied={} state={}",
                        action.group().id(), action.mode(), action.value().id(), action.applied(),
                        action.state());
            }
            success(source, message);
            return countApplied(outcome) > 0 ? 1 : 0;
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[varianttest] FAILED for id {} entity {}", id, entityId, t);
            failure(source, "infinity varianttest failed: " + t);
            return 0;
        }
    }

    /** {@code group=MODE>value state{...}} for every applied group, or {@code <none>}. */
    private static String appliedActions(RandomMobVariants.Outcome outcome) {
        StringBuilder builder = new StringBuilder();
        for (RandomMobVariants.Action action : outcome.actions()) {
            if (!action.applied()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(action.group().id()).append('=')
                    .append(action.mode()).append('>')
                    .append(action.value().id())
                    .append(" state{").append(action.state()).append('}');
        }
        return builder.length() == 0 ? "<none>" : builder.toString();
    }

    private static int countApplied(RandomMobVariants.Outcome outcome) {
        int applied = 0;
        for (RandomMobVariants.Action action : outcome.actions()) {
            if (action.applied()) {
                applied++;
            }
        }
        return applied;
    }

    private static String entityName(Entity entity) {
        Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return key == null ? entity.getType().toString() : key.toString();
    }

    /**
     * Where {@code varianttest} puts its mob: where the command source stands if it is already in
     * that dimension (so a player can watch it), else the dimension's cached arrival point, else the
     * heightmap at (0,0).
     */
    private static BlockPos variantTestPosition(CommandSourceStack source, DimensionManager manager,
                                                ServerLevel level, int id) {
        if (source.getEntity() instanceof ServerPlayer player && player.level() == level) {
            return player.blockPosition();
        }
        BlockPos spawn = manager.spawnFor(id);
        if (spawn != null) {
            return spawn;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
        return new BlockPos(0, y > level.getMinY() ? y : level.getMinY() + 1, 0);
    }

    /**
     * {@code /infinity fluidstats}: pending fluid ticks, item/entity totals and a type histogram.
     *
     * <p>This is the measuring stick of the M27 fluid redesign. A random dimension whose generation
     * placed water but never ticked it reports {@code fluidTicks=0 items=0}; a generation-time flood
     * reports thousands of item entities and a large pending fluid-tick count. Natural cave springs
     * legitimately leave a handful of pending ticks. It also doubles as the entity counter of the
     * spawn survey: run it inside {@code execute in infinity:dim_N run infinity fluidstats} after a
     * fake player has lived there for a while.
     */
    private static int fluidStats(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        Map<String, Integer> byType = new HashMap<>();
        int items = 0;
        int entities = 0;
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            entities++;
            if (entity instanceof ItemEntity) {
                items++;
            }
            Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            byType.merge(key == null ? "?" : key.toString(), 1, Integer::sum);
        }
        List<Map.Entry<String, Integer>> top = new ArrayList<>(byType.entrySet());
        top.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        StringBuilder histogram = new StringBuilder();
        for (int i = 0; i < top.size() && i < 20; i++) {
            if (i > 0) {
                histogram.append(',');
            }
            histogram.append(top.get(i).getKey()).append('=').append(top.get(i).getValue());
        }
        String line = "fluidstats | dim=" + level.dimension().identifier()
                + " fluidTicks=" + level.getFluidTicks().count()
                + " blockTicks=" + level.getBlockTicks().count()
                + " loadedChunks=" + level.getChunkSource().getLoadedChunksCount()
                + " mspt=" + String.format(java.util.Locale.ROOT, "%.2f",
                        source.getServer().getAverageTickTimeNanos() / 1_000_000.0)
                + " entities=" + entities
                + " items=" + items
                + " byType=[" + histogram + "]";
        InfinityMod.LOGGER.info("[fluidstats] {}", line);
        success(source, line);
        return 1;
    }

    private static int safeHeight(ServerLevel level, Heightmap.Types type, int x, int z) {
        try {
            return level.getHeight(type, x, z);
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
    }

    // ---------------------------------------------------------------------------------------
    // M41-A spawn census (debug)
    // ---------------------------------------------------------------------------------------

    /** {@code /infinity spawncensus status}：一行摘要（enabled / dims / entries / total / top）。 */
    private static int spawnCensusStatus(CommandContext<CommandSourceStack> ctx) {
        String line = SpawnCensus.status();
        InfinityMod.LOGGER.info("[spawncensus] {}", line);
        success(ctx.getSource(), line);
        return 1;
    }

    /** {@code /infinity spawncensus dump}：写 JSON 并回显路径/维度数/条目数。 */
    private static int spawnCensusDump(CommandContext<CommandSourceStack> ctx) {
        String line = SpawnCensus.dump(ctx.getSource().getServer());
        InfinityMod.LOGGER.info("[spawncensus] {}", line);
        if (line.contains("FAILED")) {
            failure(ctx.getSource(), line);
            return 0;
        }
        success(ctx.getSource(), line);
        return 1;
    }

    /** {@code /infinity spawncensus reset}：清零累计计数。 */
    private static int spawnCensusReset(CommandContext<CommandSourceStack> ctx) {
        String line = SpawnCensus.reset();
        InfinityMod.LOGGER.info("[spawncensus] {}", line);
        success(ctx.getSource(), line);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /**
     * A target is either a plain dimension id ({@code /infinity goto 7}) or arbitrary text, which is
     * hashed exactly like a book page would be ({@code /infinity goto the hollow mountain}).
     */
    private static int resolveTarget(String raw, CommandSourceStack source) throws CommandSyntaxException {
        String trimmed = raw == null ? "" : raw.strip();
        if (trimmed.isEmpty()) {
            throw ERROR_NO_TARGET.create();
        }
        try {
            int id = Integer.parseInt(trimmed);
            return id;
        } catch (NumberFormatException ignored) {
            // Not a number: fall through to the hash, like the original book portal does.
        }
        int id = DimHash.hash(trimmed);
        success(source, "infinity: text \"" + trimmed + "\" -> id " + id);
        InfinityMod.LOGGER.info("[resolve] text '{}' -> id {}", trimmed, id);
        return id;
    }

    private static String format(Vec3 position) {
        return String.format(java.util.Locale.ROOT, "%.1f, %.1f, %.1f",
                position.x, position.y, position.z);
    }

    private static void success(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message).withStyle(ChatFormatting.GREEN), false);
    }

    private static void failure(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message).withStyle(ChatFormatting.RED));
    }
}
