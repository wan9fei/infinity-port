package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialRules;
import net.minecraft.world.level.levelgen.material.condition.BiomeCondition;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.condition.VerticalGradientCondition;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M40 (user item 2): the noodle dimension's per-biome random surface.
 *
 * <p>Before M40 every noodle dimension used the noodle pack's fixed {@code minecraft:overworld}
 * material rule, so its whole surface was {@code grass_block} over {@code dirt}/{@code stone} in
 * every dimension and on every biome. The fix reuses the random-dimension machinery
 * ({@link RandomSurfaceRules} + {@link RandomBiomeFactory#surface(int)}), with the noodle
 * settings' stone as the fallback and the overworld rule kept for vanilla-keyed biomes.
 *
 * <p>Everything asserted here is a pure function of the biome ids and of the persisted
 * {@link ResolvedPlan}; the actual {@code NoiseGeneratorSettings} of the noodle kind needs the
 * live worldgen registries and is verified on the test server (see
 * {@code docs/research/98-m40-noodle-surface.md}).
 *
 * <p><b>M40 H2</b> (audit {@code 106} §3.2): the 20w14 SAFE pool contains air/water/lava, so
 * {@link RandomWorldPlan#noodleSolidSurface} maps those draws to stone for the noodle rule only;
 * {@link #noodleSurfacesAreAlwaysSolidAndNonFluid()} pins that and the "ordinary random
 * dimensions keep their raw draw" regression guard.
 */
class NoodleSurfaceTest {

    /**
     * The biome factory / register path touches the vanilla registries ({@code Blocks}, ambient
     * sounds), so this class bootstraps like {@code ModernSubstrateTest}/{@code RandomWorldPlanTest}.
     */
    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    // ---------------------------------------------------------------------------------------
    // The per-biome surfaces
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("noodle generated biomes get the 20w14 SAFE_BLOCKS triple, not a constant grass/dirt")
    void generatedNoodleBiomesUseTheRandomSafeBlocksSurface() {
        // A noodle dimension's table is built from the same 20w14 biome ids as every random
        // dimension; these keys are exactly what RandomBiomeRegistry/ClimateBiomeSource hand the
        // surface pass for a _generated:<oldId> entry.
        List<Integer> oldIds = List.of(0, 7, 42, 89, 4242, 1234567, 123456789);
        List<ResourceKey<Biome>> keys = new ArrayList<>(oldIds.size());
        for (int oldId : oldIds) {
            ResourceKey<Biome> key = RandomBiomeRegistry.keyFor(oldId);
            assertTrue(RandomBiomeRegistry.isGeneratedKey(key), key + " must be generated");
            keys.add(key);
        }
        List<RandomSurfaceRules.BiomeSurface> surfaces = RandomSurfaceRules.surfaces(
                keys, oldIds, Blocks.STONE.defaultBlockState());
        assertEquals(oldIds.size(), surfaces.size(), "every generated biome gets a surface");

        Set<String> tops = new LinkedHashSet<>();
        Set<String> fillers = new LinkedHashSet<>();
        for (int i = 0; i < surfaces.size(); i++) {
            RandomSurfaceRules.BiomeSurface surface = surfaces.get(i);
            RandomBiomeFactory.BiomeSpec.Surface expected =
                    RandomBiomeFactory.surface(oldIds.get(i));
            // The draw is the source of truth: exactly the 20w14 top/filler/underwater triple.
            assertEquals(expected.topBlock(), surface.topName(), "top of " + surface.key());
            assertEquals(expected.fillerBlock(), surface.fillerName(), "filler of " + surface.key());
            assertEquals(expected.underwaterBlock(), surface.underwaterName(),
                    "underwater of " + surface.key());
            // The runtime rule sees the M27.2 model-heavy-safe state of the drawn block, exactly
            // like every other random dimension's surface rule.
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.topBlock())),
                    surface.top());
            assertEquals(RandomSurfaceRules.modelHeavySafe(BlockMapper.resolve(expected.fillerBlock())),
                    surface.filler());
            assertEquals(RandomSurfaceRules.modelHeavySafe(
                    BlockMapper.resolve(expected.underwaterBlock())), surface.underwater());
            assertEquals(RandomSurfaceRules.Substrate.NONE, surface.substrate(),
                    "a noodle dimension has no modern features, so no substrate band");
            tops.add(surface.topName());
            fillers.add(surface.fillerName());
        }

        // The regression guard for "always grass on top, always stone/dirt below": a real table
        // gives several distinct surface blocks, and neither layer is the fixed lush value.
        assertTrue(tops.size() > 1, "tops must vary by biome, got " + tops);
        assertTrue(fillers.size() > 1, "fillers must vary by biome, got " + fillers);
        assertNotConstant(tops, RandomSurfaceRules.LUSH_TOP_NAME);
        assertNotConstant(fillers, RandomSurfaceRules.LUSH_FILLER_NAME);
        // The whole 20w14 SAFE_BLOCKS surface registry yields many distinct materials, so "random
        // per biome" is not an accident of the seven ids above.
        Set<String> poolTops = new LinkedHashSet<>();
        Set<String> poolFillers = new LinkedHashSet<>();
        for (int oldId = 0; oldId < 175; oldId++) {
            RandomBiomeFactory.BiomeSpec.Surface surface = RandomBiomeFactory.surface(oldId);
            poolTops.add(surface.topBlock());
            poolFillers.add(surface.fillerBlock());
        }
        assertTrue(poolTops.size() >= 5, "the 20w14 pool must offer several top blocks, got " + poolTops);
        assertTrue(poolFillers.size() >= 5,
                "the 20w14 pool must offer several filler blocks, got " + poolFillers);
        assertFalse(poolTops.equals(Set.of(RandomSurfaceRules.LUSH_TOP_NAME)));
        assertFalse(poolFillers.equals(Set.of(RandomSurfaceRules.LUSH_FILLER_NAME)));
    }

    @Test
    @DisplayName("H2: noodle surfaces are never air/fluid; the ordinary random path keeps its raw draw")
    void noodleSurfacesAreAlwaysSolidAndNonFluid() {
        // 1) The pure post-draw mapping: air and fluids become the noodle settings' stone, every
        // other drawn block is returned unchanged. No RNG is involved (pure input -> output).
        assertEquals(Blocks.STONE.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.AIR.defaultBlockState()));
        assertEquals(Blocks.STONE.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.WATER.defaultBlockState()));
        assertEquals(Blocks.STONE.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.LAVA.defaultBlockState()));
        assertEquals(Blocks.DIRT.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.DIRT.defaultBlockState()),
                "a solid drawn block must not be replaced");
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.GRASS_BLOCK.defaultBlockState()));
        assertEquals(RandomWorldPlan.noodleSolidSurface(Blocks.DIRT.defaultBlockState()),
                RandomWorldPlan.noodleSolidSurface(Blocks.DIRT.defaultBlockState()),
                "the mapping must be deterministic");

        // 1b) With a dimension-specific random ground block, air/fluid surface draws fall back
        // to that random ground block rather than hardcoded minecraft:stone.
        BlockState customGround = Blocks.NETHERRACK.defaultBlockState();
        assertEquals(customGround,
                RandomWorldPlan.noodleSolidSurface(Blocks.AIR.defaultBlockState(), customGround));
        assertEquals(customGround,
                RandomWorldPlan.noodleSolidSurface(Blocks.WATER.defaultBlockState(), customGround));
        assertEquals(customGround,
                RandomWorldPlan.noodleSolidSurface(Blocks.LAVA.defaultBlockState(), customGround));
        assertEquals(Blocks.DIRT.defaultBlockState(),
                RandomWorldPlan.noodleSolidSurface(Blocks.DIRT.defaultBlockState(), customGround));

        // 2) Non-vacuous guard: the 26.3 SAFE pool really does draw air/water/lava (audit 106 §3.2
        // says air is index 0 and water/lava are present), so find concrete exception ids.
        Integer airId = null;
        Integer waterId = null;
        Integer lavaId = null;
        for (int oldId = 0; oldId < 5000 && (airId == null || waterId == null || lavaId == null);
                oldId++) {
            RandomBiomeFactory.BiomeSpec.Surface surface = RandomBiomeFactory.surface(oldId);
            for (String name : List.of(surface.topBlock(), surface.fillerBlock(),
                    surface.underwaterBlock())) {
                if ("air".equals(name) && airId == null) {
                    airId = oldId;
                }
                if ("water".equals(name) && waterId == null) {
                    waterId = oldId;
                }
                if ("lava".equals(name) && lavaId == null) {
                    lavaId = oldId;
                }
            }
        }
        assertNotNull(airId, "the SAFE pool must be able to draw air (index 0)");
        assertNotNull(waterId, "the SAFE pool must be able to draw water");
        assertNotNull(lavaId, "the SAFE pool must be able to draw lava");
        List<Integer> specialIds = List.of(airId, waterId, lavaId);
        List<ResourceKey<Biome>> keys = new ArrayList<>(specialIds.size());
        for (int oldId : specialIds) {
            keys.add(RandomBiomeRegistry.keyFor(oldId));
        }

        // 3) The ordinary random-dimension path is NOT changed by H2: the raw air/fluid draw is
        // still there (only the 3-arg exported overload + modelHeavySafe run on this path).
        List<RandomSurfaceRules.BiomeSurface> ordinary = RandomSurfaceRules.surfaces(
                keys, specialIds, Blocks.STONE.defaultBlockState());
        int ordinarySpecial = 0;
        for (RandomSurfaceRules.BiomeSurface surface : ordinary) {
            for (BlockState state : List.of(surface.top(), surface.filler(),
                    surface.underwater())) {
                if (state.isAir() || !state.getFluidState().isEmpty()) {
                    ordinarySpecial++;
                }
            }
        }
        assertTrue(ordinarySpecial >= 3,
                "the ordinary path must keep the raw air/water/lava draws, saw " + ordinarySpecial);

        // 4) The noodle path (what createNoodle feeds the noodle material rule) maps all three
        // layers of those same draws to solid non-fluid states, while keeping the drawn names for
        // logs. This is the H2 acceptance assertion.
        List<RandomSurfaceRules.BiomeSurface> noodle = RandomWorldPlan.noodleSurfaces(keys,
                specialIds);
        assertEquals(ordinary.size(), noodle.size());
        for (int i = 0; i < specialIds.size(); i++) {
            RandomSurfaceRules.BiomeSurface drawn = ordinary.get(i);
            RandomSurfaceRules.BiomeSurface mapped = noodle.get(i);
            assertEquals(drawn.key(), mapped.key());
            assertEquals(drawn.topName(), mapped.topName(), "the log keeps the drawn 1.16 name");
            assertEquals(drawn.fillerName(), mapped.fillerName());
            assertEquals(drawn.underwaterName(), mapped.underwaterName());
            for (BlockState state : List.of(mapped.top(), mapped.filler(), mapped.underwater())) {
                assertFalse(state.isAir(), "a noodle surface must never be air: " + mapped);
                assertTrue(state.getFluidState().isEmpty(),
                        "a noodle surface must never be a fluid source: " + mapped);
            }
        }

        // 5) Same guarantee over a broader batch (a real noodle biome table has up to 13 entries).
        List<Integer> batchIds = new ArrayList<>();
        List<ResourceKey<Biome>> batchKeys = new ArrayList<>();
        for (int oldId = 0; oldId < 175; oldId++) {
            batchIds.add(oldId);
            batchKeys.add(RandomBiomeRegistry.keyFor(oldId));
        }
        List<RandomSurfaceRules.BiomeSurface> batch =
                RandomWorldPlan.noodleSurfaces(batchKeys, batchIds);
        assertEquals(batchIds.size(), batch.size());
        for (RandomSurfaceRules.BiomeSurface surface : batch) {
            for (BlockState state : List.of(surface.top(), surface.filler(),
                    surface.underwater())) {
                assertFalse(state.isAir());
                assertTrue(state.getFluidState().isEmpty());
            }
        }
    }

    @Test
    @DisplayName("an id-less noodle biome entry falls back to the noodle settings' stone ground")
    void unknownOldIdGetsTheStoneGround() {
        List<Integer> ids = List.of(-1, RandomBiomeRegistry.UNKNOWN_OLD_ID);
        List<ResourceKey<Biome>> keys = List.of(RandomBiomeRegistry.keyFor(4242),
                RandomBiomeRegistry.keyFor(123456789));
        List<RandomSurfaceRules.BiomeSurface> surfaces =
                RandomSurfaceRules.surfaces(keys, ids, Blocks.STONE.defaultBlockState());
        assertEquals(keys.size(), surfaces.size());
        for (RandomSurfaceRules.BiomeSurface surface : surfaces) {
            assertEquals("-", surface.topName());
            assertEquals(Blocks.STONE.defaultBlockState(), surface.top());
            assertEquals(Blocks.STONE.defaultBlockState(), surface.filler());
            assertEquals(Blocks.STONE.defaultBlockState(), surface.underwater());
        }
    }

    @Test
    @DisplayName("noodle surfaces with a custom ground block use it for id-less fallback and fallback rule")
    void customGroundReplacesStoneFallback() {
        BlockState customGround = Blocks.AMETHYST_BLOCK.defaultBlockState();
        List<Integer> ids = List.of(-1, RandomBiomeRegistry.UNKNOWN_OLD_ID);
        List<ResourceKey<Biome>> keys = List.of(RandomBiomeRegistry.keyFor(4242),
                RandomBiomeRegistry.keyFor(123456789));
        List<RandomSurfaceRules.BiomeSurface> noodle = RandomWorldPlan.noodleSurfaces(
                keys, ids, customGround);
        assertEquals(keys.size(), noodle.size());
        for (RandomSurfaceRules.BiomeSurface surface : noodle) {
            assertEquals(customGround, surface.top());
            assertEquals(customGround, surface.filler());
            assertEquals(customGround, surface.underwater());
        }

        Fixture fixture = fixture();
        MaterialRule vanillaRule = MaterialRules.state(Blocks.GRASS_BLOCK.defaultBlockState());
        Holder<MaterialRule> holder = RandomSurfaceRules.build(noodle,
                List.of(fixture.vanillaKey()), fixture.registry(), customGround, vanillaRule, true);
        SequenceRule top = assertInstanceOf(SequenceRule.class, holder.value());
        BlockRule fallback = assertInstanceOf(BlockRule.class,
                top.sequence().get(top.sequence().size() - 1));
        assertEquals(customGround, fallback.resultState(),
                "noodle material rule fallback must be the dimension's custom ground block");
    }

    // ---------------------------------------------------------------------------------------
    // The material rule tree
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("vanilla-keyed biomes keep the overworld rule; fallback is stone; bedrock floor stays")
    void vanillaBiomesKeepTheOverworldRuleAndTheFallbackIsStone() {
        Fixture fixture = fixture();
        List<RandomSurfaceRules.BiomeSurface> surfaces = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), Blocks.STONE.defaultBlockState());
        assertEquals(fixture.generatedKeys().size(), surfaces.size(),
                "only the generated biomes get the random surface");

        MaterialRule vanillaRule = MaterialRules.state(Blocks.GRASS_BLOCK.defaultBlockState());
        Holder<MaterialRule> holder = RandomSurfaceRules.build(surfaces,
                List.of(fixture.vanillaKey()), fixture.registry(), Blocks.STONE.defaultBlockState(),
                vanillaRule, true);
        SequenceRule top = assertInstanceOf(SequenceRule.class, holder.value());
        // bedrock floor + one generated branch per biome + one vanilla branch + stone fallback.
        assertEquals(1 + fixture.generatedKeys().size() + 1 + 1, top.sequence().size());

        // The M40 noodle rule keeps the pre-M39 bedrock floor the overworld rule it replaces had.
        BlockRule bedrock = assertInstanceOf(BlockRule.class,
                assertInstanceOf(ConditionRule.class, top.sequence().get(0)).thenRun());
        assertEquals(Blocks.BEDROCK.defaultBlockState(), bedrock.resultState());
        MaterialCondition floor = assertInstanceOf(ConditionRule.class, top.sequence().get(0)).ifTrue();
        assertInstanceOf(VerticalGradientCondition.class, floor,
                "a bedrock floor is a vertical gradient (yBlockCheck would be 'always true'; M9 lesson)");

        // Vanilla biomes keep the preset rule, bounded to the same surface band (no random block).
        MaterialRule expectedVanillaBranch = MaterialRules.ifTrue(
                MaterialRules.stoneDepthCheck(0, true, 8, CaveSurface.FLOOR), vanillaRule);
        assertEquals(expectedVanillaBranch, branchOf(top, fixture.vanillaKey()).thenRun(),
                "a vanilla-keyed biome must keep the overworld material rule");

        // The generated biomes paint their drawn top state; below the band the branch is exhausted
        // and the unconditional last rule restores the noodle stone.
        for (int i = 0; i < fixture.generatedKeys().size(); i++) {
            ConditionRule branch = branchOf(top, fixture.generatedKeys().get(i));
            ConditionRule painted = assertInstanceOf(ConditionRule.class, branch.thenRun());
            SequenceRule band = assertInstanceOf(SequenceRule.class, painted.thenRun());
            assertEquals(4, band.sequence().size(),
                    "the pre-M13.1 four-rule surface band, and no substrate band");
            BlockState topState = assertInstanceOf(BlockRule.class,
                    assertInstanceOf(ConditionRule.class, band.sequence().get(0)).thenRun())
                    .resultState();
            assertEquals(surfaces.get(i).top(), topState, "the rule paints the drawn top material");
        }
        BlockRule fallback = assertInstanceOf(BlockRule.class,
                top.sequence().get(top.sequence().size() - 1));
        assertEquals(Blocks.STONE.defaultBlockState(), fallback.resultState(),
                "the noodle settings' default block is the unconditional fallback");
    }

    // ---------------------------------------------------------------------------------------
    // The plan field / A-B switch
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("noodleSurfaceMode: random with the new plan field, overwworld with the historical one")
    void noodleSurfaceModeFollowsThePlanField() {
        ResolvedPlan oldLook = preM40Plan(false);
        ResolvedPlan randomLook = planWithSurface(true);
        assertEquals("overworld", RandomWorldPlan.noodleSurfaceMode(oldLook));
        assertEquals("random", RandomWorldPlan.noodleSurfaceMode(randomLook));
        // The same plan object answers the same twice (pure function).
        assertEquals(RandomWorldPlan.noodleSurfaceMode(randomLook),
                RandomWorldPlan.noodleSurfaceMode(randomLook));
    }

    @Test
    @DisplayName("the pre-M40 23-arg constructor defaults noodleRandomSurface to false and copies keep it")
    void resolvedPlanCompatConstructorKeepsThePreM40Look() {
        ResolvedPlan oldLook = preM40Plan(false);
        assertFalse(oldLook.noodleRandomSurface(),
                "the legacy constructor must keep the historical (overworld) noodle surface");
        // The copy methods used by the M39 migration paths must forward the new field.
        assertFalse(oldLook.withDropToMinY(false).noodleRandomSurface());
        assertFalse(oldLook.withContentSwitches(false, false).noodleRandomSurface());

        ResolvedPlan randomLook = planWithSurface(true);
        assertTrue(randomLook.withDropToMinY(false).noodleRandomSurface());
        assertTrue(randomLook.withContentSwitches(false, false).noodleRandomSurface());

        // /infinity info prints plan.describe(), so the field has to be visible there.
        assertTrue(oldLook.describe().contains("noodleRandomSurface=false"), oldLook.describe());
        assertTrue(randomLook.describe().contains("noodleRandomSurface=true"), randomLook.describe());
    }

    @Test
    @DisplayName("noodle.randomSurface defaults to true and flips the resolver's plan field")
    void noodleSurfaceKeyIsOnByDefaultAndIsTheAbSwitch() {
        assertTrue(PlanTuning.noodleRandomSurface(), "the M40 default must be the new random surface");
        assertTrue(PlanTuning.describe().contains("noodleSurface=random"), PlanTuning.describe());

        DimensionSpec noodleSpec = DimensionSpec.from(89);
        assertTrue(NoodleDimensions.isNoodle(noodleSpec), "id 89 must stay a noodle id");
        ResolvedPlan current = ResolvedPlanResolver.legacy(noodleSpec);
        assertTrue(current.noodle());
        assertTrue(current.noodleRandomSurface(), "a fresh noodle plan records the current default");
        assertEquals("random", RandomWorldPlan.noodleSurfaceMode(current));

        // A/B: the key turned off gives every fresh plan the old material rule.
        TuningSupport.override("noodle.randomSurface", false);
        assertFalse(PlanTuning.noodleRandomSurface());
        assertTrue(PlanTuning.describe().contains("noodleSurface=overworld"), PlanTuning.describe());
        assertEquals("overworld", RandomWorldPlan.noodleSurfaceMode(
                ResolvedPlanResolver.legacy(noodleSpec)));
        assertFalse(ResolvedPlanResolver.legacy(noodleSpec).noodleRandomSurface());
        assertFalse(ResolvedPlanResolver.weighted(noodleSpec).noodleRandomSurface(),
                "weighted mode reads the same current-config value");

        // The pre-M39 migration path never consults the config: an old world keeps the old look.
        assertFalse(ResolvedPlanResolver.legacyHistorical(noodleSpec).noodleRandomSurface());
        assertFalse(ResolvedPlanResolver.legacyHistorical(DimensionSpec.from(7))
                .noodleRandomSurface());
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** {@code true} when {@code values} is exactly the one fixed block (i.e. "constant, not random"). */
    private static void assertNotConstant(Set<String> values, String fixed) {
        assertFalse(values.equals(Set.of(fixed)),
                "the surface must not be the constant " + fixed + ", got " + values);
    }

    /** A plan of the pre-M40 shape built through the 23-argument compatibility constructor. */
    private static ResolvedPlan preM40Plan(boolean noodle) {
        return new ResolvedPlan(ResolvedPlan.VERSION, 0, noodle, false, false, false, false, false,
                false, false, true, 128, -64, 384, 384, -1, true, 1024, 32, true, true,
                List.of(), List.of());
    }

    /** The same plan with an explicit {@code noodleRandomSurface} value. */
    private static ResolvedPlan planWithSurface(boolean noodleRandomSurface) {
        return new ResolvedPlan(ResolvedPlan.VERSION, 0, true, false, false, false, false, false,
                false, false, true, 128, -64, 384, 384, -1, true, 1024, 32, true, true,
                List.of(), List.of(), noodleRandomSurface);
    }

    /** The top-level biome branch of {@code key}: {@code ifTrue(isBiome(key), …)}. */
    private static ConditionRule branchOf(SequenceRule top, ResourceKey<Biome> key) {
        for (MaterialRule rule : top.sequence()) {
            if (rule instanceof ConditionRule branch && isBiome(branch.ifTrue(), key)) {
                return branch;
            }
        }
        throw new AssertionError("no material-rule branch for " + key.identifier());
    }

    /** True when {@code condition} is {@code isBiome(key)}; any other condition is just "no". */
    private static boolean isBiome(MaterialCondition condition, ResourceKey<Biome> key) {
        if (!(condition instanceof BiomeCondition biome)) {
            return false;
        }
        for (Holder<Biome> holder : biome.biomes()) {
            if (holder.unwrapKey().filter(key::equals).isPresent()) {
                return true;
            }
        }
        return false;
    }

    /** Two generated noodle biomes plus one vanilla-keyed biome, all bound in a local registry. */
    private record Fixture(MappedRegistry<Biome> registry, List<ResourceKey<Biome>> generatedKeys,
                           ResourceKey<Biome> vanillaKey, List<Integer> oldIds) {}

    private static Fixture fixture() {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        List<Integer> oldIds = List.of(4242, 123456789);
        List<ResourceKey<Biome>> keys = new ArrayList<>(oldIds.size());
        for (int oldId : oldIds) {
            ResourceKey<Biome> key = RandomBiomeRegistry.keyFor(oldId);
            assertTrue(RandomBiomeRegistry.isGeneratedKey(key), key + " must be a generated biome");
            RegistryBridge.register(registry, key, RandomBiomeFactory.create(oldId));
            keys.add(key);
        }
        ResourceKey<Biome> vanillaKey = ResourceKey.create(Registries.BIOME,
                Identifier.fromNamespaceAndPath("minecraft", "test_noodle_plains"));
        assertFalse(RandomBiomeRegistry.isGeneratedKey(vanillaKey));
        RegistryBridge.register(registry, vanillaKey, RandomBiomeFactory.create(1));
        return new Fixture(registry, List.copyOf(keys), vanillaKey, oldIds);
    }
}
