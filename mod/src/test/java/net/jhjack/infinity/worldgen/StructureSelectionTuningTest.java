package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.random.PlanTuning;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * M39 wiring of the {@code structure.count.*} / {@code structure.all.count.*} /
 * {@code structure.modern.count.*} / {@code structure.weight.*} keys in
 * {@link RandomStructureSelection}.
 *
 * <h2>What is proven here</h2>
 *
 * <ol>
 *   <li><b>Default = bit for bit the pre-M39 lists.</b> The SHA-256 digests below were frozen from
 *       the implementation <i>before</i> the config consumption was added (same git tree, compiled
 *       pre-wiring classes) for 200 positive and 200 negative biome ids per public pool method,
 *       plus the two probability captures and the spawner replay.</li>
 *   <li><b>The replay random is untouched.</b> {@link #rngCallOrderIsUnchanged()} records every
 *       {@code nextInt/nextFloat/nextDouble/nextBoolean} call of {@link
 *       RandomStructureSelection#drawWith} and compares it against the exact pre-wiring sequences,
 *       under default and clamped/extended configs. No config knob may add, drop or reorder a draw.</li>
 *   <li><b>The configured knobs actually act.</b> Count clamping/extension (legacy/all/modern),
 *       min&gt;max repair, zero counts, pool caps and the deterministic weight remap are exercised
 *       with {@link TuningSupport#override}.</li>
 * </ol>
 *
 * <p>Every test clears the overrides afterwards ({@link TuningSupport#clearOverrides}) so the rest
 * of the suite keeps seeing the documented defaults.
 */
class StructureSelectionTuningTest {

    // ---------------------------------------------------------------------------------------
    // Frozen golden digests (computed before the M39 wiring was added)
    // ---------------------------------------------------------------------------------------

    /** SHA-256 of the {@code draw(id)} lists for {@code id} = 0..199. */
    private static final String DRAW_POSITIVE_DIGEST =
            "0a0d0e827e58757900cc55f84af02b7193c950b77d7c715c3e936b4afcba16b2";
    /** SHA-256 of the {@code draw(id)} lists for {@code id} = -200..-1. */
    private static final String DRAW_NEGATIVE_DIGEST =
            "2a70714dc9da6d45fc4e9a5832e2c75473426fe0c9b60b0f466f4fc7381b373d";
    /** SHA-256 of the {@code legacyStructures(id)} lists for {@code id} = 0..199. */
    private static final String LEGACY_POSITIVE_DIGEST =
            "41bec006f8b8ecb653feced104db82897c8341d72e5609df1288ee10727296fe";
    /** SHA-256 of the {@code legacyStructures(id)} lists for {@code id} = -200..-1. */
    private static final String LEGACY_NEGATIVE_DIGEST =
            "047f5d69f1d0cd3ad04f3773b16bd0dcda0b1df9aba6f6a37c25e13e7fecf7fe";
    /** SHA-256 of the {@code allStructures(id)} lists for {@code id} = 0..199. */
    private static final String ALL_POSITIVE_DIGEST =
            "2bcddaf8af4b335521557d62d6bf1e5919891816c32156ab383a10c30ad4c1b1";
    /** SHA-256 of the {@code allStructures(id)} lists for {@code id} = -200..-1. */
    private static final String ALL_NEGATIVE_DIGEST =
            "1b72b57120397649eddaa5a92076077c189fbf76ecda3b3f023ea3e2a3e03726";
    /** SHA-256 of the {@code modernOnly(id)} lists for {@code id} = 0..199. */
    private static final String MODERN_POSITIVE_DIGEST =
            "cdbb1b6c4812ddc69316f3cb5dae775d401465e2c4596fe7c33ef9b0caccdbd4";
    /** SHA-256 of the {@code modernOnly(id)} lists for {@code id} = -200..-1. */
    private static final String MODERN_NEGATIVE_DIGEST =
            "685f2601900e26a631e75658288c8157fe33dedad2668930e5f386be034e3f16";
    /** SHA-256 of {@code probabilities(id)} for {@code id} = 0..199. */
    private static final String PROBABILITIES_DIGEST =
            "e54de0e67aef1067302df1826cabfb33be03d5d60df682e45d7f7804726eb907";
    /** SHA-256 of the carver+spawner replay (the draws <i>before</i> the structure draw). */
    private static final String SPAWNER_REPLAY_DIGEST =
            "a7d8959f20e8420a517aa78e8f8d1533f9965e0a0a7fef24d1294f225fb64372";

    /** Exact pre-wiring RNG call traces ({@code I<n>}=nextInt(n), {@code F}=nextFloat, 閳?. */
    private static final String TRACE_0 = "I5,I14,I<safepool>,I<safepool>,I<safepool>,I3,I17,F,F,F,F,I,I,I,I5,I71,"
            + "I512,F,D,D,D,I10,I10,I1500,F,I4,I5,I2,F,I5,I2,F,I32,I106,I4,I4,I20,I106,I4,"
            + "I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,"
            + "I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I5,I17,I8,B,I17";
    private static final String TRACE_NEG7 = "I5,I<safepool>,I<safepool>,I<safepool>,I3,I17,F,F,F,F,I,I,I,I5,I71,I512,F,D,D,D,I10,I10,I4,I32,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,I5,I17,I8,F,I17,I8,I17,I8,I2,F,F,I17";
    private static final String TRACE_1852123009 = "I5,I<safepool>,I<safepool>,I<safepool>,I3,I17,F,F,F,F,I,I,I,I5,"
            + "I10,I10,I4,I5,I2,F,I5,I2,F,I32,I106,I4,I4,I20,I106,I4,I4,I20,I106,I4,I4,I20,"
            + "I106,I4,I4,I20,I5,I17,I8,B";

    // ---------------------------------------------------------------------------------------
    // Test lifecycle
    // ---------------------------------------------------------------------------------------

    @BeforeEach
    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
    }

    /** Recording {@link Random}: the exact draw contract of the 20w14 replay. */
    private static final class RecordingRandom extends Random {
        private final List<String> calls = new ArrayList<>();

        RecordingRandom(long seed) {
            super(seed);
        }

        @Override
        public int nextInt() {
            calls.add("I");
            return super.nextInt();
        }

        @Override
        public int nextInt(int bound) {
            calls.add("I" + bound);
            return super.nextInt(bound);
        }

        @Override
        public long nextLong() {
            calls.add("L");
            return super.nextLong();
        }

        @Override
        public boolean nextBoolean() {
            calls.add("B");
            return super.nextBoolean();
        }

        @Override
        public float nextFloat() {
            calls.add("F");
            return super.nextFloat();
        }

        @Override
        public double nextDouble() {
            calls.add("D");
            return super.nextDouble();
        }
    }

    private static String digest(List<Integer> ids,
                                 java.util.function.Function<Integer, ?> make) {
        List<String> payload = new ArrayList<>(ids.size());
        for (int id : ids) {
            payload.add(id + ":" + make.apply(id));
        }
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] bytes = sha.digest(String.join("\n", payload).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Integer> ids(int from, int to) {
        List<Integer> list = new ArrayList<>(to - from + 1);
        for (int id = from; id <= to; id++) {
            list.add(id);
        }
        return list;
    }

    // ---------------------------------------------------------------------------------------
    // 1. Default = pre-M39, bit for bit
    // ---------------------------------------------------------------------------------------

    @Test
    void defaultTuningValuesAreTheOldConstants() {
        assertTrue(PlanTuning.structureCountRange()[0] == 0
                && PlanTuning.structureCountRange()[1] == RandomStructureSelection.MAX_STRUCTURES);
        assertTrue(PlanTuning.structureAllCountRange()[0] == 0
                && PlanTuning.structureAllCountRange()[1]
                == RandomStructureSelection.MAX_ALL_STRUCTURES);
        assertTrue(PlanTuning.structureModernCountRange()[0] == 0
                && PlanTuning.structureModernCountRange()[1]
                == RandomStructureSelection.MAX_MODERN_STRUCTURES);
        assertFalse(PlanTuning.structureWeightsActive(),
                "all structure.weight.* defaults are 1, i.e. identity");
        PlanTuning.structureWeights().forEach((name, weight) -> assertEquals(1, weight, name));
    }

    @Test
    void defaultDrawDigestMatchesThePreM39Golden() {
        // draw(id) is the raw replay: config explicitly does NOT touch it (see legacyStructures),
        // so the frozen digest must survive any config value as well.
        assertEquals(DRAW_POSITIVE_DIGEST, digest(ids(0, 199), RandomStructureSelection::draw));
        assertEquals(DRAW_NEGATIVE_DIGEST, digest(ids(-200, -1), RandomStructureSelection::draw));
        assertEquals(List.of(13), RandomStructureSelection.draw(0));
        assertEquals(List.of(15), RandomStructureSelection.draw(1));
        assertEquals(List.of(), RandomStructureSelection.draw(4242));
        assertEquals(List.of(3, 0, 11, 1), RandomStructureSelection.draw(3));
        assertEquals(List.of(6, 11, 16), RandomStructureSelection.draw(15));

        TuningSupport.override("structure.count.min", 6);
        TuningSupport.override("structure.count.max", 6);
        assertEquals(DRAW_POSITIVE_DIGEST, digest(ids(0, 199), RandomStructureSelection::draw),
                "a configured legacy count range must not change the replay");
    }

    @Test
    void defaultPoolDigestsMatchThePreM39Golden() {
        assertEquals(LEGACY_POSITIVE_DIGEST,
                digest(ids(0, 199), RandomStructureSelection::legacyStructures));
        assertEquals(LEGACY_NEGATIVE_DIGEST,
                digest(ids(-200, -1), RandomStructureSelection::legacyStructures));
        assertEquals(ALL_POSITIVE_DIGEST,
                digest(ids(0, 199), RandomStructureSelection::allStructures));
        assertEquals(ALL_NEGATIVE_DIGEST,
                digest(ids(-200, -1), RandomStructureSelection::allStructures));
        assertEquals(MODERN_POSITIVE_DIGEST,
                digest(ids(0, 199), RandomStructureSelection::modernOnly));
        assertEquals(MODERN_NEGATIVE_DIGEST,
                digest(ids(-200, -1), RandomStructureSelection::modernOnly));

        // Frozen vectors (pre-wiring capture).
        assertEquals(List.of("shipwreck"), RandomStructureSelection.legacyStructures(0));
        assertEquals(List.of("nether_fossil"), RandomStructureSelection.legacyStructures(1));
        assertEquals(List.of("desert_pyramid", "mansion", "infinity:ship"),
                RandomStructureSelection.legacyStructures(15));
        assertEquals(List.of("fortress", "mansion", "buried_treasure", "ruined_portal_jungle",
                        "trail_ruins", "village_desert"),
                RandomStructureSelection.allStructures(0));
        assertEquals(List.of("ancient_city", "ruined_portal_nether"),
                RandomStructureSelection.modernOnly(0));
        assertEquals(List.of("ruined_portal_ocean", "trial_chambers"),
                RandomStructureSelection.modernOnly(15));
        assertEquals(List.of("bastion_remnant", "village_taiga"),
                RandomStructureSelection.modernOnly(99));
    }

    @Test
    void defaultProbabilitiesAndTheEarlierStreamAreUntouched() {
        // probabilities() replays the same Random and records two nextFloat values; a drift here
        // means the replay order changed even if draw() still happens to look right.
        assertEquals(PROBABILITIES_DIGEST, digest(ids(0, 199), id -> {
            RandomStructureSelection.Probabilities p = RandomStructureSelection.probabilities(id);
            return String.format("%.8f,%.8f", p.mineshaftProbability(),
                    p.buriedTreasureProbability());
        }));
        // The carver and spawner draws that precede the structure draw are the other contents on
        // the same stream: they must be unaffected by any structure tuning.
        assertEquals(SPAWNER_REPLAY_DIGEST, digest(ids(0, 199), id -> {
            Random random = new Random(id);
            RandomBiomeFactory.drawPrefix(random);
            RandomStructureSelection.replayCarvers(random);
            List<RandomStructureSelection.SpawnerDraw> draws =
                    RandomStructureSelection.replaySpawners(random);
            StringBuilder sb = new StringBuilder();
            for (RandomStructureSelection.SpawnerDraw draw : draws) {
                sb.append(draw.entityTypeIndex()).append('/').append(draw.minCount()).append('/')
                        .append(draw.maxCountInclusive()).append('/').append(draw.weight())
                        .append(';');
            }
            sb.append("legacyCount=")
                    .append(random.nextInt(RandomStructureSelection.MAX_STRUCTURES + 1));
            return sb.toString();
        }));
    }

    // ---------------------------------------------------------------------------------------
    // 2. RNG call order proof
    // ---------------------------------------------------------------------------------------

    /**
     * The only environment-dependent bounds of the replay are the three safe-block-pool picks
     * ({@code nextInt(poolSize)}): the pool size follows {@code palette.safe} (436 for the 116
     * palette, 1200 for {@code all}). Every other bound — biome draws, carvers, spawners, structure
     * indices/steps/configs — is a fixed 1.16 constant. The frozen sequences below normalize exactly
     * that token, which keeps the golden independent of the running palette while still pinning the
     * call order, the call count and every structure-relevant bound.
     */
    private static final String SAFE_POOL_TOKEN = "I<safepool>";

    @Test
    void rngCallOrderIsUnchanged() {
        RecordingRandom id0 = record(0);
        assertEquals(TRACE_0, normalized(id0), "the pre-M39 replay call order changed for id 0");
        assertEquals(74, id0.calls.size(), "the pre-M39 replay call count changed for id 0");
        RecordingRandom neg7 = record(-7);
        assertEquals(TRACE_NEG7, normalized(neg7), "the pre-M39 replay call order changed for id -7");
        assertEquals(68, neg7.calls.size(), "the pre-M39 replay call count changed for id -7");
        RecordingRandom big = record(1852123009);
        assertEquals(TRACE_1852123009, normalized(big),
                "the pre-M39 replay call order changed for id 1852123009");
        assertEquals(44, big.calls.size(), "the pre-M39 replay call count changed for id 1852123009");

        // A clamped/extended count must not consume the replay random at all: the legacy extension
        // uses its own SplitMix64 stream, and the weights use SplitMix64 too, so the recorded
        // sequence stays exactly the default one (raw, not only normalized).
        TuningSupport.override("structure.count.min", 16);
        TuningSupport.override("structure.count.max", 16);
        assertEquals(16, RandomStructureSelection.legacyStructures(0).size(),
                "the extension happened (16 ids) while the replay trace did not change");
        assertEquals(id0.calls, record(0).calls,
                "the extended legacy count must not add/drop/reorder a replay draw");
        TuningSupport.override("structure.all.count.min", 2);
        TuningSupport.override("structure.all.count.max", 12);
        TuningSupport.override("structure.modern.count.min", 6);
        TuningSupport.override("structure.modern.count.max", 6);
        TuningSupport.override("structure.weight.trialChambers", 9);
        assertEquals(id0.calls, record(0).calls,
                "all/modern count + weights must not add/drop/reorder a replay draw");
        assertEquals(neg7.calls, record(-7).calls,
                "all/modern count + weights must not add/drop/reorder a replay draw");
    }

    /** Records the exact {@link Random} calls of {@link RandomStructureSelection#drawWith}. */
    private static RecordingRandom record(int id) {
        RecordingRandom random = new RecordingRandom(id);
        RandomStructureSelection.drawWith(random, id, null);
        return random;
    }

    private static String normalized(RecordingRandom random) {
        String trace = String.join(",", random.calls);
        // The palette-dependent safe-block pool bounds; both documented modes are normalized.
        return trace.replace("I436", SAFE_POOL_TOKEN).replace("I1200", SAFE_POOL_TOKEN);
    }

    // ---------------------------------------------------------------------------------------
    // 3. Count consumption
    // ---------------------------------------------------------------------------------------

    @Test
    void legacyCountIsClampedToTheConfiguredRange() {
        TuningSupport.override("structure.count.min", 1);
        TuningSupport.override("structure.count.max", 2);
        for (int id = -50; id < 150; id++) {
            int drawn = RandomStructureSelection.draw(id).size();
            int expected = Math.max(1, Math.min(2, drawn));
            List<String> tuned = RandomStructureSelection.legacyStructures(id);
            assertEquals(expected, tuned.size(),
                    "legacy count for " + id + " (raw draw " + drawn + ")");
            assertEquals(tuned.size(), new HashSet<>(tuned).size(), "duplicate id for " + id);
        }
    }

    @Test
    void legacyCountMinExtendsFromThePoolDeterministically() {
        TuningSupport.override("structure.count.min", 6);
        TuningSupport.override("structure.count.max", 6);
        for (int id = 0; id < 100; id++) {
            List<String> first = RandomStructureSelection.legacyStructures(id);
            assertEquals(6, first.size(), "the configured min must extend id " + id);
            assertEquals(first, RandomStructureSelection.legacyStructures(id),
                    "extension must be deterministic for id " + id);
            assertEquals(6, new HashSet<>(first).size(), "extended ids must be distinct (" + id + ")");
            Set<String> allowed = new HashSet<>();
            for (int index = 0; index < RandomStructureSelection.STRUCTURE_COUNT; index++) {
                allowed.add(RandomStructureSelection.modernOrPortId(index));
            }
            for (String modern : first) {
                assertTrue(allowed.contains(modern), id + " extended to a non-1.16 id " + modern);
            }
        }
    }

    @Test
    void zeroCountsProduceEmptyLists() {
        TuningSupport.override("structure.count.min", 0);
        TuningSupport.override("structure.count.max", 0);
        TuningSupport.override("structure.all.count.min", 0);
        TuningSupport.override("structure.all.count.max", 0);
        TuningSupport.override("structure.modern.count.min", 0);
        TuningSupport.override("structure.modern.count.max", 0);
        for (int id = 0; id < 100; id++) {
            assertEquals(List.of(), RandomStructureSelection.legacyStructures(id));
            assertEquals(List.of(), RandomStructureSelection.allStructures(id));
            assertEquals(List.of(), RandomStructureSelection.modernOnly(id));
            assertEquals(List.of(), RandomStructureSelection.structuresFor(id, false));
            assertEquals(List.of(), RandomStructureSelection.structuresFor(id, true));
            // The live consumer path: GeneratedStructureRegistry delegates to structuresFor and
            // must register nothing (no wrapper, no set) for a zero-configured biome.
            assertEquals(List.of(), GeneratedStructureRegistry.structureIds(id, false));
            assertEquals(List.of(), GeneratedStructureRegistry.structureIds(id, true));
        }
    }

    @Test
    void configuredCountsAreCappedAtThePoolSize() {
        // The documented key ranges never exceed the pool; the raw override bypasses the clamp so the
        // pool cap itself is exercised (this is the defence the runtime getters rely on).
        TuningSupport.override("structure.count.min", 100);
        TuningSupport.override("structure.count.max", 100);
        TuningSupport.override("structure.all.count.min", 999);
        TuningSupport.override("structure.all.count.max", 999);
        TuningSupport.override("structure.modern.count.min", 99);
        TuningSupport.override("structure.modern.count.max", 99);
        for (int id = 0; id < 100; id++) {
            List<String> legacy = RandomStructureSelection.legacyStructures(id);
            assertEquals(RandomStructureSelection.STRUCTURE_COUNT, legacy.size(),
                    "the 17-entry 1.16 registry caps the extended legacy count (" + id + ")");
            assertEquals(legacy.size(), new HashSet<>(legacy).size());

            List<String> all = RandomStructureSelection.allStructures(id);
            assertTrue(all.size() <= RandomStructureSelection.ALL_CANDIDATES.size(),
                    "the all pool cannot exceed its " + RandomStructureSelection.ALL_CANDIDATES.size()
                            + " candidates (" + all.size() + ")");
            assertEquals(all.size(), new HashSet<>(all).size());

            List<String> modern = RandomStructureSelection.modernOnly(id);
            assertTrue(modern.size() <= RandomStructureSelection.MODERN_CANDIDATES.size(),
                    "the modern pool cannot exceed its candidates");
            assertEquals(modern.size(), new HashSet<>(modern).size());
        }
    }

    @Test
    void allAndModernCountsAreClampedAndDeterministic() {
        TuningSupport.override("structure.all.count.min", 0);
        TuningSupport.override("structure.all.count.max", 0);
        TuningSupport.override("structure.modern.count.min", 2);
        TuningSupport.override("structure.modern.count.max", 2);
        for (int id = 0; id < 100; id++) {
            assertEquals(List.of(), RandomStructureSelection.allStructures(id));
            List<String> modern = RandomStructureSelection.modernOnly(id);
            assertEquals(2, modern.size(), "modern max=2 for " + id);
            assertEquals(modern, RandomStructureSelection.modernOnly(id));
            assertEquals(2, new HashSet<>(modern).size());
        }

        TuningSupport.override("structure.all.count.min", 12);
        TuningSupport.override("structure.all.count.max", 12);
        TuningSupport.override("structure.modern.count.min", 6);
        TuningSupport.override("structure.modern.count.max", 6);
        for (int id = 0; id < 50; id++) {
            List<String> all = RandomStructureSelection.allStructures(id);
            assertTrue(all.size() <= 12 && all.size() >= 11,
                    "configured all count 12, family-resolution dedupe may drop one (" + all.size()
                            + ")");
            List<String> modern = RandomStructureSelection.modernOnly(id);
            assertTrue(modern.size() <= 6, "configured modern count 6, got " + modern.size());
            assertTrue(modern.size() >= 5, "family-resolution dedupe can only drop one");
            assertEquals(all, RandomStructureSelection.allStructures(id));
            assertEquals(modern, RandomStructureSelection.modernOnly(id));
        }
    }

    @Test
    void minGreaterThanMaxIsRepairedByTheRangeHelper() {
        TuningSupport.override("structure.count.min", 3);
        TuningSupport.override("structure.count.max", 1);
        for (int id = 0; id < 100; id++) {
            int size = RandomStructureSelection.legacyStructures(id).size();
            assertTrue(size >= 1 && size <= 3, "min>max must be swapped to 1..3, got " + size);
        }
        TuningSupport.override("structure.all.count.min", 5);
        TuningSupport.override("structure.all.count.max", 2);
        for (int id = 0; id < 100; id++) {
            int size = RandomStructureSelection.allStructures(id).size();
            assertTrue(size >= 2 && size <= 5, "min>max must be swapped to 2..5, got " + size);
        }
        TuningSupport.override("structure.modern.count.min", 6);
        TuningSupport.override("structure.modern.count.max", 1);
        for (int id = 0; id < 100; id++) {
            int size = RandomStructureSelection.modernOnly(id).size();
            assertTrue(size >= 1 && size <= 6, "min>max must be swapped to 1..6, got " + size);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 4. structure.weight.* consumption
    // ---------------------------------------------------------------------------------------

    @Test
    void weightKeysParseAndActiveFlagFlips() {
        assertFalse(PlanTuning.structureWeightsActive());
        TuningSupport.override("structure.weight.trialChambers", 5);
        assertEquals(5, PlanTuning.structureWeights().get("trialChambers"));
        assertTrue(PlanTuning.structureWeightsActive());
        TuningSupport.override("structure.weight.trialChambers", 1);
        assertFalse(PlanTuning.structureWeightsActive(),
                "a single non-default value is all it takes to activate, back to 1 deactivates");
    }

    @Test
    void weightRemapIsDeterministicAndIdentityByDefault() {
        // default: the explicit fast path returns the unchanged list (also for a single id).
        assertEquals(RandomStructureSelection.legacyStructures(15),
                RandomStructureSelection.applyConfiguredWeights(
                        RandomStructureSelection.legacyStructures(15), 15));
        assertTrue(RandomStructureSelection.applyConfiguredWeights(List.of("mansion"), 42)
                .equals(List.of("mansion")));

        List<List<String>> defaults = new ArrayList<>();
        for (int id = 0; id < 50; id++) {
            defaults.add(RandomStructureSelection.legacyStructures(id));
        }

        TuningSupport.override("structure.weight.mineshaft", 0);
        TuningSupport.override("structure.weight.trialChambers", 4);
        int changed = 0;
        for (int id = -50; id < 150; id++) {
            List<String> first = RandomStructureSelection.legacyStructures(id);
            assertEquals(first, RandomStructureSelection.legacyStructures(id),
                    "weight remap must be deterministic for " + id);
            assertEquals(RandomStructureSelection.draw(id).isEmpty(), first.isEmpty(),
                    "weight remap must not invent structures for an empty draw (" + id + ")");
            if (id >= 0 && id < 50 && !first.equals(defaults.get(id))) {
                changed++;
            }
        }
        assertTrue(changed > 25,
                "the configured weights are active and must visibly change most lists: " + changed);
    }

    @Test
    void zeroWeightRemovesTheFamilyAndTheRemapIsDeterministicPerSeed() {
        TuningSupport.override("structure.weight.mineshaft", 0);
        for (int id = 0; id < 250; id++) {
            List<String> legacy = RandomStructureSelection.legacyStructures(id);
            for (String modern : legacy) {
                assertFalse(RandomStructureSelection.weightFamily(modern) != null
                                && RandomStructureSelection.weightFamily(modern).equals("mineshaft"),
                        "weight 0 must keep the mineshaft family out: " + legacy + " for " + id);
            }
            List<String> all = RandomStructureSelection.allStructures(id);
            for (String modern : all) {
                assertFalse("mineshaft".equals(modern) || "mineshaft_mesa".equals(modern),
                        "weight 0 must keep the mineshaft family out of the all pool: " + all);
            }
        }
        // same seed -> same result, independent of the call count
        TuningSupport.clearOverrides();
        TuningSupport.override("structure.weight.mineshaft", 0);
        List<String> first = RandomStructureSelection.legacyStructures(7);
        for (int i = 0; i < 5; i++) {
            assertEquals(first, RandomStructureSelection.legacyStructures(7));
        }
    }

    @Test
    void raisedWeightDominatedTheRemap() {
        TuningSupport.override("structure.weight.trialChambers", 1000);
        int dominated = 0;
        int nonEmpty = 0;
        for (int id = 0; id < 200; id++) {
            List<String> legacy = RandomStructureSelection.legacyStructures(id);
            if (legacy.isEmpty()) {
                continue;
            }
            nonEmpty++;
            if (legacy.equals(List.of("trial_chambers"))) {
                dominated++;
            }
        }
        // p(single slot -> trial_chambers) = 1000/1008 ~ 0.992; a 0.75 floor is far below it.
        assertTrue(dominated > nonEmpty * 3 / 4,
                "a 1000x weight must dominate the remap: " + dominated + "/" + nonEmpty);
        assertTrue(nonEmpty > 100, "the sample must contain enough non-empty draws");
    }

    @Test
    void weightTableMappingCoversTheNinePlanTuningKeys() {
        assertEquals("mineshaft", RandomStructureSelection.weightFamily("mineshaft"));
        assertEquals("mineshaft", RandomStructureSelection.weightFamily("mineshaft_mesa"));
        assertEquals("pillagerOutpost", RandomStructureSelection.weightFamily("pillager_outpost"));
        assertEquals("fortress", RandomStructureSelection.weightFamily("fortress"));
        assertEquals("stronghold", RandomStructureSelection.weightFamily("stronghold"));
        assertEquals("ship", RandomStructureSelection.weightFamily("infinity:ship"));
        assertEquals("ruinedPortal", RandomStructureSelection.weightFamily("ruined_portal"));
        assertEquals("ruinedPortal",
                RandomStructureSelection.weightFamily("ruined_portal_jungle"));
        assertEquals("ancientCity", RandomStructureSelection.weightFamily("ancient_city"));
        assertEquals("trialChambers", RandomStructureSelection.weightFamily("trial_chambers"));
        assertEquals("netherFossil", RandomStructureSelection.weightFamily("nether_fossil"));
        assertNull(RandomStructureSelection.weightFamily("monument"));
        assertNull(RandomStructureSelection.weightFamily("abandoned_camp_windswept_forest"));
        // every PlanTuning family name must have a concrete representative in the weight table
        for (String family : PlanTuning.structureWeights().keySet()) {
            String representative = switch (family) {
                case "ship" -> "infinity:ship";
                case "ruinedPortal" -> "ruined_portal";
                case "pillagerOutpost" -> "pillager_outpost";
                case "ancientCity" -> "ancient_city";
                case "trialChambers" -> "trial_chambers";
                case "netherFossil" -> "nether_fossil";
                default -> family;
            };
            assertEquals(family, RandomStructureSelection.weightFamily(representative),
                    "representative id of " + family);
            // A weighted remap must not introduce a structure the registry cannot place: every
            // family representative is either an explicit spread or a vanilla structure_set member.
            assertTrue(GeneratedStructureRegistry.placementSource(representative)
                            != GeneratedStructureRegistry.PlacementSource.NONE,
                    "weight family " + family + " maps to a representative without a placement: "
                            + representative);
        }
    }
}


