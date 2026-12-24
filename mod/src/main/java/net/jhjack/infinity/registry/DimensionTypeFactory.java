package net.jhjack.infinity.registry;

import java.util.List;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.worldgen.WaterPolicy;
import net.jhjack.infinity.core.SkyColor;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.jhjack.infinity.worldgen.random.NoodleDimensions;
import net.jhjack.infinity.worldgen.random.RandomSoundscape;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.attribute.AmbientSounds;
import net.minecraft.world.attribute.BackgroundMusic;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * Builds a 26.3 {@link DimensionType} out of a {@link DimensionSpec}.
 *
 * <p>The overworld type is used as the structural template: 26.3 requires a lot of fields that the
 * 1.16 original did not have ({@code minY}/{@code height}/{@code logicalHeight},
 * {@code infiniburn}, {@code monsterSettings}, {@code cardinalLightType}, {@code timelines},
 * {@code defaultClock}, ...). Those are copied verbatim; only the fields the original
 * {@code GeneratedDimension} actually overrode are replaced:
 *
 * <table border="1">
 *   <caption>Spec to DimensionType mapping</caption>
 *   <tr><th>Spec field</th><th>26.3 target</th></tr>
 *   <tr><td>{@code fixedTime}</td><td>{@code hasFixedTime}</td></tr>
 *   <tr><td>{@code skyLight}</td><td>{@code hasSkyLight}</td></tr>
 *   <tr><td>{@code hasCeiling}</td><td>{@code hasCeiling}</td></tr>
 *   <tr><td>{@code brightnessMix}</td><td>{@code ambientLight}</td></tr>
 *   <tr><td>{@code endSky}</td><td>{@code skybox = END : OVERWORLD}</td></tr>
 *   <tr><td>{@code foggy}</td><td>{@code visual/fog_start_distance},
 *       {@code visual/fog_end_distance}</td></tr>
 *   <tr><td>{@code cloudHeight}</td><td>{@code visual/cloud_height}</td></tr>
 *   <tr><td>{@code ultraWarm}</td><td>{@code gameplay/water_evaporates}, {@code gameplay/fast_lava}</td></tr>
 *   <tr><td>(no spec field: {@link SkyColor#derive(DimensionSpec)})</td>
 *       <td>{@code visual/sky_color}</td></tr>
 * </table>
 *
 * <p><b>{@code visual/fog_color} is intentionally left at the overworld value</b> (the M1 code
 * pinned it to {@code fogB}). The original formula is
 * {@code biomeFogColor * (brightness * fogA + fogB)}, i.e. the attribute must carry the <i>base</i>
 * colour, not the {@code fogB} term; pinning it to {@code fogB} would square that term once the M5b
 * {@code AtmosphericFogEnvironment} mixin multiplies by {@code (brightness * fogA + fogB)}. Keeping
 * the overworld value also preserves per-biome fog colours (the biome attribute layer still
 * overrides it) and leaves a sensible vanilla-looking fallback if the M5b hook is turned off.
 * {@link #fogColor(DimensionSpec)} / {@link #fogColorHex(DimensionSpec)} still expose the
 * {@code fogB} term for {@code /infinity info} and diagnostics.
 *
 * <p><b>{@code visual/sky_color}</b> is written <i>for random {@code dim_<id>} dimensions only</i>
 * by {@link #create}: the value is {@link SkyColor#derive(DimensionSpec)}, a 50/50 blend of the
 * dimension's {@code fogA}/{@code fogB} vectors lifted into {@code 0.15..1}. The 43 hard-coded
 * dimensions build their types through {@link SpecialDimension#createType} / {@link #createSpecial}
 * and keep the overworld colour; vanilla dimensions are never touched.
 *
 * <p>26.3 layers a biome's {@code visual/sky_color} <b>above</b> the dimension attribute, and the
 * port's {@code _generated} biomes also write one (from 1.16 temperature), so the dimension value is
 * normally shadowed. The client therefore <i>also</i> replaces the final sky colour in
 * {@code SkyRendererMixin}, which reads this very attribute and applies the 20w14 day/night factor.
 * That makes the visible sky independent of whether the client applies runtime-registered biome
 * attributes (see {@code docs/research/28-particles-and-sky.md}). <b>Do not remove the attribute</b>:
 * it is the synced, data-driven source the mixin reads, and it is the correct value for any biome
 * that does not override it.
 */
public final class DimensionTypeFactory {

    /**
     * Fog distances used when {@code foggy} is set. The original only exposed a boolean
     * ({@code isFoggyAt}); these constants are the "short" / "long" pair the M1 task asks for and
     * are intentionally conservative so the switch is visible in-game.
     */
    public static final float FOG_START_SHORT = 8.0f;
    public static final float FOG_END_SHORT = 96.0f;
    public static final float FOG_START_LONG = 64.0f;
    public static final float FOG_END_LONG = 512.0f;

    private DimensionTypeFactory() {}

    /**
     * Builds the {@code DimensionType} for {@code spec}.
     *
     * <p>G-series dimensions route through {@link SpecialDimensions#forId}: a registered
     * {@link SpecialDimension} owns its own type (G06's 256-block void world, G40's overworld shape,
     * …), and every other id gets the random-dimension type of {@link #createRandom}. This is the
     * only place that has to know about special dimensions, so a batch never touches this class.
     *
     * <p>The random sky colour is added <b>only</b> on the non-special branch. The default
     * {@link SpecialDimension#createType} delegates to {@link #createGeneric}, which deliberately
     * does not write {@code visual/sky_color}, so the 43 hard-coded dimensions keep the overworld
     * sky even when they reuse the generic shape.
     *
     * @param registry the live {@code DIMENSION_TYPE} registry (only used to read the overworld
     *                 template)
     * @param spec     the derived spec for the dimension being created
     */
    public static DimensionType create(Registry<DimensionType> registry, DimensionSpec spec) {
        return create(registry, spec, null);
    }

    /**
     * M39: the plan-aware variant used by {@code DimensionManager}. {@code minY}/{@code height}/
     * {@code logicalHeight} and the monster settings come from the persisted plan, so a dimension
     * that was first built before a config change keeps the dimension type it was generated with
     * (26.3's {@link DimensionType} is syncable, a silently changing type corrupts a save).
     *
     * @param plan the resolved plan, or {@code null} for the pre-M39 spec-derived shape (used by the
     *             hard-coded G-series dimensions, which never have a plan)
     */
    public static DimensionType create(Registry<DimensionType> registry, DimensionSpec spec,
                                       @org.jspecify.annotations.Nullable ResolvedPlan plan) {
        SpecialDimension special = SpecialDimensions.forId(spec.id());
        if (special != null) {
            return special.createType(registry, spec);
        }
        // The id may be one of the 43 that no batch has registered (yet). Such a dimension still
        // reuses the generic shape, but must not inherit the random sky colour.
        if (SpecialDimensions.isKnown(spec.id())) {
            return createGeneric(registry, spec);
        }
        return build(registry, spec, SkyColor.derive(spec), true, plan);
    }

    /**
     * The spec-derived {@code DimensionType} of a random {@code GeneratedDimension}, including its
     * deterministic sky colour ({@link SkyColor#derive(DimensionSpec)}).
     *
     * <p>{@code visual/sky_color} is a syncable environment attribute, so it reaches the client with
     * the rest of the dimension type (vanilla registry sync, or {@code DimensionTypeAddPayload} for
     * dimensions created while a player is online) and is the value {@code SkyRendererMixin} reads.
     */
    private static DimensionType createRandom(Registry<DimensionType> registry, DimensionSpec spec) {
        return build(registry, spec, SkyColor.derive(spec), true, null);
    }

    /**
     * The spec-derived {@code DimensionType} <b>without</b> a sky colour override.
     *
     * <p>This is the default {@link SpecialDimension#createType} of a G-series dimension that does
     * not override it, and it intentionally keeps the overworld's {@code visual/sky_color}: those 43
     * dimensions have fixed looks and must not inherit a random colour from their unused spec.
     *
     * <p>{@code faithfulRespawn} is {@code false} here: the bed/anchor attributes of a hard-coded
     * G-series dimension are left at the overworld template's values for now, because each of them is
     * a 1.16 set piece whose own {@code mayRespawn} has to be handled per dimension (the 20w14
     * {@code GeneratedDimension} base returns {@code false}, but the special subclasses override it
     * one by one). Only the random dimensions get the faithful rules today.
     */
    public static DimensionType createGeneric(Registry<DimensionType> registry, DimensionSpec spec) {
        return build(registry, spec, null, false, null);
    }

    /**
     * Shared body of {@link #createRandom} and {@link #createGeneric}.
     *
     * @param skyColour       the day sky colour to write, or {@code null} to keep the overworld value
     * @param faithfulRespawn {@code true} for a random {@code dim_<id>}: write the 20w14 bed/anchor
     *                        rules instead of inheriting the overworld ones (see {@link #respawnRules})
     * @param plan            the M39 plan of a random dimension, or {@code null} for the pre-M39
     *                        spec-derived shape (G-series types)
     */
    private static DimensionType build(Registry<DimensionType> registry, DimensionSpec spec,
                                       @Nullable float[] skyColour, boolean faithfulRespawn,
                                       @Nullable ResolvedPlan plan) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();

        float fogStart = spec.foggy() ? FOG_START_SHORT : FOG_START_LONG;
        float fogEnd = spec.foggy() ? FOG_END_SHORT : FOG_END_LONG;

        // M10: a FLOATING dimension is end-shaped, not overworld-shaped. Both presets of that family
        // (RandomWorldPlan#floatingPreset: minecraft:floating_islands for three ids in four, the
        // vanilla minecraft:end otherwise) fill y = 0..255, so the type uses the End's own shape
        // instead of the overworld template's -64..320. The noise generator is happy either way (26.3
        // clamps NoiseSettings to the height accessor), but with -64..320 a floating dimension spent
        // 64 guaranteed-empty layers under its floor and up to 128 above its ceiling.
        //
        // M28: the noodle kind is the exception. Its noise box is the overworld shape (-64..319, see
        // NoodleNoise) regardless of the spec's generatorType, so the dimension type must use the
        // overworld template too - otherwise a noodle id whose generatorType happens to be FLOATING
        // would get a 0..255 End type while its terrain extends to -64..319 (the exact desync this
        // class exists to prevent). NoodleDimensions#overworldShape is the shared predicate.
        //
        // M39: when a plan is present, its minY/height/logicalHeight are the authority (the plan was
        // recorded before the first chunk of this id was generated; a config change must not move an
        // existing dimension's box).
        boolean overworldShape = plan != null ? plan.overworldShape()
                : NoodleDimensions.overworldShape(spec);
        int minY;
        int height;
        int logicalHeight;
        if (plan != null) {
            minY = plan.minY();
            height = plan.height();
            logicalHeight = plan.logicalHeight();
        } else {
            minY = overworldShape ? base.minY() : RandomWorldPlan.FLOATING_MIN_Y;
            height = overworldShape ? base.height() : RandomWorldPlan.FLOATING_HEIGHT;
            logicalHeight = overworldShape ? base.logicalHeight()
                    : RandomWorldPlan.FLOATING_LOGICAL_HEIGHT;
        }

        EnvironmentAttributeMap.Builder attributeBuilder = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                // M5b: visual/fog_color stays at the overworld (biome-base) value on purpose; the
                // client-side AtmosphericFogEnvironment mixin applies base * (brightness*fogA+fogB).
                // fogB is not written here any more - see the class javadoc.
                .set(EnvironmentAttributes.FOG_START_DISTANCE, fogStart)
                .set(EnvironmentAttributes.FOG_END_DISTANCE, fogEnd)
                .set(EnvironmentAttributes.CLOUD_HEIGHT, (float) spec.cloudHeight())
                .set(EnvironmentAttributes.WATER_EVAPORATES, faithfulRespawn ? WaterPolicy.evaporates(spec, plan) : spec.ultraWarm())
                .set(EnvironmentAttributes.FAST_LAVA, spec.ultraWarm())
                // 20w14inf is a 1.16.1 snapshot: 1.16.2 added piglin zombification, so the original
                // has no such rule at all and a piglin (or hoglin) in any infinity dimension must stay
                // as it is. 26.3's attribute defaults to true (the overworld inherits it), which is why
                // the overworld template made random dimensions zombify them; the nether's JSON is the
                // only vanilla dimension that turns it off. Unconditional: every type this class
                // builds is an infinity dimension.
                .set(EnvironmentAttributes.PIGLINS_ZOMBIFY, false);
        if (skyColour != null) {
            if (skyColour.length != SkyColor.CHANNELS) {
                throw new IllegalArgumentException("sky colour needs 3 channels");
            }
            attributeBuilder.set(EnvironmentAttributes.SKY_COLOR,
                    new Vector3f(skyColour[0], skyColour[1], skyColour[2]));
        }
        if (faithfulRespawn) {
            // 20w14's GeneratedDimension#mayRespawn() returns false (reference
            // world/level/dimension/DimensionGenerator.java lines 330-335), and 1.16's BedBlock#use
            // removes + explodes the bed whenever it is false (world/level/block/BedBlock.java
            // line 87). A charged respawn anchor is only accepted inside DimensionType.NETHER, so it
            // explodes in every generated dimension too (world/level/block/RespawnAnchorBlock.java,
            // the `getType() != DimensionType.NETHER` branch). 26.3 expresses the faithful pair as
            // destroy_on_use bed rules + respawn_anchor_works=false.
            //
            // bedAndAnchorRespawn=true is the user-facing escape hatch: the terrain, decoration and
            // everything else stay identical, only these three attributes swap to the overworld
            // behaviour (the bed rule CAN_SLEEP_WHEN_DARK sets the spawn on use and keeps sleeping
            // tied to darkness; the straw bed rule is set to the same value so a straw bed is a bed;
            // the anchor simply works).
            RespawnRules rules = respawnRulesFor(InfinityConfig.bedAndAnchorRespawn());
            attributeBuilder
                    .set(EnvironmentAttributes.BED_RULE, rules.bedRule())
                    .set(EnvironmentAttributes.STRAW_BED_RULE, rules.strawBedRule())
                    .set(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, rules.respawnAnchorWorks());

            // M34: dimension-level random audio. Only the random dim_<id> branch reaches here (every
            // hard-coded G-series type goes through createGeneric/createSpecial), so those keep the
            // overworld template audio exactly as before. The plan is a pure function of the
            // dimension id, and every sound is drawn from the full 26.3 SOUND_EVENT registry (so it
            // can be a mob sound, a block sound or a music track - the user explicitly asked for
            // "any SoundEvent"). The attribute values are syncable, so the client receives them
            // through the normal DimensionType sync / DimensionTypeAddPayload path.
            // M36.5: random audio is a *biome* attribute now (see RandomBiomeFactory and
            // RandomSoundscape). The dimension type deliberately writes nothing here, so an
            // audio-less dimension inherits the overworld template (mood=ambient.cave,
            // music=game/creative) and the generated biomes override it individually.
        }
        EnvironmentAttributeMap attributes = attributeBuilder.build();

        return new DimensionType(
                spec.fixedTime(),                       // hasFixedTime
                spec.skyLight(),                        // hasSkyLight
                spec.hasCeiling(),                      // hasCeiling
                base.hasEnderDragonFight(),
                base.coordinateScale(),
                minY,
                height,
                logicalHeight,
                base.infiniburn(),
                spec.brightnessMix(),                   // ambientLight
                // 怪物光照：随机维度的 nether 型（generatorType == CAVES）改用 26.3 下界的
                // monster_settings，其余维度（含全部 G 系列与随机 surface/floating）沿用主世界。
                // 见 randomMonsterSettings；这一行只影响随机分支，不碰 bed/anchor。
                faithfulRespawn
                        ? randomMonsterSettings(registry, spec, plan)
                        : base.monsterSettings(),
                spec.endSky() ? DimensionType.Skybox.END : DimensionType.Skybox.OVERWORLD,
                base.cardinalLightType(),
                attributes,
                base.timelines(),
                base.defaultClock());
    }

    /**
     * 随机维度的 {@code monsterSettings}：只有 nether 型（{@code generatorType == CAVES}）改用
     * 26.3 下界的设置，其余随机维度保持主世界模板。
     *
     * <h2>为什么</h2>
     * 26.3 的 {@code data/minecraft/dimension_type/the_nether.json} 是
     * {@code monster_spawn_light_level: 7}（常量）+ {@code monster_spawn_block_light_limit: 15}，
     * 主世界是 {@code uniform(0..7)} + {@code 0}。{@code Monster.isDarkEnoughToSpawn} 的语义是：
     *
     * <pre>
     * if (blockLightLimit &lt; 15 &amp;&amp; getBrightness(BLOCK, pos) &gt; blockLightLimit) return false;
     * if (getMaxLocalRawBrightness(pos) &gt; monsterSpawnLightTest.sample(random)) return false;
     * </pre>
     *
     * 随机维度原样复制了主世界的 {@code blockLightLimit = 0}，于是**任何**方块光（≥1）都会让怪物
     * 判定失败。nether 型随机维度的地表常常是岩浆海、荧石、海晶灯之类的高亮方块，整片区域都被
     * 方块光点亮，怪物（包括 spawn 表里抽到的烈焰人）因此几乎无法自然刷出；下界的
     * {@code blockLightLimit = 15} 正是原版为这种"到处发光"的地形准备的。
     *
     * <p>其余随机维度（surface / floating）没有这种地形，保持主世界设置；43 个硬编码 G 维度根本
     * 不走这个分支（{@link #createRandom} 是唯一把 {@code faithfulRespawn} 传 {@code true} 的调用方）。
     *
     * <p>数值取自运行中的 {@code DIMENSION_TYPE} 注册表而不是硬编码，所以数据包改了下界的
     * monster_settings 时这里会跟着变；下界类型不存在时退回主世界模板。
     */
    private static DimensionType.MonsterSettings randomMonsterSettings(
            Registry<DimensionType> registry, DimensionSpec spec,
            @Nullable ResolvedPlan plan) {
        int generatorType = plan != null ? plan.generatorType() : spec.generatorType();
        if (generatorType != DimensionSpec.GENERATOR_CAVES) {
            return registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value().monsterSettings();
        }
        return registry.get(BuiltinDimensionTypes.NETHER)
                .map(holder -> holder.value().monsterSettings())
                .orElseGet(() -> registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD)
                        .value().monsterSettings());
    }

    /**
     * The common shape of a 20w14 hard-coded dimension: overworld template plus the few constants the
     * original class set.
     *
     * <p>Public because the G-series classes build their own types with it (G06's 256-high void
     * world, G40/G14's overworld shape); see {@code world/special/SpecialDimensionSettings} for the
     * two ready-made presets.
     *
     * <p>{@code hasFixedTime} stays {@code false}: G06's {@code getTimeOfDay(i, 3000)} is an
     * <b>8× faster day cycle</b>, not a frozen noon (the task brief's "fixed noon" was a misreading;
     * 26.3 would need a custom clock to express it, deferred).
     */
    public static DimensionType createSpecial(DimensionType base, int minY, int height, int logicalHeight,
                                              float ambientLight, boolean hasCeiling, boolean hasSkyLight,
                                              EnvironmentAttributeMap attributes) {
        // Same 1.16.1 argument as in #build: a 20w14 dimension must not zombify piglins, and the 43
        // hard-coded dimensions build their types here (from the overworld attribute map, whose
        // gameplay/piglins_zombify default is true), not through #build.
        EnvironmentAttributeMap fixedAttributes = EnvironmentAttributeMap.builder()
                .putAll(attributes)
                .set(EnvironmentAttributes.PIGLINS_ZOMBIFY, false)
                .build();
        return new DimensionType(
                false,                                  // hasFixedTime: see javadoc above
                hasSkyLight,
                hasCeiling,
                false,                                  // ender dragon fight
                1.0,                                    // coordinateScale
                minY,
                height,
                logicalHeight,
                base.infiniburn(),
                ambientLight,
                base.monsterSettings(),
                DimensionType.Skybox.OVERWORLD,
                base.cardinalLightType(),
                fixedAttributes,
                base.timelines(),
                base.defaultClock());
    }

    /**
     * The bed/anchor attribute triple of a random dimension type.
     *
     * @param bedRule            value for {@code gameplay/bed_rule}
     * @param strawBedRule       value for {@code gameplay/straw_bed_rule}
     * @param respawnAnchorWorks value for {@code gameplay/respawn_anchor_works}
     */
    public record RespawnRules(BedRule bedRule, BedRule strawBedRule, boolean respawnAnchorWorks) {}

    /**
     * The bed/anchor rules of a random {@code dim_<id>}: faithful 20w14 (both explode) or the
     * opt-in overworld behaviour (a bed sets the spawn point, anchors work).
     *
     * <p>Pure, so both branches are unit-testable without a dimension registry; {@link #build}
     * and the {@code /infinity info} line both read it, so the printed value cannot drift from the
     * registered {@code DimensionType}.
     *
     * @param allowBedAndAnchorRespawn {@code true} for {@code bedAndAnchorRespawn=true}
     */
    public static RespawnRules respawnRulesFor(boolean allowBedAndAnchorRespawn) {
        if (allowBedAndAnchorRespawn) {
            // The overworld rule: can_set_spawn=always, can_sleep=when_dark, never destroyed. The
            // straw bed rule matches, because a straw bed is a bed; the anchor simply works.
            return new RespawnRules(BedRule.CAN_SLEEP_WHEN_DARK, BedRule.CAN_SLEEP_WHEN_DARK, true);
        }
        // The nether rule: can_set_spawn=never, can_sleep=never, destroy_on_use=true (bed explodes);
        // the anchor is disabled (a charged anchor explodes on use).
        return new RespawnRules(BedRule.DESTROY_ON_USE, BedRule.DESTROY_ON_USE, false);
    }

    /**
     * One line describing the bed/anchor attributes {@link #create} gives this id, for
     * {@code /infinity info}.
     *
     * <p>Reads the same branch {@link #create} takes, so the printed value cannot drift from the
     * registered {@code DimensionType}: a random {@code dim_<id>} gets the nether rules (or the
     * opt-in overworld rules), a G-series id keeps the overworld template (and says so).
     */
    public static String respawnRules(int id) {
        if (SpecialDimensions.forId(id) != null || SpecialDimensions.isKnown(id)) {
            return "bedRule=inherited anchorWorks=inherited piglinsZombify=false "
                    + "(hard-coded G dimension)";
        }
        if (InfinityConfig.bedAndAnchorRespawn()) {
            return "bedRule=overworld(can_set_spawn=always can_sleep=when_dark) anchorWorks=true "
                    + "piglinsZombify=false (bedAndAnchorRespawn=true)";
        }
        return "bedRule=destroy anchorWorks=false piglinsZombify=false "
                + "(bed and respawn anchor explode, nether-like; bedAndAnchorRespawn=false)";
    }

    /**
     * One line describing the dimension-level audio attributes {@link #create} gives this id, for
     * {@code /infinity info} (M34).
     *
     * @param id   the dimension id
     * @param type the registered {@code DimensionType}, or {@code null} when the id was never
     *             registered (the line then shows the pure plan for that id instead)
     */
    /**
     * The {@code soundscape=} half of {@code /infinity info} (M36.5: per biome).
     *
     * <p>Random audio moved from the dimension type to {@code audio/ambient_sounds} on each
     * generated biome, so the line reports the plan of the first generated biome of the dimension
     * (every biome draws its own; the plan is a pure function of the biome id).
     */
    public static String soundscape(int id) {
        StringBuilder builder = new StringBuilder();
        builder.append("randomSoundscape=").append(InfinityConfig.randomSoundscape())
                .append(" randomAmbientSoundPool=").append(InfinityConfig.randomAmbientSoundPool())
                .append(" | ");
        if (!InfinityConfig.randomSoundscape()) {
            return builder.append("off (the biomes keep the vanilla inheritance: "
                    + "mood=ambient.cave, music=game/creative)").toString();
        }
        DimensionSpec spec = DimensionSpec.from(id);
        List<Integer> biomeIds = spec.biomeIds();
        if (biomeIds.isEmpty()) {
            return builder.append("on (no generated biome: nothing is drawn)").toString();
        }
        int oldId = biomeIds.get(0);
        RandomSoundscape.Spec plan = RandomSoundscape.plan(oldId,
                RandomBiomeFactory.spec(oldId).temperature(),
                BuiltInRegistries.SOUND_EVENT.size(),
                index -> BuiltInRegistries.SOUND_EVENT.get(index)
                        .map(holder -> holder.key().identifier().toString())
                        .orElse("minecraft:ambient.cave"));
        return builder.append("biome ").append(oldId).append(": ")
                .append(RandomSoundscape.describe(plan)).toString();
    }

    /**
     * The spec's {@code fogB} vector as a colour, for {@code /infinity info} and diagnostics.
     *
     * <p>Since M5b this is no longer written to {@code visual/fog_color}: the attribute carries the
     * overworld/biome base colour and the client mixin applies the full 20w14 formula.
     */
    public static Vector3f fogColor(DimensionSpec spec) {
        double[] b = spec.fogB();
        return new Vector3f((float) b[0], (float) b[1], (float) b[2]);
    }

    /** {@code #rrggbb} rendering of {@link #fogColor(DimensionSpec)}, used by {@code /infinity info}. */
    public static String fogColorHex(DimensionSpec spec) {
        Vector3f color = fogColor(spec);
        int r = clampChannel(color.x);
        int g = clampChannel(color.y);
        int b = clampChannel(color.z);
        return String.format("#%02x%02x%02x", r, g, b);
    }

    private static int clampChannel(float value) {
        int channel = Math.round(value * 255.0f);
        return Math.max(0, Math.min(255, channel));
    }
}
