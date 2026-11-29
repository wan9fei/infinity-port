package net.jhjack.infinity.server;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.Level;

/**
 * Applies each random {@code infinity:dim_<id>} dimension's own day/night rule.
 *
 * <h2>What 26.3 actually provides</h2>
 * 26.3 no longer stores a per-level {@code dayTime}. A {@code ServerLevel}'s daylight comes from
 * two server-wide objects:
 *
 * <ol>
 *   <li>{@link ServerClockManager} (a {@code SavedData} owned by {@link MinecraftServer}) advances
 *       one {@code WorldClock} per server tick. There is exactly <b>one</b> {@code minecraft:overworld}
 *       clock instance for the whole server; every {@code DimensionType} this mod creates copies the
 *       overworld's {@code default_clock} and {@code timelines} (see
 *       {@code DimensionTypeFactory}), so without this class every random dimension shares the
 *       overworld's time of day;</li>
 *   <li>{@link EnvironmentAttributeSystem} samples the day {@code Timeline} (sky light, sun angle,
 *       colours) from that clock. {@code Level#updateSkyBrightness()} turns
 *       {@code gameplay/sky_light_level} into {@code skyDarken} on the server, and the client's
 *       {@code LightmapRenderStateExtractor} feeds {@code visual/sky_light_factor} into the
 *       lightmap.</li>
 * </ol>
 *
 * <p>Writing the shared clock from a level tick is not an option: it would change the Overworld (and
 * every other dimension) too, and every {@code setTotalTicks} call broadcasts a packet to all
 * players. The port therefore emulates a per-level clock without touching the shared one:
 *
 * <ul>
 *   <li><b>server:</b> the level's {@link EnvironmentAttributeSystem} is rebuilt once with two extra
 *       time-based layers ({@code gameplay/sky_light_level} and {@code visual/sun_angle}) driven by
 *       the dimension's own phase. This makes {@code ServerLevel#getSkyDarken()} - mob spawning,
 *       sleeping, ambient darkening - follow the dimension, not the Overworld;</li>
 *   <li><b>client:</b> each player already has a private {@code ClientClockManager}. Every server
 *       tick a player inside a random dimension receives a {@link ClientboundSetTimePacket} that
 *       sets the {@code minecraft:overworld} clock to that dimension's phase (and its rate). The
 *       client then samples the vanilla timeline itself, so every visual (sky light, sun/moon,
 *       stars, sky/fog/cloud colour) follows the dimension clock with no client code and no custom
 *       timeline. The player gets the normal Overworld clock again when leaving the dimension.</li>
 * </ul>
 *
 * <h2>The rule</h2>
 * <pre>
 * fixedTime == true  : phase = clamp(round(fixedTimeValue * 24000), 0, 23999), rate = 0 (frozen)
 * fixedTime == false : rate  = clamp(24000 / ticksPerDay, 1/64, 64)
 *                      phase = floorMod(gameTime * rate + offset(id), 24000)
 * </pre>
 *
 * <p>{@code offset(id)} is a deterministic golden-ratio fraction of the day, so two dimensions with
 * the same day length still start at different times, and a restart (or a chunk unload/reload) does
 * not change the phase. {@code ticksPerDay} is the 20w14 Gaussian day length; the clamp keeps the
 * resulting day between 375 and 1 536 000 real ticks, which covers the original range without
 * turning an extreme draw into a stroboscope. For a fixed dimension the effective day length is the
 * vanilla 24 000 ticks (it never advances at all).
 *
 * <h2>Scope</h2>
 * Only random {@code infinity:dim_<id>} levels are touched. Vanilla dimensions, the Nether and the
 * End, and the 43 hard-coded 20w14 dimensions ({@link SpecialDimensionIds}, mirrored by
 * {@code client.SpecialDimensionKeys}) are left bit-for-bit alone. The feature is on by default and
 * can be disabled for an A/B run with {@code -Dinfinity.randomTime=false}.
 *
 * <h2>Limitations</h2>
 * The shared {@link ServerClockManager} is deliberately never modified, so vanilla commands
 * ({@code /time query daytime}, {@code /time set}) keep operating on the Overworld clock and do
 * <b>not</b> describe a random dimension's local phase. Client-side item models that read the clock
 * (the clock item) follow the local phase, because they read the patched client clock. The
 * server-side timeline tracks that are not overridden here (mob burning, villager schedule, moon
 * phase, …) still follow the shared clock; only the light and the sun angle are per dimension. See
 * {@code docs/research/37-day-night.md}.
 */
public final class DimensionTime {

    /** 26.3's timeline period: one day is 24 000 clock ticks. */
    public static final double VANILLA_TICKS_PER_DAY = 24000.0;

    /** Slowest allowed clock: one day per 1 536 000 real ticks (~21.3 real hours). */
    public static final float MIN_STEP = 1.0f / 64.0f;

    /** Fastest allowed clock: one day per 375 real ticks (~18.75 real seconds). */
    public static final float MAX_STEP = 64.0f;

    /** The fixed time used when {@code fixedTimeValue} is not a usable number. */
    public static final long DEFAULT_FIXED_TICKS = 6000L;

    /** Fraction of a day added to each dimension's phase, derived from its id. */
    private static final double GOLDEN_RATIO = 0.6180339887498949;

    /**
     * Feature gate, read exactly once.
     *
     * <p>Deliberately not {@code Boolean.getBoolean("infinity.randomTime")}: that returns
     * {@code false} both for an absent property and for {@code -Dinfinity.randomTime=false}, so it
     * cannot express "on by default". This is the single read of the property.
     */
    private static final boolean ENABLED =
            !"false".equalsIgnoreCase(System.getProperty("infinity.randomTime", "true"));

    /** Per-level rule cache; weak keys so a replaced level is collected with its rule. */
    private static final Map<ServerLevel, Rule> RULES = new WeakHashMap<>();

    /** Level -> "the environment attribute system already carries this rule". */
    private static final Map<ServerLevel, Boolean> APPLIED = new WeakHashMap<>();

    /** Players currently receiving a per-dimension clock, and the dimension they were sent. */
    private static final Map<UUID, ResourceKey<Level>> CLIENT_CLOCKS = new HashMap<>();

    /**
     * Last calibration tick per player. The client's private {@code ClientClockManager} advances the
     * clock by {@code rate} every client tick itself (verified via {@code javap}: {@code tick(long)}
     * adds {@code deltaGameTime * rate} to {@code partialTick}), so one packet per second is enough;
     * the server phase re-anchors any drift instead of feeding every tick.
     */
    private static final Map<UUID, Long> LAST_CLOCK_TICK = new HashMap<>();

    /** How often a player in a random dimension receives a clock calibration packet (1 s). */
    public static final int CLOCK_PACKET_INTERVAL_TICKS = 20;

    private DimensionTime() {}

    // ---------------------------------------------------------------------------------------
    // Pure clock maths (unit-tested; no Minecraft type is touched by these methods)
    // ---------------------------------------------------------------------------------------

    /**
     * The 20w14 rate: clock ticks advanced per real tick.
     *
     * <p>{@code ticksPerDay} is the spec's Gaussian day length. A vanilla-like dimension
     * ({@code ticksPerDay == 24000}) returns {@code 1}, a fast one more than {@code 1} and a slow
     * one less. The result is clamped to {@link #MIN_STEP}..{@link #MAX_STEP}; fixed dimensions
     * return {@code 0} (the clock must not advance).
     *
     * @param ticksPerDay the spec's day length in real ticks (any value; non-positive / NaN falls
     *                    back to the vanilla 24 000)
     * @param fixedTime   {@code DimensionSpec#fixedTime()}
     * @return the clamped clock rate in vanilla timeline ticks per real tick
     */
    public static float stepFor(double ticksPerDay, boolean fixedTime) {
        if (fixedTime) {
            return 0.0f;
        }
        double dayLength = ticksPerDay > 0.0 && !Double.isNaN(ticksPerDay)
                ? ticksPerDay
                : VANILLA_TICKS_PER_DAY;
        double step = VANILLA_TICKS_PER_DAY / dayLength;
        if (!(step > 0.0) || Double.isNaN(step)) {
            return 1.0f;
        }
        return (float) Math.max(MIN_STEP, Math.min(MAX_STEP, step));
    }

    /**
     * The frozen timeline tick of a fixed dimension.
     *
     * <p>20w14's {@code fixedTimeValue} is the original {@code getTimeOfDay} float, i.e. a fraction
     * of the day ({@code 0 = sunrise/dawn boundary}, {@code 0.25 = noon}, {@code 0.5 = sunset},
     * {@code 0.75 = midnight}). A value of exactly {@code 1} wraps to {@code 0}.
     *
     * @param fixedTimeValue {@code DimensionSpec#fixedTimeValue()}
     * @return a timeline tick in {@code 0..23999}
     */
    public static long fixedTicks(float fixedTimeValue) {
        if (!(fixedTimeValue >= 0.0f)) {
            // Also catches NaN; a fixed dimension with a broken value freezes at dawn.
            return 0L;
        }
        float clamped = Math.min(1.0f, fixedTimeValue);
        return Math.floorMod(Math.round(clamped * VANILLA_TICKS_PER_DAY), 24000L);
    }

    /** The phase offset of {@code id}, in {@code 0..24000} timeline ticks. */
    public static double offsetFor(int id) {
        double fraction = id * GOLDEN_RATIO;
        fraction -= Math.floor(fraction);
        return fraction * VANILLA_TICKS_PER_DAY;
    }

    /**
     * The local timeline tick for a rule at a given world game time.
     *
     * @param rule     the dimension rule
     * @param gameTime {@code Level#getGameTime()} (or any monotonically increasing tick counter)
     * @return a tick in {@code 0..23999}, where {@code 0} is dawn, {@code 6000} noon,
     *         {@code 12000} sunset and {@code 18000} midnight
     */
    public static long phaseTicks(Rule rule, long gameTime) {
        if (rule.fixed()) {
            return rule.fixedTicks();
        }
        double raw = gameTime * (double) rule.step() + rule.offset();
        long wrapped = (long) Math.floor(raw) % 24000L;
        return wrapped < 0L ? wrapped + 24000L : wrapped;
    }

    /** {@link #phaseTicks(Rule, long)} as a fraction of the day, {@code 0.0..1.0}. */
    public static double dayFraction(Rule rule, long gameTime) {
        return phaseTicks(rule, gameTime) / VANILLA_TICKS_PER_DAY;
    }

    /**
     * The sun angle in degrees, matching 26.3's {@code visual/sun_angle}.
     *
     * <p>{@code 0} is noon, {@code 90} sunset, {@code 180} midnight and {@code 270} sunrise; that is
     * exactly the convention {@code FogFormula} and the client sky hooks already use.
     */
    public static float sunAngleDegrees(double dayFraction) {
        return (float) wrapDegrees(360.0 * dayFraction - 90.0);
    }

    /** The moon angle, opposite the sun. */
    public static float moonAngleDegrees(double dayFraction) {
        return (float) wrapDegrees(sunAngleDegrees(dayFraction) + 180.0);
    }

    /**
     * {@code gameplay/sky_light_level} (0..15) for a day fraction, following the vanilla
     * {@code minecraft:day} timeline's four keyframe segments.
     */
    public static float skyLightLevel(double dayFraction) {
        return 15.0f * skyLightLevelFactor(dayFraction);
    }

    /** The {@code gameplay/sky_light_level} multiplier, 1 during the day and 4/15 at night. */
    public static float skyLightLevelFactor(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        double value = segment(tick,
                133.0, 1.0,
                11867.0, 1.0,
                13670.0, 4.0 / 15.0,
                22330.0, 4.0 / 15.0);
        return (float) value;
    }

    /** The {@code visual/sky_light_factor} (lightmap factor), 1 by day and 0.24 at night. */
    public static float skyLightFactor(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        double value = segment(tick,
                730.0, 1.0,
                11270.0, 1.0,
                13140.0, 0.24,
                22860.0, 0.24);
        return (float) value;
    }

    /**
     * The vanilla night window used by most {@code minecraft:day} gameplay tracks:
     * {@code 12542..23460} ticks ({@code gameplay/monsters_burn} is false there).
     */
    public static boolean isNight(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        return tick >= 12542.0 && tick < 23460.0;
    }

    /** {@code gameplay/monsters_burn}: the opposite of {@link #isNight(double)}. */
    public static boolean monstersBurn(double dayFraction) {
        return !isNight(dayFraction);
    }

    /** {@code gameplay/creaking_active}: true in the vanilla 12600..23401 window. */
    public static boolean creakingActive(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        return tick >= 12600.0 && tick < 23401.0;
    }

    /** {@code audio/firefly_bush_sounds}: same night window as the creaking. */
    public static boolean fireflySounds(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        return tick >= 12600.0 && tick < 23401.0;
    }

    /** {@code gameplay/turtle_egg_hatch_chance}: 1.0 by day, 0.002 at night. */
    public static float turtleEggHatchChance(double dayFraction) {
        return isNight(dayFraction) ? 0.002f : 1.0f;
    }

    /** {@code gameplay/cat_waking_up_gift_chance}: 0.7 by day, 0 at night. */
    public static float catGiftChance(double dayFraction) {
        return isNight(dayFraction) ? 0.0f : 0.7f;
    }

    /**
     * The {@code visual/sky_light_color} RGB triple: white by day, {@code #7a7aff} at night, with
     * the same dawn/dusk ramps as the vanilla timeline.
     *
     * @return a newly allocated three-element array in {@code 0..1}
     */
    public static float[] skyLightColor(double dayFraction) {
        double tick = normalisedTick(dayFraction);
        double nightRed = 0x7a / 255.0;
        double nightGreen = 0x7a / 255.0;
        double nightBlue = 1.0;
        // Vanilla ramps white -> night colour between 11270 and 13140, and back between 22860
        // and 24730 (i.e. across the 24000 boundary).
        double red;
        double green;
        double blue;
        if (tick >= 11270.0 && tick <= 13140.0) {
            double t = smooth((tick - 11270.0) / (13140.0 - 11270.0));
            red = lerp(1.0, nightRed, t);
            green = lerp(1.0, nightGreen, t);
            blue = 1.0;
        } else if (tick >= 13140.0 && tick <= 22860.0) {
            red = nightRed;
            green = nightGreen;
            blue = nightBlue;
        } else if (tick >= 22860.0) {
            double t = smooth((tick - 22860.0) / (24730.0 - 22860.0));
            red = lerp(nightRed, 1.0, t);
            green = lerp(nightGreen, 1.0, t);
            blue = 1.0;
        } else if (tick < 730.0) {
            double t = smooth((tick + 24000.0 - 22860.0) / (24730.0 - 22860.0));
            red = lerp(nightRed, 1.0, t);
            green = lerp(nightGreen, 1.0, t);
            blue = 1.0;
        } else {
            red = 1.0;
            green = 1.0;
            blue = 1.0;
        }
        return new float[] {(float) red, (float) green, (float) blue};
    }

    /** The {@code visual/star_brightness}: 0.5 at night, 0 during the day (vanilla's peak). */
    public static float starBrightness(double dayFraction) {
        return skyLightFactor(dayFraction) <= 0.25f ? 0.5f : 0.0f;
    }

    /**
     * A short human-readable rule for {@code /infinity info} and the one-shot log line.
     *
     * @param spec the dimension spec
     * @return e.g. {@code "fixed@12000"} or
     *         {@code "scaled day=47092.39 step=0.5096 (375..1536000 ticks/day)"}
     */
    public static String describe(DimensionSpec spec) {
        Rule rule = ruleFor(spec);
        if (rule.fixed()) {
            return "fixed@" + rule.fixedTicks() + " (clock frozen, vanilla 24000-tick timeline)";
        }
        long shortest = Math.round(VANILLA_TICKS_PER_DAY / (double) MAX_STEP);
        long longest = Math.round(VANILLA_TICKS_PER_DAY / (double) MIN_STEP);
        return "scaled day=" + spec.ticksPerDay()
                + " step=" + String.format(java.util.Locale.ROOT, "%.4f", rule.step())
                + " (clamped to " + shortest + ".." + longest + " ticks/day)";
    }

    /** Builds the rule of a spec; pure, so the command and the test can share it. */
    public static Rule ruleFor(DimensionSpec spec) {
        boolean fixed = spec.fixedTime();
        float step = stepFor(spec.ticksPerDay(), fixed);
        return new Rule(spec.id(), fixed, step, offsetFor(spec.id()), fixedTicks(spec.fixedTimeValue()));
    }

    /** The rule of a level, or {@code null} when the level is not a random infinity dimension. */
    public static Rule ruleIfRandom(ServerLevel level) {
        if (level == null) {
            return null;
        }
        int id = DimensionManager.idFromKey(level.dimension());
        if (id == DimensionManager.NO_ID || SpecialDimensionIds.isSpecial(id)) {
            return null;
        }
        // SpecialDimensionKeys (client) exposes the same test; this class is server-only, so it
        // imports the server-safe id table that the client helper delegates to.
        return RULES.computeIfAbsent(level, ignored -> ruleFor(DimensionSpec.from(id)));
    }

    /** One dimension's resolved day/night rule. */
    public record Rule(int id, boolean fixed, float step, double offset, long fixedTicks) {

        /** The effective length of one day in real ticks ({@code 24000 / step}, or 0 when frozen). */
        public double dayLengthTicks() {
            return fixed ? 0.0 : VANILLA_TICKS_PER_DAY / (double) step;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Server wiring
    // ---------------------------------------------------------------------------------------

    /**
     * {@code START_WORLD_TICK}: rebuild the level's environment attributes once so its server-side
     * sky light follows the dimension clock.
     *
     * <p>Runs before {@code ServerLevel#tick()}, hence before {@code updateSkyBrightness()} samples
     * the attributes; doing it once is enough because the layers read {@code getGameTime()} on every
     * sample.
     */
    public static void onStartWorldTick(ServerLevel level) {
        if (!ENABLED) {
            return;
        }
        try {
            Rule rule = ruleIfRandom(level);
            if (rule == null || APPLIED.containsKey(level)) {
                return;
            }
            applyEnvironment(level, rule);
            APPLIED.put(level, Boolean.TRUE);
            InfinityMod.LOGGER.info(
                    "[time] {} id={} rule={} fixedTimeValue-localTicks={} offset={}",
                    level.dimension().identifier(), rule.id(), describe(DimensionSpec.from(rule.id())),
                    rule.fixedTicks(), String.format(java.util.Locale.ROOT, "%.1f", rule.offset()));
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[time] could not apply the clock of {}: {}",
                    level.dimension().identifier(), t.toString(), t);
        }
    }

    /** Adds the per-dimension time-based layers on top of the vanilla layer stack. */
    private static void applyEnvironment(ServerLevel level, Rule rule) {
        EnvironmentAttributeSystem.Builder builder =
                EnvironmentAttributeSystem.builder().addDefaultLayers(level);
        builder.addTimeBasedLayer(EnvironmentAttributes.SKY_LIGHT_LEVEL,
                (Float previous, int tickId) -> skyLightLevel(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.SUN_ANGLE,
                (Float previous, int tickId) -> sunAngleDegrees(dayFraction(rule, level.getGameTime())));
        // M17.8: the rest of the vanilla minecraft:day timeline's server-side gameplay tracks, so
        // mob burning, bees, creaking, eyeblossom, fireflies, turtle eggs and snow golems follow the
        // dimension's own clock instead of the shared Overworld one. The pure clock windows are
        // unit-tested in DimensionTimeTest.
        builder.addTimeBasedLayer(EnvironmentAttributes.MONSTERS_BURN,
                (Boolean previous, int tickId) -> monstersBurn(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.BEES_STAY_IN_HIVE,
                (Boolean previous, int tickId) -> isNight(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.CREAKING_ACTIVE,
                (Boolean previous, int tickId) -> creakingActive(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.FIREFLY_BUSH_SOUNDS,
                (Boolean previous, int tickId) -> fireflySounds(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.EYEBLOSSOM_OPEN,
                (net.minecraft.util.TriState previous, int tickId) ->
                        isNight(dayFraction(rule, level.getGameTime()))
                                ? net.minecraft.util.TriState.TRUE : net.minecraft.util.TriState.FALSE);
        builder.addTimeBasedLayer(EnvironmentAttributes.TURTLE_EGG_HATCH_CHANCE,
                (Float previous, int tickId) -> turtleEggHatchChance(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.CAT_WAKING_UP_GIFT_CHANCE,
                (Float previous, int tickId) -> catGiftChance(dayFraction(rule, level.getGameTime())));
        builder.addTimeBasedLayer(EnvironmentAttributes.SNOW_GOLEM_MELTS,
                (Boolean previous, int tickId) -> !isNight(dayFraction(rule, level.getGameTime())));
        level.setEnvironmentAttributes(builder.build());
    }

    /**
     * {@code END_SERVER_TICK}: push each player's current dimension clock to their own client.
     *
     * <p>26.3's {@link net.minecraft.world.clock.ClockManager} on a client is a single map of clock
     * states for the whole client, but a player is in exactly one dimension, so a per-player packet
     * is enough to give them that dimension's clock. Leaving the dimension sends the unmodified
     * server clock once, so the Overworld behaves exactly as before.
     */
    public static void onEndServerTick(MinecraftServer server) {
        if (!ENABLED) {
            return;
        }
        try {
            Set<UUID> seen = new HashSet<>();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                seen.add(player.getUUID());
                ServerLevel level = player.level();
                Rule rule = ruleIfRandom(level);
                if (rule == null) {
                    if (CLIENT_CLOCKS.remove(player.getUUID()) != null) {
                        LAST_CLOCK_TICK.remove(player.getUUID());
                        sendRestore(server, player);
                    }
                    continue;
                }
                long now = server.getTickCount();
                boolean dimensionChanged =
                        !level.dimension().equals(CLIENT_CLOCKS.get(player.getUUID()));
                if (packetDue(dimensionChanged, LAST_CLOCK_TICK.get(player.getUUID()), now)) {
                    sendLocalClock(server, player, level, rule);
                    LAST_CLOCK_TICK.put(player.getUUID(), now);
                }
                CLIENT_CLOCKS.put(player.getUUID(), level.dimension());
            }
            CLIENT_CLOCKS.keySet().removeIf(uuid -> !seen.contains(uuid));
            LAST_CLOCK_TICK.keySet().removeIf(uuid -> !seen.contains(uuid));
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[time] clock push failed: {}", t.toString(), t);
        }
    }

    /** Whether a calibration packet is due: on a dimension change, first join, or every 20 ticks. */
    static boolean packetDue(boolean dimensionChanged, Long lastSentTick, long nowTick) {
        if (dimensionChanged || lastSentTick == null) {
            return true;
        }
        return nowTick - lastSentTick >= CLOCK_PACKET_INTERVAL_TICKS;
    }

    /** Sends one client its dimension's phase and rate. */
    private static void sendLocalClock(MinecraftServer server, ServerPlayer player,
                                       ServerLevel level, Rule rule) {        long phase = phaseTicks(rule, level.getGameTime());
        ClockNetworkState state = new ClockNetworkState(phase, 0.0f, rule.step());
        player.connection.send(new ClientboundSetTimePacket(
                level.getGameTime(), Map.of(overworldClock(server), state)));
    }

    /** Returns a player to the real shared Overworld clock after leaving a random dimension. */
    private static void sendRestore(MinecraftServer server, ServerPlayer player) {
        try {
            Holder<WorldClock> clock = overworldClock(server);
            ServerClockManager.ServerClockInstance instance = server.clockManager().getInstance(clock);
            ClockNetworkState state = instance.packNetworkState(server);
            player.connection.send(new ClientboundSetTimePacket(
                    server.overworld().getGameTime(), Map.of(clock, state)));
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[time] could not restore the Overworld clock for {}: {}",
                    player.getScoreboardName(), t.toString());
        }
    }

    /** The {@code minecraft:overworld} clock holder, shared by every dimension type we build. */
    private static Holder<WorldClock> overworldClock(MinecraftServer server) {
        Registry<WorldClock> registry =
                server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
        return registry.getOrThrow(WorldClocks.OVERWORLD);
    }

    /** {@code SERVER_STOPPING}: forget every level and player reference. */
    public static void onServerStopping(MinecraftServer server) {
        RULES.clear();
        APPLIED.clear();
        CLIENT_CLOCKS.clear();
    }

    /** True when {@code -Dinfinity.randomTime=false} was not passed. */
    public static boolean enabled() {
        return ENABLED;
    }

    // ---------------------------------------------------------------------------------------
    // Small numeric helpers
    // ---------------------------------------------------------------------------------------

    /** {@code dayFraction} as an unwrapped timeline tick in {@code 0..24000}. */
    private static double normalisedTick(double dayFraction) {
        double fraction = dayFraction - Math.floor(dayFraction);
        return fraction * VANILLA_TICKS_PER_DAY;
    }

    /**
     * Piecewise-linear sampling of the vanilla day timeline's four segments, including the segment
     * that wraps over the 24000 boundary. The first segment is {@code 0..t1}, then
     * {@code t1..t2}, {@code t2..t3} and the wrapped remainder.
     */
    private static double segment(double tick,
                                  double t1, double v1,
                                  double t2, double v2,
                                  double t3, double v3,
                                  double t4, double v4) {
        if (tick < t1) {
            double t = (24000.0 - t4 + tick) / (24000.0 - t4 + t1);
            return lerp(v4, v1, smooth(t));
        }
        if (tick < t2) {
            return lerp(v1, v2, smooth((tick - t1) / (t2 - t1)));
        }
        if (tick < t3) {
            return lerp(v2, v3, smooth((tick - t2) / (t3 - t2)));
        }
        if (tick < t4) {
            return lerp(v3, v4, smooth((tick - t3) / (t4 - t3)));
        }
        return lerp(v4, v1, smooth((tick - t4) / (24000.0 - t4 + t1)));
    }

    private static double smooth(double t) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        return clamped * clamped * (3.0 - 2.0 * clamped);
    }

    private static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    /** Wraps an angle to {@code 0..360}. */
    private static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0;
        return wrapped < 0.0 ? wrapped + 360.0 : wrapped;
    }
}
