package net.jhjack.infinity.server;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleFunction;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.Level;

/**
 * Gives players a small, deterministic set of <b>base attribute changes</b> while they are inside a
 * random {@code infinity:dim_<id>} dimension.
 *
 * <h2>Why</h2>
 *
 * <p>A 20w14 random dimension already changes the sky, the terrain, the fog and the mobs. This is the
 * missing physical layer: gravity, jump height, body size, reach, friction, air drag, breath, knockback
 * and burn time. The profile is derived from the same 31-bit id as the dimension itself, so the same
 * {@code dim_<id>} always plays the same way, on every server, without storing anything.
 *
 * <h2>Scope</h2>
 *
 * <p>Only random dimensions are touched. Vanilla dimensions have a different namespace, and the 43
 * hard-coded 20w14 dimensions plus the {@code lastpage} id are rejected through
 * {@link SpecialDimensionIds#isSpecial(int)}. That split matters: the hard-coded G-series worlds are
 * curated set pieces with their own acceptance tests, and some of them (G04's ant world, G36's origin)
 * rely on vanilla movement.
 *
 * <p>The class uses the server-safe half of the key helpers: {@link DimensionManager#idFromKey} plus
 * {@link SpecialDimensionIds#isSpecial(int)}. {@code client.SpecialDimensionKeys.isSpecial} is the
 * client-side convenience wrapper around the same table, but that class also mentions
 * {@code net.minecraft.client.Minecraft}, so a dedicated server must not load it.
 *
 * <h2>How the profile is generated</h2>
 *
 * <p>{@link #tuningFor(int)} seeds {@code new java.util.Random(}{@link #seedFor(int)}{@code )}, where
 * the seed is {@link DimHash#hash(String)} of {@code "dimension_attributes:" + id}. That reuses the
 * project's existing SHA-256 based id hash, so the result is stable across JVMs and versions of this
 * class as long as the draw order below is kept. The draw order is load bearing (like
 * {@code DimensionSpec}): every baseline axis is drawn first, then the zero-inflated situational axes,
 * then (only for one dimension in twenty) one axis is snapped to an extreme, then flight is rolled.
 *
 * <table>
 *   <caption>Distribution</caption>
 *   <tr><th>Axis</th><th>Normal range</th><th>Extreme (1/20)</th></tr>
 *   <tr><td>gravity</td><td>×0.50..1.50</td><td>×0.35 or ×1.90</td></tr>
 *   <tr><td>movement speed</td><td>×0.80..1.20</td><td>×0.65 or ×1.45</td></tr>
 *   <tr><td>jump strength</td><td>×0.80..1.20</td><td>×0.65 or ×1.45</td></tr>
 *   <tr><td>scale</td><td>×0.70..1.30</td><td>×0.55 or ×1.60</td></tr>
 *   <tr><td>step height</td><td>×0.80..1.30</td><td>×0.65 or ×1.55</td></tr>
 *   <tr><td>safe fall distance</td><td>×0.60..1.60</td><td>×0.40 or ×2.00</td></tr>
 *   <tr><td>fall damage</td><td>×0.60..1.60</td><td>×0.40 or ×2.20</td></tr>
 *   <tr><td>block/entity interaction range</td><td>×0.85..1.15</td><td>×0.75 or ×1.30</td></tr>
 *   <tr><td>sneaking speed</td><td>×0.80..1.20</td><td>×0.70 or ×1.40</td></tr>
 *   <tr><td>friction modifier</td><td>×0.65..1.35</td><td>×0.40 or ×1.90</td></tr>
 *   <tr><td>air drag modifier</td><td>×0.70..1.40</td><td>×0.50 or ×1.80</td></tr>
 *   <tr><td>burning time</td><td>×0.60..1.60</td><td>×0.40 or ×2.00</td></tr>
 *   <tr><td>bounciness</td><td>0 (half) or +0.05..0.30</td><td>- (not an extreme axis)</td></tr>
 *   <tr><td>water movement efficiency</td><td>0 (half) or +0.10..0.60</td><td>- (not an extreme axis)</td></tr>
 *   <tr><td>oxygen bonus</td><td>0 (half) or +1..4</td><td>- (not an extreme axis)</td></tr>
 *   <tr><td>explosion knockback resistance</td><td>0 (half) or +0.05..0.35</td><td>- (not an extreme axis)</td></tr>
 *   <tr><td>knockback resistance</td><td>-0.20..+0.40</td><td>- (not an extreme axis)</td></tr>
 *   <tr><td>flight</td><td>no (19/20)</td><td>yes (1/20, independent of the extreme axis)</td></tr>
 * </table>
 *
 * <p>"Half" above means the axis is drawn with a 50 % chance; the other half of dimensions keep the
 * vanilla value for that situational attribute, so most dimensions do not bounce, breathe better and
 * resist explosions at the same time. The extreme roll only ever picks one of the twelve baseline
 * physics axes; the five situational axes stay inside their normal range.
 *
 * <h2>How it is applied</h2>
 *
 * <p>Every axis is a <b>transient</b> {@link AttributeModifier} with the single stable identifier
 * {@code infinity:dim_attributes}, one modifier per attribute instance. Base values are never changed,
 * and other modifiers (armour, potions, other mods) are never removed: the code only ever touches the
 * modifier with its own id. On leaving a random dimension, entering a vanilla/hard-coded dimension, or
 * disabling the feature, every attribute in {@link Rules#ALL} is asked to
 * {@link AttributeInstance#removeModifier(Identifier) remove} that id.
 *
 * <p>Both "scaled" axes ({@link AttributeModifier.Operation#ADD_MULTIPLIED_BASE}) and "added" axes
 * ({@link AttributeModifier.Operation#ADD_VALUE}) are expressed as modifier amounts: a multiplier of
 * {@code 1.2} becomes {@code +0.2 × base}, a bounciness of {@code 0.30} becomes {@code +0.30} on a base
 * of zero. An amount of zero removes the modifier instead of adding a no-op one.
 *
 * <h2>Flight</h2>
 *
 * <p>Flight is not an attribute. In a flight dimension a survival/adventure player gets
 * {@code abilities.mayfly = true} and one {@link ServerPlayer#onUpdateAbilities()} call, which is the
 * same path the creative game mode uses. Creative and spectator players are never touched (their game
 * mode already allows flight). When the player leaves, the feature clears {@code mayfly}/{@code flying}
 * <b>only</b> if the current game mode would not allow flight anyway; {@link #revokeFlight} returns
 * immediately for creative and spectator, so a game-mode change is never undone.
 *
 * <h2>Events and cadence</h2>
 *
 * <p>{@link #registerEvents()} wires the Fabric API hooks (no mixin):
 *
 * <ul>
 *   <li>{@code ServerPlayerEvents.AFTER_RESPAWN} applies the profile for the {@code ServerPlayer}
 *       instance that actually exists afterwards,</li>
 *   <li>{@code ServerPlayConnectionEvents.JOIN} does the same for a player who logs in directly inside
 *       a random dimension,</li>
 *   <li>{@code ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL} is the immediate portal /
 *       teleport path,</li>
 *   <li>{@code ServerPlayConnectionEvents.DISCONNECT} drops the per-player bookkeeping,</li>
 *   <li>{@code ServerTickEvents.END_SERVER_TICK} reconciles every online player once per second
 *       ({@value #CHECK_INTERVAL_TICKS} ticks) as a safety net for anything that moves a player without
 *       firing the level-change event, and is what strips everything when the feature is disabled.</li>
 * </ul>
 *
 * <p>The reconcile compares the dimension id with the id recorded when the profile was last applied,
 * so the common case is one map lookup per second per player and <b>no</b> attribute packet. A profile
 * is only re-sent when the player actually changes dimension, teleports, or respawns.
 *
 * <h2>Switches</h2>
 *
 * <p>Enabled by default. {@code -Dinfinity.randomAttributes=false} disables the feature: the next
 * one-second reconcile removes every modifier and revokes a flight grant. Only the literal value
 * {@code false} (case-insensitive, surrounding whitespace ignored) disables it, so a typo such as
 * {@code 0} or an empty value keeps the feature on rather than silently changing every dimension.
 * This is a system property only; {@code InfinityConfig} is deliberately not touched.
 */
public final class DimensionAttributes {

    /** System property that disables the feature when set to {@code false} (default: on). */
    public static final String ENABLED_PROPERTY = "infinity.randomAttributes";

    /** One axis in twenty is snapped to its extreme value. */
    public static final int EXTREME_ONE_IN = 20;

    /** One dimension in twenty grants flight, independently of the attribute selection. */
    public static final int FLIGHT_ONE_IN = 20;

    // Keep the exact legacy bound, including Random's rejection behaviour. The original
    // flight worlds (draw 0) retain their modifiers. Draws 1..9 add flight alone.
    private static final int FLIGHT_DRAW_BOUND = 200;

    /** The ordinary modifier roll remains independent of flight and of terrain generation. */
    public static final int PROFILE_ONE_IN = 20;

    /** The share of dimensions with an attribute profile (1 / {@link #PROFILE_ONE_IN}). */
    public static final double PROFILE_SHARE = 1.0 / PROFILE_ONE_IN;

    /** Reconcile cadence: 20 ticks = one second at 20 TPS. */
    public static final int CHECK_INTERVAL_TICKS = 20;

    /** Prefix mixed into {@link DimHash} to keep this stream independent of the spec stream. */
    private static final String SEED_PREFIX = "dimension_attributes:";

    /** Path of the one modifier id this feature uses on every attribute instance. */
    private static final String MODIFIER_PATH = "dim_attributes";

    /** The axis names used by {@link Tuning#extremeAxis()}; {@code NONE} is the normal case. */
    private static final Axis[] EXTREME_AXES = {
            Axis.GRAVITY,
            Axis.MOVEMENT_SPEED,
            Axis.JUMP_STRENGTH,
            Axis.SCALE,
            Axis.STEP_HEIGHT,
            Axis.SAFE_FALL_DISTANCE,
            Axis.FALL_DAMAGE,
            Axis.INTERACTION_RANGE,
            Axis.SNEAKING_SPEED,
            Axis.FRICTION,
            Axis.AIR_DRAG,
            Axis.BURNING_TIME
    };

    /** What is currently applied to one player, so a per-second check can stay a map lookup. */
    private record Applied(int dimensionId, boolean flight) {}

    /**
     * Per-player applied state. Keyed by UUID rather than by {@link ServerPlayer} instance because a
     * respawn creates a new instance for the same player.
     */
    private static final Map<UUID, Applied> APPLIED = new ConcurrentHashMap<>();

    /** Guards {@link #registerEvents()} against a double call from an entry point. */
    private static volatile boolean registered;

    private DimensionAttributes() {}

    // ---------------------------------------------------------------------------------------
    // Deterministic tuning
    // ---------------------------------------------------------------------------------------

    /**
     * The stable seed of the attribute stream for {@code id}.
     *
     * <p>Deliberately a different text than the dimension spec's own hash so the two streams are
     * independent: changing the attribute profile must never change the terrain of a dimension.
     *
     * @param id any 20w14 dimension id (the sign is preserved in the text, exactly like
     *           {@code DimensionSpec#from})
     * @return a 31-bit non-negative hash, usable as a {@link Random} seed
     */
    public static int seedFor(int id) {
        return DimHash.hash(SEED_PREFIX + id);
    }

    /**
     * Whether the ordinary attribute selection succeeded. The original flight worlds
     * also keep their modifiers, as decided in {@link #selectionFor(int)}.
     */
    public static boolean hasProfile(int id) {
        return profileFromSeed(seedFor(id));
    }

    private static boolean profileFromSeed(int seed) {
        return Math.floorMod(seed, PROFILE_ONE_IN) == 0;
    }

    /** Both server-side ability grants and advance notices use this deterministic selection. */
    public static boolean grantsFlight(int id) {
        return enabled() && eligible(id) && tuningFor(id).flight();
    }

    record Selection(Tuning tuning, boolean modifiers) {
        boolean active() {
            return modifiers || tuning.flight();
        }
    }

    /**
     * Derives the complete attribute profile of a dimension id.
     *
     * <p>Pure and deterministic: it touches no registry, no level and no player, so it can run on a
     * bare JVM (and is what {@code DimensionAttributesTest} exercises). Calling it twice with the same
     * id returns equal records; two different ids almost always return different records.
     *
     * <p>Call order (any change shifts every later axis, exactly like the 20w14 spec RNG):
     *
     * <pre>
     *  1..12  uniform baseline axes: gravity, movement speed, jump strength, scale, step height,
     *         safe fall distance, fall damage, interaction range, sneaking speed, friction,
     *         air drag, burning time
     *  13..17  situational axes: bounciness, water movement efficiency, oxygen bonus,
     *         explosion knockback resistance, knockback resistance
     *  18      extreme roll: nextInt(20) == 0, then an axis, then a high/low direction
     *  19      flight roll: nextInt(200) &lt; 10 (draw zero keeps the original modifiers)
     * </pre>
     *
     * @param id a 20w14 dimension id
     * @return the immutable profile for that id
     */
    public static Tuning tuningFor(int id) {
        return selectionFor(id).tuning();
    }

    static Selection selectionFor(int id) {
        int seed = seedFor(id);
        Random random = new Random(seed);

        // 1..12: baseline axes, uniform in their normal range and quantised to 0.001.
        double gravity = rounded(random, 0.50, 1.50);
        double movementSpeed = rounded(random, 0.80, 1.20);
        double jumpStrength = rounded(random, 0.80, 1.20);
        double scale = rounded(random, 0.70, 1.30);
        double stepHeight = rounded(random, 0.80, 1.30);
        double safeFallDistance = rounded(random, 0.60, 1.60);
        double fallDamage = rounded(random, 0.60, 1.60);
        double interactionRange = rounded(random, 0.85, 1.15);
        double sneakingSpeed = rounded(random, 0.80, 1.20);
        double friction = rounded(random, 0.65, 1.35);
        double airDrag = rounded(random, 0.70, 1.40);
        double burningTime = rounded(random, 0.60, 1.60);

        // 13..17: zero-inflated axes. Half of the dimensions keep the vanilla value, which keeps a
        // dimension from feeling like a pile of unrelated effects.
        double bounciness = random.nextBoolean() ? rounded(random, 0.05, 0.30) : 0.0;
        double waterMovementEfficiency = random.nextBoolean() ? rounded(random, 0.10, 0.60) : 0.0;
        double oxygenBonus = random.nextBoolean() ? rounded(random, 1.00, 4.00) : 0.0;
        double explosionKnockbackResistance =
                random.nextBoolean() ? rounded(random, 0.05, 0.35) : 0.0;
        double knockbackResistance = rounded(random, -0.20, 0.40);

        // 18: one axis in twenty is snapped to its hard bound. The hard bound is deliberately outside
        // the normal range, so the rare dimension is noticeable rather than just a tail of the same
        // distribution.
        Axis extremeAxis = Axis.NONE;
        if (random.nextInt(EXTREME_ONE_IN) == 0) {
            extremeAxis = EXTREME_AXES[random.nextInt(EXTREME_AXES.length)];
            boolean high = random.nextBoolean();
            switch (extremeAxis) {
                case GRAVITY -> gravity = high ? 1.90 : 0.35;
                case MOVEMENT_SPEED -> movementSpeed = high ? 1.45 : 0.65;
                case JUMP_STRENGTH -> jumpStrength = high ? 1.45 : 0.65;
                case SCALE -> scale = high ? 1.60 : 0.55;
                case STEP_HEIGHT -> stepHeight = high ? 1.55 : 0.65;
                case SAFE_FALL_DISTANCE -> safeFallDistance = high ? 2.00 : 0.40;
                case FALL_DAMAGE -> fallDamage = high ? 2.20 : 0.40;
                case INTERACTION_RANGE -> interactionRange = high ? 1.30 : 0.75;
                case SNEAKING_SPEED -> sneakingSpeed = high ? 1.40 : 0.70;
                case FRICTION -> friction = high ? 1.90 : 0.40;
                case AIR_DRAG -> airDrag = high ? 1.80 : 0.50;
                case BURNING_TIME -> burningTime = high ? 2.00 : 0.40;
                default -> throw new IllegalStateException("unexpected extreme axis " + extremeAxis);
            }
        }

        // 19: flight, independent of the extreme roll.
        int draw = random.nextInt(FLIGHT_DRAW_BOUND);
        boolean flight = draw < FLIGHT_DRAW_BOUND / FLIGHT_ONE_IN;

        Tuning tuning = new Tuning(
                gravity,
                movementSpeed,
                jumpStrength,
                scale,
                stepHeight,
                safeFallDistance,
                fallDamage,
                interactionRange,
                sneakingSpeed,
                friction,
                airDrag,
                burningTime,
                bounciness,
                waterMovementEfficiency,
                oxygenBonus,
                explosionKnockbackResistance,
                knockbackResistance,
                flight,
                extremeAxis);
        return new Selection(tuning, draw == 0 || profileFromSeed(seed));
    }

    /** A uniform draw in {@code [min, max)}, quantised to 0.001 and never NaN. */
    private static double rounded(Random random, double min, double max) {
        double value = min + (max - min) * random.nextDouble();
        return Math.round(value * 1_000.0) / 1_000.0;
    }

    /**
     * One attribute's modifier rule: which attribute, which operation and how to read the amount from a
     * {@link Tuning}.
     */
    private record Rule(Holder<Attribute> attribute, AttributeModifier.Operation operation,
                        ToDoubleFunction<Tuning> amount) {}

    /**
     * The attribute table, built lazily.
     *
     * <p>Nested in a holder class on purpose: creating this list touches {@link Attributes}' static
     * initialiser (and therefore the attribute registry). The pure tuning tests must not need a
     * registry, so {@link DimensionAttributes} itself has no Minecraft-typed static fields.
     */
    private static final class Rules {

        /** The single modifier id shared by every attribute instance (sets are per attribute). */
        private static final Identifier MODIFIER_ID =
                Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, MODIFIER_PATH);

        /** Every attribute this feature may touch; only ones the player actually has are applied. */
        private static final List<Rule> ALL = List.of(
                scaled(Attributes.GRAVITY, Tuning::gravity),
                scaled(Attributes.MOVEMENT_SPEED, Tuning::movementSpeed),
                scaled(Attributes.JUMP_STRENGTH, Tuning::jumpStrength),
                scaled(Attributes.SCALE, Tuning::scale),
                scaled(Attributes.STEP_HEIGHT, Tuning::stepHeight),
                scaled(Attributes.SAFE_FALL_DISTANCE, Tuning::safeFallDistance),
                scaled(Attributes.FALL_DAMAGE_MULTIPLIER, Tuning::fallDamage),
                scaled(Attributes.BLOCK_INTERACTION_RANGE, Tuning::interactionRange),
                scaled(Attributes.ENTITY_INTERACTION_RANGE, Tuning::interactionRange),
                scaled(Attributes.SNEAKING_SPEED, Tuning::sneakingSpeed),
                scaled(Attributes.FRICTION_MODIFIER, Tuning::friction),
                scaled(Attributes.AIR_DRAG_MODIFIER, Tuning::airDrag),
                scaled(Attributes.BURNING_TIME, Tuning::burningTime),
                added(Attributes.BOUNCINESS, Tuning::bounciness),
                added(Attributes.WATER_MOVEMENT_EFFICIENCY, Tuning::waterMovementEfficiency),
                added(Attributes.OXYGEN_BONUS, Tuning::oxygenBonus),
                added(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE, Tuning::explosionKnockbackResistance),
                added(Attributes.KNOCKBACK_RESISTANCE, Tuning::knockbackResistance));

        private Rules() {}

        /** A final multiplier ({@code 1.0} = vanilla) becomes an {@code ADD_MULTIPLIED_BASE} amount. */
        private static Rule scaled(Holder<Attribute> attribute, ToDoubleFunction<Tuning> multiplier) {
            return new Rule(attribute, AttributeModifier.Operation.ADD_MULTIPLIED_BASE,
                    tuning -> multiplier.applyAsDouble(tuning) - 1.0);
        }

        /** An additive amount ({@code 0} = vanilla) is used as an {@code ADD_VALUE} amount. */
        private static Rule added(Holder<Attribute> attribute, ToDoubleFunction<Tuning> amount) {
            return new Rule(attribute, AttributeModifier.Operation.ADD_VALUE, amount);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Scope
    // ---------------------------------------------------------------------------------------

    /** Whether the feature is enabled; only an explicit {@code false} disables it. */
    public static boolean enabled() {
        String value = System.getProperty(ENABLED_PROPERTY);
        return value == null || !"false".equalsIgnoreCase(value.strip());
    }

    /**
     * Whether {@code id} is a dimension this feature may tune.
     *
     * <p>Pure (no level, no registry), so the scope rule is unit-testable. It rejects the sentinel
     * {@link DimensionManager#NO_ID} and every hard-coded id from {@link SpecialDimensionIds},
     * including {@code lastpage}. Vanilla dimensions never reach this method because
     * {@link DimensionManager#idFromKey} only accepts the {@code infinity:dim_<n>} shape.
     *
     * @param id a dimension id parsed by {@link DimensionManager#idFromKey}
     * @return {@code true} only for a random (generated) 20w14 dimension
     */
    public static boolean eligible(int id) {
        return id != DimensionManager.NO_ID && !SpecialDimensionIds.isSpecial(id);
    }

    /**
     * The random dimension the player is in, or {@link DimensionManager#NO_ID}.
     *
     * <p>Uses {@link ServerPlayer#level()} rather than the position or a client-side cache: after a
     * teleport the server player already points at the destination level, which is exactly what the
     * one-second reconcile needs.
     */
    private static int randomDimensionId(ServerPlayer player) {
        if (player == null) {
            return DimensionManager.NO_ID;
        }
        ResourceKey<Level> key = player.level().dimension();
        int id = DimensionManager.idFromKey(key);
        return eligible(id) ? id : DimensionManager.NO_ID;
    }

    // ---------------------------------------------------------------------------------------
    // Event wiring
    // ---------------------------------------------------------------------------------------

    /**
     * Registers the Fabric API hooks. Must be called from the common {@code ModInitializer} once.
     *
     * <p>No mixin is involved: join, respawn and level changes have dedicated events, and the
     * once-per-second server tick poll is the safety net (and the path that removes modifiers when
     * {@code -Dinfinity.randomAttributes=false} is set after a profile was applied).
     */
    public static void registerEvents() {
        if (registered) {
            return;
        }
        registered = true;

        ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> refresh(newPlayer));
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> refresh(handler.player));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
                (player, origin, destination) -> refresh(player));
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> APPLIED.remove(handler.player.getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(DimensionAttributes::onEndServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> APPLIED.clear());

        InfinityMod.LOGGER.info(
                "[attributes] random dimension attributes {} ({} = false disables, flight 1/{}, "
                        + "extreme axis 1/{}, reconcile every {} ticks)",
                enabled() ? "enabled" : "disabled", ENABLED_PROPERTY, FLIGHT_ONE_IN, EXTREME_ONE_IN,
                CHECK_INTERVAL_TICKS);
    }

    /** Once per second: reconcile every online player, or strip everything when disabled. */
    private static void onEndServerTick(MinecraftServer server) {
        if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (!enabled()) {
            for (ServerPlayer player : players) {
                clear(player);
            }
            APPLIED.clear();
            return;
        }
        for (ServerPlayer player : players) {
            reconcile(player);
        }
    }

    /** The dimension-change path: cheap when the player has not changed dimension. */
    private static void reconcile(ServerPlayer player) {
        UUID uuid = player.getUUID();
        int id = randomDimensionId(player);
        Applied applied = APPLIED.get(uuid);
        if (id == DimensionManager.NO_ID) {
            if (applied != null) {
                clear(player);
            }
            return;
        }
        if (applied != null && applied.dimensionId() == id) {
            // Same dimension: keep the hot path a map lookup. The one exception is a flight grant
            // that a game-mode change (creative -> survival) has just cleared; re-grant it without
            // touching the attribute modifiers.
            if (applied.flight() && !player.isCreative() && !player.isSpectator()
                    && !player.getAbilities().mayfly) {
                grantFlight(player);
            }
            return;
        }
        Selection selection = selectionFor(id);
        if (selection.active()) {
            apply(player, id, selection);
        } else if (applied != null) {
            clear(player);
        }
    }

    /**
     * Applies the profile of the player's current dimension (or removes everything when they are not
     * in a random dimension). Used by join and respawn; the regular dimension change is handled by
     * {@link #reconcile}.
     */
    public static void refresh(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (!enabled()) {
            clear(player);
            return;
        }
        int id = randomDimensionId(player);
        if (id == DimensionManager.NO_ID) {
            clear(player);
            return;
        }
        Selection selection = selectionFor(id);
        if (!selection.active()) {
            clear(player);
            return;
        }
        apply(player, id, selection);
    }

    /** Applies one profile and records it as the player's current state. */
    private static void apply(ServerPlayer player, int id, Selection selection) {
        Tuning tuning = selection.tuning();
        Applied previous = APPLIED.remove(player.getUUID());
        if (previous != null && previous.flight() && !tuning.flight()) {
            revokeFlight(player);
        }
        if (selection.modifiers()) {
            applyModifiers(player, tuning);
        } else {
            // A new flight-only destination must shed the previous dimension's modifiers.
            removeModifiers(player);
        }
        boolean flight = tuning.flight();
        if (flight) {
            grantFlight(player);
        }
        APPLIED.put(player.getUUID(), new Applied(id, flight));
    }

    /**
     * Removes every modifier and a flight grant this feature is responsible for.
     *
     * <p>Modifiers are removed even when no {@link Applied} entry exists (for example after a missed
     * disconnect), because removing a modifier id that is absent is a no-op. Flight is only revoked
     * when the recorded dimension granted it, so a player who is merely passing through a non-flight
     * dimension is not stripped of a flight grant from another source.
     */
    private static void clear(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Applied applied = APPLIED.remove(player.getUUID());
        removeModifiers(player);
        if (applied != null && applied.flight()) {
            revokeFlight(player);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Attribute application
    // ---------------------------------------------------------------------------------------

    /** Adds/updates our modifier on every attribute the player actually has. */
    private static void applyModifiers(ServerPlayer player, Tuning tuning) {
        for (Rule rule : Rules.ALL) {
            AttributeInstance instance = player.getAttribute(rule.attribute());
            if (instance == null) {
                // An attribute this entity type does not have (26.3's flying_speed is one example).
                // Skipping is the only safe behaviour: the registry holder is valid, the instance is
                // simply absent from the entity's AttributeSupplier.
                continue;
            }
            double amount = rule.amount().applyAsDouble(tuning);
            if (Math.abs(amount) < 1.0E-9) {
                instance.removeModifier(Rules.MODIFIER_ID);
            } else {
                instance.addOrUpdateTransientModifier(new AttributeModifier(
                        Rules.MODIFIER_ID, amount, rule.operation()));
            }
        }
    }

    /** Removes our modifier id from every attribute; other modifiers are left untouched. */
    private static void removeModifiers(ServerPlayer player) {
        for (Rule rule : Rules.ALL) {
            AttributeInstance instance = player.getAttribute(rule.attribute());
            if (instance != null) {
                instance.removeModifier(Rules.MODIFIER_ID);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Flight
    // ---------------------------------------------------------------------------------------

    /**
     * Grants creative-style flight through the ability flags.
     *
     * <p>Creative and spectator players are left alone: their game mode already allows flight and
     * this code must not touch it.
     */
    private static void grantFlight(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator()) {
            return;
        }
        Abilities abilities = player.getAbilities();
        if (!abilities.mayfly) {
            abilities.mayfly = true;
            player.onUpdateAbilities();
        }
    }

    /**
     * Removes a flight grant, but only when the game mode would not allow flight anyway.
     *
     * <p>Creative and spectator players are never touched. Survival/adventure players get
     * {@code mayfly=false} and {@code flying=false} in one ability update, so a player who is hovering
     * when they step through the portal drops out of flight cleanly instead of being left in a state
     * the server does not allow.
     */
    private static void revokeFlight(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator()) {
            return;
        }
        Abilities abilities = player.getAbilities();
        if (abilities.mayfly || abilities.flying) {
            abilities.mayfly = false;
            abilities.flying = false;
            player.onUpdateAbilities();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Tuning record
    // ---------------------------------------------------------------------------------------

    /**
     * Which axis a rare extreme landed on, for diagnostics and tests. {@link #NONE} is the common case.
     */
    public enum Axis {
        NONE,
        GRAVITY,
        MOVEMENT_SPEED,
        JUMP_STRENGTH,
        SCALE,
        STEP_HEIGHT,
        SAFE_FALL_DISTANCE,
        FALL_DAMAGE,
        INTERACTION_RANGE,
        SNEAKING_SPEED,
        FRICTION,
        AIR_DRAG,
        BURNING_TIME
    }

    /**
     * The immutable attribute profile of one dimension.
     *
     * <p>The first twelve components are <b>final multipliers</b> ({@code 1.0} = vanilla). The next
     * five are <b>additive amounts</b> ({@code 0.0} = vanilla). {@link #flight()} and
     * {@link #extremeAxis()} are control fields, not attributes.
     *
     * <p>All values are finite and quantised to 0.001. The invariant is enforced by
     * {@link #tuningFor(int)} (a bounded uniform draw or a hard-bound snapshot), not by a validating
     * constructor, because the record is also the test-visible documentation of the distribution.
     *
     * @param gravity                     gravity multiplier, normal 0.50..1.50, extreme 0.35/1.90
     * @param movementSpeed               movement speed multiplier, normal 0.80..1.20,
     *                                    extreme 0.65/1.45
     * @param jumpStrength                jump strength multiplier, normal 0.80..1.20,
     *                                    extreme 0.65/1.45
     * @param scale                       body scale multiplier, normal 0.70..1.30, extreme 0.55/1.60
     * @param stepHeight                  step height multiplier, normal 0.80..1.30,
     *                                    extreme 0.65/1.55
     * @param safeFallDistance            safe fall distance multiplier, normal 0.60..1.60,
     *                                    extreme 0.40/2.00
     * @param fallDamage                  fall damage multiplier, normal 0.60..1.60,
     *                                    extreme 0.40/2.20
     * @param interactionRange            block and entity interaction range multiplier, normal
     *                                    0.85..1.15, extreme 0.75/1.30
     * @param sneakingSpeed               sneaking speed multiplier, normal 0.80..1.20,
     *                                    extreme 0.70/1.40
     * @param friction                    friction modifier multiplier, normal 0.65..1.35,
     *                                    extreme 0.40/1.90; higher values make the ground slipperier
     *                                    (26.3 computes {@code 1 - (1 - blockFriction) * modifier})
     * @param airDrag                     air drag modifier multiplier, normal 0.70..1.40,
     *                                    extreme 0.50/1.80; higher values slow airborne movement
     * @param burningTime                 burning time multiplier, normal 0.60..1.60,
     *                                    extreme 0.40/2.00
     * @param bounciness                  additive bounciness (0 or 0.05..0.30)
     * @param waterMovementEfficiency     additive water movement efficiency (0 or 0.10..0.60)
     * @param oxygenBonus                 additive oxygen bonus (0 or 1..4); each point gives a
     *                                    {@code 1/(1+bonus)} chance to skip an air tick
     * @param explosionKnockbackResistance additive explosion knockback resistance
     *                                    (0 or 0.05..0.35)
     * @param knockbackResistance         additive knockback resistance (-0.20..0.40)
     * @param flight                      {@code true} for the 1/20 flight dimensions
     * @param extremeAxis                 the axis snapped by the 1/20 extreme roll, or
     *                                    {@link Axis#NONE}
     */
    public record Tuning(
            double gravity,
            double movementSpeed,
            double jumpStrength,
            double scale,
            double stepHeight,
            double safeFallDistance,
            double fallDamage,
            double interactionRange,
            double sneakingSpeed,
            double friction,
            double airDrag,
            double burningTime,
            double bounciness,
            double waterMovementEfficiency,
            double oxygenBonus,
            double explosionKnockbackResistance,
            double knockbackResistance,
            boolean flight,
            Axis extremeAxis) {
    }
}
