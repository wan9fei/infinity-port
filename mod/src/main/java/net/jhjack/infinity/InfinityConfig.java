package net.jhjack.infinity;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.shape.ShapeCost;

/**
 * The tiny configuration surface of the mod (M2b, extended by M5a/M5b).
 *
 * <p>Resolution order for every boolean is:
 *
 * <ol>
 *   <li>{@code -Dinfinity.<name>=<bool>} (system property; handy for tests and one-off runs),</li>
 *   <li>{@code <game-dir>/config/infinity.properties} key {@code <name>},</li>
 *   <li>the documented default.</li>
 * </ol>
 *
 * <p>Values are memoised: the render hooks consult them once at startup (and once per dimension
 * change through the client-side spec cache), not per frame, and re-reading a properties file from
 * the render thread would be wasteful. A malformed value is ignored with a warning and the next
 * source (ultimately the default) is used, so a typo never disables a feature silently.
 *
 * <p>{@code restoreLevels} is the M2b setting (how many recently visited dimensions are pre-built
 * at {@code SERVER_STARTED}); the rest are the M5a/M5b render hooks plus the performance knobs
 * ({@code endGatewayBeam}, {@code performanceGuard}, {@code performanceGuardMspt},
 * {@code performanceGuardTicks}).
 *
 * <h2>Shape cost caps and performance diagnostics</h2>
 *
 * <p>{@code shapeMaxBlocks} (4096), {@code shapeMaxCount} (6), {@code slowChunkLogMs} (250) and
 * {@code featureEstimateLog} (true) bound the cost of a random dimension's decorative features; see
 * {@code ShapeCost} for the numbers behind the default. {@code 0} in either shape cap disables that
 * cap and restores 20w14's unlimited cost.
 *
 * <p>The verbose switch is <b>not</b> a file key in normal use: it is the system property
 * <b>{@code -Dinfinity.debug.perf=true}</b>, meant to be appended to the JVM arguments of the
 * startup script when a run has to produce diagnostics. It logs chunk decoration timings, build stage
 * boundaries and the top-cost features of every dimension even when they are below their thresholds.
 */
public final class InfinityConfig {

    /** Property/config key; the full system property is {@code -Dinfinity.restoreLevels=N}. */
    public static final String RESTORE_LEVELS_KEY = "restoreLevels";

    /** Full system property name. */
    public static final String RESTORE_LEVELS_PROPERTY = "infinity." + RESTORE_LEVELS_KEY;

    /** How many recent levels are pre-built when nothing is configured. */
    public static final int DEFAULT_RESTORE_LEVELS = 8;

    /** Upper bound, so a typo cannot make the server build thousands of levels at boot. */
    public static final int MAX_RESTORE_LEVELS = 256;

    /** Config key / system property suffix for the 20w14 sun & moon rendering (M5a). */
    public static final String RENDER_SUN_MOON_KEY = "renderSunMoon";

    /** Full system property name: {@code -Dinfinity.render.sunMoon=false} disables the M5a sky hook. */
    public static final String RENDER_SUN_MOON_PROPERTY = "infinity.render.sunMoon";

    /** Config key / system property suffix for the brightness-dependent fog colour (M5b). */
    public static final String RENDER_FOG_KEY = "renderFog";

    /** Full system property name: {@code -Dinfinity.render.fog=false} disables the M5b fog hook. */
    public static final String RENDER_FOG_PROPERTY = "infinity.render.fog";

    /** Config key / system property suffix for the per-face block shade (M5b). */
    public static final String RENDER_SHADE_KEY = "renderShade";

    /** Full system property name: {@code -Dinfinity.render.shade=false} disables the M5b shade hook. */
    public static final String RENDER_SHADE_PROPERTY = "infinity.render.shade";

    /** Config key / system property suffix for the 16x16 lightmap noise (M5b). */
    public static final String RENDER_LIGHTMAP_KEY = "renderLightmap";

    /** Full system property name: {@code -Dinfinity.render.lightmap=false} disables the noise hook. */
    public static final String RENDER_LIGHTMAP_PROPERTY = "infinity.render.lightmap";

    /** Config key / system property suffix for the extra block/entity tint (M5c). */
    public static final String RENDER_TINT_KEY = "renderTint";

    /** Full system property name: {@code -Dinfinity.render.tint=false} disables the tint hook. */
    public static final String RENDER_TINT_PROPERTY = "infinity.render.tint";

    /**
     * Config key / system property suffix for the Book Box's "every column gives a book" mode.
     *
     * <p>20w14's {@code BookBoxBlock} only produces a book for {@code 0 < j < 15}, i.e. the two
     * outermost columns of every chunk are dead. That is original behaviour, but it surprises players
     * who place a box on a chunk edge; the port therefore defaults to lenient and keeps
     * {@code -Dinfinity.bookBox.strict=true} for bit-faithful behaviour.
     */
    public static final String BOOK_BOX_STRICT_KEY = "bookBoxStrict";

    /** Full system property name: {@code -Dinfinity.bookBox.strict=true} restores the dead columns. */
    public static final String BOOK_BOX_STRICT_PROPERTY = "infinity.bookBox.strict";

    /**
     * Config key / system property suffix for the end gateway beam.
     *
     * <p><b>Default {@code false}.</b> A 20w14 random dimension can contain many end gateways (the
     * palette draws {@code EndGatewayFeature}), and each one renders a full-screen-ish purple beam
     * every frame. 26.3 draws that beam with a {@code RenderType.endPortal} pass per gateway, which is
     * the single most expensive block entity renderer in the mod's dimensions. The user asked for the
     * beam to be off by default and switchable through {@code -Dinfinity.render.endGatewayBeam=true}.
     * The gateway block itself keeps working; only the beam is skipped.
     */
    public static final String END_GATEWAY_BEAM_KEY = "endGatewayBeam";

    /** Full system property name: {@code -Dinfinity.render.endGatewayBeam=true} draws the beams. */
    public static final String END_GATEWAY_BEAM_PROPERTY = "infinity.render.endGatewayBeam";

    /**
     * Config key / system property suffix for silent world-generation writes.
     *
     * <p><b>Default {@code true}.</b> Inside a random {@code infinity:dim_<id>} dimension a block
     * that world generation places is data, not a gameplay event: the write must not run
     * {@code onPlace}, must not notify neighbours and must not trigger block-entity removal side
     * effects. 26.3 normally writes generation output into a {@code ProtoChunk}, where none of those
     * happen, but a feature is allowed to spill into a neighbouring chunk, and when that neighbour is
     * already live the ordinary {@code LevelChunk} side effects ran. That turned a spill into a fluid
     * tick (a flood that washed flower pots and dropped thousands of items) or into a failed-support
     * pop (bamboo/cacti raining items). {@code WorldGenRegionMixin} strips exactly those side effects
     * for random dimensions, so generated water/lava stays where the palette put it and nothing pops
     * or drops while nobody is playing there - while a player-caused neighbour update or a cave
     * spring's explicit tick still flows and drops exactly like vanilla.
     *
     * <p>{@code false} restores 26.3's raw behaviour (generation writes into live chunks run gameplay
     * side effects). It exists for A/B testing the item flood and is not a player-facing setting.
     */
    public static final String WORLDGEN_SILENT_KEY = "worldgenSilentUpdates";

    /** Full system property name: {@code -Dinfinity.worldgenSilentUpdates=false}. */
    public static final String WORLDGEN_SILENT_PROPERTY = "infinity." + WORLDGEN_SILENT_KEY;

    /**
     * Config key / system property suffix for filtered generation-time fluid ticks.
     *
     * <p><b>Default {@code true}.</b> The second half of the same policy. Silencing writes is not
     * enough on its own: vanilla features explicitly schedule fluid ticks from world generation, and
     * a random dimension's terrain turns those into floods. The two important ones are
     * {@code SpringFeature} (the cave spring: it calls
     * {@code level.scheduleTick(origin, fluid, 0)} right after placing the source) and
     * {@code GeodeFeature} (it schedules every fluid adjacent to a geode crack). Lush dimensions also
     * merge the vanilla {@code spring_water}/{@code spring_lava} placed features, so a single lush
     * dimension can schedule dozens of springs per chunk area.
     *
     * <p>{@code GenerationFluidFilter} sees every fluid tick scheduled through a random dimension's
     * {@code WorldGenRegion} and keeps only the ones the user asked to preserve: a <b>single</b>
     * source of that fluid that is enclosed in rock (solid below, solid above, no same-fluid
     * horizontal neighbour) - the classic cave spring/waterfall. Everything else (surface springs,
     * water/lava that is part of an ocean/lake/aquifer/shape, geode-adjacent water, structure lava)
     * is not scheduled by generation, exactly like the same block in a proto chunk. A player-caused
     * neighbour update later schedules a normal tick on the live level and the fluid then flows
     * exactly like vanilla.
     *
     * <p>{@code false} restores the raw generation-time scheduling (the pre-M27 flood). It exists for
     * the A/B measurement and is not a player-facing setting.
     */
    public static final String WORLDGEN_SILENT_FLUIDS_KEY = "worldgenSilentFluidTicks";

    /** Full system property name: {@code -Dinfinity.worldgenSilentFluidTicks=false}. */
    public static final String WORLDGEN_SILENT_FLUIDS_PROPERTY =
            "infinity." + WORLDGEN_SILENT_FLUIDS_KEY;

    /**
     * Config key / system property suffix for the unobserved-drop gate.
     *
     * <p><b>Default {@code true}.</b> Random dimensions decorate their caves as densely as their
     * surface, so even the preserved cave springs can wash dozens of flower pots. A block destroyed
     * by water, by a failed support check or by a self-destructing block tick still disappears, but
     * if no player of that dimension is within {@value net.jhjack.infinity.server.UnobservedDrops#DISTANCE}
     * blocks the item entities are skipped. Every item that a player could see or pick up is spawned
     * exactly as vanilla; only the unobservable ones (which would despawn before anyone arrives) are
     * dropped from the entity list. Player mining never goes through those call sites, so a player's
     * own blocks always drop.
     *
     * <p>{@code false} restores the raw drop behaviour (and the unobserved item flood) for A/B
     * measurements.
     */
    public static final String UNOBSERVED_DROPS_KEY = "unobservedDrops";

    /** Full system property name: {@code -Dinfinity.unobservedDrops=false}. */
    public static final String UNOBSERVED_DROPS_PROPERTY = "infinity." + UNOBSERVED_DROPS_KEY;

    /** Config key / system property suffix for the server-side performance guard. */
    public static final String PERFORMANCE_GUARD_KEY = "performanceGuard";

    /** Full system property name: {@code -Dinfinity.performanceGuard=false} disables the guard. */
    public static final String PERFORMANCE_GUARD_PROPERTY = "infinity.performanceGuard";

    /** Config key / system property suffix for the guard's MSPT threshold (double, milliseconds). */
    public static final String PERFORMANCE_GUARD_MSPT_KEY = "performanceGuardMspt";

    /** Full system property name: {@code -Dinfinity.performanceGuardMspt=50} (milliseconds per tick). */
    public static final String PERFORMANCE_GUARD_MSPT_PROPERTY = "infinity.performanceGuardMspt";

    /** Config key / system property suffix for the guard's sustained period (ticks). */
    public static final String PERFORMANCE_GUARD_TICKS_KEY = "performanceGuardTicks";

    /** Full system property name: {@code -Dinfinity.performanceGuardTicks=100}. */
    public static final String PERFORMANCE_GUARD_TICKS_PROPERTY = "infinity.performanceGuardTicks";

    /** Average MSPT that counts as "the server is lagging" when nothing is configured. */
    public static final double DEFAULT_PERFORMANCE_GUARD_MSPT = 50.0;

    /** Lower bound of the MSPT threshold; a typo like {@code 0} must not quarantine everything. */
    public static final double MIN_PERFORMANCE_GUARD_MSPT = 1.0;

    /** Upper bound of the MSPT threshold (10 s per tick); anything above that is already a dead server. */
    public static final double MAX_PERFORMANCE_GUARD_MSPT = 10_000.0;

    /** How many consecutive laggy ticks trigger the guard when nothing is configured. */
    public static final int DEFAULT_PERFORMANCE_GUARD_TICKS = 100;

    /** Upper bound of the sustained period (one minute at 20 TPS). */
    public static final int MAX_PERFORMANCE_GUARD_TICKS = 1_200;

    // ---------------------------------------------------------------------------------------
    // Performance instrumentation / shape cost caps
    // ---------------------------------------------------------------------------------------

    /**
     * Config key / system property suffix for the per-placement shape block cap.
     *
     * <p>20w14's shape feature fills a solid of radius up to 15: 14k blocks for a sphere, 24k for a
     * cube, and the decorator can ask for it 10–49 times per chunk. 26.3 updates the light engine on
     * every one of those writes, which is what turned a single chunk into seconds of work. The cap
     * stops writing after this many blocks and logs one WARN per dimension.
     */
    public static final String SHAPE_MAX_BLOCKS_KEY = "shapeMaxBlocks";

    /** Full system property name: {@code -Dinfinity.shapeMaxBlocks=4096}. */
    public static final String SHAPE_MAX_BLOCKS_PROPERTY = "infinity." + SHAPE_MAX_BLOCKS_KEY;

    /** Block writes allowed per shape placement when nothing is configured. */
    public static final int DEFAULT_SHAPE_MAX_BLOCKS = ShapeCost.DEFAULT_MAX_BLOCKS;

    /** Upper bound of the block cap, so a typo cannot ask for billions of writes. */
    public static final int MAX_SHAPE_MAX_BLOCKS = 1_000_000;

    /**
     * Config key / system property suffix for the per-chunk shape placement cap.
     *
     * <p>The decorator of a shape draw is drawn independently of the feature
     * ({@code 1/75 × dungeons 10–49}), which is where the "a shape every few blocks" worlds came from.
     * The cap clamps that {@code CountPlacement} for shape features only.
     */
    public static final String SHAPE_MAX_COUNT_KEY = "shapeMaxCount";

    /** Full system property name: {@code -Dinfinity.shapeMaxCount=6}. */
    public static final String SHAPE_MAX_COUNT_PROPERTY = "infinity." + SHAPE_MAX_COUNT_KEY;

    /** Shape placements allowed per chunk when nothing is configured. */
    public static final int DEFAULT_SHAPE_MAX_COUNT = ShapeCost.DEFAULT_MAX_COUNT;

    /**
     * Config key of the per-tick falling-block start budget (M36.7).
     *
     * <p>A random dimension can draw a gravity block ({@code sand}, {@code gravel}, ...) as its
     * ground, and a whole world of it starts tens of thousands of {@code FallingBlockEntity}s at
     * once when a player arrives (measured: 28,559 entities in {@code dim_905125888}, which tripped
     * the 60 s watchdog and killed the server). Past this many starts per chunk tick the block is
     * left in place instead, so the sand stays where it is and no entity is created.
     *
     * <p>{@code 0} disables the budget (20w14 has no such limit).
     */
    public static final String FALLING_BLOCK_MAX_PER_TICK_KEY = "fallingBlockMaxPerTick";

    /** Full system property name: {@code -Dinfinity.fallingBlockMaxPerTick=256}. */
    public static final String FALLING_BLOCK_MAX_PER_TICK_PROPERTY =
            "infinity." + FALLING_BLOCK_MAX_PER_TICK_KEY;

    /** Falling-block starts allowed per dimension per tick when nothing is configured. */
    public static final int DEFAULT_FALLING_BLOCK_MAX_PER_TICK = 256;

    /** Upper bound of the budget, so a typo cannot ask for millions. */
    public static final int MAX_FALLING_BLOCK_MAX_PER_TICK = 100_000;

    /**
     * Config key of the M36.8 gravity-block freeze (the root fix for the M36.7 avalanche).
     *
     * <p><b>Default {@code true}.</b> A random dimension can draw sand / gravel / concrete powder as
     * its ground and filler ({@code palette=all}), and 26.3 never gives a block written by world
     * generation a physics tick: {@code ProtoChunk#setBlockState} does not call {@code onPlace}, and
     * {@code FallingBlock} schedules ticks only from {@code onPlace}/{@code updateShape}. That is
     * exactly why vanilla's generated floating sand hangs in the air until a player places or breaks a
     * block next to it. This port broke that invariant in three places - a live-chunk generation write,
     * the chunk-promotion shape replay, and (for already generated worlds) pending ticks carried in the
     * chunk - so this switch re-establishes it for random {@code infinity:dim_<id>} dimensions:
     *
     * <ul>
     *   <li>a {@code Fallable} block tick scheduled through a random dimension's
     *       {@code WorldGenRegion} is dropped;</li>
     *   <li>a {@code Fallable} block tick scheduled while {@code LevelChunk#postProcessGeneration} is
     *       replaying shape updates is dropped;</li>
     *   <li>a chunk that starts ticking drops the {@code Fallable} ticks it carried in (generated or
     *       saved). This is what protects an already generated sand dimension: the M36.7 incident had
     *       60,075 block ticks waiting in the chunks the player activated.</li>
     * </ul>
     *
     * <p>The freeze never touches player physics: placing/breaking a block still runs vanilla's
     * {@code Level#setBlock} shape update, which schedules a normal tick on the live level and the sand
     * falls; {@code gravityThawRadius} additionally wakes the gravity blocks within a small radius of
     * the player's edit. Fluids are not affected by this key ({@code worldgenSilentFluidTicks} owns
     * them). {@code false} restores 26.3's raw scheduling for A/B testing.
     */
    public static final String GRAVITY_FREEZE_KEY = "gravityBlocksFreezeOnWorldgen";

    /** Full system property name: {@code -Dinfinity.gravityBlocksFreezeOnWorldgen=false}. */
    public static final String GRAVITY_FREEZE_PROPERTY = "infinity." + GRAVITY_FREEZE_KEY;

    /**
     * Config key of the M36.8 thaw radius (how far a player's block edit wakes frozen gravity blocks).
     *
     * <p><b>Default {@value #DEFAULT_GRAVITY_THAW_RADIUS}.</b> After the freeze a generated gravity
     * block has no pending tick at all, so only a shape update that reaches it can start the fall.
     * {@code 0} (the default) disables the extra scan and leaves exactly vanilla's six-neighbour
     * wake; setting a positive radius extends that wake to a cube around the edited position.
     */
    public static final String GRAVITY_THAW_RADIUS_KEY = "gravityThawRadius";

    /** Full system property name: {@code -Dinfinity.gravityThawRadius=0}. */
    public static final String GRAVITY_THAW_RADIUS_PROPERTY = "infinity." + GRAVITY_THAW_RADIUS_KEY;

    /** Thaw radius when nothing is configured (in blocks per axis; {@code 0} = vanilla wake only). */
    public static final int DEFAULT_GRAVITY_THAW_RADIUS = 0;

    /** Upper bound of the thaw radius; a typo must not scan the whole level (16 = 33x33x33). */
    public static final int MAX_GRAVITY_THAW_RADIUS = 16;

    /**
     * Config key of the M36.10 cactus support-check bypass (default {@code true}).
     *
     * <p>A random dimension can draw {@code cactus} as a shape material, and a solid shape means
     * every cactus has a solid horizontal neighbour. Vanilla's {@code CactusBlock#canSurvive} rejects
     * that (no adjacent solid block) and {@code #updateShape} schedules a 1-tick destroy, so a dense
     * cactus shape turns into thousands of item entities the moment the chunk is promoted. The same
     * check also rejects a cactus whose floor is not sand/another cactus.
     *
     * <p>With this switch on, {@code canSurvive} returns {@code true} inside a random
     * {@code infinity:dim_<id>} dimension: the generated cactus stays where it is and never drops
     * anything. Player edits keep working normally (the block is simply never destroyed by the
     * support check). {@code false} restores vanilla behaviour for A/B testing.
     */
    public static final String CACTUS_IGNORE_SUPPORT_KEY = "cactusIgnoresSupportChecks";

    /** Full system property name: {@code -Dinfinity.cactusIgnoresSupportChecks=false}. */
    public static final String CACTUS_IGNORE_SUPPORT_PROPERTY = "infinity." + CACTUS_IGNORE_SUPPORT_KEY;

    /**
     * Config key of the M36.10 idle random-dimension tick freeze (default {@code true}).
     *
     * <p>Every visited random dimension stays in {@code MinecraftServer.levels} for the session (the
     * guard intentionally does not detach levels). A dense shape of block-entity blocks (measured on
     * the live server: <b>996,781 bells</b>, 158,932 beehives, 33,166 jukeboxes, 32,768 enchanting
     * tables in loaded chunks) keeps its {@code LevelChunk$BoundTickingBlockEntity} list alive, and
     * {@code Level#tickBlockEntities} walks all of them every tick even with no player inside.
     *
     * <p>With this switch on, a random dimension with <b>no players</b> skips block-entity ticks,
     * entity ticks and random block/fluid ticks. Chunk unloading still runs (it happens in
     * {@code ServerChunkCache#tick}), so the dimension drains and memory is released. A re-entry
     * naturally resumes ticking because the player is back in {@code level.players()}.
     */
    public static final String IDLE_RANDOM_FREEZE_KEY = "idleRandomDimensionFreeze";

    /** Maximum empty prewarmed levels kept open in memory. Zero opts out of closing. */
    public static final String IDLE_LEVEL_LIMIT_KEY = "idleDimensionLimit";
    public static final int DEFAULT_IDLE_LEVEL_LIMIT = 6;

    /** Full system property name: {@code -Dinfinity.idleRandomDimensionFreeze=false}. */
    public static final String IDLE_RANDOM_FREEZE_PROPERTY = "infinity." + IDLE_RANDOM_FREEZE_KEY;

    /**
     * Config key of the M36.10 shape block-entity fallback (default {@code true}).
     *
     * <p>{@code ShapeMaterial#solidFallback} already replaces model-heavy decorative blocks with an
     * opaque full block, but a bell / beehive / jukebox / enchanting table is an ordinary cube as far
     * as {@code canOcclude()} is concerned, so a dense shape of those kept one block entity per
     * block. A 1,024-block shape then costs 1,024 block entities and their tickers; several such
     * shapes in one chunk produced the million-bell heap measured on 2026-11-22.
     *
     * <p>When on, any shape material state that {@code hasBlockEntity()} is replaced by the same
     * deterministic opaque fallback as other model-heavy materials at generation time. Existing
     * worlds keep their block entities until they are regenerated or cleaned with
     * {@code /infinity cleanup blockentities}. {@code false} restores the literal material.
     */
    public static final String SHAPE_BLOCK_ENTITY_FALLBACK_KEY = "shapeBlockEntityFallback";

    /** Full system property name: {@code -Dinfinity.shapeBlockEntityFallback=false}. */
    public static final String SHAPE_BLOCK_ENTITY_FALLBACK_PROPERTY =
            "infinity." + SHAPE_BLOCK_ENTITY_FALLBACK_KEY;

    /**
     * Config key of the quarantine item cleanup (default {@code true}).
     *
     * <p>On quarantine the guard moves every player out; item entities left behind (the cactus-shape
     * drops measured on 2026-11-22) are invisible and immobile, but they still count as loaded
     * entities until the dimension unloads. With this on the guard discards the item entities of the
     * quarantined level immediately and logs the count. Player items in other dimensions are never
     * touched.
     */
    public static final String CLEANUP_QUARANTINED_ITEMS_KEY = "cleanupQuarantinedItems";

    /** Full system property name: {@code -Dinfinity.cleanupQuarantinedItems=false}. */
    public static final String CLEANUP_QUARANTINED_ITEMS_PROPERTY =
            "infinity." + CLEANUP_QUARANTINED_ITEMS_KEY;

    /**
     * Config key of the M37 random-dimension ore generation (default {@code true}).
     *
     * <p>26.3's vanilla ore features replace {@code #minecraft:stone_ore_replaceables} (stone,
     * deepslate, tuff, ...). A random dimension's underground is drawn from the 26.3/1.16 block pool
     * instead, so the vanilla {@code ore_*} placed features find no valid target and the dimension
     * has no mineable ore at all. With this switch on the port adds a host-agnostic ore pass to every
     * random dimension: it replaces <b>any non-air, non-fluid block</b> of the underground band (the
     * block that took the place of stone), and the ore block of a vein is drawn from a random ore
     * pool that includes the deepslate variants (so a random dimension can contain deepslate diamond
     * ore even without deepslate terrain). The draw is deterministic from the dimension id.
     *
     * <p>{@code false} restores the pre-M37 behaviour (no host-agnostic ore pass; only the vanilla
     * stone-targeted features and the 20w14 random-block "ore" features remain).
     */
    public static final String RANDOM_DIMENSION_ORES_KEY = "randomDimensionOres";

    /** Full system property name: {@code -Dinfinity.randomDimensionOres=false}. */
    public static final String RANDOM_DIMENSION_ORES_PROPERTY =
            "infinity." + RANDOM_DIMENSION_ORES_KEY;

    /**
     * Config key of the free-floating fossil generation (default {@code true}).
     *
     * <p>The 20w14 legacy {@code fossil} feature (index 33) reproduces 1.16's
     * {@code FossilFeature}, whose decorator only samples y = 4..31 and (in 26.3) only places when
     * the sampled column has enough solid ground. A random dimension therefore only shows fossils
     * deep under the surface. With this switch on the port places the same fossil templates at any
     * height of the dimension's build box (including the open air of floating/wild dimensions),
     * anchored to the generated chunk like the 20w14 decorator did, so skeletons can hang in the
     * sky. {@code false} restores the underground-only placement.
     */
    public static final String FOSSIL_FLOATING_KEY = "fossilFloating";

    /** Full system property name: {@code -Dinfinity.fossilFloating=false}. */
    public static final String FOSSIL_FLOATING_PROPERTY = "infinity." + FOSSIL_FLOATING_KEY;

    /**
     * Config key of the vanilla {@code fossil_diamonds} variant (default {@code true}).
     *
     * <p>26.3 ships <b>two</b> fossil configured features:
     * {@code minecraft:fossil_coal} (placed by {@code placed_feature/fossil_upper.json}, y from 0 up)
     * and {@code minecraft:fossil_diamonds} (placed by {@code placed_feature/fossil_lower.json}, y up
     * to {@code absolute -8}). They differ only in the overlay processor list: the diamonds one adds
     * {@code rule(coal_ore -> deepslate_diamond_ore)}, so the same skeleton shows coal above and
     * deepslate diamond ore below.
     *
     * <p>The port has a single palette entry (feature index 33), so it picks the variant from the
     * fossil's own y with vanilla's threshold ({@code y <= -8} = the lower/diamonds band). With this
     * switch on a random dimension therefore contains both coal fossils and deepslate-diamond fossils;
     * {@code false} forces the plain {@code fossil_coal} overlay everywhere.
     */
    public static final String FOSSIL_DIAMONDS_KEY = "fossilDiamonds";

    /** Full system property name: {@code -Dinfinity.fossilDiamonds=false}. */
    public static final String FOSSIL_DIAMONDS_PROPERTY = "infinity." + FOSSIL_DIAMONDS_KEY;

    /**
     * Config key of the positional gravity-block freeze radius (default
     * {@value #DEFAULT_GRAVITY_FREEZE_RADIUS} blocks, {@code 0} disables the backstop).
     *
     * <p>The M36.8 freeze works at <b>schedule time</b> and has three hooks (generation writes, the
     * chunk-promotion post-process replay, and a chunk's pending tick list). The 2026-11-23 stress
     * test proved that is not enough: two dimensions produced 6,253 and 16,203
     * {@code FallingBlockEntity}s while {@code generation} reported 204,000 dropped ticks and
     * {@code loaded} reported 0, i.e. a fourth path scheduled them on the live level (most likely a
     * chunk-promotion path rewritten by C2ME).
     *
     * <p>This switch adds a <b>positional</b> backstop at the single funnel every path must go
     * through, {@code FallingBlock#tick}: a falling block in a random dimension stays frozen unless a
     * player is within this many blocks. It is the same model the existing thaw uses
     * ({@link #GRAVITY_THAW_RADIUS_KEY} wakes frozen blocks around a player's edit) but with a
     * <b>view</b>-sized radius, so an avalanche a player caused is never frozen mid-fall while the
     * unobserved bulk of a dimension never becomes entities.
     */
    public static final String GRAVITY_FREEZE_RADIUS_KEY = "gravityFreezeRadius";

    /** Full system property name: {@code -Dinfinity.gravityFreezeRadius=64}. */
    public static final String GRAVITY_FREEZE_RADIUS_PROPERTY =
            "infinity." + GRAVITY_FREEZE_RADIUS_KEY;

    /** Default of {@link #GRAVITY_FREEZE_RADIUS_KEY}: 64 blocks (four chunks). */
    public static final int DEFAULT_GRAVITY_FREEZE_RADIUS = 64;

    /** Upper bound of the radius (512 blocks), so a typo cannot make the scan unbounded. */
    public static final int MAX_GRAVITY_FREEZE_RADIUS = 512;

    /**
     * Config key of the M38 generated-block/fluid freeze (default {@code true}).
     *
     * <p>{@code worldgenSilentUpdates} makes generation-time writes silent and
     * {@code worldgenSilentFluidTicks} filters the fluid ticks generation schedules explicitly, but
     * the 2026-11-23 stress test showed both are not enough: a live-level path that runs
     * <b>after</b> the write (chunk promotion, a neighbour update from a later feature step, a
     * foreign mod's rewrite of promotion) is outside the generation scope, so generated water kept
     * flowing and support-dependent blocks (carpet, doors, lanterns, ...) kept popping off.
     *
     * <p>With this switch on, two funnels are guarded while no player is within
     * {@link #WORLDGEN_FREEZE_RADIUS_KEY} blocks of the block:
     * <ul>
     *   <li>{@code BlockStateBase#updateShape}: an answer of air is replaced by the original block, so
     *       a generated carpet/door/lantern cannot vanish; every other shape answer (stairs, fences,
     *       walls, redstone) stays vanilla;</li>
     *   <li>{@code FluidState#tick}: the tick is cancelled, so generated water/lava does not start
     *       spreading.</li>
     * </ul>
     *
     * <p>A cancelled tick is never replayed, so walking into a frozen area starts it behaving
     * normally for <b>new</b> updates instead of replaying old ones - that is what keeps an approach
     * from turning into a tick flood.
     */
    public static final String WORLDGEN_UPDATE_FREEZE_KEY = "worldgenUpdateFreeze";

    /** Full system property name: {@code -Dinfinity.worldgenUpdateFreeze=false}. */
    public static final String WORLDGEN_UPDATE_FREEZE_PROPERTY =
            "infinity." + WORLDGEN_UPDATE_FREEZE_KEY;

    /**
     * Config key of the radius inside which generated blocks and fluids behave normally (default
     * {@value #DEFAULT_WORLDGEN_FREEZE_RADIUS} blocks, {@code 0} disables the freeze).
     *
     * <p>Deliberately a <b>view</b> radius, much larger than {@code gravityThawRadius} (an edit
     * radius): a player who digs next to a sand wall must not freeze their own avalanche mid-air.
     */
    public static final String WORLDGEN_FREEZE_RADIUS_KEY = "worldgenFreezeRadius";

    /** Full system property name: {@code -Dinfinity.worldgenFreezeRadius=64}. */
    public static final String WORLDGEN_FREEZE_RADIUS_PROPERTY =
            "infinity." + WORLDGEN_FREEZE_RADIUS_KEY;

    /** Default of {@link #WORLDGEN_FREEZE_RADIUS_KEY}: 64 blocks (four chunks). */
    public static final int DEFAULT_WORLDGEN_FREEZE_RADIUS = 64;

    /** Upper bound of the radius (512 blocks). */
    public static final int MAX_WORLDGEN_FREEZE_RADIUS = 512;

    /**
     * Config key of the M38 idle forced-chunk release (default {@code true}).
     *
     * <p>Every arrival path force-loads its landing chunk ({@code /infinity goto},
     * {@code /infinity spawn}, the portal path in {@code PendingTeleports} and the relay handover).
     * In 26.3 a forced chunk is a <b>permanent</b> ticket at level 31, and because
     * {@code ChunkLevel.MAX_LEVEL} is 44 one ticket pins a 27x27 square of {@code ChunkHolder}s -
     * 729 holders, each pre-allocating a full-height {@code LevelChunkSection[]} with two
     * {@code PalettedContainer}s per section.
     *
     * <p>A 100-hop relay stress test on 2026-11-23 measured this exactly: the live server's heap grew
     * by about <b>105 MB per visited dimension</b>, {@code levels} strictly {@code 20 + hops}, and the
     * class histogram showed {@code LevelChunkSection x1.78M} / {@code PalettedContainer x3.56M} /
     * {@code SavedTick x1.77M}. At 8 GB that is a ceiling of 75-80 dimensions, i.e. 37-40 minutes of
     * "1 minute per hop, 2 dimensions per hop".
     *
     * <p>With this switch on, a random dimension that has had <b>no player inside</b> for
     * {@link #IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY} ticks has all its forced tickets released (at most
     * one dimension per tick), so its chunks unload and the memory is freed. Re-entry is unaffected:
     * every entry path force-loads its own landing chunk again.
     */
    public static final String RELEASE_IDLE_FORCED_CHUNKS_KEY = "releaseIdleForcedChunks";

    /** Full system property name: {@code -Dinfinity.releaseIdleForcedChunks=false}. */
    public static final String RELEASE_IDLE_FORCED_CHUNKS_PROPERTY =
            "infinity." + RELEASE_IDLE_FORCED_CHUNKS_KEY;

    /**
     * Config key of the empty-tick threshold of the idle forced-chunk release (default
     * {@value #DEFAULT_IDLE_FORCED_CHUNK_RELEASE_TICKS}).
     *
     * <p>Kept well above a few ticks so a player who steps out for a moment (a portal cooldown, a
     * dimension hop that comes right back) does not make the dimension drop and reload its chunks. 600
     * ticks is 30 s, which is far below the 1-minute relay turn that motivated the feature.
     */
    public static final String IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY = "idleForcedChunkReleaseTicks";

    /** Full system property name: {@code -Dinfinity.idleForcedChunkReleaseTicks=600}. */
    public static final String IDLE_FORCED_CHUNK_RELEASE_TICKS_PROPERTY =
            "infinity." + IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY;

    /** Default of {@link #IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY}: 600 ticks (30 s). */
    public static final int DEFAULT_IDLE_FORCED_CHUNK_RELEASE_TICKS = 600;

    /** Upper bound of the threshold (one hour), so a typo cannot disable the feature silently. */
    public static final int MAX_IDLE_FORCED_CHUNK_RELEASE_TICKS = 72_000;

    /**
     * Config key of the chorus-plant-on-end-stone generation (default {@code true}).
     *
     * <p>A random dimension can draw {@code end_stone} as its ground/filler block (the End family's
     * preset material is end stone, and end stone is also in the 1.16 GROUND pool), but the vanilla
     * End vegetation features only run in {@code the_end}-typed biomes, so such a dimension never
     * grows chorus plants. With this switch on, every generated biome gets a chorus pass that
     * attempts {@code ChorusPlantFeature} on the surface of end-stone columns (the feature itself
     * refuses anything that is not {@code end_stone} + air above), so end-stone worlds look like
     * shattered End terrain. {@code false} disables the pass.
     */
    public static final String CHORUS_ON_END_STONE_KEY = "chorusOnEndStone";

    /** Full system property name: {@code -Dinfinity.chorusOnEndStone=false}. */
    public static final String CHORUS_ON_END_STONE_PROPERTY = "infinity." + CHORUS_ON_END_STONE_KEY;

    /**
     * Config key of the M28 noodle dimension kind (default {@code true}).
     *
     * <p>M28 added a pure id predicate that turns 1 random dimension in 32 into a
     * <b>noodle world</b> (the 26.3 noodle data pack's hollow stone-ribbon density graph, see
     * {@code NoodleDimensions}). Before M37 the only switch was the
     * {@code -Dinfinity.noodleDimensions=false} system property, which is not discoverable for a
     * normal user. M37 moves it to the config file so a player can generate only the 20w14∞
     * template kinds by setting {@code noodleDimensions=false} (and {@code linePlaneDimensions=false}).
     *
     * <p>The predicate is still decided before any other generator draw, so turning the kind off
     * only changes the ids it used to claim; every other id keeps its golden vector.
     */
    public static final String NOODLE_DIMENSIONS_KEY = "noodleDimensions";

    /** Full system property name: {@code -Dinfinity.noodleDimensions=false}. */
    public static final String NOODLE_DIMENSIONS_PROPERTY = "infinity." + NOODLE_DIMENSIONS_KEY;

    /**
     * Config key of the M37 line/plane dimension kind (default {@code true}).
     *
     * <p>A new template kind: the world consists of the union of a large deterministic family of
     * straight <b>lines</b> and <b>planes</b> with different slopes, normals and thicknesses, each
     * running across the whole build height (see {@code LinePlaneDimensions}). As with the noodle
     * kind it is a pure id predicate (1 random dimension in 32) decided before any other generator
     * draw, so {@code false} restores the plain random dimension for those ids and leaves every
     * other id untouched. Set this (and {@link #NOODLE_DIMENSIONS_KEY}) to {@code false} to generate
     * only the template kinds 20w14∞ itself had (surface / caves / floating / void / flat).
     */
    public static final String LINE_PLANE_DIMENSIONS_KEY = "linePlaneDimensions";

    /** Full system property name: {@code -Dinfinity.linePlaneDimensions=false}. */
    public static final String LINE_PLANE_DIMENSIONS_PROPERTY =
            "infinity." + LINE_PLANE_DIMENSIONS_KEY;

    /**
     * Config key of the M37 entity-aware performance guard (default {@code true}).
     *
     * <p>The pre-M37 guard always moved the players of a lagging random dimension to the overworld
     * spawn and quarantined it. The 2026-11-23 second play-through showed two kinds of lag caused by
     * <b>entities</b> instead of by world content: a carpet world where water washed thousands of
     * carpets into {@code ItemEntity}s, and a world with tens of thousands of dropped items that
     * looked like "anvil lag" on the client. Moving players out of such a world does not fix
     * anything and destroys the relay run. With this switch on the guard first counts
     * {@code ItemEntity} + {@code FallingBlockEntity} in the lagging dimension and, when the count
     * reaches {@link #PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY}, cleans them in batches (keeping
     * player-created drops when it can, see {@link #PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY}) instead
     * of teleporting anybody out; only a lag that remains after the cleanup is treated like the old
     * "non-entity" lag (players out + quarantine). {@code false} restores the pre-M37 unconditional
     * migration for A/B testing.
     */
    public static final String PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY =
            "performanceGuardEntityCleanup";

    /** Full system property name: {@code -Dinfinity.performanceGuardEntityCleanup=false}. */
    public static final String PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY =
            "infinity." + PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY;

    /**
     * Config key of the entity count that triggers the cleanup instead of a player migration
     * (default {@value #DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD}).
     *
     * <p>The count is the number of {@code ItemEntity} + {@code FallingBlockEntity} entities inside
     * the lagging dimension at the moment the guard would fire. A dimension below this count is
     * treated as "lag not caused by bulk entities" and the old migration/quarantine path runs. The
     * threshold is deliberately much higher than a busy farm's item count: it exists to catch the
     * pathological "a carpet world's water wash" and "a sand world starts 28k falling blocks" cases,
     * not normal play.
     */
    public static final String PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY =
            "performanceGuardEntityThreshold";

    /** Full system property name: {@code -Dinfinity.performanceGuardEntityThreshold=1000}. */
    public static final String PERFORMANCE_GUARD_ENTITY_THRESHOLD_PROPERTY =
            "infinity." + PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY;

    /** Default of {@link #PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY}: 1,000 entities. */
    public static final int DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD = 1_000;

    /** Upper bound of the entity threshold (1,000,000), so a typo cannot disable the check. */
    public static final int MAX_PERFORMANCE_GUARD_ENTITY_THRESHOLD = 1_000_000;

    /**
     * Config key of the radius around a player whose dropped items are kept by the cleanup
     * (default {@value #DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS} blocks).
     *
     * <p>"Keep what the player can see and pick up": the cleanup skips {@code ItemEntity}s whose
     * owner UUID is a player (the {@code thrower} of a drop) and items within this radius of any
     * player of the dimension. Everything else (generated drops, washed-out blocks, items in
     * unobserved chunks) is removed. {@code 0} keeps only the player-owned drops.
     */
    public static final String PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY =
            "performanceGuardEntityKeepRadius";

    /** Full system property name: {@code -Dinfinity.performanceGuardEntityKeepRadius=16}. */
    public static final String PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_PROPERTY =
            "infinity." + PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY;

    /** Default of {@link #PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY}: 16 blocks. */
    public static final int DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS = 16;

    /** Upper bound of the keep radius (256 blocks per axis). */
    public static final int MAX_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS = 256;

    /** Upper bound of the placement cap (the original maximum is 49 for {@code dungeons}). */
    public static final int MAX_SHAPE_MAX_COUNT = 256;

    /** Config key / system property suffix for the slow-chunk WARN threshold. */
    public static final String SLOW_CHUNK_LOG_MS_KEY = "slowChunkLogMs";

    /** Full system property name: {@code -Dinfinity.slowChunkLogMs=250}. */
    public static final String SLOW_CHUNK_LOG_MS_PROPERTY = "infinity." + SLOW_CHUNK_LOG_MS_KEY;

    /** A chunk whose {@code applyBiomeDecoration} takes longer than this is logged at WARN. */
    public static final int DEFAULT_SLOW_CHUNK_LOG_MS = ShapeCost.DEFAULT_SLOW_CHUNK_MS;

    /** Upper bound of the threshold (10 minutes), so a typo does not silence the diagnostic. */
    public static final int MAX_SLOW_CHUNK_LOG_MS = 600_000;

    /** Config key / system property suffix for the per-dimension feature cost estimate. */
    public static final String FEATURE_ESTIMATE_LOG_KEY = "featureEstimateLog";

    /** Full system property name: {@code -Dinfinity.featureEstimateLog=false}. */
    public static final String FEATURE_ESTIMATE_LOG_PROPERTY = "infinity." + FEATURE_ESTIMATE_LOG_KEY;

    /**
     * Config key / system property suffix for the bulk-shape performance optimisation.
     *
     * <p><b>Default {@code true}.</b> A 20w14 shape is a solid volume (radius up to 15) whose material
     * is a random block from the whole 1.16 registry. When that material is model-heavy and
     * non-occluding - a flower pot, a wall, a glass pane, a stair - the solid volume becomes millions
     * of visible quads: the measured dim 59 had 123 879 potted jungle saplings, 63 428 walls and
     * 28 901 glass panes in 25 chunks, which put the client at 1-3 FPS with the GPU at 100 % and
     * ~7 GB of vertex buffers while the server ticked at 2 ms. This flag makes random-dimension
     * shapes cheap without touching any other feature:
     *
     * <ol>
     *   <li>only the <b>shell</b> of the shape is written (a block whose six neighbours are all inside
     *       the shape is skipped); the interior is invisible from outside anyway, and for full blocks
     *       the result is visually identical;</li>
     *   <li>a drawn material that does not {@code canOcclude()} is mapped deterministically to an
     *       opaque full block from a small palette (the RNG draw is still consumed, so the dimension's
     *       determinism is unchanged).</li>
     * </ol>
     *
     * <p>{@code false} restores the literal solid-volume write of 20w14 (and the 1 FPS dimensions).
     */
    public static final String SHAPE_OPTIMIZE_KEY = "shapeOptimize";

    /** Full system property name: {@code -Dinfinity.shapeOptimize=false}. */
    public static final String SHAPE_OPTIMIZE_PROPERTY = "infinity." + SHAPE_OPTIMIZE_KEY;

    /**
     * Config key / system property suffix for the model-heavy column placement cap.
     *
     * <p><b>Default {@value #DEFAULT_COLUMN_MODEL_MAX_COUNT}.</b> A column's material is deliberately
     * a random block (the user wanted glass-pane/vine columns), but its decorator can repeat the
     * column 10-49 times per chunk, so a pane/wall column draw became thousands of visible models
     * (the measured dim 2 had 52 313 glass panes and 9 380 flower pots in 25 chunks; its saved
     * chunks still held 992 542 panes, 255 per chunk, which is why M27.2 lowered the cap). Columns whose
     * material is model-heavy are clamped to this many placements per chunk; normal columns keep
     * 20w14's density unchanged. {@code 0} disables the clamp.
     */
    public static final String COLUMN_MODEL_MAX_COUNT_KEY = "columnModelMaxCount";

    /** Full system property name: {@code -Dinfinity.columnModelMaxCount=8}. */
    public static final String COLUMN_MODEL_MAX_COUNT_PROPERTY = "infinity." + COLUMN_MODEL_MAX_COUNT_KEY;

    /** Default cap for a model-heavy column feature (M27.2: lowered from 64; a pane/vine column
     * keeps a visible but bounded density). */
    public static final int DEFAULT_COLUMN_MODEL_MAX_COUNT = 8;

    /** Upper bound of the cap, so a typo cannot ask for millions of placements. */
    public static final int MAX_COLUMN_MODEL_MAX_COUNT = 4096;

    /**
     * Config key / system property suffix for the 20w14 arrival-position search (portal frame instead
     * of a safe point). <b>Read-only:</b> no portal is placed by this feature.
     *
     * <p><b>Default {@code true}.</b> 20w14 does not search for a spawn in a generated dimension: it
     * runs 1.16's {@code ServerPlayer#changeDimension(DimensionType)} (reference
     * {@code server/level/ServerPlayer.java} lines 673-676), which finds a portal within 128 blocks
     * and otherwise builds one at the <i>corresponding position</i> ({@code PortalForcer#createPortal},
     * coordinates unscaled because only the overworld/nether pair uses the /8 and *8 factors). The
     * arrival <b>position</b> of that portal is what a command or relay hop needs, and finding it does
     * not require building the frame: the port's own {@code SpawnFinder} search regularly landed on a
     * tree canopy or a decorative shape, and on a dimension without a usable column it placed a 3×3
     * stone platform — measured at y=1 and y=-54 in the saved test worlds.
     *
     * <p>Only a real portal trip places a portal ({@code ReturnPortal#arrive}). {@code false} restores
     * the old {@code SpawnFinder} behaviour completely (no {@code [arrival]} log line, the
     * {@code [spawn]} lines come back), which is what the A/B acceptance run checks.
     */
    public static final String ARRIVAL_PORTAL_SEARCH_KEY = "arrivalPortalSearch";

    /** Full system property name: {@code -Dinfinity.arrivalPortalSearch=false} restores the old search. */
    public static final String ARRIVAL_PORTAL_SEARCH_PROPERTY =
            "infinity." + ARRIVAL_PORTAL_SEARCH_KEY;

    /**
     * Config key / system property suffix for the per-dimension random arrival height.
     *
     * <p><b>Default {@code true}.</b> The arrival search used to start at a fixed anchor: a
     * nether-like ({@code CAVES}) dimension scanned down from the roof, so the player always landed
     * on the <b>first floor under the roof</b> (measured: y=230 with the roof at 252, y=126 with the
     * roof at 188) and had to dig down to reach the dimension. The same "always the same relative
     * height" happened on the other presets. With this switch on, the anchor y is drawn per
     * dimension id from a preset-dependent band ({@link net.jhjack.infinity.worldgen.ArrivalHeight}):
     * the cave volume below the roof for {@code CAVES}, the whole build height for
     * {@code FLOATING}/{@code NOODLE}/{@code VOID}, and a narrow band around the terrain for
     * {@code SURFACE}. The draw is a pure function of the id, so a dimension always arrives at the
     * same height.
     *
     * <p>{@code false} restores the old fixed anchor (caves at the roof, everything else at the
     * surface) for A/B tests.
     */
    public static final String ARRIVAL_RANDOM_Y_KEY = "arrivalRandomY";

    /** Full system property name: {@code -Dinfinity.arrivalRandomY=false} pins the old anchor. */
    public static final String ARRIVAL_RANDOM_Y_PROPERTY = "infinity." + ARRIVAL_RANDOM_Y_KEY;

    /**
     * Config key / system property suffix for bed / respawn-anchor spawn setting in random dimensions.
     *
     * <p><b>Default {@code false}: faithful 20w14.</b> The original
     * {@code GeneratedDimension#mayRespawn()} returns {@code false} (reference
     * {@code world/level/dimension/DimensionGenerator.java} lines 330-335), and 1.16's
     * {@code BedBlock#use} removes and explodes the bed whenever {@code mayRespawn()} is false
     * ({@code world/level/block/BedBlock.java} line 87). The original
     * {@code RespawnAnchorBlock#use} only accepts a charged anchor when the dimension type is
     * {@code DimensionType.NETHER} ({@code world/level/block/RespawnAnchorBlock.java}, the
     * {@code level.dimension.getType() != DimensionType.NETHER} branch), so a charged anchor in a
     * generated dimension is removed and exploded as well. The port reproduces both: a random
     * dimension gets {@code gameplay/bed_rule = destroy_on_use},
     * {@code gameplay/straw_bed_rule = destroy_on_use} and
     * {@code gameplay/respawn_anchor_works = false}.
     *
     * <p>Set {@code true} to keep the same random dimensions but with the overworld rule:
     * {@link BedRule#CAN_SLEEP_WHEN_DARK} (a bed sets the spawn point whenever it is used; sleeping
     * still requires darkness) and working respawn anchors ({@code gameplay/respawn_anchor_works =
     * true}). The dimension's terrain, decoration and everything else is untouched; hard-coded
     * G-series dimensions keep their own inherited rules.
     */
    public static final String BED_AND_ANCHOR_RESPAWN_KEY = "bedAndAnchorRespawn";

    /** Full system property name: {@code -Dinfinity.bedAndAnchorRespawn=true} allows bed/anchor spawn. */
    public static final String BED_AND_ANCHOR_RESPAWN_PROPERTY =
            "infinity." + BED_AND_ANCHOR_RESPAWN_KEY;

    /** Config key / system property suffix for the legacy-surface repair (M27.2 follow-up).
     *
     * <p><b>Default {@code true}.</b> Random dimensions generated before M27.2 still hold their
     * model-heavy surface (3.7M flower pots, 992k panes, ...) because blocks are saved, not
     * regenerated. When enabled, every loaded random-dimension chunk has its surface band scanned
     * once and the model-heavy surface blocks replaced by the deterministic opaque fallback (see
     * {@code server/LegacySurfaceRepair}). Only the top of a column is touched, so player builds and
     * underground blocks are safe; {@code false} restores the untouched legacy world.
     */
    public static final String REPAIR_LEGACY_MODEL_SURFACES_KEY = "repairLegacyModelSurfaces";

    /** Full system property name: {@code -Dinfinity.repairLegacyModelSurfaces=false}. */
    public static final String REPAIR_LEGACY_MODEL_SURFACES_PROPERTY =
            "infinity." + REPAIR_LEGACY_MODEL_SURFACES_KEY;

    /**
     * Config key / system property suffix for the repair depth (how many blocks below the topmost
     * solid block may be rewritten). 1.16's surface builder wrote 1 top + ~3 filler blocks; the
     * default 8 covers it with margin while leaving deeper terrain alone.
     */
    public static final String REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY =
            "repairLegacyModelSurfacesDepth";

    /** Full system property name: {@code -Dinfinity.repairLegacyModelSurfacesDepth=8}. */
    public static final String REPAIR_LEGACY_MODEL_SURFACES_DEPTH_PROPERTY =
            "infinity." + REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY;

    /** Default repair depth in blocks below the topmost solid block. */
    public static final int DEFAULT_REPAIR_LEGACY_MODEL_SURFACES_DEPTH = 8;

    /**
     * Config key of the verbose performance debug switch; the documented form is the system property
     * {@code -Dinfinity.debug.perf=true}.
     *
     * <p>Unlike the other keys the property is not {@code infinity.<key>}: "debug.perf" groups the
     * diagnostic switches in one namespace, and the startup script only has to add one argument.
     */
    public static final String PERF_DEBUG_KEY = "debugPerf";

    /** Full system property name: {@code -Dinfinity.debug.perf=true} (verbose perf diagnostics). */
    public static final String PERF_DEBUG_PROPERTY = "infinity.debug.perf";

    // ---------------------------------------------------------------------------------------
    // 随机维度生物生成（随机维度被动生物修复）
    // ---------------------------------------------------------------------------------------

    /**
     * 配置键：随机维度里「脚下任意完整固体方块」是否等同于 {@code #minecraft:animals_spawnable_on}。
     *
     * <p><b>默认 {@code true}。</b>26.3（和 1.16 一样）的 {@code Animal#checkAnimalSpawnRules} 要求
     * 刷怪位置下方的方块在 {@code BlockTags.ANIMALS_SPAWNABLE_ON} 里，而这个 tag 只有草方块、菌丝体
     * 等少数几种方块。随机维度的地表是 20w14 从 {@code SAFE_BLOCKS} 里随机抽的方块
     * （石头/木板/陶瓦/…），永远不在该 tag 里，于是猪牛羊鸡**一次也刷不出来**——这就是玩家反馈
     * 「随机维度几乎没有被动生物」的直接原因。
     *
     * <p>打开时（{@code AnimalSpawnRulesMixin}）只对 {@code infinity:dim_<id>} 的随机维度放宽这一条：
     * 原来的亮度检查（{@code isBrightEnoughToSpawn}，即 {@code getRawBrightness > 8}）仍然保留，
     * 只是把「脚下必须在 tag 里」换成「脚下是完整固体方块且不是流体」。硬编码的 G 系列维度、
     * 原版维度、下界/末地都不受影响。
     *
     * <p>关掉（{@code -Dinfinity.randomMobs.animalsAnyGround=false}）即完全回到原版行为，用于对照测试。
     */
    public static final String ANIMALS_ANY_GROUND_KEY = "randomMobs.animalsAnyGround";

    /** 完整系统属性名：{@code -Dinfinity.randomMobs.animalsAnyGround=false} 回到原版规则。 */
    public static final String ANIMALS_ANY_GROUND_PROPERTY =
            "infinity." + ANIMALS_ANY_GROUND_KEY;

    // ---------------------------------------------------------------------------------------
    // 随机音效 / 随机音乐 / 全局音效（M34）
    // ---------------------------------------------------------------------------------------

    /**
     * 配置键：群系「环境附加音效」（{@code audio/ambient_sounds.additions}）的抽签映射池。
     *
     * <p><b>默认 {@code true}：全量 26.3 {@code SoundEvent} 注册表。</b>1.16 的
     * {@code BiomeSpecialEffects.random} 从完整 {@code Registry.SOUND_EVENT} 抽签，所以原版随机维度
     * 的环境附加音效**可以是任何音效**（生物叫声、方块音、音乐……），并不限于 {@code ambient.*}。
     * 移植早先用「13 项 {@code ambient.*} 固定池」作为 1500 抽签与 947 条注册表边界不匹配的折中
     * （见 {@link net.jhjack.infinity.worldgen.RandomBiomeFactory} 类注释），因此只能听见环境音。
     * 打开这个开关后抽签映射到全量注册表（{@code floorMod(draw, registrySize)}），保持「只消费一次
     * 抽签、不改变 DimensionSpec/群系 RNG 流」，音效 id 会与原 13 项池不同。
     *
     * <p>{@code false} 恢复旧的 13 项 {@code ambient.*} 池，用于兼容/对照。服务端与客户端必须取
     * 同一个值（{@code _generated} 群系由双方各自从 1.16 id 重建）。
     */
    public static final String RANDOM_AMBIENT_SOUND_POOL_KEY = "randomAmbientSoundPool";

    /** 完整系统属性名：{@code -Dinfinity.randomAmbientSoundPool=false} 回到 13 项 ambient 池。 */
    public static final String RANDOM_AMBIENT_SOUND_POOL_PROPERTY =
            "infinity." + RANDOM_AMBIENT_SOUND_POOL_KEY;

    /**
     * 配置键：随机维度是否写入**维度级**随机环境音/背景音乐/音乐音量。
     *
     * <p><b>默认 {@code true}。</b>音效是<b>逐群系</b>的（M36.5）：每个 {@code _generated} 群系按自己的
     * biome id 确定性抽取 {@code audio/ambient_sounds}（可选 loop / 可选 mood / 0–2 条 additions）与
     * {@code audio/background_music}（可选 default/underwater 音乐），维度类型本身不再写音频。
     * 只有约 <b>1/6 的群系</b>有任何音效；有音效的群系里环境音比音乐更常见；下界型群系复用原版下界的
     * loop/mood/additions，其余群系用 {@code ambient.cave} / {@code ambient.underwater.loop}，
     * 另有小概率抽任意 26.3 {@code SoundEvent}（见
     * {@link net.jhjack.infinity.worldgen.random.RandomSoundscape}）。
     * {@code false} = 完全不写，群系继承原版（主世界模板的 mood={@code ambient.cave}）、
     * 与 M34 之前完全一致。
     *
     * <p>硬编码的 43 个 G 系列维度与 {@code lastpage} 不走随机分支，永远不受影响。
     */
    public static final String RANDOM_SOUNDSCAPE_KEY = "randomSoundscape";

    /** 完整系统属性名：{@code -Dinfinity.randomSoundscape=false} 恢复主世界模板音效。 */
    public static final String RANDOM_SOUNDSCAPE_PROPERTY = "infinity." + RANDOM_SOUNDSCAPE_KEY;


    /**
     * 配置键：随机维度自然生成的**生物变种**随机化（闪电苦力怕、陷阱骷髅马、首领僵尸）。
     *
     * <p><b>默认 {@code true}。</b>20w14 的 spawn 表只抽 {@code EntityType}（
     * {@code Util.randomObjectStream(random, 32, Registry.ENTITY_TYPE)}），没有任何变种 NBT，所以
     * 原版随机维度不会自然出现闪电苦力怕/陷阱骷髅马/首领僵尸——这是本移植的新增强，不是还原。
     *
     * <p>打开时 {@code NaturalSpawnerMixin} 只在**自然生成**（{@code NaturalSpawner} 的两条
     * addFreshEntityWithPassengers 路径：常驻自然刷怪 + 区块生成初始生物）里，对随机
     * {@code infinity:dim_<id>} 维度按「维度 id + 群系 oldId + 实体类型」确定性抽一个模式
     * （BASE / ALWAYS / MIXED）并应用（见 {@link net.jhjack.infinity.worldgen.RandomMobVariants}）。
     * {@code /summon}、刷怪蛋、刷怪笼不经过这条路径，因此永远保持原版。{@code false} = 完全原版
     * 基础生成。
     */
    public static final String RANDOM_MOB_VARIANTS_KEY = "randomMobVariants";

    /** 完整系统属性名：{@code -Dinfinity.randomMobVariants=false} 关闭变种随机化。 */
    public static final String RANDOM_MOB_VARIANTS_PROPERTY =
            "infinity." + RANDOM_MOB_VARIANTS_KEY;

    /**
     * 诊断开关：{@code -Dinfinity.debug.variants=true} 记录前若干次变种应用（维度和群系 id、模式、
     * 实际是否强制）。与 {@code -Dinfinity.debug.perf=true} 一样是系统属性（分组在 {@code debug.*}
     * 命名空间，启动脚本只加一个参数），默认关。
     */
    public static final String VARIANT_DEBUG_KEY = "debugVariants";

    /** 完整系统属性名：{@code -Dinfinity.debug.variants=true} 记录变种应用。 */
    public static final String VARIANT_DEBUG_PROPERTY = "infinity.debug.variants";

    // ---------------------------------------------------------------------------------------
    // Block palettes (M21)
    // ---------------------------------------------------------------------------------------

    /**
     * Config key of the ground/liquid palette selector ({@code infinity.palette}).
     *
     * <p><b>M65: {@code all} is the default.</b> The generated 26.3 list ({@code GROUND_POOL_263_SIZE}
     * = 408 full-collision cubes) lets any walkable block become the {@code defaultBlock} (and, in the
     * 1/5 solid-liquid branch, the {@code defaultFluid}) of a random dimension, so the high-version
     * content (cherry/mangrove planks, copper, deepslate, tuff, ...) really shows up in the terrain.
     * {@code 116} still selects the bit-faithful 1.16 {@code GROUND_BLOCKS} list, byte-identical to
     * the pre-M21 behaviour, and is the value every existing golden vector was recorded with.
     * See {@code docs/research/50-all-block-palette.md} and {@code docs/research/65-modern-world.md}.
     */
    public static final String PALETTE_KEY = GeneratorSpec.PALETTE_KEY;

    /** Full system property name: {@code -Dinfinity.palette=116} restores the 1.16 pool. */
    public static final String PALETTE_PROPERTY = GeneratorSpec.PALETTE_PROPERTY;

    /**
     * Config key of the {@code SAFE_BLOCKS} palette selector ({@code infinity.palette.safe}).
     *
     * <p>Independent of {@link #PALETTE_KEY}. <b>M65: {@code all} is the default</b>, i.e.
     * {@link GeneratorSpec#safePool()} is the 26.3 list (1200 entries, {@code air} first), which is
     * where {@code BlockStateProvider#random}, the shape materials and the random-feature materials are
     * drawn from; {@code 116} keeps the 1.16 {@code SAFE_BLOCKS} list for bit-faithful runs.
     */
    public static final String SAFE_PALETTE_KEY = GeneratorSpec.SAFE_PALETTE_KEY;

    /** Full system property name: {@code -Dinfinity.palette.safe=116} restores the 1.16 pool. */
    public static final String SAFE_PALETTE_PROPERTY = GeneratorSpec.SAFE_PALETTE_PROPERTY;

    /**
     * Config key of the random-dimension structure pool (M36.3).
     *
     * <p><b>Default {@code all}.</b> Every generated biome draws <b>0–6</b> distinct structures from
     * one unified pool of 26.3 structure ids (the sixteen 1.16 types, the port's {@code infinity:ship},
     * and every modern structure family). There is no longer a separate 0–4 legacy draw and 0–2
     * modern supplement. {@code legacy} keeps only the 20w14 / 1.16 structures (0–4 draw) for
     * bit-faithful comparison and for old-world style generation.
     */
    public static final String STRUCTURE_POOL_KEY = "structurePool";

    /** Full system property name: {@code -Dinfinity.structurePool=legacy} restricts to 20w14-only. */
    public static final String STRUCTURE_POOL_PROPERTY = "infinity.structurePool";

    /** {@link #STRUCTURE_POOL_KEY} value: unified 0–6 pool over every 26.3 structure. */
    public static final String STRUCTURE_POOL_ALL = "all";

    /** {@link #STRUCTURE_POOL_KEY} value: only 20w14/1.16 structures, original 0–4 draw. */
    public static final String STRUCTURE_POOL_LEGACY = "legacy";

    /** Default structure pool: all 26.3 structures. */
    public static final String DEFAULT_STRUCTURE_POOL = STRUCTURE_POOL_ALL;

    /**
     * Config key of the random-dimension <b>feature</b> pool (M36.4).
     *
     * <p><b>Default {@code all}.</b> A generated biome keeps its 32 random 20w14 features and also
     * gets the resolved 26.3 modern features (2–4, {@code ModernFeatures}). {@code legacy} drops the
     * modern additions so the biome has exactly the 20w14∞ / 1.16 decoration (the 32 draws, golden
     * vectors unchanged).
     *
     * <p>Unlike {@link #STRUCTURE_POOL_KEY} there is no unified single draw: the 32 random features
     * <i>are</i> the 20w14 content and the modern list is additive by design, so the switch only
     * enables or disables the additions.
     */
    public static final String FEATURE_POOL_KEY = "featurePool";

    /** Full system property name: {@code -Dinfinity.featurePool=legacy} drops the modern features. */
    public static final String FEATURE_POOL_PROPERTY = "infinity.featurePool";

    /** {@link #FEATURE_POOL_KEY} value: 20w14 features + the 26.3 modern additions. */
    public static final String FEATURE_POOL_ALL = "all";

    /** {@link #FEATURE_POOL_KEY} value: only the 20w14 / 1.16 features. */
    public static final String FEATURE_POOL_LEGACY = "legacy";

    /** Default feature pool: all (20w14 + modern). */
    public static final String DEFAULT_FEATURE_POOL = FEATURE_POOL_ALL;

    /**
     * Both palette selectors default to the full 26.3 pools (M65).
     *
     * <p>{@value #DEFAULT_PALETTE} is {@link GeneratorSpec#PALETTE_ALL}: a fresh config file and a
     * config that does not mention the keys resolve to the every-26.3-block palettes.
     * {@code palette=116} / {@code palette.safe=116} stay fully supported and are what the
     * bit-faithful golden vectors, the 1.16 block pool tests and every pre-M65 world were produced
     * with. {@code GeneratorSpec} itself keeps {@code 116} as its registry-free fallback for a plain
     * JVM (unit tests, {@code tools/} programs) where no loader config exists - the loader default is
     * installed through the {@link GeneratorSpec.PaletteSource} bridge at mod init.
     */
    public static final String DEFAULT_PALETTE = GeneratorSpec.PALETTE_ALL;

    private static final String COMMENT = """
            # 20w14infinite port (M2b + M5a + M5b + M5c + performance)
            # How many recently visited dimensions get their ServerLevel pre-built at server start.
            # 0 disables the pre-build; every level is then created on demand by the getLevel hook.
            # renderSunMoon: per-dimension sun/moon size and tint (M5a).
            # renderFog: brightness-dependent fog colour base*(brightness*fogA+fogB) (M5b).
            # renderShade: per-face block shade from customShade (M5b).
            # renderLightmap: 16x16 RGB noise on the lightmap, sampled by lightmap UV (M5b/M5c).
            # renderTint: extra block/entity tint from tintVariants (M5c).
            # true = enabled; every hook only applies inside infinity:dim_<id> dimensions.
            # bookBoxStrict: true = restore 20w14's dead outer columns of the Book Box (default false).
            # endGatewayBeam: true = draw the end gateway purple beam in infinity dimensions
            #   (default false: a random dimension can hold many gateways and the beam is the most
            #   expensive block entity render pass in the game; the gateway block itself still works).
            # performanceGuard: true = watch the server MSPT and move players out of a dimension that
            #   keeps dragging the tick down (default true; /x or /infinity escape is the manual hatch).
            # performanceGuardMspt: average milliseconds-per-tick that counts as lagging (default 50).
            # performanceGuardTicks: consecutive laggy ticks before the guard acts (default 100).
            # worldgenSilentUpdates: true (default) = a block world generation places inside a random
            #   dimension never triggers gameplay side effects (no neighbour update, no onPlace, no
            #   block-entity removal hook). Generated water/lava stays put; a player edit or a cave
            #   spring tick flows like vanilla. false = raw 26.3 worldgen (A/B only).
            # worldgenSilentFluidTicks: true (default) = generation may only schedule a fluid tick
            #   for a single enclosed cave source (solid above+below, no same-fluid neighbour); surface
            #   springs, lakes/aquifers and geode water stay static until a player touches them.
            # unobservedDrops: true (default) = a block destroyed by water/support loss/self-destruct
            #   in a random dimension drops nothing only when no player of that dimension is within
            #   128 blocks; every observable drop (and all player mining) is unchanged.
            # gravityBlocksFreezeOnWorldgen: true (default) = a gravity block (sand/gravel/concrete
            #   powder/suspicious sand/dripstone) that world generation, chunk promotion or a legacy
            #   save scheduled to fall stays frozen, exactly like vanilla's generated floating sand;
            #   the first player/entity block edit next to it schedules a normal tick and it falls.
            #   This is the M36.8 root fix for the M36.7 28,559-entity avalanche.
            # gravityThawRadius: how far (blocks per axis) a player's block edit wakes frozen gravity
            #   blocks (default 3 = a 7x7x7 cube; 0 = only vanilla's six direct neighbours).
            # cactusIgnoresSupportChecks: true (default) = a generated cactus in a random dimension
            #   never checks its floor or its horizontal neighbours, so a dense cactus shape stays
            #   in place instead of popping into thousands of item entities.
            # idleDimensionLimit keeps 6 empty prewarmed random levels open. Set it to 0 to
            #   disable closing. Worlds are saved, never deleted. Active levels and tickets are excluded.
            # idleRandomDimensionFreeze: true (default) = a random dimension with no players skips
            #   block-entity ticks, entity ticks and random block/fluid ticks (chunk unloading still
            #   runs). Stops the million-bell block-entity walk measured on 2026-11-22.
            # shapeBlockEntityFallback: true (default) = a shape material that carries a block entity
            #   (bell/beehive/jukebox/enchanting table/...) becomes an opaque full block, so a shape
            #   cannot generate thousands of ticking block entities.
            # cleanupQuarantinedItems: true (default) = when the performance guard quarantines a
            #   dimension, discard the item entities left in it (cactus drops) and log the count.
            # fallingBlockMaxPerTick: last-resort cap of falling-block starts per random dimension per
            #   tick (default 256; 0 = unlimited). Kept as the M36.7 backstop for cascades a player
            #   actually starts; the freeze above is what prevents generation-side avalanches.
            # shapeMaxBlocks: block writes allowed per shape placement (default 4096; 0 = no cap).
            #   A 20w14 shape is a solid of radius up to 15 and 26.3 lights every block it writes.
            # shapeMaxCount: placements allowed per chunk for a shape feature (default 6; 0 = no cap).
            #   The 20w14 decorator can repeat a shape 10-49x per chunk.
            # slowChunkLogMs: log a WARN for a chunk whose decoration takes longer than this (250).
            # featureEstimateLog: log the per-dimension feature cost estimate on level build (true).
            # shapeOptimize: true = random-dimension shapes write only a shell of opaque full blocks
            #   (default true). A solid volume of flower pots/walls/panes is millions of visible quads
            #   (measured: 1-3 FPS, GPU 100 %, ~7 GB vertex buffers); the shell looks identical from
            #   outside. false = 20w14's literal solid volume.
            # columnModelMaxCount: placements allowed per chunk for a model-heavy column material
            #   (glass panes, walls, pots, ...; default 64, 0 = no cap). Random columns keep their
            #   material; only their density is bounded so a pane column cannot become thousands of models.
            # palette: block palette of a random dimension's terrain and 1/5 solid "liquid".
            #   all (default, M65) = every 26.3 block that can be terrain material (408 full-collision
            #   cubes), so the high-version content really appears in the terrain and any Bingo target
            #   that is walkable can become reachable.
            #   116 = the 1.16 GROUND_BLOCKS list, bit-faithful to 20w14 (and to every pre-M65 world
            #   and golden vector); kept for compatibility and A/B runs.
            #   See docs/research/50-all-block-palette.md and docs/research/65-modern-world.md.
            # palette.safe: palette of BlockStateProvider#random / shape / feature materials.
            #   all (default, M65) = the 26.3 list (1200 entries, air first). 116 = the 1.16
            #   SAFE_BLOCKS list. Independent of palette: either switch works on its own.
            # randomMobs.animalsAnyGround: true (default) = in a random infinity dimension any full
            #   solid block counts as #minecraft:animals_spawnable_on, so pigs/cows/sheep/chickens
            #   can spawn on the random ground (stone/planks/terracotta/...) instead of only on
            #   grass. The vanilla brightness check still applies. false = vanilla rule.
            # arrivalPortalSearch: true (default) = 20w14's arrival position: the place the nether
            #   portal of the corresponding position would stand (existing portals are reused, the
            #   4x5 frame spot is searched, then a relaxed "can stand here" spot). Read-only: a
            #   command/relay hop never places a portal, only a real portal trip does. false = the
            #   old SpawnFinder safe-point search, including its 3x3 stone platform fallback (A/B).
            # arrivalRandomY: true (default) = draw the arrival height per dimension id from a
            #   preset-dependent band (caves: the cave volume below the roof instead of the first
            #   floor under it; floating/noodle/void: the whole build height; surface: around the
            #   terrain). false = the old fixed anchor (caves at the roof, others at the surface).
            # randomAmbientSoundPool: true (default) = a generated biome's addition sound is drawn
            #   from the full 26.3 SoundEvent registry (any sound, like 1.16's Biome.random did).
            #   false = the legacy 13-entry ambient.* palette (compat/A-B; the server and the client
            #   must use the same value, because _generated biomes are rebuilt from the 1.16 id).
            # randomSoundscape: true (default) = about one generated biome in six gets its own
            #   deterministic random audio (audio/ambient_sounds loop/mood/additions and, more
            #   rarely, audio/background_music). Nether-like biomes reuse the vanilla nether
            #   ambience; others use cave/underwater ambience plus a rare any-SoundEvent addition.
            #   false = the biomes keep the vanilla inheritance (pre-M34 behaviour).
            # randomMobVariants: true (default) = naturally spawned creepers/skeleton horses/zombies
            #   in a random dimension deterministically get a variant (charged creeper / skeleton
            #   trap / door-breaking zombie), keyed by dimension id + biome oldId + entity type.
            #   false = vanilla base spawns. /summon, spawn eggs and spawners are never touched.
            # Verbose diagnostics are a system property only, meant for the startup script:
            #   -Dinfinity.debug.perf=true  -> chunk timings, build stages and top-cost features.
            #   -Dinfinity.debug.variants=true  -> the first applied mob variants per dimension.
            """;

    private static final BooleanSwitch SUN_MOON =
            new BooleanSwitch(RENDER_SUN_MOON_KEY, RENDER_SUN_MOON_PROPERTY);
    private static final BooleanSwitch FOG =
            new BooleanSwitch(RENDER_FOG_KEY, RENDER_FOG_PROPERTY);
    private static final BooleanSwitch SHADE =
            new BooleanSwitch(RENDER_SHADE_KEY, RENDER_SHADE_PROPERTY);
    private static final BooleanSwitch LIGHTMAP =
            new BooleanSwitch(RENDER_LIGHTMAP_KEY, RENDER_LIGHTMAP_PROPERTY);
    private static final BooleanSwitch TINT =
            new BooleanSwitch(RENDER_TINT_KEY, RENDER_TINT_PROPERTY);
    private static final BooleanSwitch BOOK_BOX_STRICT =
            new BooleanSwitch(BOOK_BOX_STRICT_KEY, BOOK_BOX_STRICT_PROPERTY, false);
    /** Off by default: see {@link #END_GATEWAY_BEAM_KEY}. */
    private static final BooleanSwitch END_GATEWAY_BEAM =
            new BooleanSwitch(END_GATEWAY_BEAM_KEY, END_GATEWAY_BEAM_PROPERTY, false);
    /** On by default: see {@link #WORLDGEN_SILENT_KEY}. */
    private static final BooleanSwitch WORLDGEN_SILENT =
            new BooleanSwitch(WORLDGEN_SILENT_KEY, WORLDGEN_SILENT_PROPERTY, true);
    /** On by default: see {@link #WORLDGEN_SILENT_FLUIDS_KEY}. */
    private static final BooleanSwitch WORLDGEN_SILENT_FLUIDS =
            new BooleanSwitch(WORLDGEN_SILENT_FLUIDS_KEY, WORLDGEN_SILENT_FLUIDS_PROPERTY, true);
    /** On by default: see {@link #GRAVITY_FREEZE_KEY}. */
    private static final BooleanSwitch GRAVITY_FREEZE =
            new BooleanSwitch(GRAVITY_FREEZE_KEY, GRAVITY_FREEZE_PROPERTY, true);

    /** On by default: see {@link #CACTUS_IGNORE_SUPPORT_KEY}. */
    private static final BooleanSwitch CACTUS_IGNORE_SUPPORT =
            new BooleanSwitch(CACTUS_IGNORE_SUPPORT_KEY, CACTUS_IGNORE_SUPPORT_PROPERTY, true);

    /** On by default: see {@link #IDLE_RANDOM_FREEZE_KEY}. */
    private static final BooleanSwitch IDLE_RANDOM_FREEZE =
            new BooleanSwitch(IDLE_RANDOM_FREEZE_KEY, IDLE_RANDOM_FREEZE_PROPERTY, true);

    /** On by default: see {@link #SHAPE_BLOCK_ENTITY_FALLBACK_KEY}. */
    private static final BooleanSwitch SHAPE_BLOCK_ENTITY_FALLBACK =
            new BooleanSwitch(SHAPE_BLOCK_ENTITY_FALLBACK_KEY,
                    SHAPE_BLOCK_ENTITY_FALLBACK_PROPERTY, true);

    /** On by default: see {@link #CLEANUP_QUARANTINED_ITEMS_KEY}. */
    private static final BooleanSwitch CLEANUP_QUARANTINED_ITEMS =
            new BooleanSwitch(CLEANUP_QUARANTINED_ITEMS_KEY, CLEANUP_QUARANTINED_ITEMS_PROPERTY, true);

    /**
     * M37: the entity-aware performance guard. See
     * {@link #PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY}.
     */
    private static final BooleanSwitch PERFORMANCE_GUARD_ENTITY_CLEANUP =
            new BooleanSwitch(PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY,
                    PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY, true);

    /** M37: host-agnostic, randomly-flavoured ore veins in random dimensions. */
    private static final BooleanSwitch RANDOM_DIMENSION_ORES =
            new BooleanSwitch(RANDOM_DIMENSION_ORES_KEY, RANDOM_DIMENSION_ORES_PROPERTY, true);

    /** M37: fossils may generate anywhere in the build box (including the air). */
    private static final BooleanSwitch FOSSIL_FLOATING =
            new BooleanSwitch(FOSSIL_FLOATING_KEY, FOSSIL_FLOATING_PROPERTY, true);

    /** M37: fossil overlay blocks become random ore blocks. */
    private static final BooleanSwitch FOSSIL_RANDOM_ORES =
            new BooleanSwitch(FOSSIL_DIAMONDS_KEY, FOSSIL_DIAMONDS_PROPERTY, true);

    /**
     * M38: release the permanent forced tickets of an idle random dimension.
     *
     * <p><b>Default {@code true}, verified on the live server on 2026-11-23.</b> A dimension created
     * with {@code /infinity goto} held one forced ticket; after 600 empty ticks the releaser removed
     * it and the diagnostic reported
     * {@code releasedByM38=1 forcedTickets=0 ... chunks=0 forced=0 idleReleased=true}, with
     * {@code /execute in <dim> run forceload query} answering "No force loaded chunks were found".
     *
     * <p>Earlier in that round the feature looked broken: every tick-driven counter appeared frozen
     * and the release never fired. The cause was <b>not</b> this code - the server has
     * {@code pause-when-empty-seconds=60} in {@code server.properties}, so a server with no players
     * stops ticking 60 s after the last one leaves, and a paused server never runs the hook. The
     * verification has to be done with a player (or a carpet fake player) online.
     */
    /** M38: hot-path radii, memoised because updateShape/fluid ticks call them constantly. */
    private static final IntSwitch WORLDGEN_FREEZE_RADIUS = new IntSwitch(
            WORLDGEN_FREEZE_RADIUS_KEY, WORLDGEN_FREEZE_RADIUS_PROPERTY,
            DEFAULT_WORLDGEN_FREEZE_RADIUS, 0, MAX_WORLDGEN_FREEZE_RADIUS);

    private static final IntSwitch GRAVITY_FREEZE_RADIUS = new IntSwitch(
            GRAVITY_FREEZE_RADIUS_KEY, GRAVITY_FREEZE_RADIUS_PROPERTY,
            DEFAULT_GRAVITY_FREEZE_RADIUS, 0, MAX_GRAVITY_FREEZE_RADIUS);

    // These used to parse the entire properties file on every server tick, block edit
    // and falling block. As with the freeze radii, resolve once per JVM.
    private static final IntSwitch IDLE_LEVEL_LIMIT = new IntSwitch(
            IDLE_LEVEL_LIMIT_KEY, "infinity." + IDLE_LEVEL_LIMIT_KEY, DEFAULT_IDLE_LEVEL_LIMIT, 0, 1024);
    private static final IntSwitch IDLE_RELEASE_TICKS = new IntSwitch(
            IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY, IDLE_FORCED_CHUNK_RELEASE_TICKS_PROPERTY,
            DEFAULT_IDLE_FORCED_CHUNK_RELEASE_TICKS, 1, MAX_IDLE_FORCED_CHUNK_RELEASE_TICKS);
    private static final IntSwitch FALLING_BUDGET = new IntSwitch(
            FALLING_BLOCK_MAX_PER_TICK_KEY, FALLING_BLOCK_MAX_PER_TICK_PROPERTY,
            DEFAULT_FALLING_BLOCK_MAX_PER_TICK, 0, MAX_FALLING_BLOCK_MAX_PER_TICK);
    private static final IntSwitch THAW_RADIUS = new IntSwitch(
            GRAVITY_THAW_RADIUS_KEY, GRAVITY_THAW_RADIUS_PROPERTY,
            DEFAULT_GRAVITY_THAW_RADIUS, 0, MAX_GRAVITY_THAW_RADIUS);

    /** M38: generated blocks/fluids of a random dimension stay static until observed. */
    private static final BooleanSwitch WORLDGEN_UPDATE_FREEZE =
            new BooleanSwitch(WORLDGEN_UPDATE_FREEZE_KEY, WORLDGEN_UPDATE_FREEZE_PROPERTY, true);

    private static final BooleanSwitch RELEASE_IDLE_FORCED_CHUNKS =
            new BooleanSwitch(RELEASE_IDLE_FORCED_CHUNKS_KEY, RELEASE_IDLE_FORCED_CHUNKS_PROPERTY,
                    true);

    /** M37: chorus plants grow on end-stone surfaces in random dimensions. */
    private static final BooleanSwitch CHORUS_ON_END_STONE =
            new BooleanSwitch(CHORUS_ON_END_STONE_KEY, CHORUS_ON_END_STONE_PROPERTY, true);

    /** M37: the M28 noodle template kind (was a system property only before M37). */
    private static final BooleanSwitch NOODLE_DIMENSIONS =
            new BooleanSwitch(NOODLE_DIMENSIONS_KEY, NOODLE_DIMENSIONS_PROPERTY, true);

    /** M37: the new line/plane template kind. */
    private static final BooleanSwitch LINE_PLANE_DIMENSIONS =
            new BooleanSwitch(LINE_PLANE_DIMENSIONS_KEY, LINE_PLANE_DIMENSIONS_PROPERTY, true);
    /** On by default: see {@link #UNOBSERVED_DROPS_KEY}. */
    private static final BooleanSwitch UNOBSERVED_DROPS =
            new BooleanSwitch(UNOBSERVED_DROPS_KEY, UNOBSERVED_DROPS_PROPERTY, true);
    private static final BooleanSwitch PERFORMANCE_GUARD =
            new BooleanSwitch(PERFORMANCE_GUARD_KEY, PERFORMANCE_GUARD_PROPERTY, true);
    /** Per-dimension feature cost estimate on level build (default on: one line per build). */
    private static final BooleanSwitch FEATURE_ESTIMATE =
            new BooleanSwitch(FEATURE_ESTIMATE_LOG_KEY, FEATURE_ESTIMATE_LOG_PROPERTY, true);
    /** Verbose performance diagnostics; {@code -Dinfinity.debug.perf=true} turns them on. */
    private static final BooleanSwitch PERF_DEBUG =
            new BooleanSwitch(PERF_DEBUG_KEY, PERF_DEBUG_PROPERTY, false);

    /** On by default: see {@link #SHAPE_OPTIMIZE_KEY}. */
    private static final BooleanSwitch SHAPE_OPTIMIZE =
            new BooleanSwitch(SHAPE_OPTIMIZE_KEY, SHAPE_OPTIMIZE_PROPERTY, true);

    /** On by default: see {@link #REPAIR_LEGACY_MODEL_SURFACES_KEY}. */
    private static final BooleanSwitch REPAIR_LEGACY_MODEL_SURFACES =
            new BooleanSwitch(REPAIR_LEGACY_MODEL_SURFACES_KEY,
                    REPAIR_LEGACY_MODEL_SURFACES_PROPERTY, true);

    /** On by default: see {@link #ARRIVAL_PORTAL_SEARCH_KEY}. */
    private static final BooleanSwitch ARRIVAL_PORTAL_SEARCH =
            new BooleanSwitch(ARRIVAL_PORTAL_SEARCH_KEY, ARRIVAL_PORTAL_SEARCH_PROPERTY, true);

    /** On by default: see {@link #ARRIVAL_RANDOM_Y_KEY}. */
    private static final BooleanSwitch ARRIVAL_RANDOM_Y =
            new BooleanSwitch(ARRIVAL_RANDOM_Y_KEY, ARRIVAL_RANDOM_Y_PROPERTY, true);

    /** Off by default (faithful 20w14): see {@link #BED_AND_ANCHOR_RESPAWN_KEY}. */
    private static final BooleanSwitch BED_AND_ANCHOR_RESPAWN =
            new BooleanSwitch(BED_AND_ANCHOR_RESPAWN_KEY, BED_AND_ANCHOR_RESPAWN_PROPERTY, false);

    /**
     * Gated drop-site diagnostics; {@code -Dinfinity.debug.drops=true} logs the first
     * {@code Block#dropResources} call of every distinct call site together with its stack.
     *
     * <p>Used to find the per-chunk item burst that fluid freezing and silent pops removed (see
     * {@code docs/research/34-drop-suppression.md}); it stays in the tree as a diagnostic switch and
     * is off by default, so a future regression can be traced without a rebuild.
     */
    private static final BooleanSwitch DROP_DEBUG =
            new BooleanSwitch("debugDrops", "infinity.debug.drops", false);

    /**
     * 随机维度被动生物规则（默认 {@code true}）。
     *
     * <p>见 {@link #ANIMALS_ANY_GROUND_KEY}；由 {@code AnimalSpawnRulesMixin} 在
     * {@code Animal#checkAnimalSpawnRules} 返回 {@code false} 时重新判定。
     */
    private static final BooleanSwitch ANIMALS_ANY_GROUND =
            new BooleanSwitch(ANIMALS_ANY_GROUND_KEY, ANIMALS_ANY_GROUND_PROPERTY, true);

    /** 群系附加音效映射池（默认全量注册表）；见 {@link #RANDOM_AMBIENT_SOUND_POOL_KEY}。 */
    private static final BooleanSwitch RANDOM_AMBIENT_SOUND_POOL =
            new BooleanSwitch(RANDOM_AMBIENT_SOUND_POOL_KEY, RANDOM_AMBIENT_SOUND_POOL_PROPERTY, true);

    /** 维度级随机音效/音乐（默认开）；见 {@link #RANDOM_SOUNDSCAPE_KEY}。 */
    private static final BooleanSwitch RANDOM_SOUNDSCAPE =
            new BooleanSwitch(RANDOM_SOUNDSCAPE_KEY, RANDOM_SOUNDSCAPE_PROPERTY, true);

    /** 自然生成生物变种随机化（默认开）；见 {@link #RANDOM_MOB_VARIANTS_KEY}。 */
    private static final BooleanSwitch RANDOM_MOB_VARIANTS =
            new BooleanSwitch(RANDOM_MOB_VARIANTS_KEY, RANDOM_MOB_VARIANTS_PROPERTY, true);

    /** 变种诊断日志（{@code -Dinfinity.debug.variants=true}，默认关）。 */
    private static final BooleanSwitch VARIANT_DEBUG =
            new BooleanSwitch(VARIANT_DEBUG_KEY, VARIANT_DEBUG_PROPERTY, false);

    /** Ground/liquid palette selector ({@code 116} or {@code all}); see {@link #PALETTE_KEY}. */
    private static final StringChoice PALETTE =
            new StringChoice(PALETTE_KEY, PALETTE_PROPERTY, DEFAULT_PALETTE);

    /** {@code SAFE_BLOCKS} palette selector ({@code 116} or {@code all}). */
    private static final StringChoice SAFE_PALETTE =
            new StringChoice(SAFE_PALETTE_KEY, SAFE_PALETTE_PROPERTY, DEFAULT_PALETTE);

    /** Structure pool selector ({@code all} or {@code legacy}); see {@link #STRUCTURE_POOL_KEY}. */
    private static final StringChoice STRUCTURE_POOL =
            new StringChoice(STRUCTURE_POOL_KEY, STRUCTURE_POOL_PROPERTY, DEFAULT_STRUCTURE_POOL);

    /** Feature pool selector ({@code all} or {@code legacy}); see {@link #FEATURE_POOL_KEY}. */
    private static final StringChoice FEATURE_POOL =
            new StringChoice(FEATURE_POOL_KEY, FEATURE_POOL_PROPERTY, DEFAULT_FEATURE_POOL);

    static {
        // The core has no Fabric dependency (the golden vectors must run on a plain JVM), so the
        // config file reaches it through this bridge. Loading this class installs it; every server
        // start does so at SERVER_STARTED (restoreLevels()), before any level is built.
        GeneratorSpec.paletteSource(new GeneratorSpec.PaletteSource() {
            @Override
            public String value(String key) {
                if (PALETTE_KEY.equals(key)) {
                    return palette();
                }
                if (SAFE_PALETTE_KEY.equals(key)) {
                    return safePalette();
                }
                return null;
            }
        });
    }

    private InfinityConfig() {}

    /** The effective number of levels to pre-build, already clamped. */
    public static int restoreLevels() {
        Integer property = parseInt(System.getProperty(RESTORE_LEVELS_PROPERTY));
        if (property != null) {
            return clamp(property, "system property " + RESTORE_LEVELS_PROPERTY);
        }
        Integer fromFile = parseInt(readFileProperty(RESTORE_LEVELS_KEY));
        if (fromFile != null) {
            return clamp(fromFile, "config/infinity.properties");
        }
        return DEFAULT_RESTORE_LEVELS;
    }

    /** Whether the M5a sun/moon hook is active (default {@code true}). */
    public static boolean renderSunMoon() {
        return SUN_MOON.get();
    }

    /** Whether the M5b brightness-dependent fog colour is active (default {@code true}). */
    public static boolean renderFog() {
        return FOG.get();
    }

    /** Whether the M5b per-face block shade is active (default {@code true}). */
    public static boolean renderShade() {
        return SHADE.get();
    }

    /** Whether the M5b lightmap noise is active (default {@code true}). */
    public static boolean renderLightmap() {
        return LIGHTMAP.get();
    }

    /** Whether the M5c extra block/entity tint is active (default {@code true}). */
    public static boolean renderTint() {
        return TINT.get();
    }

    /**
     * Whether the Book Box keeps 20w14's dead outer columns.
     *
     * <p>{@code false} (the default) gives a book from every column; {@code true} restores the
     * original {@code 0 < j < 15} check.
     */
    public static boolean bookBoxStrict() {
        return BOOK_BOX_STRICT.get();
    }

    /**
     * Whether the end gateway purple beam is drawn (default {@code false}).
     *
     * <p>Deliberately inverted compared to every other render hook: the beam is disabled unless it is
     * explicitly requested, because a random dimension may contain dozens of gateways and each one is
     * a separate translucent render pass per frame.
     */
    public static boolean renderEndGatewayBeam() {
        return END_GATEWAY_BEAM.get();
    }

    /** Whether the server-side performance guard is armed (default {@code true}). */
    public static boolean performanceGuardEnabled() {
        return PERFORMANCE_GUARD.get();
    }

    /**
     * Whether world-generation writes into a live chunk are silent inside random
     * {@code infinity:dim_<id>} dimensions (default {@code true}). See
     * {@link #WORLDGEN_SILENT_KEY}.
     */
    public static boolean worldgenSilentUpdates() {
        return WORLDGEN_SILENT.get();
    }

    /**
     * Whether generation-time fluid ticks are filtered to cave springs only (default {@code true}).
     * See {@link #WORLDGEN_SILENT_FLUIDS_KEY}.
     */
    public static boolean worldgenSilentFluidTicks() {
        return WORLDGEN_SILENT_FLUIDS.get();
    }

    /**
     * Whether generation-time and promotion-time gravity-block ticks are frozen inside random
     * dimensions (default {@code true}). See {@link #GRAVITY_FREEZE_KEY}.
     */
    public static boolean gravityBlocksFreezeOnWorldgen() {
        return GRAVITY_FREEZE.get();
    }

    /**
     * How far (in blocks per axis) a player's block edit wakes frozen gravity blocks, clipped to
     * 0..{@value #MAX_GRAVITY_THAW_RADIUS}; {@code 0} leaves vanilla's six-neighbour wake only.
     * See {@link #GRAVITY_THAW_RADIUS_KEY}.
     */
    public static int gravityThawRadius() {
        return THAW_RADIUS.get();
    }

    /**
     * The radius inside which a falling block of a random dimension is allowed to fall; {@code 0}
     * disables the positional backstop. See {@link #GRAVITY_FREEZE_RADIUS_KEY}.
     */
    public static int gravityFreezeRadius() {
        return GRAVITY_FREEZE_RADIUS.get();
    }

    /**
     * Whether generated blocks and fluids of a random dimension stay static until a player is near
     * (default {@code true}). See {@link #WORLDGEN_UPDATE_FREEZE_KEY}.
     */
    public static boolean worldgenUpdateFreeze() {
        return WORLDGEN_UPDATE_FREEZE.get();
    }

    /**
     * The radius inside which generated blocks and fluids behave normally; {@code 0} disables the
     * freeze. See {@link #WORLDGEN_FREEZE_RADIUS_KEY}.
     */
    public static int worldgenFreezeRadius() {
        return WORLDGEN_FREEZE_RADIUS.get();
    }

    /** Whether {@code CactusBlock#canSurvive} always returns true in random dimensions. */
    public static boolean cactusIgnoresSupportChecks() {
        return CACTUS_IGNORE_SUPPORT.get();
    }

    /** Whether random dimensions with no players skip block-entity/entity/random-block ticks. */
    public static boolean idleRandomDimensionFreeze() {
        return IDLE_RANDOM_FREEZE.get();
    }

    /** Whether shape materials that carry a block entity fall back to an opaque full block. */
    public static boolean shapeBlockEntityFallback() {
        return SHAPE_BLOCK_ENTITY_FALLBACK.get();
    }

    /** Whether a quarantined dimension's item entities are discarded. */
    public static boolean cleanupQuarantinedItems() {
        return CLEANUP_QUARANTINED_ITEMS.get();
    }

    /**
     * Whether the performance guard cleans bulk item/falling-block entities instead of moving the
     * players out when the lag is caused by them (default {@code true}). See
     * {@link #PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY}.
     */
    public static boolean performanceGuardEntityCleanup() {
        return PERFORMANCE_GUARD_ENTITY_CLEANUP.get();
    }

    /**
     * Number of {@code ItemEntity} + {@code FallingBlockEntity} in the lagging dimension above which
     * the guard cleans them instead of migrating the players, clamped to
     * 0..{@value #MAX_PERFORMANCE_GUARD_ENTITY_THRESHOLD}. See
     * {@link #PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY}.
     */
    public static int performanceGuardEntityThreshold() {
        return integerSetting(PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY,
                PERFORMANCE_GUARD_ENTITY_THRESHOLD_PROPERTY,
                DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD, 0,
                MAX_PERFORMANCE_GUARD_ENTITY_THRESHOLD);
    }

    /**
     * Radius around a player inside which dropped items are kept by the guard's entity cleanup,
     * clamped to 0..{@value #MAX_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS}. See
     * {@link #PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY}.
     */
    public static int performanceGuardEntityKeepRadius() {
        return integerSetting(PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY,
                PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_PROPERTY,
                DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS, 0,
                MAX_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS);
    }

    /**
     * Whether random dimensions get a host-agnostic, randomly-flavoured ore pass (default
     * {@code true}). See {@link #RANDOM_DIMENSION_ORES_KEY}.
     */
    public static boolean randomDimensionOres() {
        return RANDOM_DIMENSION_ORES.get();
    }

    /**
     * Whether the legacy fossil feature may place anywhere in the build box instead of only below
     * the surface (default {@code true}). See {@link #FOSSIL_FLOATING_KEY}.
     */
    public static boolean fossilFloating() {
        return FOSSIL_FLOATING.get();
    }

    /**
     * Whether a fossil's coal overlay becomes a random ore block (default {@code true}). See
     * {@link #FOSSIL_DIAMONDS_KEY}.
     */
    public static boolean fossilDiamonds() {
        return FOSSIL_RANDOM_ORES.get();
    }

    /**
     * Whether the forced tickets of an idle random dimension are released (default {@code true},
     * verified live; see {@link #RELEASE_IDLE_FORCED_CHUNKS_KEY}).
     */
    public static boolean releaseIdleForcedChunks() {
        return RELEASE_IDLE_FORCED_CHUNKS.get();
    }

    /**
     * How many consecutive empty ticks a random dimension needs before its forced tickets are
     * released, clamped to 1..{@value #MAX_IDLE_FORCED_CHUNK_RELEASE_TICKS}. See
     * {@link #IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY}.
     */
    public static int idleForcedChunkReleaseTicks() {
        return IDLE_RELEASE_TICKS.get();
    }

    public static int idleDimensionLimit() {
        return IDLE_LEVEL_LIMIT.get();
    }

    /** Whether chorus plants attempt to grow on end-stone surfaces (default {@code true}). */
    public static boolean chorusOnEndStone() {
        return CHORUS_ON_END_STONE.get();
    }

    /**
     * Whether 1 random dimension in 32 is the M28 noodle template kind (default {@code true}).
     * See {@link #NOODLE_DIMENSIONS_KEY}.
     */
    public static boolean noodleDimensions() {
        return NOODLE_DIMENSIONS.get();
    }

    /**
     * Whether 1 random dimension in 32 is the M37 line/plane template kind (default {@code true}).
     * See {@link #LINE_PLANE_DIMENSIONS_KEY}.
     */
    public static boolean linePlaneDimensions() {
        return LINE_PLANE_DIMENSIONS.get();
    }

    /**
     * Whether item entities are skipped when no player is within
     * {@link net.jhjack.infinity.server.UnobservedDrops#DISTANCE} blocks of a block destroyed as a
     * side effect (default {@code true}). See {@link #UNOBSERVED_DROPS_KEY}.
     */
    public static boolean unobservedDrops() {
        return UNOBSERVED_DROPS.get();
    }

    /**
     * 随机维度里是否把「脚下任意完整固体方块」当作 {@code #minecraft:animals_spawnable_on}
     * （默认 {@code true}）。
     *
     * <p>只影响 {@code infinity:dim_<id>} 的随机维度：{@code AnimalSpawnRulesMixin} 用它放宽原版
     * 群系 tag 检查，亮度检查保持不变。见 {@link #ANIMALS_ANY_GROUND_KEY}。
     */
    public static boolean animalsAnyGround() {
        return ANIMALS_ANY_GROUND.get();
    }

    /**
     * Whether a generated biome's addition sound is drawn from the full 26.3 {@code SoundEvent}
     * registry (default {@code true}) instead of the legacy 13 {@code ambient.*} palette
     * ({@code false}). See {@link #RANDOM_AMBIENT_SOUND_POOL_KEY}.
     */
    public static boolean randomAmbientSoundPool() {
        return RANDOM_AMBIENT_SOUND_POOL.get();
    }

    /**
     * Whether random {@code infinity:dim_<id>} dimension types carry a random dimension-level
     * soundscape (ambient sounds, background music, music volume; default {@code true}).
     * See {@link #RANDOM_SOUNDSCAPE_KEY}.
     */
    public static boolean randomSoundscape() {
        return RANDOM_SOUNDSCAPE.get();
    }

    /**
     * Whether naturally spawned mobs in a random dimension get their random variant
     * (charged creeper / skeleton-horse trap / zombie that breaks doors; default {@code true}).
     * See {@link #RANDOM_MOB_VARIANTS_KEY}.
     */
    public static boolean randomMobVariants() {
        return RANDOM_MOB_VARIANTS.get();
    }

    /** Whether {@code -Dinfinity.debug.variants=true} logs the applied mob variants. */
    public static boolean variantDebug() {
        return VARIANT_DEBUG.get();
    }

    /**
     * The average ticks-per-tick, in milliseconds, that counts as "the server is lagging".
     *
     * <p>Read once per server session by {@code PerformanceGuard} (not per tick), so a config file is
     * never touched from the hot path. Clamped to
     * {@value #MIN_PERFORMANCE_GUARD_MSPT}..{@value #MAX_PERFORMANCE_GUARD_MSPT}; a non-numeric value
     * falls through to the next source, like every other key here.
     */
    public static double performanceGuardMspt() {
        Double property = parseDouble(PERFORMANCE_GUARD_MSPT_KEY,
                System.getProperty(PERFORMANCE_GUARD_MSPT_PROPERTY));
        if (property != null) {
            return clampMspt(property, "system property " + PERFORMANCE_GUARD_MSPT_PROPERTY);
        }
        Double fromFile = parseDouble(PERFORMANCE_GUARD_MSPT_KEY,
                readFileProperty(PERFORMANCE_GUARD_MSPT_KEY));
        if (fromFile != null) {
            return clampMspt(fromFile, "config/infinity.properties");
        }
        return DEFAULT_PERFORMANCE_GUARD_MSPT;
    }

    /**
     * How many consecutive laggy ticks the guard needs before it acts (default
     * {@value #DEFAULT_PERFORMANCE_GUARD_TICKS}), clamped to
     * 1..{@value #MAX_PERFORMANCE_GUARD_TICKS}.
     */
    public static int performanceGuardTicks() {
        Integer property = parseInt(PERFORMANCE_GUARD_TICKS_KEY,
                System.getProperty(PERFORMANCE_GUARD_TICKS_PROPERTY));
        if (property != null) {
            return clampTicks(property, "system property " + PERFORMANCE_GUARD_TICKS_PROPERTY);
        }
        Integer fromFile = parseInt(PERFORMANCE_GUARD_TICKS_KEY,
                readFileProperty(PERFORMANCE_GUARD_TICKS_KEY));
        if (fromFile != null) {
            return clampTicks(fromFile, "config/infinity.properties");
        }
        return DEFAULT_PERFORMANCE_GUARD_TICKS;
    }

    /**
     * The ground/liquid palette selector: {@value #DEFAULT_PALETTE} or {@code 116}
     * (default {@value #DEFAULT_PALETTE}, i.e. the full 26.3 pool).
     *
     * <p>Read once per JVM (memoised like every other switch) and consulted by
     * {@code GeneratorSpec#groundPool()}; a value that is neither {@code 116} nor {@code all} falls
     * back to {@code 116} with one WARN from the core class (the bit-faithful pool, so a typo can
     * never change an already generated world into the new palette silently).
     */
    public static String palette() {
        return PALETTE.get();
    }

    /**
     * The {@code SAFE_BLOCKS} palette selector: {@value #DEFAULT_PALETTE} or {@code 116}
     * (default {@value #DEFAULT_PALETTE}, i.e. the full 26.3 pool). Independent of
     * {@link #palette()}.
     */
    public static String safePalette() {
        return SAFE_PALETTE.get();
    }

    /** The configured structure pool, lower-cased: {@code all} or {@code legacy}. */
    public static String structurePool() {
        return STRUCTURE_POOL.get().toLowerCase(java.util.Locale.ROOT);
    }

    /** Whether the unified all-structure pool is active (default; {@code false} for legacy). */
    public static boolean structurePoolAll() {
        String value = structurePool();
        return !(STRUCTURE_POOL_LEGACY.equals(value)
                || "20w14".equals(value)
                || "116".equals(value));
    }

    /** The configured feature pool, lower-cased: {@code all} or {@code legacy}. */
    public static String featurePool() {
        return FEATURE_POOL.get().toLowerCase(java.util.Locale.ROOT);
    }

    /** Whether the modern 26.3 features are added (default; {@code false} for legacy). */
    public static boolean featurePoolAll() {
        String value = featurePool();
        return !(FEATURE_POOL_LEGACY.equals(value)
                || "20w14".equals(value)
                || "116".equals(value));
    }

    /**
     * Both selectors in one line, for the startup log and {@code /infinity info}
     * ({@code palette=all palette.safe=all} by default; {@code palette=116 palette.safe=116} on a
     * bit-faithful run).
     */
    public static String paletteSummary() {
        return "palette=" + palette() + " palette.safe=" + safePalette();
    }

    /** {@code <config-dir>/infinity.properties}, creating it with defaults when missing. */
    public static Path configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("infinity.properties");
    }

    // ---------------------------------------------------------------------------------------
    // Shape cost caps / performance instrumentation
    // ---------------------------------------------------------------------------------------

    /**
     * Block writes allowed per {@code ShapeFeature} placement, clipped to
     * 0..{@value #MAX_SHAPE_MAX_BLOCKS}; {@code 0} disables the cap (20w14 behaviour).
     *
     * <p>Read once per JVM by {@code ShapeFeature#blockCap()}, never per block.
     */
    public static int shapeMaxBlocks() {
        return integerSetting(SHAPE_MAX_BLOCKS_KEY, SHAPE_MAX_BLOCKS_PROPERTY,
                DEFAULT_SHAPE_MAX_BLOCKS, 0, MAX_SHAPE_MAX_BLOCKS);
    }

    /**
     * {@code ShapeFeature} placements allowed per chunk, clipped to
     * 0..{@value #MAX_SHAPE_MAX_COUNT}; {@code 0} disables the cap.
     *
     * <p>Applied to the decorator's {@code CountPlacement} in {@code DrawContext#drawDecorated()},
     * once per draw, and memoised there.
     */
    public static int shapeMaxCount() {
        return integerSetting(SHAPE_MAX_COUNT_KEY, SHAPE_MAX_COUNT_PROPERTY,
                DEFAULT_SHAPE_MAX_COUNT, 0, MAX_SHAPE_MAX_COUNT);
    }

    /**
     * Falling-block starts allowed per dimension per tick, clipped to
     * 0..{@value #MAX_FALLING_BLOCK_MAX_PER_TICK}; {@code 0} disables the budget.
     *
     * <p>Read once per falling-block start by {@code FallingBlockGuard#overBudget}, i.e. only for
     * blocks that are already about to fall.
     */
    public static int fallingBlockMaxPerTick() {
        return FALLING_BUDGET.get();
    }

    /**
     * Threshold in milliseconds above which {@code ChunkGenerator#applyBiomeDecoration} is logged at
     * WARN, clipped to 1..{@value #MAX_SLOW_CHUNK_LOG_MS}.
     */
    public static int slowChunkLogMs() {
        return integerSetting(SLOW_CHUNK_LOG_MS_KEY, SLOW_CHUNK_LOG_MS_PROPERTY,
                DEFAULT_SLOW_CHUNK_LOG_MS, 1, MAX_SLOW_CHUNK_LOG_MS);
    }

    /** Whether the per-dimension feature cost estimate is logged on level build (default true). */
    public static boolean featureEstimateLog() {
        return FEATURE_ESTIMATE.get();
    }

    /**
     * Whether random-dimension shapes are written as a shell of opaque full blocks
     * (default {@code true}). See {@link #SHAPE_OPTIMIZE_KEY}.
     */
    public static boolean shapeOptimize() {
        return SHAPE_OPTIMIZE.get();
    }

    /**
     * Whether a random dimension's arrival position is found by 20w14's portal-frame search
     * (default {@code true}). See {@link #ARRIVAL_PORTAL_SEARCH_KEY}.
     *
     * <p>The search is read-only: it never places a portal. {@code false} restores the old safe-point
     * search of {@code SpawnFinder} for A/B tests.
     */
    public static boolean arrivalPortalSearch() {
        return ARRIVAL_PORTAL_SEARCH.get();
    }

    /**
     * Whether the arrival height of a random dimension is drawn per dimension id
     * (default {@code true}). See {@link #ARRIVAL_RANDOM_Y_KEY}.
     *
     * <p>{@code false} pins the old anchor: a caves dimension at the roof, everything else at the
     * surface.
     */
    public static boolean arrivalRandomY() {
        return ARRIVAL_RANDOM_Y.get();
    }

    /**
     * Whether beds and respawn anchors may set a spawn point in a random dimension
     * (default {@code false} = faithful 20w14, both explode). See
     * {@link #BED_AND_ANCHOR_RESPAWN_KEY}.
     *
     * <p>When {@code true} the random dimension types use the overworld bed rule
     * ({@link net.minecraft.world.attribute.BedRule#CAN_SLEEP_WHEN_DARK}: a bed sets the spawn point
     * on use, sleeping still needs darkness) and enable the respawn anchor. Terrain and decoration are
     * unaffected.
     */
    public static boolean bedAndAnchorRespawn() {
        return BED_AND_ANCHOR_RESPAWN.get();
    }

    /**
     * Whether already-generated random-dimension chunks have their model-heavy surface repaired on
     * chunk load (default {@code true}). See {@link #REPAIR_LEGACY_MODEL_SURFACES_KEY}.
     */
    public static boolean repairLegacyModelSurfaces() {
        return REPAIR_LEGACY_MODEL_SURFACES.get();
    }

    /**
     * How many blocks below a column's topmost solid block the legacy-surface repair may rewrite
     * (default {@value #DEFAULT_REPAIR_LEGACY_MODEL_SURFACES_DEPTH}, 1..32).
     * See {@link #REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY}.
     */
    public static int repairLegacyModelSurfacesDepth() {
        return integerSetting(REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY,
                REPAIR_LEGACY_MODEL_SURFACES_DEPTH_PROPERTY,
                DEFAULT_REPAIR_LEGACY_MODEL_SURFACES_DEPTH, 1, 32);
    }

    /**
     * Placements allowed per chunk for a column whose material is model-heavy
     * (default {@value #DEFAULT_COLUMN_MODEL_MAX_COUNT}; {@code 0} = no cap).
     * See {@link #COLUMN_MODEL_MAX_COUNT_KEY}.
     */
    public static int columnModelMaxCount() {
        return integerSetting(COLUMN_MODEL_MAX_COUNT_KEY, COLUMN_MODEL_MAX_COUNT_PROPERTY,
                DEFAULT_COLUMN_MODEL_MAX_COUNT, 0, MAX_COLUMN_MODEL_MAX_COUNT);
    }

    /**
     * Whether the verbose performance diagnostics are enabled
     * ({@code -Dinfinity.debug.perf=true}, default {@code false}).
     *
     * <p>When on, the mod logs chunk decoration timings, build stage boundaries and the top-cost
     * features of every dimension even when they are below their thresholds. The property is the
     * documented switch for a startup script: add {@code -Dinfinity.debug.perf=true} to the JVM
     * arguments and the same run produces the full diagnostic trail.
     */
    public static boolean perfDebug() {
        return PERF_DEBUG.get();
    }

    /** Whether {@code -Dinfinity.debug.drops=true} logs where item entities are spawned from. */
    public static boolean dropDebug() {
        return DROP_DEBUG.get();
    }

    /**
     * One integer setting: system property first, then the config file, then {@code defaultValue},
     * clamped to {@code min}..{@code max}. A malformed value falls through to the next source, like
     * every other key.
     */
    private static int integerSetting(String key, String property, int defaultValue,
                                      int min, int max) {
        Integer fromProperty = parseInt(key, System.getProperty(property));
        if (fromProperty != null) {
            return clampInt(key, fromProperty, "system property " + property, min, max);
        }
        Integer fromFile = parseInt(key, readFileProperty(key));
        if (fromFile != null) {
            return clampInt(key, fromFile, "config/infinity.properties", min, max);
        }
        return defaultValue;
    }

    private static int clampInt(String key, int value, String source, int min, int max) {
        int clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            InfinityMod.LOGGER.warn("[config] {} gave {}={}; clamping to {}", source, key, value, clamped);
        }
        return clamped;
    }

    private static String readFileProperty(String key) {
        Path file = null;
        try {
            file = configFile();
            if (!Files.isRegularFile(file)) {
                writeDefaultFile(file);
                return null;
            }
            Properties properties = new Properties();
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            // A config file written by an older version does not mention the keys added later. They
            // resolve to their defaults either way; appending them once makes the option discoverable
            // instead of "documented only in the log".
            addMissingPerformanceKeys(file, properties);
            return properties.getProperty(key);
        } catch (Exception e) {
            // Deliberately broad: this also covers "there is no Fabric loader in this JVM" (a unit
            // test, or a tools/ program that happens to initialise this class). The switch then
            // resolves to its documented default instead of breaking worldgen.
            InfinityMod.LOGGER.warn("[config] could not read {} ({}); using the defaults",
                    file == null ? "config/infinity.properties" : file, e.toString());
            return null;
        }
    }

    /**
     * Appends the performance keys to a config file that predates them, with the same comments the
     * generated file carries.
     *
     * <p>{@code synchronized} because the client render thread and the server thread can both be the
     * first caller; the operation is one append and is a no-op once the keys exist.
     */
    private static synchronized void addMissingPerformanceKeys(Path file, Properties properties) {
        StringBuilder block = new StringBuilder();
        StringBuilder added = new StringBuilder();
        if (!properties.containsKey(END_GATEWAY_BEAM_KEY)) {
            block.append("# endGatewayBeam: draw the end gateway purple beam (a random dimension can "
                            + "hold many gateways; default false = beam off, block still works).")
                    .append(System.lineSeparator())
                    .append(END_GATEWAY_BEAM_KEY).append("=false").append(System.lineSeparator());
            added.append(END_GATEWAY_BEAM_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_KEY)) {
            block.append("# performanceGuard: move players out of a dimension that keeps the server "
                            + "below 20 TPS and quarantine it (default true).")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_KEY).append("=true").append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_KEY).append(' ');
        }
        if (!properties.containsKey(WORLDGEN_SILENT_KEY)) {
            block.append("# worldgenSilentUpdates: generation writes inside a random dimension never "
                            + "trigger neighbour updates/onPlace/loot (default true; false = raw 26.3).")
                    .append(System.lineSeparator())
                    .append(WORLDGEN_SILENT_KEY).append("=true").append(System.lineSeparator());
            added.append(WORLDGEN_SILENT_KEY).append(' ');
        }
        if (!properties.containsKey(WORLDGEN_SILENT_FLUIDS_KEY)) {
            block.append("# worldgenSilentFluidTicks: generation only schedules the tick of a single "
                            + "enclosed cave source; other generated fluids stay static (default true).")
                    .append(System.lineSeparator())
                    .append(WORLDGEN_SILENT_FLUIDS_KEY).append("=true").append(System.lineSeparator());
            added.append(WORLDGEN_SILENT_FLUIDS_KEY).append(' ');
        }
        if (!properties.containsKey(UNOBSERVED_DROPS_KEY)) {
            block.append("# unobservedDrops: skip item entities nobody can see (no player within 128 "
                            + "blocks, random dimensions only; default true).")
                    .append(System.lineSeparator())
                    .append(UNOBSERVED_DROPS_KEY).append("=true").append(System.lineSeparator());
            added.append(UNOBSERVED_DROPS_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_MSPT_KEY)) {
            block.append("# performanceGuardMspt: rolling average MSPT that counts as lagging "
                            + "(default ").append(formatDefaultMspt()).append(").")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_MSPT_KEY).append('=').append(formatDefaultMspt())
                    .append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_MSPT_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_TICKS_KEY)) {
            block.append("# performanceGuardTicks: consecutive laggy ticks before the guard acts "
                            + "(default ").append(DEFAULT_PERFORMANCE_GUARD_TICKS).append(").")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_TICKS_KEY).append('=')
                    .append(DEFAULT_PERFORMANCE_GUARD_TICKS).append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_TICKS_KEY).append(' ');
        }
        if (!properties.containsKey(SHAPE_MAX_BLOCKS_KEY)) {
            block.append("# shapeMaxBlocks: block writes allowed per shape placement "
                            + "(default ").append(DEFAULT_SHAPE_MAX_BLOCKS).append("; 0 = no cap).")
                    .append(System.lineSeparator())
                    .append(SHAPE_MAX_BLOCKS_KEY).append('=').append(DEFAULT_SHAPE_MAX_BLOCKS)
                    .append(System.lineSeparator());
            added.append(SHAPE_MAX_BLOCKS_KEY).append(' ');
        }
        if (!properties.containsKey(SHAPE_MAX_COUNT_KEY)) {
            block.append("# shapeMaxCount: placements allowed per chunk for a shape feature "
                            + "(default ").append(DEFAULT_SHAPE_MAX_COUNT).append("; 0 = no cap).")
                    .append(System.lineSeparator())
                    .append(SHAPE_MAX_COUNT_KEY).append('=').append(DEFAULT_SHAPE_MAX_COUNT)
                    .append(System.lineSeparator());
            added.append(SHAPE_MAX_COUNT_KEY).append(' ');
        }
        if (!properties.containsKey(SLOW_CHUNK_LOG_MS_KEY)) {
            block.append("# slowChunkLogMs: WARN threshold for one chunk's decoration "
                            + "(default ").append(DEFAULT_SLOW_CHUNK_LOG_MS).append(" ms).")
                    .append(System.lineSeparator())
                    .append(SLOW_CHUNK_LOG_MS_KEY).append('=').append(DEFAULT_SLOW_CHUNK_LOG_MS)
                    .append(System.lineSeparator());
            added.append(SLOW_CHUNK_LOG_MS_KEY).append(' ');
        }
        if (!properties.containsKey(FEATURE_ESTIMATE_LOG_KEY)) {
            block.append("# featureEstimateLog: log the per-dimension feature cost estimate on build "
                            + "(default true).")
                    .append(System.lineSeparator())
                    .append(FEATURE_ESTIMATE_LOG_KEY).append("=true").append(System.lineSeparator());
            added.append(FEATURE_ESTIMATE_LOG_KEY).append(' ');
        }
        if (!properties.containsKey(SHAPE_OPTIMIZE_KEY)) {
            block.append("# shapeOptimize: random-dimension shapes write only an opaque full-block "
                            + "shell (default true).")
                    .append(System.lineSeparator())
                    .append(SHAPE_OPTIMIZE_KEY).append("=true").append(System.lineSeparator());
            added.append(SHAPE_OPTIMIZE_KEY).append(' ');
        }
        if (!properties.containsKey(COLUMN_MODEL_MAX_COUNT_KEY)) {
            block.append("# columnModelMaxCount: placements per chunk for a model-heavy column "
                            + "material (default ").append(DEFAULT_COLUMN_MODEL_MAX_COUNT)
                    .append("; 0 = no cap).")
                    .append(System.lineSeparator())
                    .append(COLUMN_MODEL_MAX_COUNT_KEY).append('=')
                    .append(DEFAULT_COLUMN_MODEL_MAX_COUNT).append(System.lineSeparator());
            added.append(COLUMN_MODEL_MAX_COUNT_KEY).append(' ');
        }
        if (!properties.containsKey(REPAIR_LEGACY_MODEL_SURFACES_KEY)) {
            block.append("# repairLegacyModelSurfaces: repair the model-heavy surface of already "
                            + "generated random dimensions when their chunks load (default true; "
                            + "the repair is deterministic and only touches the surface band).")
                    .append(System.lineSeparator())
                    .append(REPAIR_LEGACY_MODEL_SURFACES_KEY).append("=true")
                    .append(System.lineSeparator());
            added.append(REPAIR_LEGACY_MODEL_SURFACES_KEY).append(' ');
        }
        if (!properties.containsKey(REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY)) {
            block.append("# repairLegacyModelSurfacesDepth: how many blocks below the topmost solid "
                            + "block may be repaired (default ")
                    .append(DEFAULT_REPAIR_LEGACY_MODEL_SURFACES_DEPTH).append(").")
                    .append(System.lineSeparator())
                    .append(REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY).append('=')
                    .append(DEFAULT_REPAIR_LEGACY_MODEL_SURFACES_DEPTH).append(System.lineSeparator());
            added.append(REPAIR_LEGACY_MODEL_SURFACES_DEPTH_KEY).append(' ');
        }
        if (!properties.containsKey(PALETTE_KEY)) {
            block.append("# palette: block palette of a random dimension (all = every 26.3 terrain "
                            + "block, the default; 116 = the 1.16 GROUND_BLOCKS list).")
                    .append(System.lineSeparator())
                    .append(PALETTE_KEY).append('=').append(DEFAULT_PALETTE)
                    .append(System.lineSeparator());
            added.append(PALETTE_KEY).append(' ');
        }
        if (!properties.containsKey(SAFE_PALETTE_KEY)) {
            block.append("# palette.safe: block palette of the decorative/feature materials "
                            + "(all = every 26.3 block, the default; 116 = the 1.16 SAFE_BLOCKS list).")
                    .append(System.lineSeparator())
                    .append(SAFE_PALETTE_KEY).append('=').append(DEFAULT_PALETTE)
                    .append(System.lineSeparator());
            added.append(SAFE_PALETTE_KEY).append(' ');
        }
        if (!properties.containsKey(STRUCTURE_POOL_KEY)) {
            block.append("# structurePool: all (default) = every generated biome draws 0-6 distinct "
                            + "structures from the unified 26.3 pool; legacy = only 20w14/1.16 "
                            + "structures (original 0-4 draw).")
                    .append(System.lineSeparator())
                    .append(STRUCTURE_POOL_KEY).append('=').append(DEFAULT_STRUCTURE_POOL)
                    .append(System.lineSeparator());
            added.append(STRUCTURE_POOL_KEY).append(' ');
        }
        if (!properties.containsKey(CACTUS_IGNORE_SUPPORT_KEY)) {
            block.append("# cactusIgnoresSupportChecks: true (default) = a generated cactus in a "
                            + "random dimension never checks its floor or neighbours; false = vanilla.")
                    .append(System.lineSeparator())
                    .append(CACTUS_IGNORE_SUPPORT_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(CACTUS_IGNORE_SUPPORT_KEY).append(' ');
        }
        if (!properties.containsKey(WORLDGEN_UPDATE_FREEZE_KEY)) {
            block.append("# worldgenUpdateFreeze: true (default) = a generated support-dependent "
                            + "block (carpet/door/lantern/...) never pops off and generated water/lava "
                            + "never spreads while no player is near; false = raw 26.3 behaviour.")
                    .append(System.lineSeparator())
                    .append(WORLDGEN_UPDATE_FREEZE_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(WORLDGEN_UPDATE_FREEZE_KEY).append(' ');
        }
        if (!properties.containsKey(WORLDGEN_FREEZE_RADIUS_KEY)) {
            block.append("# worldgenFreezeRadius: how close a player must be for generated blocks and "
                            + "fluids to behave normally (default ")
                    .append(DEFAULT_WORLDGEN_FREEZE_RADIUS).append("; 0 = no freeze).")
                    .append(System.lineSeparator())
                    .append(WORLDGEN_FREEZE_RADIUS_KEY).append('=')
                    .append(DEFAULT_WORLDGEN_FREEZE_RADIUS).append(System.lineSeparator());
            added.append(WORLDGEN_FREEZE_RADIUS_KEY).append(' ');
        }
        if (!properties.containsKey(GRAVITY_FREEZE_RADIUS_KEY)) {
            block.append("# gravityFreezeRadius: a falling block in a random dimension stays frozen "
                            + "unless a player is within this many blocks (default ")
                    .append(DEFAULT_GRAVITY_FREEZE_RADIUS)
                    .append("; 0 = no positional backstop). Closes the schedule-path gap that let "
                            + "6k-16k falling entities spawn during the 2026-11-23 stress test.")
                    .append(System.lineSeparator())
                    .append(GRAVITY_FREEZE_RADIUS_KEY).append('=')
                    .append(DEFAULT_GRAVITY_FREEZE_RADIUS).append(System.lineSeparator());
            added.append(GRAVITY_FREEZE_RADIUS_KEY).append(' ');
        }
        if (!properties.containsKey(IDLE_LEVEL_LIMIT_KEY)) {
            block.append("# Retain this many idle prewarmed levels in memory. 0 disables closing.")
                    .append(System.lineSeparator()).append(IDLE_LEVEL_LIMIT_KEY).append('=')
                    .append(DEFAULT_IDLE_LEVEL_LIMIT).append(System.lineSeparator());
            added.append(IDLE_LEVEL_LIMIT_KEY).append(' ');
        }
        if (!properties.containsKey(IDLE_RANDOM_FREEZE_KEY)) {
            block.append("# idleRandomDimensionFreeze: true (default) = a random dimension with no "
                            + "players skips block-entity/entity/random-block ticks.")
                    .append(System.lineSeparator())
                    .append(IDLE_RANDOM_FREEZE_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(IDLE_RANDOM_FREEZE_KEY).append(' ');
        }
        if (!properties.containsKey(SHAPE_BLOCK_ENTITY_FALLBACK_KEY)) {
            block.append("# shapeBlockEntityFallback: true (default) = shape blocks that carry a "
                            + "block entity become an opaque full block.")
                    .append(System.lineSeparator())
                    .append(SHAPE_BLOCK_ENTITY_FALLBACK_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(SHAPE_BLOCK_ENTITY_FALLBACK_KEY).append(' ');
        }
        if (!properties.containsKey(CLEANUP_QUARANTINED_ITEMS_KEY)) {
            block.append("# cleanupQuarantinedItems: true (default) = discard the item entities of a "
                            + "dimension when the performance guard quarantines it.")
                    .append(System.lineSeparator())
                    .append(CLEANUP_QUARANTINED_ITEMS_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(CLEANUP_QUARANTINED_ITEMS_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY)) {
            block.append("# performanceGuardEntityCleanup: true (default) = when a random dimension "
                            + "lags the server and the dimension holds more than "
                            + "performanceGuardEntityThreshold item/falling-block entities, clean those "
                            + "entities instead of moving the players out; a lag that survives the "
                            + "cleanup still migrates the players like before.")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY)) {
            block.append("# performanceGuardEntityThreshold: item + falling-block entity count that "
                            + "counts as \"lag caused by bulk entities\" and triggers the cleanup "
                            + "instead of the player migration (default ")
                    .append(DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD).append(").")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY).append('=')
                    .append(DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD)
                    .append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY).append(' ');
        }
        if (!properties.containsKey(PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY)) {
            block.append("# performanceGuardEntityKeepRadius: dropped items within this many blocks of "
                            + "a player (and player-thrown items anywhere) survive the cleanup "
                            + "(default ").append(DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS)
                    .append("; 0 = keep player-thrown items only).")
                    .append(System.lineSeparator())
                    .append(PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY).append('=')
                    .append(DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS)
                    .append(System.lineSeparator());
            added.append(PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY).append(' ');
        }
        if (!properties.containsKey(RANDOM_DIMENSION_ORES_KEY)) {
            block.append("# randomDimensionOres: true (default) = every random dimension gets "
                            + "host-agnostic ore veins (any non-air solid block can be replaced) "
                            + "with a randomly drawn ore block, including deepslate variants.")
                    .append(System.lineSeparator())
                    .append(RANDOM_DIMENSION_ORES_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(RANDOM_DIMENSION_ORES_KEY).append(' ');
        }
        if (!properties.containsKey(FOSSIL_FLOATING_KEY)) {
            block.append("# fossilFloating: true (default) = the legacy fossil feature may place "
                            + "anywhere in the build box (skeletons can float in the air); false = "
                            + "underground only.")
                    .append(System.lineSeparator())
                    .append(FOSSIL_FLOATING_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(FOSSIL_FLOATING_KEY).append(' ');
        }
        if (!properties.containsKey(FOSSIL_DIAMONDS_KEY)) {
            block.append("# fossilDiamonds: true (default) = a fossil at or below y=-8 uses vanilla's "
                            + "randomly drawn ore block (deepslate diamond possible); false = vanilla "
                            + "coal/deepslate-coal overlay.")
                    .append(System.lineSeparator())
                    .append(FOSSIL_DIAMONDS_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(FOSSIL_DIAMONDS_KEY).append(' ');
        }
        if (!properties.containsKey(CHORUS_ON_END_STONE_KEY)) {
            block.append("# chorusOnEndStone: true (default) = chorus plants attempt to grow on "
                            + "end-stone surfaces of a random dimension.")
                    .append(System.lineSeparator())
                    .append(CHORUS_ON_END_STONE_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(CHORUS_ON_END_STONE_KEY).append(' ');
        }
        if (!properties.containsKey(NOODLE_DIMENSIONS_KEY)) {
            block.append("# noodleDimensions: true (default) = 1 random dimension in 32 is the M28 "
                            + "noodle kind; false = only the 20w14∞ template kinds (surface/caves/"
                            + "floating/void/flat).")
                    .append(System.lineSeparator())
                    .append(NOODLE_DIMENSIONS_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(NOODLE_DIMENSIONS_KEY).append(' ');
        }
        if (!properties.containsKey(LINE_PLANE_DIMENSIONS_KEY)) {
            block.append("# linePlaneDimensions: true (default) = 1 random dimension in 32 is the new "
                            + "line/plane kind (infinite straight lines and planes of different "
                            + "slopes, normals and thicknesses); false = only the 20w14∞ template "
                            + "kinds.")
                    .append(System.lineSeparator())
                    .append(LINE_PLANE_DIMENSIONS_KEY).append('=')
                    .append("true")
                    .append(System.lineSeparator());
            added.append(LINE_PLANE_DIMENSIONS_KEY).append(' ');
        }
        if (!properties.containsKey(FALLING_BLOCK_MAX_PER_TICK_KEY)) {
            block.append("# fallingBlockMaxPerTick: falling-block starts allowed per random dimension "
                            + "per tick (0 = unlimited). A sand/gravel ground dimension can start "
                            + "tens of thousands at once and trip the server watchdog.")
                    .append(System.lineSeparator())
                    .append(FALLING_BLOCK_MAX_PER_TICK_KEY).append('=')
                    .append(DEFAULT_FALLING_BLOCK_MAX_PER_TICK)
                    .append(System.lineSeparator());
            added.append(FALLING_BLOCK_MAX_PER_TICK_KEY).append(' ');
        }
        if (!properties.containsKey(GRAVITY_FREEZE_KEY)) {
            block.append("# gravityBlocksFreezeOnWorldgen: true (default) = a gravity block that "
                            + "world generation, chunk promotion or a legacy save scheduled stays "
                            + "frozen like vanilla's generated floating sand; a player edit wakes it.")
                    .append(System.lineSeparator())
                    .append(GRAVITY_FREEZE_KEY).append("=true").append(System.lineSeparator());
            added.append(GRAVITY_FREEZE_KEY).append(' ');
        }
        if (!properties.containsKey(GRAVITY_THAW_RADIUS_KEY)) {
            block.append("# gravityThawRadius: how far (blocks per axis) a player's block edit wakes "
                            + "frozen gravity blocks (default ").append(DEFAULT_GRAVITY_THAW_RADIUS)
                    .append("; 0 = vanilla six neighbours only).")
                    .append(System.lineSeparator())
                    .append(GRAVITY_THAW_RADIUS_KEY).append('=')
                    .append(DEFAULT_GRAVITY_THAW_RADIUS).append(System.lineSeparator());
            added.append(GRAVITY_THAW_RADIUS_KEY).append(' ');
        }
        if (!properties.containsKey(FEATURE_POOL_KEY)) {
            block.append("# featurePool: all (default) = the 32 random 20w14 features plus 2-4 26.3 "
                            + "modern features per biome; legacy = only the 20w14/1.16 features.")
                    .append(System.lineSeparator())
                    .append(FEATURE_POOL_KEY).append('=').append(DEFAULT_FEATURE_POOL)
                    .append(System.lineSeparator());
            added.append(FEATURE_POOL_KEY).append(' ');
        }
        if (!properties.containsKey(ANIMALS_ANY_GROUND_KEY)) {
            block.append("# randomMobs.animalsAnyGround: true (default) = in a random dimension any "
                            + "full solid block counts as animals_spawnable_on (pigs/cows/sheep/"
                            + "chickens can spawn on the random ground); false = vanilla rule.")
                    .append(System.lineSeparator())
                    .append(ANIMALS_ANY_GROUND_KEY).append("=true").append(System.lineSeparator());
            added.append(ANIMALS_ANY_GROUND_KEY).append(' ');
        }
        if (!properties.containsKey(ARRIVAL_PORTAL_SEARCH_KEY)) {
            block.append("# arrivalPortalSearch: true (default) = 20w14's arrival position: where the "
                            + "nether portal of the corresponding position would stand (read-only; a "
                            + "command never places a portal). false = the old SpawnFinder "
                            + "safe-point search (A/B only).")
                    .append(System.lineSeparator())
                    .append(ARRIVAL_PORTAL_SEARCH_KEY).append("=true").append(System.lineSeparator());
            added.append(ARRIVAL_PORTAL_SEARCH_KEY).append(' ');
        }
        if (!properties.containsKey(ARRIVAL_RANDOM_Y_KEY)) {
            block.append("# arrivalRandomY: true (default) = draw the arrival height per dimension id "
                            + "from a preset-dependent band (caves below the roof, floating/noodle/"
                            + "void anywhere, surface around the terrain). false = the old fixed "
                            + "anchor (A/B only).")
                    .append(System.lineSeparator())
                    .append(ARRIVAL_RANDOM_Y_KEY).append("=true").append(System.lineSeparator());
            added.append(ARRIVAL_RANDOM_Y_KEY).append(' ');
        }
        if (!properties.containsKey(BED_AND_ANCHOR_RESPAWN_KEY)) {
            block.append("# bedAndAnchorRespawn: false (default) = faithful 20w14: a bed or a charged "
                            + "respawn anchor explodes inside a random dimension. true = beds set the "
                            + "spawn point (overworld bed rule) and respawn anchors work there.")
                    .append(System.lineSeparator())
                    .append(BED_AND_ANCHOR_RESPAWN_KEY).append("=false")
                    .append(System.lineSeparator());
            added.append(BED_AND_ANCHOR_RESPAWN_KEY).append(' ');
        }
        if (!properties.containsKey(RANDOM_AMBIENT_SOUND_POOL_KEY)) {
            block.append("# randomAmbientSoundPool: true (default) = a generated biome's addition "
                            + "sound comes from the full 26.3 SoundEvent registry (any sound); false = "
                            + "the legacy 13-entry ambient.* palette (server and client must agree).")
                    .append(System.lineSeparator())
                    .append(RANDOM_AMBIENT_SOUND_POOL_KEY).append("=true")
                    .append(System.lineSeparator());
            added.append(RANDOM_AMBIENT_SOUND_POOL_KEY).append(' ');
        }
        if (!properties.containsKey(RANDOM_SOUNDSCAPE_KEY)) {
            block.append("# randomSoundscape: true (default) = random dim_<id> dimensions get a "
                            + "deterministic random ambient loop/mood/additions, background music and "
                            + "music volume (any SoundEvent). false = overworld template audio.")
                    .append(System.lineSeparator())
                    .append(RANDOM_SOUNDSCAPE_KEY).append("=true")
                    .append(System.lineSeparator());
            added.append(RANDOM_SOUNDSCAPE_KEY).append(' ');
        }
        if (!properties.containsKey(RANDOM_MOB_VARIANTS_KEY)) {
            block.append("# randomMobVariants: true (default) = naturally spawned creepers/skeleton "
                            + "horses/zombies in a random dimension get a deterministic variant "
                            + "(charged / trap / door-breaking); /summon and spawners untouched.")
                    .append(System.lineSeparator())
                    .append(RANDOM_MOB_VARIANTS_KEY).append("=true")
                    .append(System.lineSeparator());
            added.append(RANDOM_MOB_VARIANTS_KEY).append(' ');
        }
        if (!properties.containsKey(VARIANT_DEBUG_KEY)) {
            block.append("# debugVariants: false (default) = -Dinfinity.debug.variants=true is a "
                            + "system property that logs the first applied mob variants.")
                    .append(System.lineSeparator())
                    .append(VARIANT_DEBUG_KEY).append("=false")
                    .append(System.lineSeparator());
            added.append(VARIANT_DEBUG_KEY).append(' ');
        }
        if (block.isEmpty()) {
            return;
        }
        try {
            Files.writeString(file,
                    System.lineSeparator() + block,
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
            InfinityMod.LOGGER.info("[config] appended the new performance key(s) to {}: {}",
                    file, added.toString().strip());
        } catch (Exception e) {
            InfinityMod.LOGGER.warn("[config] could not append the new keys to {} ({}); the defaults "
                    + "apply", file, e.toString());
        }
    }

    private static void writeDefaultFile(Path file) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file,
                    COMMENT
                            + RESTORE_LEVELS_KEY + "=" + DEFAULT_RESTORE_LEVELS + System.lineSeparator()
                            + RENDER_SUN_MOON_KEY + "=true" + System.lineSeparator()
                            + RENDER_FOG_KEY + "=true" + System.lineSeparator()
                            + RENDER_SHADE_KEY + "=true" + System.lineSeparator()
                            + RENDER_LIGHTMAP_KEY + "=true" + System.lineSeparator()
                            + RENDER_TINT_KEY + "=true" + System.lineSeparator()
                            + BOOK_BOX_STRICT_KEY + "=false" + System.lineSeparator()
                            + END_GATEWAY_BEAM_KEY + "=false" + System.lineSeparator()
                            + PERFORMANCE_GUARD_KEY + "=true" + System.lineSeparator()
                            + WORLDGEN_SILENT_KEY + "=true" + System.lineSeparator()
                            + WORLDGEN_SILENT_FLUIDS_KEY + "=true" + System.lineSeparator()
                            + UNOBSERVED_DROPS_KEY + "=true" + System.lineSeparator()
                            + PERFORMANCE_GUARD_MSPT_KEY + "="
                            + formatDefaultMspt() + System.lineSeparator()
                            + PERFORMANCE_GUARD_TICKS_KEY + "=" + DEFAULT_PERFORMANCE_GUARD_TICKS
                            + System.lineSeparator()
                            + SHAPE_MAX_BLOCKS_KEY + "=" + DEFAULT_SHAPE_MAX_BLOCKS
                            + System.lineSeparator()
                            + SHAPE_MAX_COUNT_KEY + "=" + DEFAULT_SHAPE_MAX_COUNT
                            + System.lineSeparator()
                            + SLOW_CHUNK_LOG_MS_KEY + "=" + DEFAULT_SLOW_CHUNK_LOG_MS
                            + System.lineSeparator()
                            + FEATURE_ESTIMATE_LOG_KEY + "=true"
                            + System.lineSeparator()
                            + SHAPE_OPTIMIZE_KEY + "=true"
                            + System.lineSeparator()
                            + COLUMN_MODEL_MAX_COUNT_KEY + "=" + DEFAULT_COLUMN_MODEL_MAX_COUNT
                            + System.lineSeparator()
                            + PALETTE_KEY + "=" + DEFAULT_PALETTE + System.lineSeparator()
                            + SAFE_PALETTE_KEY + "=" + DEFAULT_PALETTE + System.lineSeparator()
                            + STRUCTURE_POOL_KEY + "=" + DEFAULT_STRUCTURE_POOL + System.lineSeparator()
                            + FEATURE_POOL_KEY + "=" + DEFAULT_FEATURE_POOL + System.lineSeparator()
                            + FALLING_BLOCK_MAX_PER_TICK_KEY + "="
                            + DEFAULT_FALLING_BLOCK_MAX_PER_TICK + System.lineSeparator()
                            + CACTUS_IGNORE_SUPPORT_KEY + "=true" + System.lineSeparator()
                            + IDLE_LEVEL_LIMIT_KEY + "=" + DEFAULT_IDLE_LEVEL_LIMIT + System.lineSeparator()
                            + IDLE_RANDOM_FREEZE_KEY + "=true" + System.lineSeparator()
                            + SHAPE_BLOCK_ENTITY_FALLBACK_KEY + "=true" + System.lineSeparator()
                            + CLEANUP_QUARANTINED_ITEMS_KEY + "=true" + System.lineSeparator()
                            + PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY + "=true"
                            + System.lineSeparator()
                            + PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY + "="
                            + DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD + System.lineSeparator()
                            + PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY + "="
                            + DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS + System.lineSeparator()
                            + RANDOM_DIMENSION_ORES_KEY + "=true" + System.lineSeparator()
                            + FOSSIL_FLOATING_KEY + "=true" + System.lineSeparator()
                            + FOSSIL_DIAMONDS_KEY + "=true" + System.lineSeparator()
                            + CHORUS_ON_END_STONE_KEY + "=true" + System.lineSeparator()
                            + NOODLE_DIMENSIONS_KEY + "=true" + System.lineSeparator()
                            + LINE_PLANE_DIMENSIONS_KEY + "=true" + System.lineSeparator()
                            + GRAVITY_FREEZE_KEY + "=true" + System.lineSeparator()
                            + GRAVITY_THAW_RADIUS_KEY + "=" + DEFAULT_GRAVITY_THAW_RADIUS
                            + System.lineSeparator()
                            + GRAVITY_FREEZE_RADIUS_KEY + "=" + DEFAULT_GRAVITY_FREEZE_RADIUS
                            + System.lineSeparator()
                            + WORLDGEN_UPDATE_FREEZE_KEY + "=true" + System.lineSeparator()
                            + WORLDGEN_FREEZE_RADIUS_KEY + "=" + DEFAULT_WORLDGEN_FREEZE_RADIUS
                            + System.lineSeparator()
                            + ANIMALS_ANY_GROUND_KEY + "=true" + System.lineSeparator()
                            + ARRIVAL_PORTAL_SEARCH_KEY + "=true" + System.lineSeparator()
                            + ARRIVAL_RANDOM_Y_KEY + "=true" + System.lineSeparator()
                            + BED_AND_ANCHOR_RESPAWN_KEY + "=false" + System.lineSeparator()
                            + RANDOM_AMBIENT_SOUND_POOL_KEY + "=true" + System.lineSeparator()
                            + RANDOM_SOUNDSCAPE_KEY + "=true" + System.lineSeparator()
                            + RANDOM_MOB_VARIANTS_KEY + "=true" + System.lineSeparator()
                            + VARIANT_DEBUG_KEY + "=false" + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            InfinityMod.LOGGER.info("[config] wrote default {} (restoreLevels={}, render hooks on "
                            + "except endGatewayBeam, performanceGuard on at {} ms / {} ticks, "
                            + "shape caps {} blocks / {} placements, palette={} / {} "
                            + "(M65: full 26.3 pools; set 116 for the bit-faithful 1.16 pools))",
                    file, DEFAULT_RESTORE_LEVELS, DEFAULT_PERFORMANCE_GUARD_MSPT,
                    DEFAULT_PERFORMANCE_GUARD_TICKS, DEFAULT_SHAPE_MAX_BLOCKS,
                    DEFAULT_SHAPE_MAX_COUNT, PALETTE_KEY, DEFAULT_PALETTE);
        } catch (Exception e) {
            InfinityMod.LOGGER.warn("[config] could not create {} ({}); using the defaults",
                    file, e.toString());
        }
    }

    private static Integer parseInt(String raw) {
        return parseInt(RESTORE_LEVELS_KEY, raw);
    }

    private static Integer parseInt(String key, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(trimmed);
        } catch (NumberFormatException e) {
            InfinityMod.LOGGER.warn("[config] ignoring non-integer {}='{}'", key, raw);
            return null;
        }
    }

    /**
     * A decimal value; {@code null} for a missing/non-numeric/NaN value.
     *
     * <p>{@link Double#parseDouble} accepts {@code NaN}, {@code Infinity} and even a trailing
     * {@code d}/{@code f}, so the result is checked with {@link Double#isFinite()} before it reaches
     * a comparison (a NaN threshold would silently never trigger).
     */
    private static Double parseDouble(String key, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(trimmed);
            if (!Double.isFinite(parsed)) {
                InfinityMod.LOGGER.warn("[config] ignoring non-finite {}='{}'", key, raw);
                return null;
            }
            return parsed;
        } catch (NumberFormatException e) {
            InfinityMod.LOGGER.warn("[config] ignoring non-numeric {}='{}'", key, raw);
            return null;
        }
    }

    private static double clampMspt(double value, String source) {
        double clamped = Math.max(MIN_PERFORMANCE_GUARD_MSPT, Math.min(MAX_PERFORMANCE_GUARD_MSPT, value));
        if (clamped != value) {
            InfinityMod.LOGGER.warn("[config] {} gave {}={}; clamping to {}", source,
                    PERFORMANCE_GUARD_MSPT_KEY, value, clamped);
        }
        return clamped;
    }

    private static int clampTicks(int value, String source) {
        int clamped = Math.max(1, Math.min(MAX_PERFORMANCE_GUARD_TICKS, value));
        if (clamped != value) {
            InfinityMod.LOGGER.warn("[config] {} gave {}={}; clamping to {}", source,
                    PERFORMANCE_GUARD_TICKS_KEY, value, clamped);
        }
        return clamped;
    }

    /** {@code 50} rather than {@code 50.0} when the default is a whole number, for a tidy file. */
    private static String formatDefaultMspt() {
        double value = DEFAULT_PERFORMANCE_GUARD_MSPT;
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static Boolean parseBoolean(String key, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if ("true".equalsIgnoreCase(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return Boolean.FALSE;
        }
        InfinityMod.LOGGER.warn("[config] ignoring non-boolean {}='{}'", key, raw);
        return null;
    }

    private static int clamp(int value, String source) {
        int clamped = Math.max(0, Math.min(MAX_RESTORE_LEVELS, value));
        if (clamped != value) {
            InfinityMod.LOGGER.warn("[config] {} gave restoreLevels={}; clamping to {}", source, value, clamped);
        }
        return clamped;
    }

    /**
     * One memoised string knob ({@code 116} / {@code all}), resolved like {@link BooleanSwitch}:
     * system property, then the config file, then the documented default.
     *
     * <p>Deliberately does <b>not</b> validate: the allowed values belong to
     * {@code GeneratorSpec.PaletteMode}, which is also the only place that has to work without Fabric
     * and therefore owns the one-time WARN for an unrecognised value.
     */
    private static final class StringChoice {
        private final String key;
        private final String property;
        private final String defaultValue;
        private volatile String value;

        private StringChoice(String key, String property, String defaultValue) {
            this.key = key;
            this.property = property;
            this.defaultValue = defaultValue;
        }

        private String get() {
            String cached = this.value;
            if (cached != null) {
                return cached;
            }
            String fromProperty = normalise(System.getProperty(this.property));
            String resolved;
            String source;
            if (fromProperty != null) {
                resolved = fromProperty;
                source = "system property " + this.property;
            } else {
                String fromFile = normalise(readFileProperty(this.key));
                if (fromFile != null) {
                    resolved = fromFile;
                    source = "config/infinity.properties";
                } else {
                    resolved = this.defaultValue;
                    source = "default";
                }
            }
            this.value = resolved;
            InfinityMod.LOGGER.info("[infinity] {}={} ({})", this.key, resolved, source);
            return resolved;
        }

        private static String normalise(String raw) {
            if (raw == null) {
                return null;
            }
            String trimmed = raw.strip();
            return trimmed.isEmpty() ? null : trimmed;
        }
    }

    /**
     * One memoised boolean knob. Registered as a static field so the switch is constructed (and
     * its name documented) at class-initialisation time, but nothing is read until the first
     * {@link #get()} - so a missing config file is created lazily, never from a static initialiser.
     */
    /**
     * A cached integer setting, the integer counterpart of {@link BooleanSwitch}.
     *
     * <p>Exists because {@link #integerSetting} deliberately re-reads the config file on every call
     * (so a test can flip a system property late). That is fine for the handful of per-chunk or
     * per-edit call sites, but <b>not</b> for a value read on a hot path: the M38 shape/fluid freeze
     * consults its radius from {@code updateShape}, which runs thousands of times during chunk
     * promotion, and re-opening {@code config/infinity.properties} there made a single chunk take
     * ~5.5 s (measured 2026-11-23 17:34, which is what tripped the 60 s watchdog).
     *
     * <p>Resolution order is the same as everywhere else: system property, then the config file,
     * then the default; the first resolution is memoised for the JVM's lifetime.
     */
    private static final class IntSwitch {
        private final String key;
        private final String property;
        private final int defaultValue;
        private final int min;
        private final int max;
        private volatile Integer value;

        private IntSwitch(String key, String property, int defaultValue, int min, int max) {
            this.key = key;
            this.property = property;
            this.defaultValue = defaultValue;
            this.min = min;
            this.max = max;
        }

        private int get() {
            Integer cached = this.value;
            return cached != null ? cached : resolve();
        }

        private synchronized int resolve() {
            Integer cached = this.value;
            if (cached != null) {
                return cached;
            }
            Integer fromProperty = parseInt(this.key, System.getProperty(this.property));
            int resolved;
            if (fromProperty != null) {
                resolved = clampInt(this.key, fromProperty, "system property " + this.property,
                        this.min, this.max);
            } else {
                Integer fromFile = parseInt(this.key, readFileProperty(this.key));
                resolved = fromFile == null
                        ? this.defaultValue
                        : clampInt(this.key, fromFile, "config/infinity.properties",
                                this.min, this.max);
            }
            this.value = resolved;
            InfinityMod.LOGGER.info("[infinity] {}={} (system property {} / "
                            + "config/infinity.properties)",
                    this.key, resolved, this.property);
            return resolved;
        }

        private void reset() {
            this.value = null;
        }
    }

    private static final class BooleanSwitch {
        private final String key;
        private final String property;
        private final boolean defaultValue;
        private volatile Boolean value;

        private BooleanSwitch(String key, String property) {
            this(key, property, true);
        }

        private BooleanSwitch(String key, String property, boolean defaultValue) {
            this.key = key;
            this.property = property;
            this.defaultValue = defaultValue;
        }

        private boolean get() {
            Boolean cached = this.value;
            if (cached != null) {
                return cached;
            }
            Boolean fromProperty = parseBoolean(this.key, System.getProperty(this.property));
            boolean resolved;
            if (fromProperty != null) {
                resolved = fromProperty;
            } else {
                Boolean fromFile = parseBoolean(this.key, readFileProperty(this.key));
                resolved = fromFile == null ? this.defaultValue : fromFile;
            }
            this.value = resolved;
            InfinityMod.LOGGER.info("[infinity] {}={} (system property {} / config/infinity.properties)",
                    this.key, resolved, this.property);
            return resolved;
        }
    }
}
