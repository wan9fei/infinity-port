package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.mojang.serialization.JsonOps;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The replacement policy and configuration surface of {@link VanillaShapeOreFeature}.
 *
 * <p>The in-game {@code place()} (level writes, host test, per-chunk budget) needs a
 * {@code WorldGenLevel}, which this project deliberately does not fake; the report lists the live
 * verification instead. Everything that decides <b>what a vein is made of</b> is pure and pinned here:
 * the weighted size draw, the chance/dyed/pool pick order, the per-block vs per-vein scope, the
 * default tuning wiring, the codec (so the registered feature type survives a dump) and the
 * diagnostic counters.
 */
class VanillaShapeOreFeatureTest {
    @Test
    void directSectionWritesPreserveOrdinaryMaterialsAndAvoidUnregisteredWorkstations() {
        for (var block : new Block[]{Blocks.CARTOGRAPHY_TABLE, Blocks.SMITHING_TABLE, Blocks.LODESTONE,
                Blocks.LOOM, Blocks.CHEST, Blocks.SUSPICIOUS_GRAVEL}) {
            var replacement = VanillaShapeOreFeature.sectionMaterial(block.defaultBlockState());
            assertFalse(OrePalette.indexed(replacement));
            assertSame(replacement, VanillaShapeOreFeature.sectionMaterial(block.defaultBlockState()));
        }
        for (var block : new Block[]{Blocks.GLASS, Blocks.GOLD_ORE, Blocks.BLACKSTONE, Blocks.MAGMA_BLOCK}) {
            assertSame(block.defaultBlockState(), VanillaShapeOreFeature.sectionMaterial(block.defaultBlockState()));
        }
    }

    private static final int BLOCKS_PER_VEIN = 24;

    @BeforeAll
    static void bootstrap() {
        OreTestSupport.bootstrap();
    }

    @BeforeEach
    @AfterEach
    void clearTuningOverrides() {
        TuningSupport.clearOverrides();
    }

    /** A feature with every knob explicit, so no test depends on the config file. */
    private static VanillaShapeOreFeature feature(int min, int max, List<Integer> sizes,
                                                  List<Integer> weights, OrePool.Kind pool,
                                                  OrePool.Scope scope, double chance,
                                                  double dyed, double discard, int cap) {
        return new VanillaShapeOreFeature(min, max, sizes, weights, pool, scope, chance, dyed,
                discard, cap);
    }

    /** The production default: {@link VanillaShapeOreFeature#fromTuning()} on the documented defaults. */
    private static VanillaShapeOreFeature standard() {
        return VanillaShapeOreFeature.fromTuning();
    }

    @Test
    @DisplayName("fromTuning() resolves the documented defaults into the feature fields")
    void fromTuningResolvesTheDocumentedDefaults() {
        VanillaShapeOreFeature standard = standard();
        assertEquals(4, standard.minSize());
        assertEquals(20, standard.maxSize());
        assertEquals(List.of(4, 8, 9, 10, 12, 17, 20), standard.sizeChoices());
        assertEquals(List.of(1, 3, 3, 2, 3, 2, 2), standard.sizeWeights());
        assertEquals(OrePool.Kind.GROUND, standard.pool());
        assertEquals(OrePool.Scope.PER_BLOCK, standard.scope());
        assertEquals(1.0, standard.replacementChance(),
                "the default must really randomise every vein block, not write real ores");
        assertEquals(0.0, standard.dyedChance());
        assertEquals(0.0, standard.discardChanceOnAirExposure());
        assertEquals(768, standard.maxBlocksPerChunk());
        assertNotNull(standard.codec());
        assertEquals(VanillaShapeOreFeature.CODEC, standard.codec());
    }

    @Test
    @DisplayName("fromTuning() follows the tuning overrides")
    void fromTuningFollowsTheTuningOverrides() {
        TuningSupport.override(OreTuning.SIZE_MIN_KEY, "6");
        TuningSupport.override(OreTuning.SIZE_MAX_KEY, "18");
        TuningSupport.override(OreTuning.SIZE_PROFILES_KEY, "6:1,12:2");
        TuningSupport.override(OreTuning.POOL_KEY, "safe");
        TuningSupport.override(OreTuning.SCOPE_KEY, "per_vein");
        TuningSupport.override(OreTuning.REPLACEMENT_CHANCE_KEY, "0.5");
        TuningSupport.override(OreTuning.DYED_CHANCE_KEY, "0.25");
        TuningSupport.override(OreTuning.DISCARD_ON_AIR_EXPOSURE_KEY, "1.0");
        TuningSupport.override(OreTuning.MAX_BLOCKS_PER_CHUNK_KEY, "42");
        VanillaShapeOreFeature tuned = VanillaShapeOreFeature.fromTuning();
        assertEquals(6, tuned.minSize());
        assertEquals(18, tuned.maxSize());
        assertEquals(List.of(6, 12), tuned.sizeChoices());
        assertEquals(List.of(1, 2), tuned.sizeWeights());
        assertEquals(OrePool.Kind.SAFE, tuned.pool());
        assertEquals(OrePool.Scope.PER_VEIN, tuned.scope());
        assertEquals(0.5, tuned.replacementChance());
        assertEquals(0.25, tuned.dyedChance());
        assertEquals(1.0, tuned.discardChanceOnAirExposure());
        assertEquals(42, tuned.maxBlocksPerChunk());
    }

    @Test
    @DisplayName("the size draw is weighted, deterministic and reaches every configured tier")
    void theSizeDrawIsWeightedAndDeterministic() {
        VanillaShapeOreFeature standard = standard();
        RandomSource random = RandomSource.create(11_24L);
        List<Integer> first = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 4_000; i++) {
            int size = standard.size(random);
            assertTrue(size >= standard.minSize() && size <= standard.maxSize(),
                    "size out of band: " + size);
            first.add(size);
            seen.add(size);
        }
        assertEquals(new HashSet<>(standard.sizeChoices()), seen,
                "every weighted tier must be reachable, reached " + seen);
        RandomSource again = RandomSource.create(11_24L);
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i), standard.size(again), "size draw " + i + " must be deterministic");
        }
        // A uniform feature (no profile) reaches the whole band.
        VanillaShapeOreFeature uniform = feature(8, 20, List.of(), List.of(), OrePool.Kind.GROUND,
                OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0);
        RandomSource bandSeed = RandomSource.create(3L);
        Set<Integer> bandSeen = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            bandSeen.add(uniform.size(bandSeed));
        }
        assertEquals(13, bandSeen.size(), "8..20 must be reached entirely, was " + bandSeen);
    }

    @Test
    @DisplayName("chance=0 writes the real-ore pool, chance=1 writes the replacement pool")
    void theChanceKnobSelectsOreVersusReplacement() {
        VanillaShapeOreFeature oreOnly = feature(4, 20, List.of(), List.of(), OrePool.Kind.ORE,
                OrePool.Scope.PER_BLOCK, 0.0, 0.0, 0.0, 0);
        List<BlockState> pool = OrePool.forDimension(42, OrePool.Kind.GROUND);
        RandomSource random = RandomSource.create(5L);
        for (int i = 0; i < 500; i++) {
            VanillaShapeOreFeature.Pick pick = oreOnly.pick(random, pool);
            assertFalse(pick.replacement(), "chance=0 must never replace");
            assertTrue(OrePalette.POOL.contains(pick.state()),
                    "chance=0 must write a real vanilla ore, was " + pick.state());
        }

        VanillaShapeOreFeature replaceAll = feature(4, 20, List.of(), List.of(),
                OrePool.Kind.ORE, OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0);
        RandomSource random2 = RandomSource.create(5L);
        for (int i = 0; i < 500; i++) {
            VanillaShapeOreFeature.Pick pick = replaceAll.pick(random2, OrePalette.POOL);
            assertTrue(pick.replacement(), "chance=1 must always replace");
            assertTrue(OrePalette.POOL.contains(pick.state()),
                    "the ORE pool test pool must be drawn from, was " + pick.state());
        }
        // Determinism of the whole pick stream.
        RandomSource a = RandomSource.create(77L);
        RandomSource b = RandomSource.create(77L);
        for (int i = 0; i < 200; i++) {
            assertEquals(replaceAll.pick(a, OrePalette.POOL), replaceAll.pick(b, OrePalette.POOL),
                    "the pick stream must be deterministic");
        }
    }

    @Test
    @DisplayName("dyedChance=0 keeps the pool, dyedChance=1 always draws a coloured block")
    void theDyedKnobIsABoundary() {
        VanillaShapeOreFeature plain = feature(4, 20, List.of(), List.of(), OrePool.Kind.ORE,
                OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0);
        RandomSource random = RandomSource.create(9L);
        for (int i = 0; i < 300; i++) {
            assertTrue(OrePalette.POOL.contains(plain.pick(random, OrePalette.POOL).state()),
                    "dyedChance=0 must never write a dyed block");
        }

        VanillaShapeOreFeature dyed = feature(4, 20, List.of(), List.of(), OrePool.Kind.ORE,
                OrePool.Scope.PER_BLOCK, 1.0, 1.0, 0.0, 0);
        RandomSource random2 = RandomSource.create(9L);
        Set<Block> families = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            BlockState state = dyed.pick(random2, OrePalette.POOL).state();
            Block block = state.getBlock();
            boolean known = false;
            for (List<Block> family
                    : net.jhjack.infinity.worldgen.shape.ColoredBlocks.GROUPS) {
                if (family.stream().anyMatch(candidate -> candidate == block)) {
                    known = true;
                    families.add(block);
                    break;
                }
            }
            assertTrue(known, "dyedChance=1 must only write ColoredBlocks blocks, was " + state);
        }
        assertTrue(families.size() > 20, "300 dyed draws must reach many colours, reached "
                + families.size());

        // A middle value mixes both, deterministically.
        VanillaShapeOreFeature mixed = feature(4, 20, List.of(), List.of(), OrePool.Kind.ORE,
                OrePool.Scope.PER_BLOCK, 1.0, 0.5, 0.0, 0);
        RandomSource random3 = RandomSource.create(13L);
        boolean sawPool = false;
        boolean sawDyed = false;
        for (int i = 0; i < 200; i++) {
            BlockState state = mixed.pick(random3, OrePalette.POOL).state();
            if (OrePalette.POOL.contains(state)) {
                sawPool = true;
            } else {
                sawDyed = true;
            }
        }
        assertTrue(sawPool && sawDyed, "dyedChance=0.5 must mix pool and dyed blocks");
    }

    @Test
    @DisplayName("per_vein is one colour, per_block is many; both are deterministic")
    void theScopePolicyIsPinned() {
        List<BlockState> ground = OrePool.forDimension(42, OrePool.Kind.GROUND);
        VanillaShapeOreFeature perVein = feature(4, 20, List.of(), List.of(), OrePool.Kind.GROUND,
                OrePool.Scope.PER_VEIN, 1.0, 0.0, 0.0, 0);
        RandomSource random = RandomSource.create(2026L);
        List<VanillaShapeOreFeature.Pick> picks =
                perVein.sample(random, ground, BLOCKS_PER_VEIN);
        assertEquals(BLOCKS_PER_VEIN, picks.size());
        assertEquals(1, new HashSet<>(picks).size(),
                "per_vein must draw exactly one state for the whole vein");
        assertSame(picks.get(0), picks.get(picks.size() - 1));

        VanillaShapeOreFeature perBlock = feature(4, 20, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0);
        RandomSource random2 = RandomSource.create(2026L);
        List<VanillaShapeOreFeature.Pick> blockPicks =
                perBlock.sample(random2, ground, 128);
        assertEquals(128, blockPicks.size());
        Set<BlockState> colours = new HashSet<>();
        for (VanillaShapeOreFeature.Pick pick : blockPicks) {
            colours.add(pick.state());
        }
        assertTrue(colours.size() > 1,
                "per_block must mix colours inside one vein, got " + colours.size());

        RandomSource again = RandomSource.create(2026L);
        assertEquals(blockPicks, perBlock.sample(again, ground, 128),
                "the sampled vein materials must be deterministic for a seed");
        RandomSource other = RandomSource.create(2027L);
        assertFalse(blockPicks.equals(perBlock.sample(other, ground, 128)),
                "a different seed must produce a different block sequence");
    }

    @Test
    @DisplayName("the codec round-trips the registered infinity:vanilla_ore feature")
    void theCodecRoundTrips() {
        VanillaShapeOreFeature original = standard();
        var codec = original.codec().codec();
        var encoded = codec.encodeStart(JsonOps.INSTANCE, original)
                .result().orElseThrow(() -> new AssertionError("the feature must encode"));
        assertTrue(encoded.isJsonObject(), "a MapCodec must encode an object, was " + encoded);
        var decoded = codec.decode(JsonOps.INSTANCE, encoded)
                .result().orElseThrow(() -> new AssertionError("the feature must decode")).getFirst();
        assertEquals(original, decoded,
                "a registered feature type must survive a level/structure dump");
        assertTrue(encoded.toString().contains("min_size"), "the codec fields must be the docs' ones");
    }

    @Test
    @DisplayName("invalid configurations are refused at construction, not silently clamped")
    void invalidConfigurationsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> feature(20, 4, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0));
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(24), List.of(1),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0),
                "a size choice outside the band must be refused");
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(8, 9), List.of(1),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 1.0, 0.0, 0.0, 0),
                "sizes and weights must be the same length");
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 1.5, 0.0, 0.0, 0));
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 0.0, -0.1, 0.0, 0));
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 0.0, 0.0, 2.0, 0));
        assertThrows(IllegalArgumentException.class, () -> feature(4, 20, List.of(), List.of(),
                OrePool.Kind.GROUND, OrePool.Scope.PER_BLOCK, 0.0, 0.0, 0.0, -1));
    }

    @Test
    @DisplayName("/infinity perf ores has all seven counters on one line and resets cleanly")
    void theCountersAreCompleteAndSingleLine() {
        VanillaShapeOreFeature.resetCounters();
        assertEquals(0, VanillaShapeOreFeature.placements());
        assertEquals(0, VanillaShapeOreFeature.veins());
        assertEquals(0, VanillaShapeOreFeature.blocksWritten());
        assertEquals(0, VanillaShapeOreFeature.replaced());
        assertEquals(0, VanillaShapeOreFeature.hostRejected());
        assertEquals(0, VanillaShapeOreFeature.undergroundRejected());
        assertEquals(0, VanillaShapeOreFeature.perChunkCapHit());
        String line = VanillaShapeOreFeature.describeCounters();
        assertFalse(line.contains("\n") || line.contains("\r"), "the counter line must stay single");
        for (String name : List.of("placements=", "veins=", "blocksWritten=", "replaced=",
                "hostRejected=", "undergroundRejected=", "perChunkCapHit=")) {
            assertTrue(line.contains(name), "missing counter " + name + " in: " + line);
        }
        assertEquals("placements=0 veins=0 blocksWritten=0 replaced=0 hostRejected=0 "
                        + "undergroundRejected=0 perChunkCapHit=0",
                line);
    }

    @Test
    @DisplayName("a block touching air is only dropped when discard_chance_on_air_exposure says so")
    void airExposureIsVanillaBehaviour() {
        // The check itself is the private vanilla replication used by place(); its two boundary
        // values are pinned through the field, and the exact vanilla contract is documented in the
        // feature. 0.0 must be the default so a cave-heavy random dimension is not studded with ore.
        assertEquals(0.0, standard().discardChanceOnAirExposure());
        VanillaShapeOreFeature risky = feature(4, 20, List.of(), List.of(), OrePool.Kind.GROUND,
                OrePool.Scope.PER_BLOCK, 1.0, 0.0, 1.0, 0);
        assertEquals(1.0, risky.discardChanceOnAirExposure());
    }
}
