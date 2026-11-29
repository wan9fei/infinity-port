package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.worldgen.random.RandomSoundscape;
import com.mojang.serialization.DynamicOps;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Random;
import java.util.function.IntFunction;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.jspecify.annotations.Nullable;

/**
 * 20w14inf's {@code BiomeGenerator.magicize(int)}, rebuilt for 26.3.
 *
 * <h2>Original</h2>
 * {@code Registry.BIOME} is a <i>generating</i> registry in 20w14: asking for an unregistered id
 * calls
 *
 * <pre>
 * public static Biome magicize(int id) {
 *     return new GeneratedBiome(new Random(id));
 * }
 * </pre>
 *
 * <p>{@code GeneratedBiome} starts from {@code Biome.random(random)} and then appends four carvers,
 * 32 spawners, five structures and 32 features — all drawn from that one id-seeded stream. That is
 * why two dimensions sharing a biome id always look and play the same, and why a dimension with
 * "no biomes" still has one.
 *
 * <h2>What is reproduced</h2>
 * This factory reproduces the <b>visible identity</b> of the biome — precipitation, temperature,
 * downfall, the three effect colours, the ambient particle and the ambient additions sound — with
 * the original {@link Random} call order, so {@code magicize(id)} is deterministic and stable
 * across sessions:
 *
 * <pre>
 * surface builder: nextInt(5); if 0: nextInt(builderCount) + 3 x nextInt(safePool)
 *                  else: 3 x nextInt(safePool)           // SurfaceBuilderBaseConfiguration.random
 * precipitation   : nextInt(3)                            // NONE / RAIN / SNOW
 * category        : nextInt(17)
 * depth           : nextFloat
 * scale           : nextFloat
 * temperature     : nextFloat * 3
 * downfall        : nextFloat * 2
 * effects         : nextInt (fog), nextInt (water), nextInt (water fog)
 *                   if nextInt(5) == 0: particle type, particle options, probability, 3 velocities
 *                   if nextInt(10) == 0: addition sound + nextFloat / 3
 *                   if nextInt(10) == 0: addition sound + nextFloat / 2   (overwrites the first)
 * </pre>
 *
 * <p>The carvers/spawners/structures/features are <b>not</b> all stored in the 26.3 biome: features
 * are attached at generation time by {@link RandomFeatureFactory} (same id seed), structures by
 * {@link InfinityStructureSelection}, and carvers are not used by the port's generators at all.
 * Spawners, however, must live on the biome: 26.3 models them as the
 * {@code minecraft:gameplay/natural_mob_spawns} environment attribute, so {@link #toNbt} writes the
 * table produced by {@link RandomSpawnerFactory#spawnsFor(int)}. That split is deliberate — 26.3's
 * {@code Biome} is an immutable data object, and a runtime {@code MobSpawnSettings} would have to be
 * serialised into every chunk otherwise.
 *
 * <h2>26.3 mapping (M10)</h2>
 * 26.3 moved everything except the water colour out of {@code effects} into the data-driven
 * {@code attributes} map, so the five random effects become:
 *
 * <table border="1">
 *   <tr><th>1.16</th><th>26.3 attribute</th></tr>
 *   <tr><td>{@code BiomeSpecialEffects#getFogColor}</td><td>{@code minecraft:visual/fog_color}</td></tr>
 *   <tr><td>{@code #getWaterFogColor}</td><td>{@code minecraft:visual/water_fog_color}</td></tr>
 *   <tr><td>{@code Biome#getSkyColor} (from temperature)</td><td>{@code minecraft:visual/sky_color}</td></tr>
 *   <tr><td>{@code AmbientParticleSettings}</td><td>{@code minecraft:visual/ambient_particles}</td></tr>
 *   <tr><td>{@code AmbientAdditionsSettings}</td><td>{@code minecraft:audio/ambient_sounds.additions}</td></tr>
 * </table>
 *
 * <p>The biome {@code visual/fog_color} is what the M5b {@code AtmosphericFogEnvironment} mixin
 * multiplies by {@code brightness * fogA + fogB}: the dimension attribute map deliberately does not
 * pin a fog colour, so the value written here <i>is</i> the original's {@code base} colour, and the
 * 1.16 formula {@code base * (brightness * fogA + fogB)} comes out right for the first time.
 *
 * <h2>Known deviations</h2>
 * <ul>
 *   <li>The 1/5 non-default surface builders have different config RNG sizes; the port consumes the
 *       same three safe-block draws as the default one (documented, keeps the stream moving).</li>
 *   <li><b>Particle options are not drawn faithfully.</b> {@code AmbientParticleSettings.random}
 *       calls {@code particleType.getRandom(random)}, whose cost depends on the type: 0 draws for
 *       the 67 simple types, {@code nextInt(blockRegistrySize)} for {@code block}/{@code falling_dust},
 *       {@code nextInt(itemRegistrySize)} for {@code item} and 4 x {@code nextFloat} for
 *       {@code dust}. The port spends one fixed {@code nextInt(512)} instead. That keeps the
 *       <i>number</i> of draws constant at the price of shifting the two addition-sound draws of
 *       that 1/5 of biomes; {@link RandomStructureSelection} replays the same fixed cost, so the
 *       two stay aligned. Fixing it means fixing both classes plus every structure golden.</li>
 *   <li>{@code AmbientParticleSettings} also carries x/y/z velocities; 26.3's {@code AmbientParticle}
 *       only has {@code particle} + {@code probability}, so the three {@code nextDouble} values are
 *       still drawn (they must be) and kept in {@link BiomeSpec.AmbientParticle} for diagnostics,
 *       but they cannot be expressed in NBT.</li>
 *   <li>The 1.16 particle registry has <b>71</b> entries ({@code MappedRegistry#getRandom} →
 *       {@code nextInt(71)}); the port used to draw {@code nextInt(75)}. That did not change the
 *       call count but did change the index, so the particle could never match the original.
 *       M10 corrected the bound to 71; see {@link #PARTICLE_TYPE_COUNT}.</li>
 *   <li>Four 1.16 particle types no longer exist in 26.3 or need options 20w14 discarded
 *       ({@code ambient_entity_effect}, {@code barrier}, {@code block}, {@code dust},
 *       {@code falling_dust}, {@code item}); they map to the closest simple particle. The table is
 *       {@link #particleIds()}.</li>
 *   <li>The addition sound is drawn from a 1500-entry bound (the port's fixed RNG cost), not the
 *       1.16 registry size. The draw <i>count</i> and the {@code tick_chance} formula are exact; the
 *       identity of the sound is a mapping decision. <b>M34:</b> the draw is now mapped onto the
 *       full 26.3 {@code SoundEvent} registry ({@code floorMod(draw, registrySize)}), which is what
 *       the original did in spirit — 1.16's {@code BiomeSpecialEffects.random} sampled the whole
 *       {@code Registry.SOUND_EVENT}, so a 20w14 biome could carry a mob sound, a block sound or a
 *       music track as its addition. The port now reproduces that "any sound event" behaviour and
 *       only keeps the old 13-entry {@code ambient.*} palette behind
 *       {@code -Dinfinity.randomAmbientSoundPool=false} (the pre-M34 mapping, used for compat/A-B).
 *       The two independent 1/10 branches and the "second overwrites the first" bug are still
 *       reproduced; only the palette the draw addresses changed, never the draw count.</li>
 * </ul>
 */
public final class RandomBiomeFactory {

    /** Number of 1.16 surface builders ({@code Registry.SURFACE_BUILDER} size, step 2 of the draw). */
    private static final int SURFACE_BUILDER_COUNT = 14;
    /** Number of 1.16 precipitation values (NONE, RAIN, SNOW). */
    private static final int PRECIPITATION_COUNT = 3;
    /** Number of 1.16 biome categories. */
    private static final int CATEGORY_COUNT = 17;
    /**
     * Size of the 1.16 particle-type registry — 71 {@code ParticleTypes.register} calls, which is
     * what {@code MappedRegistry#getRandom} indexes into ({@code nextInt(randomCache.length)}).
     *
     * <p>The port previously used 75. Corrected in M10: the call count is unchanged (still one
     * {@code nextInt}), so nothing after it moves except through the ~1e-7 rejection-loop
     * difference of {@code nextInt}; the drawn <i>index</i>, however, is now the original's.
     */
    private static final int PARTICLE_TYPE_COUNT = 71;
    /** Bound used to consume the particle-option draws (block/item/dust parameters vary per type). */
    private static final int PARTICLE_OPTION_DRAW_BOUND = 512;
    /**
     * The bound of the ambient-addition sound draw ({@code nextInt(1500)}).
     *
     * <p>This is <b>not</b> the 1.16 sound registry size; it is a fixed RNG cost the port must keep
     * so that every later draw of the same {@code new Random(oldId)} stream (spawners, structures,
     * features) stays aligned. {@link SoundPool} maps the resulting 0..1499 value onto a palette.
     */
    private static final int SOUND_EVENT_COUNT = 1500;

    /**
     * The 1.16 {@code ambient.*} sound events in registration order — the <b>legacy</b> palette of
     * the addition-sound draw (13 entries).
     *
     * <p>Used only when {@code -Dinfinity.randomAmbientSoundPool=false}, or as the fallback in a
     * bootstrap-less JVM where {@link BuiltInRegistries#SOUND_EVENT} is still empty (plain-JVM unit
     * tests / {@code tools/} programs). The default ({@code true}) samples {@link SoundPool#fullRegistry()}.
     */
    public static final List<String> AMBIENT_SOUNDS = List.of(
            "minecraft:ambient.cave",
            "minecraft:ambient.crimson_forest.additions",
            "minecraft:ambient.crimson_forest.loop",
            "minecraft:ambient.crimson_forest.mood",
            "minecraft:ambient.nether_wastes.additions",
            "minecraft:ambient.nether_wastes.loop",
            "minecraft:ambient.nether_wastes.mood",
            "minecraft:ambient.soul_sand_valley.additions",
            "minecraft:ambient.soul_sand_valley.loop",
            "minecraft:ambient.soul_sand_valley.mood",
            "minecraft:ambient.warped_forest.additions",
            "minecraft:ambient.warped_forest.loop",
            "minecraft:ambient.warped_forest.mood");

    /**
     * The 26.3 particle id for every 1.16 particle-type registry index, in 1.16 registration order.
     *
     * <p>Sixty of the 71 are the same name in both versions. The eleven exceptions are marked below:
     * six 1.16 types that need options (which 20w14 drew and the port discards) and five simple 1.16
     * types that became option-carrying in 26.3 ({@code effect}, {@code entity_effect},
     * {@code instant_effect}, {@code flash}, {@code dragon_breath}) — an ambient-particle entry has
     * no way to supply those options, so they map to the closest option-less particle.
     * {@code RandomBiomeEffectsTest#everyMappedParticleParsesAsAnAmbientParticle} pins this down.
     */
    private static final List<String> PARTICLE_IDS = List.of(
            "minecraft:witch",                    // 0  ambient_entity_effect (removed in 26.3)
            "minecraft:angry_villager",           // 1
            "minecraft:poof",                     // 2  barrier (removed in 26.3)
            "minecraft:dust_plume",               // 3  block (needs a block state, 20w14 drew it)
            "minecraft:bubble",                   // 4
            "minecraft:cloud",                    // 5
            "minecraft:crit",                     // 6
            "minecraft:damage_indicator",         // 7
            "minecraft:portal",                   // 8  dragon_breath (needs a power argument)
            "minecraft:dripping_lava",            // 9
            "minecraft:falling_lava",             // 10
            "minecraft:landing_lava",             // 11
            "minecraft:dripping_water",           // 12
            "minecraft:falling_water",            // 13
            "minecraft:dust_plume",               // 14 dust (needs colour/scale, 20w14 drew it)
            "minecraft:witch",                    // 15 effect (needs colour/power)
            "minecraft:elder_guardian",           // 16
            "minecraft:enchanted_hit",            // 17
            "minecraft:enchant",                  // 18
            "minecraft:end_rod",                  // 19
            "minecraft:witch",                    // 20 entity_effect (needs a colour argument)
            "minecraft:explosion_emitter",        // 21
            "minecraft:explosion",                // 22
            "minecraft:ash",                      // 23 falling_dust (needs a block state)
            "minecraft:firework",                 // 24
            "minecraft:fishing",                  // 25
            "minecraft:flame",                    // 26
            "minecraft:soul_fire_flame",          // 27
            "minecraft:soul",                     // 28
            "minecraft:electric_spark",           // 29 flash (needs a colour argument)
            "minecraft:happy_villager",           // 30
            "minecraft:composter",                // 31
            "minecraft:heart",                    // 32
            "minecraft:witch",                    // 33 instant_effect (needs colour/power)
            "minecraft:poof",                     // 34 item (needs an item id, 20w14 drew it)
            "minecraft:item_slime",               // 35
            "minecraft:item_snowball",            // 36
            "minecraft:large_smoke",              // 37
            "minecraft:lava",                     // 38
            "minecraft:mycelium",                 // 39
            "minecraft:note",                     // 40
            "minecraft:poof",                     // 41
            "minecraft:portal",                   // 42
            "minecraft:rain",                     // 43
            "minecraft:smoke",                    // 44
            "minecraft:sneeze",                   // 45
            "minecraft:spit",                     // 46
            "minecraft:squid_ink",                // 47
            "minecraft:sweep_attack",             // 48
            "minecraft:totem_of_undying",         // 49
            "minecraft:underwater",               // 50
            "minecraft:splash",                   // 51
            "minecraft:witch",                    // 52
            "minecraft:bubble_pop",               // 53
            "minecraft:current_down",             // 54
            "minecraft:bubble_column_up",         // 55
            "minecraft:nautilus",                 // 56
            "minecraft:dolphin",                  // 57
            "minecraft:campfire_cosy_smoke",      // 58
            "minecraft:campfire_signal_smoke",    // 59
            "minecraft:dripping_honey",           // 60
            "minecraft:falling_honey",            // 61
            "minecraft:landing_honey",            // 62
            "minecraft:falling_nectar",           // 63
            "minecraft:ash",                      // 64
            "minecraft:crimson_spore",            // 65
            "minecraft:warped_spore",             // 66
            "minecraft:dripping_obsidian_tear",   // 67
            "minecraft:falling_obsidian_tear",    // 68
            "minecraft:landing_obsidian_tear",    // 69
            "minecraft:reverse_portal");          // 70

    private RandomBiomeFactory() {}

    /** The 1.16 → 26.3 particle table, in 1.16 registry order (index == the drawn id). */
    public static List<String> particleIds() {
        return PARTICLE_IDS;
    }

    /**
     * The palette an ambient-addition sound draw is mapped onto (M34).
     *
     * <p>The draw itself is unchanged: one {@code nextInt(1500)} per 1/10 branch, exactly like
     * 20w14. {@link #map(int)} only maps the resulting {@code 0..1499} value onto the palette with
     * {@code floorMod}, so the RNG stream (and therefore the spawner/structure/feature draws that
     * continue on the same {@link Random}) is untouched by which palette is selected.
     *
     * <p><b>Why a palette object instead of a static string list:</b> the default palette is the
     * live 26.3 {@code SoundEvent} registry, and a plain-JVM unit test may not have run
     * {@code Bootstrap.bootStrap()} (the registry is then empty). Keeping the mapping behind this
     * type means the pure half of {@code magicize} stays testable with an explicit palette (see
     * {@code spec(int, SoundPool)}) and never has to touch a registry from a static initializer.
     * The mapping itself is a pure function of {@code (draw, palette)} — a test can pass any list.
     *
     * <p>{@link #LEGACY_AMBIENT} is the pre-M34 palette (13 {@code ambient.*} events, registry-free);
     * {@link #fullRegistry()} is the 26.3 registry in registry-id order, i.e. what
     * {@code Registry#getRandom} would have sampled from.
     */
    public static final class SoundPool {

        /** The 13 legacy {@code ambient.*} events — pure, no registry access, always available. */
        public static final SoundPool LEGACY_AMBIENT =
                new SoundPool(AMBIENT_SOUNDS.size(), AMBIENT_SOUNDS::get);

        private final int size;
        private final IntFunction<String> idAt;

        private SoundPool(int size, IntFunction<String> idAt) {
            if (size < 0) {
                throw new IllegalArgumentException("negative pool size " + size);
            }
            this.size = size;
            this.idAt = Objects.requireNonNull(idAt, "idAt");
        }

        /**
         * A palette over an explicit list — the pure form used by unit tests and by callers that
         * need a synthetic pool.
         *
         * @throws IllegalArgumentException when the list is empty (a draw cannot be mapped)
         */
        public static SoundPool of(List<String> ids) {
            Objects.requireNonNull(ids, "ids");
            if (ids.isEmpty()) {
                throw new IllegalArgumentException("empty sound pool");
            }
            List<String> copy = List.copyOf(ids);
            return new SoundPool(copy.size(), copy::get);
        }

        /**
         * The full 26.3 built-in sound-event registry, in registry-id order.
         *
         * <p>{@code size()} is read now, {@code idAt()} is resolved lazily: a JVM that has not
         * bootstrapped yet returns {@code size() == 0} and the caller is expected to fall back to
         * {@link #LEGACY_AMBIENT} (see {@link RandomBiomeFactory#ambientSoundPool()}). The registry
         * is a built-in one, so its id order is the same on the server and on the client of the same
         * game version — which is what makes a {@code _generated} biome rebuild identical on both
         * sides.
         */
        public static SoundPool fullRegistry() {
            Registry<SoundEvent> registry = BuiltInRegistries.SOUND_EVENT;
            return new SoundPool(registry.size(), index -> {
                Holder.Reference<SoundEvent> holder = registry.get(index).orElseThrow(() ->
                        new IllegalStateException("[biome] sound-event registry has no id " + index));
                return holder.key().identifier().toString();
            });
        }

        /** Number of entries the draw addresses ({@code floorMod(draw, size)}). */
        public int size() {
            return this.size;
        }

        /** The id at {@code index}, {@code 0 <= index < size()}. */
        public String idAt(int index) {
            if (index < 0 || index >= this.size) {
                throw new IllegalArgumentException(
                        "index " + index + " outside [0," + this.size + ")");
            }
            return this.idAt.apply(index);
        }

        /**
         * Maps one {@code 0..1499} draw onto this palette: {@code floorMod(draw, size())}.
         *
         * <p>Pure: the same draw and the same palette always give the same id, which is what keeps
         * {@code magicize(id)} deterministic.
         *
         * @throws IllegalStateException when the palette is empty (unbootstrapped registry)
         */
        public String map(int draw) {
            if (this.size <= 0) {
                throw new IllegalStateException("[biome] empty sound pool");
            }
            return this.idAt.apply(Math.floorMod(draw, this.size));
        }

        @Override
        public String toString() {
            return "SoundPool[size=" + this.size + "]";
        }
    }

    /** One-time warning guard for the bootstrap-less fallback (see {@link #ambientSoundPool()}). */
    private static volatile boolean warnedEmptySoundRegistry;

    /**
     * The palette selected by {@code infinity.randomAmbientSoundPool}: the full 26.3 registry when
     * the switch is on (the default), the legacy 13-event palette when it is off.
     *
     * <p>A JVM without {@code Bootstrap.bootStrap()} (a plain JUnit run, a {@code tools/} program)
     * sees an empty {@code SOUND_EVENT} registry; the mapping then falls back to the legacy palette
     * with one INFO line instead of throwing, so an id-only test can still call
     * {@link #spec(int)}. That fallback is deliberately <b>not</b> cached: once the server has
     * bootstrapped, the same JVM (dev client, integrated server) resolves the full registry.
     */
    public static SoundPool ambientSoundPool() {
        if (!InfinityConfig.randomAmbientSoundPool()) {
            return SoundPool.LEGACY_AMBIENT;
        }
        SoundPool full = SoundPool.fullRegistry();
        if (full.size() > 0) {
            return full;
        }
        if (!warnedEmptySoundRegistry) {
            warnedEmptySoundRegistry = true;
            InfinityMod.LOGGER.info("[biome] SoundEvent registry is empty (no bootstrap yet); "
                    + "mapping the ambient-addition draw onto the legacy {} ambient palette",
                    AMBIENT_SOUNDS.size());
        }
        return SoundPool.LEGACY_AMBIENT;
    }

    /**
     * The deterministic, Minecraft-free part of a generated biome.
     *
     * <p>Colours are <b>24-bit RGB</b> here, because that is what 20w14 draws
     * ({@code nextInt() & 0xFFFFFF}). 26.3 stores biome colours as opaque ARGB and its
     * {@code #rrggbb} codec adds the alpha byte, so a biome built by {@link #create(int)} answers
     * {@code 0xFF000000 | spec.waterColor()} from {@code Biome#getWaterColor()}; use
     * {@link #opaque(int)} when comparing the two.
     *
     * @param hasPrecipitation 1.16 {@code Precipitation != NONE}
     * @param temperature      {@code nextFloat() * 3} — the original allows &gt; 1.0
     * @param downfall         {@code nextFloat() * 2}
     * @param waterColor       24-bit RGB from {@code nextInt()}
     * @param waterFogColor    24-bit RGB ({@code visual/water_fog_color})
     * @param fogColor         24-bit RGB ({@code visual/fog_color}, the base of the M5b formula)
     * @param skyColor         derived from temperature like 1.16 {@code Biome#calculateSkyColor}
     * @param surface          the biome's random {@code SurfaceBuilderConfig} (M9: kept, used by the
     *                         per-biome material rules of the noise-based generator)
     * @param ambientParticle  the 1/5 ambient particle, or {@code null}
     * @param ambientAddition  the 1/10 (+1/10 overwrite) ambient additions sound, or {@code null}
     */
    public record BiomeSpec(
            boolean hasPrecipitation,
            float temperature,
            float downfall,
            int waterColor,
            int waterFogColor,
            int fogColor,
            int skyColor,
            Surface surface,
            AmbientParticle ambientParticle,
            AmbientAddition ambientAddition) {

        /** The three block names of {@code SurfaceBuilderBaseConfiguration.random}. */
        public record Surface(String topBlock, String fillerBlock, String underwaterBlock) {

            public Surface {
                Objects.requireNonNull(topBlock, "topBlock");
                Objects.requireNonNull(fillerBlock, "fillerBlock");
                Objects.requireNonNull(underwaterBlock, "underwaterBlock");
            }
        }

        /**
         * 1.16 {@code AmbientParticleSettings}, with the 26.3 particle id resolved.
         *
         * @param particleId  26.3 {@code ParticleType} id (never an option-carrying type)
         * @param probability {@code nextFloat() * 0.2}
         * @param xVelocity   1.16 only — 26.3's {@code AmbientParticle} has no velocity, see the
         *                    class javadoc
         */
        public record AmbientParticle(
                String particleId,
                float probability,
                double xVelocity,
                double yVelocity,
                double zVelocity) {

            public AmbientParticle {
                Objects.requireNonNull(particleId, "particleId");
            }
        }

        /**
         * 1.16 {@code AmbientAdditionsSettings}.
         *
         * @param soundId    a 26.3 {@code SoundEvent} id: an entry of {@link SoundPool#fullRegistry()}
         *                   (the default, any sound event) or of {@link #AMBIENT_SOUNDS} (the
         *                   {@code randomAmbientSoundPool=false} compat palette)
         * @param tickChance {@code nextFloat() / 2} (the second branch) or {@code / 3} (the first)
         */
        public record AmbientAddition(String soundId, double tickChance) {

            public AmbientAddition {
                Objects.requireNonNull(soundId, "soundId");
                if (tickChance < 0.0 || tickChance >= 1.0) {
                    throw new IllegalArgumentException("tickChance out of range: " + tickChance);
                }
            }
        }

        /** The opaque ARGB form {@code Biome#getWaterColor()} will report for a 24-bit RGB value. */
        public static int opaque(int rgb) {
            return 0xFF000000 | (rgb & 0xFFFFFF);
        }

        /** 1.16 {@code Biome#calculateSkyColor} (temperature clamped, HSV 0.622, sat 0.5 ± temp). */
        public static int skyColorFor(float temperature) {
            float f = temperature / 3.0F;
            f = Math.max(-1.0F, Math.min(1.0F, f));
            return hsvToRgb(0.62222224F - f * 0.05F, 0.5F + f * 0.1F, 1.0F);
        }

        /** {@code Mth.hsvToRgb} without the Minecraft dependency. */
        private static int hsvToRgb(float hue, float saturation, float value) {
            int i = (int) (hue * 6.0F) % 6;
            float f = hue * 6.0F - i;
            float f1 = value * (1.0F - saturation);
            float f2 = value * (1.0F - f * saturation);
            float f3 = value * (1.0F - (1.0F - f) * saturation);
            float r;
            float g;
            float b;
            switch (i) {
                case 0 -> { r = value; g = f3; b = f1; }
                case 1 -> { r = f2; g = value; b = f1; }
                case 2 -> { r = f1; g = value; b = f3; }
                case 3 -> { r = f1; g = f2; b = value; }
                case 4 -> { r = f3; g = f1; b = value; }
                default -> { r = value; g = f1; b = f2; }
            }
            return ((int) (r * 255.0F) << 16) | ((int) (g * 255.0F) << 8) | (int) (b * 255.0F);
        }
    }

    /**
     * {@code BiomeGenerator.magicize(id)} — the pure part, with the sound palette selected by
     * {@code infinity.randomAmbientSoundPool} (see {@link #ambientSoundPool()}).
     *
     * <p>The returned spec depends on the palette only through the resolved addition sound id; every
     * other field and the whole RNG stream are palette-independent.
     */
    public static BiomeSpec spec(int oldId) {
        return spec(oldId, ambientSoundPool());
    }

    /**
     * The explicit-palette form of {@link #spec(int)}: {@code magicize(id)} drawn against a given
     * sound palette. Used by unit tests to pin both modes (full registry / legacy 13) without
     * depending on the config file, and by diagnostics.
     *
     * @param oldId the 1.16 biome id (also the seed of the biome's random content)
     * @param pool  the palette the addition-sound draw is mapped onto
     */
    public static BiomeSpec spec(int oldId, SoundPool pool) {
        return drawPrefix(new Random(oldId), Objects.requireNonNull(pool, "pool"));
    }

    /**
     * The biome's random surface materials, straight from {@code BiomeSpec}.
     *
     * <p>M9 uses this in the material rules of the noise-based generator: 1.16 applied a
     * {@code SurfaceBuilderConfig} (top / filler / underwater) per biome, and those three names are
     * the only per-biome surface data 20w14 draws.
     */
    public static BiomeSpec.Surface surface(int oldId) {
        return spec(oldId).surface();
    }

    /**
     * Consumes exactly the draws of {@code Biome.random(Random)} plus {@code BiomeSpecialEffects
     * .random(Random)} and returns the visible half of the biome, with the addition sound mapped
     * onto the <b>legacy</b> palette.
     *
     * <p>Package visible on purpose: {@link RandomStructureSelection} has to <b>continue</b> this
     * very stream (carvers, then spawners, then structures), and duplicating the call order in two
     * classes is exactly how the two drift apart. One implementation, two callers. Those
     * stream-only callers discard the returned spec, so the registry-free legacy palette is used
     * here: advancing the stream must never depend on a live sound registry.
     *
     * @param random the id-seeded {@link Random}, advanced past the biome's own draws on return
     */
    static BiomeSpec drawPrefix(Random random) {
        return drawPrefix(random, SoundPool.LEGACY_AMBIENT);
    }

    /**
     * The palette-parameterised body of {@link #drawPrefix(Random)}.
     *
     * <p>The draw order and draw count are identical for every palette; only {@link SoundPool#map}
     * changes the resolved id. {@code Magicize} is therefore replayable on a bare JVM with
     * {@link SoundPool#LEGACY_AMBIENT} or a synthetic {@link SoundPool#of(List)}.
     *
     * @param random the id-seeded {@link Random}, advanced past the biome's own draws on return
     * @param pool   the palette the two 1/10 addition draws are mapped onto
     */
    static BiomeSpec drawPrefix(Random random, SoundPool pool) {
        Objects.requireNonNull(pool, "pool");
        // --- Biome.random ---------------------------------------------------------------
        // Surface builder choice, then its SurfaceBuilderBaseConfiguration.random:
        // top, under, underwater — three SAFE_BLOCKS picks, in this order (M9 keeps the names).
        // Every one of the 14 builders uses SurfaceBuilderBaseConfiguration::random, so the draw
        // count is identical on the 4/5 default branch and the 1/5 "random builder" branch.
        if (random.nextInt(5) != 0) {
            // default builder: nothing else to draw
        } else {
            random.nextInt(SURFACE_BUILDER_COUNT);
        }
        String topBlock = pickSafeBlock(random);
        String fillerBlock = pickSafeBlock(random);
        String underwaterBlock = pickSafeBlock(random);
        BiomeSpec.Surface surface = new BiomeSpec.Surface(topBlock, fillerBlock, underwaterBlock);

        int precipitation = random.nextInt(PRECIPITATION_COUNT);
        random.nextInt(CATEGORY_COUNT);          // category
        random.nextFloat();                      // depth
        random.nextFloat();                      // scale
        float temperature = random.nextFloat() * 3.0F;
        float downfall = random.nextFloat() * 2.0F;

        // --- BiomeSpecialEffects.random ------------------------------------------------
        int fogColor = random.nextInt() & 0xFFFFFF;
        int waterColor = random.nextInt() & 0xFFFFFF;
        int waterFogColor = random.nextInt() & 0xFFFFFF;
        BiomeSpec.AmbientParticle ambientParticle = null;
        if (random.nextInt(5) == 0) {
            // AmbientParticleSettings.random: particle type, its options, probability, velocity x/y/z.
            int particleType = random.nextInt(PARTICLE_TYPE_COUNT);
            random.nextInt(PARTICLE_OPTION_DRAW_BOUND); // the per-particle option draws (see javadoc)
            float probability = random.nextFloat() * 0.2F;
            double xVelocity = random.nextDouble();
            double yVelocity = random.nextDouble();
            double zVelocity = random.nextDouble();
            ambientParticle = new BiomeSpec.AmbientParticle(
                    PARTICLE_IDS.get(particleType % PARTICLE_IDS.size()),
                    probability, xVelocity, yVelocity, zVelocity);
        }
        // Two independent 1/10 branches, and the second one *overwrites* whatever the first set —
        // that is 20w14's BiomeSpecialEffects.random verbatim (the "double additions" bug), and the
        // port keeps it: 9% of biomes get the /3 variant, 10% get the /2 variant, 1% both.
        BiomeSpec.AmbientAddition ambientAddition = null;
        if (random.nextInt(10) == 0) {
            int sound = random.nextInt(SOUND_EVENT_COUNT);
            float chance = random.nextFloat() / 3.0F;
            ambientAddition = new BiomeSpec.AmbientAddition(pool.map(sound), chance);
        }
        if (random.nextInt(10) == 0) {
            int sound = random.nextInt(SOUND_EVENT_COUNT);   // the original's duplicate branch
            float chance = random.nextFloat() / 2.0F;
            ambientAddition = new BiomeSpec.AmbientAddition(pool.map(sound), chance);
        }

        return new BiomeSpec(precipitation != 0, temperature, downfall, waterColor, waterFogColor,
                fogColor, BiomeSpec.skyColorFor(temperature), surface, ambientParticle, ambientAddition);
    }

    /**
     * One {@code Util.randomObject(random, SAFE_BLOCKS)}, returning the 1.16 block name.
     *
     * <p>The name matters since M9: the noise-based generator needs a per-biome top/filler/underwater
     * material for its surface rules. The draw itself is unchanged (one {@code nextInt(size)}), so the
     * RNG alignment of every later field is untouched.
     */
    private static String pickSafeBlock(Random random) {
        List<String> pool = net.jhjack.infinity.core.GeneratorSpec.safePool();
        return pool.get(random.nextInt(pool.size()));
    }
    // ---------------------------------------------------------------------------------------
    // 26.3 Biome construction
    // ---------------------------------------------------------------------------------------

    /**
     * The NBT form handed to {@code Biome.DIRECT_CODEC}. Empty carver/feature lists on purpose: the
     * runtime generator attaches both, so a generated biome never depends on data-pack ids.
     *
     * <p>No spawn table is written by this overload; {@link #create(int)} uses
     * {@link #toNbt(BiomeSpec, MobSpawnSettings)} so a generated biome carries the table from
     * {@link RandomSpawnerFactory}.
     *
     * <p>Shape copied from the vanilla 26.3 biomes that have the same attributes
     * ({@code data/minecraft/worldgen/biome/crimson_forest.json}): colours are direct
     * {@code #rrggbb} strings, {@code ambient_particles} is a {@code {argument, modifier:"append"}}
     * wrapper around a list of {@code {particle:{type}, probability}}, and
     * {@code ambient_sounds.additions} is a single {@code {sound, tick_chance}} object.
     */
    public static CompoundTag toNbt(BiomeSpec spec) {
        return toNbt(spec, null);
    }

    /**
     * The full NBT form of a generated biome, including its 26.3 mob spawn table.
     *
     * <p>26.3 has no {@code Biome#getMobSpawnSettings()}: the table is the
     * {@code minecraft:gameplay/natural_mob_spawns} environment attribute. This writes it exactly the
     * way {@code Biome.BiomeBuilder#mobSpawnSettings(settings)} does — the value under
     * {@code argument} and the {@code overlay} modifier — so the codec round-trip is the same one a
     * vanilla data-pack biome goes through (see {@code plains.json}).
     *
     * @param spec   the drawn biome fields
     * @param spawns the table from {@link RandomSpawnerFactory#spawnsFor(int)}, or {@code null} to
     *               leave the attribute out (tests and callers that only need the visual half)
     */
    /**
     * The full NBT of a generated biome including its <b>per-biome audio plan</b> (M36.5).
     *
     * <p>26.3 models ambience/music as biome attributes ({@code audio/ambient_sounds},
     * {@code audio/background_music}), and the plan is a pure function of the biome id plus the
     * biome's own temperature, so the server can rebuild it and the client receives the finished NBT
     * through {@code BiomeAddPayload}. See {@link net.jhjack.infinity.worldgen.random.RandomSoundscape}.
     *
     * <p>The 20w14 {@code AmbientAdditionsSettings} (the "addition sound" draw of the original biome
     * RNG) is kept: the plan's additions are appended after it, so the faithful sound survives and
     * the port never loses a 20w14 cue.
     *
     * @param oldId the 1.16 biome id (the seed of the plan)
     */
    public static CompoundTag toNbt(int oldId, BiomeSpec spec, @Nullable MobSpawnSettings spawns) {
        CompoundTag tag = toNbt(spec, spawns);
        if (!InfinityConfig.randomSoundscape()) {
            return tag;
        }
        var registry = BuiltInRegistries.SOUND_EVENT;
        if (registry.size() <= 0) {
            return tag;      // bootstrap-less caller: no audio plan
        }
        RandomSoundscape.Spec plan = RandomSoundscape.plan(oldId, spec.temperature(), registry.size(),
                index -> registry.get(index)
                        .map(holder -> holder.key().identifier().toString())
                        .orElse("minecraft:ambient.cave"));
        if (!plan.audio()) {
            return tag;
        }
        CompoundTag attributes = tag.getCompound("attributes").orElseGet(CompoundTag::new);

        // --- audio/ambient_sounds: keep the 20w14 addition, merge loop/mood/additions ---
        if (plan.hasAmbient()) {
            CompoundTag ambient = new CompoundTag();
            if (plan.loop() != null) {
                ambient.putString("loop", plan.loop());
            }
            if (plan.mood() != null) {
                CompoundTag mood = new CompoundTag();
                mood.putString("sound", plan.mood().soundId());
                mood.putInt("tick_delay", plan.mood().tickDelay());
                mood.putInt("block_search_extent", plan.mood().blockSearchExtent());
                mood.putDouble("offset", plan.mood().offset());
                ambient.put("mood", mood);
            }
            ListTag additions = new ListTag();
            CompoundTag legacy = attributes.getCompound("minecraft:audio/ambient_sounds").orElse(null);
            if (legacy != null) {
                legacy.getList("additions").ifPresent(additions::addAll);
                // the single-object compat form 20w14 uses
                legacy.getCompound("additions").ifPresent(additions::add);
            }
            for (RandomSoundscape.Addition addition : plan.additions()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("sound", addition.soundId());
                entry.putDouble("tick_chance", addition.tickChance());
                additions.add(entry);
            }
            if (!additions.isEmpty()) {
                ambient.put("additions", additions);
            }
            attributes.put("minecraft:audio/ambient_sounds", ambient);
        }

        // --- audio/background_music ---
        if (plan.music() != null) {
            CompoundTag music = new CompoundTag();
            music.put("default", musicTag(plan.music()));
            if (plan.underwaterMusic() != null) {
                music.put("underwater", musicTag(plan.underwaterMusic()));
            }
            attributes.put("minecraft:audio/background_music", music);
        }

        tag.put("attributes", attributes);
        return tag;
    }

    /** One {@code Music} object of {@code audio/background_music}. */
    private static CompoundTag musicTag(RandomSoundscape.MusicTrack track) {
        CompoundTag music = new CompoundTag();
        music.putString("sound", track.soundId());
        music.putInt("min_delay", track.minDelay());
        music.putInt("max_delay", track.maxDelay());
        music.putBoolean("replace_current_music", track.replaceCurrentMusic());
        return music;
    }

    public static CompoundTag toNbt(BiomeSpec spec, @Nullable MobSpawnSettings spawns) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("has_precipitation", spec.hasPrecipitation());
        tag.putFloat("temperature", spec.temperature());
        tag.putFloat("downfall", spec.downfall());

        CompoundTag effects = new CompoundTag();
        effects.putString("water_color", hex(spec.waterColor()));
        tag.put("effects", effects);

        CompoundTag attributes = attributes(spec);
        if (spawns != null) {
            attributes.put("minecraft:gameplay/natural_mob_spawns", naturalMobSpawns(spawns));
        }
        tag.put("attributes", attributes);

        ListTag carvers = new ListTag();
        tag.put("carvers", carvers);
        ListTag features = new ListTag();
        tag.put("features", features);
        return tag;
    }

    /**
     * The {@code {argument, modifier:"overlay"}} wrapper of the {@code natural_mob_spawns} attribute.
     *
     * <p>{@code MobSpawnSettings.CODEC} is registry-backed ({@code entity_type} and
     * {@code mob_category}), which is why {@link #ops()} carries the built-in registries.
     */
    private static CompoundTag naturalMobSpawns(MobSpawnSettings spawns) {
        var encoded = MobSpawnSettings.CODEC.encodeStart(ops(), spawns);
        Tag argument = encoded.resultOrPartial(error -> {
            throw new IllegalStateException("generated biome spawns do not encode: " + error);
        }).orElseThrow(() -> new IllegalStateException(
                "generated biome spawns have no value: " + encoded));
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("argument", argument);
        wrapper.putString("modifier", "overlay");
        return wrapper;
    }

    /** The {@code attributes} map: the three colours plus the two optional random effects. */
    private static CompoundTag attributes(BiomeSpec spec) {
        CompoundTag attributes = new CompoundTag();
        attributes.putString("minecraft:visual/fog_color", hex(spec.fogColor()));
        attributes.putString("minecraft:visual/water_fog_color", hex(spec.waterFogColor()));
        attributes.putString("minecraft:visual/sky_color", hex(spec.skyColor()));

        if (spec.ambientParticle() != null) {
            BiomeSpec.AmbientParticle particle = spec.ambientParticle();
            CompoundTag entry = new CompoundTag();
            CompoundTag type = new CompoundTag();
            type.putString("type", particle.particleId());
            entry.put("particle", type);
            entry.putFloat("probability", particle.probability());
            ListTag list = new ListTag();
            list.add(entry);
            CompoundTag wrapper = new CompoundTag();
            wrapper.put("argument", list);
            wrapper.putString("modifier", "append");
            attributes.put("minecraft:visual/ambient_particles", wrapper);
        }

        if (spec.ambientAddition() != null) {
            BiomeSpec.AmbientAddition addition = spec.ambientAddition();
            CompoundTag settings = new CompoundTag();
            settings.putString("sound", addition.soundId());
            settings.putDouble("tick_chance", addition.tickChance());
            // A single object, not a list: 20w14's BiomeSpecialEffects held exactly one
            // AmbientAdditionsSettings (the "second overwrites the first" bug), and the 26.3 codec
            // accepts that compat form (vanilla's own nether biomes use it).
            CompoundTag ambient = new CompoundTag();
            ambient.put("additions", settings);
            attributes.put("minecraft:audio/ambient_sounds", ambient);
        }
        return attributes;
    }

    /**
     * Parses the biome; throws with the codec error instead of silently falling back.
     *
     * <p>Spawners are part of the NBT: 26.3's {@code Biome.DIRECT_CODEC} reads
     * {@code minecraft:gameplay/natural_mob_spawns} from {@code attributes}, which is the same path
     * the client takes when {@code InfinityClient} rebuilds a biome from {@code BiomeAddPayload}.
     */
    public static Biome create(int oldId) {
        return parse(toNbt(oldId, spec(oldId), RandomSpawnerFactory.spawnsFor(oldId)), oldId);
    }

    /** Parses an NBT biome definition (used by the client receiver as well). */
    public static Biome parse(CompoundTag tag, int oldId) {
        var result = Biome.DIRECT_CODEC.parse(ops(), tag);
        return result.resultOrPartial(error -> {
            throw new IllegalStateException("generated biome " + oldId + " does not parse: " + error);
        }).orElseThrow(() -> new IllegalStateException(
                "generated biome " + oldId + " has no value: " + result));
    }

    /**
     * {@code NbtOps} with the built-in registries attached.
     *
     * <p>{@code minecraft:audio/ambient_sounds} holds {@code Holder<SoundEvent>}s, and a holder codec
     * needs a registry to turn {@code "minecraft:ambient.cave"} into a reference —
     * {@code Biome.DIRECT_CODEC.parse(NbtOps.INSTANCE, …)} fails with "Not a map" on that field.
     * {@code RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)} is the frozen view
     * both sides have (sound events are a built-in registry, not a data pack one), so the server and
     * the client resolve the same holder.
     *
     * <p>Deliberately not cached: the view snapshots the registries, and a parse that ran before
     * {@code Bootstrap.bootStrap()} would otherwise pin an empty sound registry for the whole JVM.
     * Biomes are built a handful of times per session, so building it per call is free.
     */
    private static DynamicOps<Tag> ops() {
        try {
            return RegistryOps.create(NbtOps.INSTANCE,
                    RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        } catch (Throwable t) {
            // Bootstrapping-less unit tests still get to parse colour-only biomes.
            return NbtOps.INSTANCE;
        }
    }

    /** {@code #rrggbb}, the form {@code ExtraCodecs.STRING_RGB_COLOR} accepts. */
    private static String hex(int rgb) {
        return String.format(java.util.Locale.ROOT, "#%06x", rgb & 0xFFFFFF);
    }
}
