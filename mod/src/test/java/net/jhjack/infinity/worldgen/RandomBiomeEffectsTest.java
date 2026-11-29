package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.DynamicOps;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.attribute.AmbientAdditionsSettings;
import net.minecraft.world.attribute.AmbientParticle;
import net.minecraft.world.attribute.AmbientSounds;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M10: the two random <i>effects</i> of a generated biome — 1/5 ambient particle, 1/10 (+ overwrite)
 * ambient additions sound — and the three effect colours now that 26.3 moved them into
 * {@code attributes}.
 *
 * <p><b>M65:</b> several fixtures script the exact {@code nextInt(436)} of the 1.16
 * {@code SAFE_BLOCKS} draw (the surface block names are the first three draws of the biome stream), so
 * the class pins {@code infinity.palette=116} / {@code infinity.palette.safe=116} for its lifetime.
 * The loader default is now the full 26.3 pool; the sound/particle contract here is palette
 * independent, only the drawn surface <i>names</i> are not.
 *
 * <p>Everything here is a pure function of the 1.16 biome id, exactly like the rest of
 * {@code magicize}: the client rebuilds the biome from the id, so a drift would show up as "particles
 * on the server, none on the client" rather than as a crash.
 */
class RandomBiomeEffectsTest {

    private static boolean bootstrapped;
    private static String previousPalette;
    private static String previousSafePalette;

    /** M65: the scripted fixtures assume the bit-faithful 1.16 SAFE_BLOCKS draw sizes. */
    @BeforeAll
    static void pinThe116Palette() {
        previousPalette = System.getProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY);
        previousSafePalette = System.getProperty(
                net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY);
        System.setProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY,
                net.jhjack.infinity.core.GeneratorSpec.PALETTE_116);
        System.setProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY,
                net.jhjack.infinity.core.GeneratorSpec.PALETTE_116);
    }

    @AfterAll
    static void restorePalette() {
        if (previousPalette == null) {
            System.clearProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY);
        } else {
            System.setProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY, previousPalette);
        }
        if (previousSafePalette == null) {
            System.clearProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY);
        } else {
            System.setProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY,
                    previousSafePalette);
        }
    }

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // The pure half: what the id-seeded stream yields
    // ---------------------------------------------------------------------------------------

    @Test
    void ambientParticlesAppearForAboutAFifthOfTheIds() {
        int withParticles = 0;
        for (int id = 0; id < 1000; id++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(id);
            RandomBiomeFactory.BiomeSpec.AmbientParticle particle = spec.ambientParticle();
            if (particle == null) {
                continue;
            }
            withParticles++;
            assertTrue(particle.probability() >= 0.0F && particle.probability() < 0.2F,
                    "probability = nextFloat * 0.2 for " + id + ": " + particle.probability());
            assertTrue(particle.xVelocity() >= 0.0 && particle.xVelocity() < 1.0);
            assertTrue(particle.yVelocity() >= 0.0 && particle.yVelocity() < 1.0);
            assertTrue(particle.zVelocity() >= 0.0 && particle.zVelocity() < 1.0);
            assertTrue(RandomBiomeFactory.particleIds().contains(particle.particleId()),
                    "particle id must come from the table: " + particle.particleId());
        }
        // nextInt(5) == 0 -> ~20%.
        assertTrue(withParticles > 150 && withParticles < 260,
                "unexpected ambient-particle ratio: " + withParticles + "/1000");
    }

    @Test
    void ambientAdditionsAppearForAboutNineteenPercentOfTheIds() {
        int withAdditions = 0;
        int aboveThird = 0;
        for (int id = 0; id < 2000; id++) {
            RandomBiomeFactory.BiomeSpec.AmbientAddition addition =
                    RandomBiomeFactory.spec(id).ambientAddition();
            if (addition == null) {
                continue;
            }
            withAdditions++;
            // M34: the default palette is the full 26.3 SoundEvent registry, so the id must be a
            // real event (it can be any sound: mob, block, music, ...), not only an ambient.* one.
            assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.parse(addition.soundId())),
                    "sound id must exist in the 26.3 registry: " + addition.soundId() + " (id " + id + ")");
            assertTrue(addition.tickChance() >= 0.0 && addition.tickChance() < 0.5,
                    "tick chance is nextFloat/2 (the kept branch) for " + id + ": "
                            + addition.tickChance());
            if (addition.tickChance() >= 1.0 / 3.0) {
                aboveThird++;
            }
        }
        // 1 - 0.9 * 0.9 = 19%: either branch can set it, the second one overwrites the first.
        assertTrue(withAdditions > 300 && withAdditions < 460,
                "unexpected ambient-addition ratio: " + withAdditions + "/2000");
        // Only the second branch can reach 1/3 (nextFloat/2 >= 1/3 <=> nextFloat >= 2/3), and it
        // fires for ~10% of the ids, of which a third lands above 1/3 -> ~3.3% of all ids.
        assertTrue(aboveThird > withAdditions / 10 && aboveThird < withAdditions / 3,
                "the /2 tail should be a minority but present: " + aboveThird + "/" + withAdditions);
    }

    /**
     * M34: {@code -Dinfinity.randomAmbientSoundPool=false} maps the same draw onto the pre-M34
     * 13-entry {@code ambient.*} palette. The RNG contract (presence, tick chance, determinism) must
     * be identical in both modes — only the resolved sound id changes.
     */
    @Test
    void bothSoundPoolsKeepTheSamePresenceAndTickChance() {
        int checked = 0;
        for (int id = 0; id < 2000; id++) {
            RandomBiomeFactory.BiomeSpec full =
                    RandomBiomeFactory.spec(id, RandomBiomeFactory.SoundPool.fullRegistry());
            RandomBiomeFactory.BiomeSpec legacy =
                    RandomBiomeFactory.spec(id, RandomBiomeFactory.SoundPool.LEGACY_AMBIENT);
            if (full.ambientAddition() == null) {
                assertNull(legacy.ambientAddition(), "presence must not depend on the palette: " + id);
                continue;
            }
            assertNotNull(legacy.ambientAddition(), "presence must not depend on the palette: " + id);
            assertEquals(full.ambientAddition().tickChance(),
                    legacy.ambientAddition().tickChance(), 1.0E-12,
                    "tick chance must not depend on the palette: " + id);
            assertTrue(RandomBiomeFactory.AMBIENT_SOUNDS.contains(
                    legacy.ambientAddition().soundId()),
                    "legacy mode must stay on the 13 ambient.* events: "
                            + legacy.ambientAddition().soundId() + " (id " + id + ")");
            checked++;
        }
        assertTrue(checked > 300, "too few sound biomes checked: " + checked);
    }

    @Test
    void legacySoundPoolStillExistsAndIsTheOldThirteen() {
        assertEquals(13, RandomBiomeFactory.AMBIENT_SOUNDS.size());
        assertEquals(13, RandomBiomeFactory.SoundPool.LEGACY_AMBIENT.size());
        assertEquals("minecraft:ambient.cave", RandomBiomeFactory.SoundPool.LEGACY_AMBIENT.idAt(0));
        assertTrue(RandomBiomeFactory.SoundPool.LEGACY_AMBIENT.map(0).startsWith("minecraft:ambient."));
        assertTrue(RandomBiomeFactory.SoundPool.LEGACY_AMBIENT.map(12).startsWith("minecraft:ambient."));
    }

    /**
     * The mapping itself is {@code floorMod(draw, size)}: pure, uniform over the palette, and
     * registry-free when a synthetic pool is supplied. This is the "pure function receives registry
     * size + optional id list" contract of M34.
     */
    @Test
    void soundPoolMappingIsFloorModAndPure() {
        RandomBiomeFactory.SoundPool synthetic = RandomBiomeFactory.SoundPool.of(
                List.of("minecraft:a", "minecraft:b", "minecraft:c"));
        for (int draw : new int[] {-1500, -1, 0, 1, 2, 3, 4, 1499, 1500}) {
            assertEquals(synthetic.idAt(Math.floorMod(draw, 3)), synthetic.map(draw),
                    "draw " + draw);
        }
        assertEquals("minecraft:a", synthetic.map(0));
        assertEquals("minecraft:c", synthetic.map(2));
        assertEquals("minecraft:a", synthetic.map(3));
        assertEquals("minecraft:c", synthetic.map(-1));
        // Empty pools are rejected instead of dividing by zero.
        assertThrows(IllegalArgumentException.class,
                () -> RandomBiomeFactory.SoundPool.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> synthetic.idAt(3));
    }

    /**
     * M34: the default palette reaches the whole 26.3 sound registry, not just the ambient slice.
     * This is the user-facing "any SoundEvent (including mob/global sounds)" requirement.
     */
    @Test
    void fullRegistryPoolSamplesManyDistinctSounds() {
        RandomBiomeFactory.SoundPool full = RandomBiomeFactory.SoundPool.fullRegistry();
        assertTrue(full.size() > 900, "26.3 should have 900+ sound events, got " + full.size());
        assertEquals(BuiltInRegistries.SOUND_EVENT.size(), full.size());
        Set<String> distinct = new HashSet<>();
        int sampled = 0;
        for (int id = 0; id < 2000; id++) {
            RandomBiomeFactory.BiomeSpec.AmbientAddition addition =
                    RandomBiomeFactory.spec(id, full).ambientAddition();
            if (addition == null) {
                continue;
            }
            distinct.add(addition.soundId());
            sampled++;
        }
        assertTrue(sampled > 300, "too few additions sampled: " + sampled);
        assertTrue(distinct.size() > 200,
                "the full palette should sample many distinct sounds, got " + distinct.size());
    }

    @Test
    void effectColoursAreStillDrawnBeforeThePartyTricks() {
        RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(4242);
        assertTrue(spec.fogColor() >= 0 && spec.fogColor() <= 0xFFFFFF);
        assertTrue(spec.waterFogColor() >= 0 && spec.waterFogColor() <= 0xFFFFFF);
        assertEquals(RandomBiomeFactory.BiomeSpec.skyColorFor(spec.temperature()), spec.skyColor());
    }

    @Test
    void theNewFieldsAreDeterministic() {
        for (int id : new int[] {0, 1, 7, 42, 4242, 123456789, 1852123009}) {
            RandomBiomeFactory.BiomeSpec first = RandomBiomeFactory.spec(id);
            RandomBiomeFactory.BiomeSpec second = RandomBiomeFactory.spec(id);
            assertEquals(first, second, "spec must be a pure function of the id (" + id + ")");
        }
    }

    // ---------------------------------------------------------------------------------------
    // The 26.3 half: ids exist, NBT parses, the values survive the codec
    // ---------------------------------------------------------------------------------------

    @Test
    void everyMappedParticleExistsIn263() {
        assertEquals(71, RandomBiomeFactory.particleIds().size(),
                "the table is one entry per 1.16 particle_type");
        Set<String> missing = new HashSet<>();
        for (String id : RandomBiomeFactory.particleIds()) {
            if (BuiltInRegistries.PARTICLE_TYPE.getOptional(Identifier.parse(id)).isEmpty()) {
                missing.add(id);
            }
        }
        assertTrue(missing.isEmpty(), "not in the 26.3 particle registry: " + missing);
    }

    /**
     * Every table entry must be usable inside an {@code ambient_particles} entry, i.e. must be an
     * <b>option-less</b> particle. Several 1.16 simple particles ({@code effect},
     * {@code entity_effect}, {@code instant_effect}, {@code flash}, {@code dragon_breath}) became
     * option-carrying in 26.3; writing them here makes the whole biome fail to parse with
     * "No key color"/"No key power" — which is exactly the bug this test catches.
     */
    @Test
    void everyMappedParticleParsesAsAnAmbientParticle() {
        DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        for (String id : RandomBiomeFactory.particleIds()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("type", id);
            var result = ParticleTypes.CODEC.parse(ops, tag);
            assertTrue(result.result().isPresent(),
                    "ambient particle " + id + " does not parse: " + result);
        }
    }

    /**
     * The registry-sync codec must keep the attributes: a joining client gets {@code _generated:*}
     * biomes through {@code Biome.NETWORK_CODEC} (the login synchronised-registries packet), and if
     * that codec dropped them the client would render the dimension without its fog colour and
     * without ambient particles — exactly the symptom the M10 client check saw.
     */
    @Test
    void networkCodecKeepsTheAttributes() {
        DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        int checked = 0;
        for (int id = 0; id < 400 && checked < 5; id++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(id);
            if (spec.ambientParticle() == null) {
                continue;
            }
            checked++;
            final int biomeId = id;
            Biome biome = RandomBiomeFactory.create(id);
            var encoded = Biome.NETWORK_CODEC.encodeStart(ops, biome);
            assertTrue(encoded.result().isPresent(),
                    "network encode failed for " + id + ": " + encoded.error());
            Biome back = Biome.NETWORK_CODEC.parse(ops, encoded.result().get()).result()
                    .orElseThrow(() -> new AssertionError("network decode failed for " + biomeId));
            assertNotNull(back.getAttributes().get(EnvironmentAttributes.AMBIENT_PARTICLES),
                    "ambient particles lost in the network codec for " + id);
            assertNotNull(back.getAttributes().get(EnvironmentAttributes.FOG_COLOR),
                    "fog colour lost in the network codec for " + id);
            assertNotNull(back.getAttributes().get(EnvironmentAttributes.SKY_COLOR),
                    "sky colour lost in the network codec for " + id);
        }
        assertEquals(5, checked);
    }

    @Test
    void everyPaletteSoundExistsIn263() {        Set<String> missing = new HashSet<>();
        for (String id : RandomBiomeFactory.AMBIENT_SOUNDS) {
            if (BuiltInRegistries.SOUND_EVENT.getOptional(Identifier.parse(id)).isEmpty()) {
                missing.add(id);
            }
        }
        assertTrue(missing.isEmpty(), "not in the 26.3 sound registry: " + missing);
    }

    @Test
    void codecCarriesTheParticleAndTheAddition() {
        int checkedParticles = 0;
        int checkedAdditions = 0;
        for (int id = 0; id < 400; id++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(id);
            Biome biome = RandomBiomeFactory.create(id);
            EnvironmentAttributeMap attributes = biome.getAttributes();

            assertNotNull(attributes.get(EnvironmentAttributes.FOG_COLOR), "fog colour " + id);
            assertNotNull(attributes.get(EnvironmentAttributes.WATER_FOG_COLOR), "water fog " + id);
            assertNotNull(attributes.get(EnvironmentAttributes.SKY_COLOR), "sky colour " + id);

            var particleEntry = attributes.get(EnvironmentAttributes.AMBIENT_PARTICLES);
            if (spec.ambientParticle() == null) {
                assertNull(particleEntry, "no particle must be written for " + id);
            } else {
                assertNotNull(particleEntry, "missing particle for " + id);
                @SuppressWarnings("unchecked")
                List<AmbientParticle> parsed = (List<AmbientParticle>) particleEntry.argument();
                assertEquals(1, parsed.size());
                assertEquals(spec.ambientParticle().probability(), parsed.get(0).probability(), 1.0E-7F);
                assertEquals(spec.ambientParticle().particleId(),
                        BuiltInRegistries.PARTICLE_TYPE.getKey(parsed.get(0).particle().getType())
                                .toString(),
                        "particle type round trip for " + id);
                checkedParticles++;
            }

            var soundEntry = attributes.get(EnvironmentAttributes.AMBIENT_SOUNDS);
            // M36.5: the biome also carries the per-biome random audio plan, so the *20w14* addition
            // is checked by value instead of by "the whole attribute is absent".
            if (spec.ambientAddition() == null) {
                if (soundEntry == null) {
                    checkedAdditions++;      // silent biome: nothing at all
                }
            } else {
                assertNotNull(soundEntry, "missing ambient sound for " + id);
                AmbientSounds sounds = (AmbientSounds) soundEntry.argument();
                assertFalse(sounds.additions().isEmpty(), "missing the 20w14 addition for " + id);
                AmbientAdditionsSettings addition = sounds.additions().get(0);
                assertEquals(spec.ambientAddition().soundId(),
                        addition.soundEvent().value().location().toString(),
                        "sound round trip for " + id);
                assertEquals(spec.ambientAddition().tickChance(), addition.tickChance(), 1.0E-9);
                checkedAdditions++;
            }
        }
        assertTrue(checkedParticles > 50, "too few particle biomes checked: " + checkedParticles);
        assertTrue(checkedAdditions > 50, "too few sound biomes checked: " + checkedAdditions);
    }

    @Test
    @DisplayName("M36.5: the per-biome audio plan reaches the biome attributes")
    void biomeCarriesThePerBiomeAudioPlan() {
        int withAmbient = 0;
        int withMusic = 0;
        int silent = 0;
        for (int id = 0; id < 600; id++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(id);
            Biome biome = RandomBiomeFactory.create(id);
            EnvironmentAttributeMap attributes = biome.getAttributes();

            var specPlan = net.jhjack.infinity.worldgen.random.RandomSoundscape.plan(id,
                    spec.temperature(), BuiltInRegistries.SOUND_EVENT.size(),
                    index -> BuiltInRegistries.SOUND_EVENT.get(index)
                            .map(holder -> holder.key().identifier().toString())
                            .orElse("minecraft:ambient.cave"));

            var ambientEntry = attributes.get(EnvironmentAttributes.AMBIENT_SOUNDS);
            if (specPlan.hasAmbient()) {
                assertNotNull(ambientEntry, "missing the audio plan for biome " + id);
                AmbientSounds sounds = (AmbientSounds) ambientEntry.argument();
                if (specPlan.loop() != null) {
                    assertTrue(sounds.loop().isPresent(), "loop lost for " + id);
                    assertEquals(specPlan.loop(), sounds.loop().orElseThrow().value().location().toString());
                }
                if (specPlan.mood() != null) {
                    assertTrue(sounds.mood().isPresent(), "mood lost for " + id);
                    assertEquals(specPlan.mood().soundId(),
                            sounds.mood().orElseThrow().soundEvent().value().location().toString());
                }
                assertTrue(sounds.additions().size() >= specPlan.additions().size());
                withAmbient++;
            }

            var musicEntry = attributes.get(EnvironmentAttributes.BACKGROUND_MUSIC);
            if (specPlan.music() != null) {
                assertNotNull(musicEntry, "missing background music for biome " + id);
                net.minecraft.world.attribute.BackgroundMusic music =
                        (net.minecraft.world.attribute.BackgroundMusic) musicEntry.argument();
                assertTrue(music.defaultMusic().isPresent(), "default track lost for " + id);
                assertEquals(specPlan.music().soundId(),
                        music.defaultMusic().orElseThrow().sound().value().location().toString());
                assertEquals(specPlan.underwaterMusic() != null, music.underwaterMusic().isPresent(),
                        "underwater slot mismatch for " + id);
                withMusic++;
            }

            if (!specPlan.audio()) {
                assertNull(musicEntry, "a silent biome must not get music: " + id);
                silent++;
            }
        }
        assertTrue(withAmbient > 20, "too few biome ambience plans: " + withAmbient);
        assertTrue(withMusic > 5, "too few biome music plans: " + withMusic);
        assertTrue(silent > 300, "most biomes must stay silent: " + silent);
    }

    @Test
    void nbtShapeMatchesTheVanilla26BiomeJson() {
        // An id with both effects, found once so the assertion is stable.
        int id = -1;
        for (int candidate = 0; candidate < 200; candidate++) {
            RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.spec(candidate);
            if (spec.ambientParticle() != null && spec.ambientAddition() != null) {
                id = candidate;
                break;
            }
        }
        assertTrue(id >= 0, "no id with both effects in 0..199");

        CompoundTag tag = RandomBiomeFactory.toNbt(RandomBiomeFactory.spec(id));
        CompoundTag attributes = tag.getCompoundOrEmpty("attributes");

        // #rrggbb strings, exactly like data/minecraft/worldgen/biome/crimson_forest.json.
        assertTrue(attributes.getStringOr("minecraft:visual/fog_color", "").matches("#[0-9a-f]{6}"));
        assertTrue(attributes.getStringOr("minecraft:visual/water_fog_color", "").matches("#[0-9a-f]{6}"));
        assertTrue(attributes.getStringOr("minecraft:visual/sky_color", "").matches("#[0-9a-f]{6}"));

        CompoundTag particles = attributes.getCompoundOrEmpty("minecraft:visual/ambient_particles");
        assertEquals("append", particles.getStringOr("modifier", ""));
        ListTag list = particles.getListOrEmpty("argument");
        assertEquals(1, list.size());
        CompoundTag entry = list.getCompoundOrEmpty(0);
        assertTrue(entry.getFloatOr("probability", -1.0F) >= 0.0F);
        assertTrue(entry.getCompoundOrEmpty("particle").getStringOr("type", "").startsWith("minecraft:"));

        CompoundTag ambient = attributes.getCompoundOrEmpty("minecraft:audio/ambient_sounds");
        CompoundTag additions = ambient.getCompoundOrEmpty("additions");
        assertTrue(additions.getStringOr("sound", "").startsWith("minecraft:"));
        assertTrue(additions.getDoubleOr("tick_chance", -1.0) >= 0.0);
        // A single object, not a list: that is what vanilla writes and what the codec accepts.
        assertTrue(ambient.get("additions") instanceof CompoundTag);
    }

    // ---------------------------------------------------------------------------------------
    // The original's "second overwrites first" bug, with a scripted RNG
    // ---------------------------------------------------------------------------------------

    @Test
    void secondAdditionSoundOverwritesTheFirst() {
        // Draw order of Biome.random + BiomeSpecialEffects.random, one entry per call.
        ScriptedRandom random = new ScriptedRandom(List.of(
                ScriptedRandom.bound(5, 1),          // surface builder: default branch
                ScriptedRandom.bound(436, 0),        // top material
                ScriptedRandom.bound(436, 0),        // filler material
                ScriptedRandom.bound(436, 0),        // underwater material
                ScriptedRandom.bound(3, 1),          // precipitation: RAIN
                ScriptedRandom.bound(17, 0),         // category
                ScriptedRandom.value(0.1F),          // depth
                ScriptedRandom.value(0.1F),          // scale
                ScriptedRandom.value(0.5F),          // temperature -> 1.5
                ScriptedRandom.value(0.25F),         // downfall -> 0.5
                ScriptedRandom.rawInt(0x112233),     // fog
                ScriptedRandom.rawInt(0x445566),     // water
                ScriptedRandom.rawInt(0x778899),     // water fog
                ScriptedRandom.bound(5, 0),          // ambient particle branch fires
                ScriptedRandom.bound(71, 65),        // particle type: crimson_spore
                ScriptedRandom.bound(512, 7),        // particle options (port's fixed cost)
                ScriptedRandom.value(0.5F),          // probability -> 0.1
                ScriptedRandom.value(0.1F),          // x velocity
                ScriptedRandom.value(0.2F),          // y velocity
                ScriptedRandom.value(0.3F),          // z velocity
                ScriptedRandom.bound(10, 0),         // first addition branch fires
                ScriptedRandom.bound(1500, 1),       // crimson_forest.additions
                ScriptedRandom.value(0.3F),          // tick chance -> 0.1
                ScriptedRandom.bound(10, 0),         // second addition branch ALSO fires
                ScriptedRandom.bound(1500, 2),       // crimson_forest.loop
                ScriptedRandom.value(0.4F)));        // tick chance -> 0.2

        RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.drawPrefix(random);
        random.assertFullyConsumed();

        assertEquals("minecraft:ambient.crimson_forest.additions", RandomBiomeFactory.AMBIENT_SOUNDS.get(1));
        assertEquals("minecraft:ambient.crimson_forest.loop", RandomBiomeFactory.AMBIENT_SOUNDS.get(2));
        assertNotNull(spec.ambientAddition());
        assertEquals("minecraft:ambient.crimson_forest.loop", spec.ambientAddition().soundId(),
                "the second branch must overwrite the first (20w14's bug)");
        assertEquals(0.2, spec.ambientAddition().tickChance(), 1.0E-6,
                "the kept value is nextFloat / 2, not / 3");

        assertNotNull(spec.ambientParticle());
        assertEquals("minecraft:crimson_spore", spec.ambientParticle().particleId());
        assertEquals(0.1F, spec.ambientParticle().probability(), 1.0E-6F);
        assertEquals(0.3, spec.ambientParticle().zVelocity(), 1.0E-6);
    }

    @Test
    void firstAdditionSurvivesWhenTheSecondBranchDoesNotFire() {
        ScriptedRandom random = new ScriptedRandom(List.of(
                ScriptedRandom.bound(5, 1),
                ScriptedRandom.bound(436, 0),
                ScriptedRandom.bound(436, 0),
                ScriptedRandom.bound(436, 0),
                ScriptedRandom.bound(3, 0),
                ScriptedRandom.bound(17, 0),
                ScriptedRandom.value(0.1F),
                ScriptedRandom.value(0.1F),
                ScriptedRandom.value(0.1F),
                ScriptedRandom.value(0.1F),
                ScriptedRandom.rawInt(0),
                ScriptedRandom.rawInt(0),
                ScriptedRandom.rawInt(0),
                ScriptedRandom.bound(5, 1),          // no particle
                ScriptedRandom.bound(10, 0),         // first addition fires
                ScriptedRandom.bound(1500, 4),       // nether_wastes.additions
                ScriptedRandom.value(0.75F),         // tick chance -> 0.25
                ScriptedRandom.bound(10, 1)));       // second addition does not fire

        RandomBiomeFactory.BiomeSpec spec = RandomBiomeFactory.drawPrefix(random);
        random.assertFullyConsumed();
        assertNull(spec.ambientParticle());
        assertNotNull(spec.ambientAddition());
        assertEquals("minecraft:ambient.nether_wastes.additions", spec.ambientAddition().soundId());
        assertEquals(0.25, spec.ambientAddition().tickChance(), 1.0E-6);
    }

    /**
     * A {@link Random} that replays a fixed script and fails loudly when the draw order changes —
     * which is the one thing this class must never do.
     */
    private static final class ScriptedRandom extends Random {

        /** One scripted call: the method that consumes it and the value it returns. */
        private record Call(Kind kind, long bits, float value) {}

        private enum Kind { BOUND, RAW_INT, FLOAT }

        private final List<Call> calls;
        private int index;

        ScriptedRandom(List<Call> calls) {
            this.calls = new ArrayList<>(calls);
        }

        static Call bound(int bound, int value) {
            if (value < 0 || value >= bound) {
                throw new IllegalArgumentException(value + " outside [0," + bound + ")");
            }
            return new Call(Kind.BOUND, ((long) bound << 32) | (value & 0xFFFFFFFFL), 0.0F);
        }

        static Call rawInt(int value) {
            return new Call(Kind.RAW_INT, value, 0.0F);
        }

        static Call value(float value) {
            return new Call(Kind.FLOAT, 0L, value);
        }

        private Call next(Kind kind) {
            if (index >= calls.size()) {
                throw new AssertionError("unexpected extra " + kind + " call #" + index);
            }
            Call call = calls.get(index++);
            if (call.kind() != kind) {
                throw new AssertionError("call #" + (index - 1) + " should be " + call.kind()
                        + " but was " + kind);
            }
            return call;
        }

        @Override
        public int nextInt(int bound) {
            Call call = next(Kind.BOUND);
            int scripted = (int) (call.bits() & 0xFFFFFFFFL);
            int scriptedBound = (int) (call.bits() >>> 32);
            if (scriptedBound != bound) {
                throw new AssertionError("call #" + (index - 1) + " bound " + bound
                        + " but the script says " + scriptedBound);
            }
            return scripted;
        }

        @Override
        public int nextInt() {
            return (int) next(Kind.RAW_INT).bits();
        }

        @Override
        public float nextFloat() {
            return next(Kind.FLOAT).value();
        }

        @Override
        public double nextDouble() {
            return next(Kind.FLOAT).value();
        }

        void assertFullyConsumed() {
            assertEquals(0, calls.size() - index, "the script has " + (calls.size() - index)
                    + " unconsumed draw(s)");
        }
    }
}
