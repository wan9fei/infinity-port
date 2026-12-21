package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.material.MaterialRules;
import net.minecraft.world.level.levelgen.material.condition.BiomeCondition;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.condition.NotCondition;
import net.minecraft.world.level.levelgen.material.condition.StoneDepthCondition;
import net.minecraft.world.level.levelgen.material.condition.YCondition;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M13.1's <b>substrate bands</b> (and M14's <b>nether-forest surface</b>): the deep sulfur/stone
 * layers that give the 26.3 features of a random dimension something to attach to, and the
 * nylium/netherrack top layer the vanilla nether-vegetation predicates require.
 *
 * <p>Everything here is a pure function of the dimension seed / biome id / material rule tree, so the
 * test needs no server: the vanilla bootstrap is enough for {@code Blocks}, the biome factory and the
 * material rules (the same fixture style as {@code RandomWorldPlanTest} and
 * {@code LushWorldPlanTest}).
 *
 * <p>The most important assertion is {@link #unflaggedRuleIsIdenticalToThePreChangeTree()}: a
 * dimension that drew none of the substrate families must get the exact material rule this class
 * produced before the bands existed, i.e. no dimension that worked before may change.
 */
class ModernSubstrateTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // The flags
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the substrate flags are the sulfur/dripstone family of the modern ids")
    void substrateFlagsFollowTheModernIds() {
        // Nothing to attach to.
        assertEquals(RandomSurfaceRules.Substrate.NONE, RandomSurfaceRules.Substrate.of(null));
        assertEquals(RandomSurfaceRules.Substrate.NONE, RandomSurfaceRules.Substrate.of(List.of()));
        assertEquals(RandomSurfaceRules.Substrate.NONE, RandomSurfaceRules.Substrate.of(List.of(
                "amethyst_geode", "sculk_vein", "pale_moss_patch", "lush_caves_vegetation")));

        // One family each, with every curated member of that family.
        for (String id : List.of("rooted_sulfur_spring", "sulfur_pool", "sulfur_spike_cluster")) {
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(List.of(id));
            assertTrue(substrate.sulfurBand(), id + " must ask for a sulfur band");
            assertFalse(substrate.stoneBand(), id + " must not ask for a stone band");
            assertTrue(substrate.any());
        }
        for (String id : List.of("large_dripstone", "dripstone_cluster", "pointed_dripstone")) {
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(List.of(id));
            assertFalse(substrate.sulfurBand(), id + " must not ask for a sulfur band");
            assertTrue(substrate.stoneBand(), id + " must ask for a stone band");
            assertTrue(substrate.any());
        }

        // Both families in one dimension.
        RandomSurfaceRules.Substrate both = RandomSurfaceRules.Substrate.of(
                List.of("amethyst_geode", "sulfur_pool", "pointed_dripstone"));
        assertTrue(both.sulfurBand());
        assertTrue(both.stoneBand());
        assertFalse(both.hasNetherForest(), "a sulfur/dripstone dimension is not a nether forest");

        // The nether-forest family (M14): the two vanilla vegetation features.
        for (String id : List.of("crimson_forest_vegetation")) {
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(List.of(id));
            assertEquals(RandomSurfaceRules.NetherForest.CRIMSON, substrate.netherForest(), id);
            assertTrue(substrate.hasNetherForest(), id + " must ask for a crimson-nylium surface");
            assertFalse(substrate.sulfurBand(), id);
            assertFalse(substrate.stoneBand(), id);
            assertTrue(substrate.any());
        }
        for (String id : List.of("warped_forest_vegetation")) {
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(List.of(id));
            assertEquals(RandomSurfaceRules.NetherForest.WARPED, substrate.netherForest(), id);
            assertTrue(substrate.hasNetherForest(), id + " must ask for a warped-nylium surface");
            assertFalse(substrate.sulfurBand(), id);
            assertFalse(substrate.stoneBand(), id);
        }
        RandomSurfaceRules.Substrate bothForests = RandomSurfaceRules.Substrate.of(
                List.of("crimson_forest_vegetation", "warped_forest_vegetation"));
        assertEquals(RandomSurfaceRules.NetherForest.BOTH, bothForests.netherForest());
        assertTrue(bothForests.netherForest().crimson());
        assertTrue(bothForests.netherForest().warped());
        // NONE has no surface to paint: nyliumFor must fail loudly instead of picking a colour.
        assertThrows(IllegalStateException.class,
                () -> RandomSurfaceRules.NetherForest.NONE.nyliumFor(0));
        assertThrows(IllegalStateException.class,
                () -> RandomSurfaceRules.NetherForest.NONE.surfaceName(0));
        // The block name and the block state always agree, including the BOTH alternation.
        for (RandomSurfaceRules.NetherForest kind : List.of(
                RandomSurfaceRules.NetherForest.CRIMSON,
                RandomSurfaceRules.NetherForest.WARPED,
                RandomSurfaceRules.NetherForest.BOTH)) {
            for (int index = 0; index < 4; index++) {
                assertEquals(RandomWorldPlan.blockId(kind.nyliumFor(index)), kind.surfaceName(index),
                        kind + " index " + index);
            }
        }

        // The two basalt features need no band (documented choice): they grow from air/ordinary
        // ground, so a basalt dimension keeps its random surface.
        for (String id : List.of("basalt_pillar", "large_basalt_columns")) {
            assertEquals(RandomSurfaceRules.Substrate.NONE,
                    RandomSurfaceRules.Substrate.of(List.of(id)),
                    id + " must not repaint the surface");
        }

        // Namespace and case are irrelevant; null entries are skipped.
        assertTrue(RandomSurfaceRules.Substrate.of(List.of("minecraft:SULFUR_POOL")).sulfurBand());
        assertTrue(RandomSurfaceRules.Substrate.of(List.of("SOME_PACK:Dripstone_Cluster")).stoneBand());
        assertEquals(RandomSurfaceRules.NetherForest.CRIMSON,
                RandomSurfaceRules.Substrate.of(List.of("MINECRAFT:Crimson_Forest_Vegetation"))
                        .netherForest());
        assertEquals(RandomSurfaceRules.Substrate.NONE,
                RandomSurfaceRules.Substrate.of(java.util.Arrays.asList("amethyst_geode", null)));

        // The log payload the [worldplan] line carries.
        assertEquals("sulfurBand=true stoneBand=true netherForest=none", both.describe());
        assertEquals("sulfurBand=false stoneBand=false netherForest=none",
                RandomSurfaceRules.Substrate.NONE.describe());
        assertEquals("sulfurBand=false stoneBand=true netherForest=none",
                RandomSurfaceRules.Substrate.of(List.of("large_dripstone")).describe());
        assertEquals("sulfurBand=false stoneBand=false netherForest=crimson",
                RandomSurfaceRules.Substrate.of(List.of("crimson_forest_vegetation")).describe());
        assertEquals("sulfurBand=true stoneBand=false netherForest=both",
                RandomSurfaceRules.Substrate.of(List.of("sulfur_pool",
                        "crimson_forest_vegetation", "warped_forest_vegetation")).describe());

        // Pure function: the same list always yields the same flags.
        List<String> ids = List.of("sulfur_pool", "rooted_sulfur_spring");
        assertEquals(RandomSurfaceRules.Substrate.of(ids), RandomSurfaceRules.Substrate.of(ids));
    }

    @Test
    @DisplayName("exactly the reviewed families flag a band or a nether-forest surface")
    void onlyTheReviewedFamiliesFlagABand() {
        Set<String> sulfur = new LinkedHashSet<>();
        Set<String> stone = new LinkedHashSet<>();
        Set<String> nether = new LinkedHashSet<>();
        Set<String> none = new LinkedHashSet<>();
        for (String id : ModernFeatures.IDS) {
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(List.of(id));
            if (substrate.sulfurBand()) {
                sulfur.add(id);
            }
            if (substrate.stoneBand()) {
                stone.add(id);
            }
            if (substrate.hasNetherForest()) {
                nether.add(id);
            }
            if (!substrate.any()) {
                none.add(id);
            }
        }
        assertEquals(Set.of("rooted_sulfur_spring", "sulfur_pool", "sulfur_spike_cluster"), sulfur,
                "the sulfur family is exactly the three sulfur-cave features");
        assertEquals(Set.of("large_dripstone", "dripstone_cluster", "pointed_dripstone"), stone,
                "the stone band belongs to the three dripstone features");
        assertEquals(Set.of("crimson_forest_vegetation", "warped_forest_vegetation"), nether,
                "the nether-forest surface belongs to the two vanilla vegetation features");
        assertEquals(Set.of("amethyst_geode", "sculk_vein", "pale_moss_patch", "lush_caves_vegetation",
                        "basalt_pillar", "large_basalt_columns",
                        // M65: no new feature needs a substrate band. The surface plants need a
                        // dirt-like surface, which is a surface *material* question (lush dimensions),
                        // not a deep band; cave_vines/spore_blossom hang from any solid ceiling; copper
                        // ore needs the stone tag only where the vanilla world already has stone.
                        "cave_vines", "spore_blossom", "glow_lichen", "rooted_azalea_tree",
                        "trees_cherry", "trees_mangrove", "pale_garden_vegetation",
                        "flower_pale_garden", "ore_copper"), none,
                "the other features need no substrate band and no surface change");
        // Every curated id is classified exactly once: no id is silently both or neither.
        assertEquals(ModernFeatures.IDS.size(), none.size() + sulfur.size() + stone.size()
                + nether.size());
    }

    @Test
    @DisplayName("a dimension's flags come from its own modern picks, deterministically")
    void flagsComeFromThePickedFeatures() {
        Map<String, Integer> bandCombinations = new LinkedHashMap<>();
        Map<RandomSurfaceRules.NetherForest, Integer> forestKinds = new LinkedHashMap<>();
        List<Integer> sulfurIds = new ArrayList<>();
        List<Integer> stoneIds = new ArrayList<>();
        List<Integer> bothIds = new ArrayList<>();
        int dimensions = 2000;
        int netherDimensions = 0;
        for (int id = 1; id <= dimensions; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            List<String> ids = ModernFeatures.pickIds(spec.generatorSeed());
            RandomSurfaceRules.Substrate substrate = RandomSurfaceRules.Substrate.of(ids);

            // An independent scan of the id list must agree with the helper.
            boolean sulfur = ids.stream().anyMatch(picked -> picked.contains("sulfur"));
            boolean stone = ids.stream().anyMatch(picked -> picked.contains("dripstone"));
            boolean crimson = ids.stream().anyMatch(picked -> picked.contains("crimson"));
            boolean warped = ids.stream().anyMatch(picked -> picked.contains("warped"));
            assertEquals(sulfur, substrate.sulfurBand(),
                    "sulfur flag of dimension " + id + " for " + ids);
            assertEquals(stone, substrate.stoneBand(),
                    "stone flag of dimension " + id + " for " + ids);
            assertEquals(crimson, substrate.netherForest().crimson(),
                    "crimson flag of dimension " + id + " for " + ids);
            assertEquals(warped, substrate.netherForest().warped(),
                    "warped flag of dimension " + id + " for " + ids);
            assertEquals(RandomSurfaceRules.NetherForest.of(crimson, warped),
                    substrate.netherForest(), "forest kind of dimension " + id + " for " + ids);
            // Same id list in, same flags out (no registry, no order dependence).
            assertEquals(substrate, RandomSurfaceRules.Substrate.of(List.copyOf(ids)));

            bandCombinations.merge("sulfurBand=" + sulfur + " stoneBand=" + stone, 1, Integer::sum);
            forestKinds.merge(substrate.netherForest(), 1, Integer::sum);
            if (substrate.hasNetherForest()) {
                netherDimensions++;
            }
            if (sulfur && !stone && sulfurIds.size() < 5) {
                sulfurIds.add(id);
            }
            if (stone && !sulfur && stoneIds.size() < 5) {
                stoneIds.add(id);
            }
            if (sulfur && stone && bothIds.size() < 5) {
                bothIds.add(id);
            }
        }
        assertEquals(dimensions,
                bandCombinations.values().stream().mapToInt(Integer::intValue).sum());
        // All four sulfur/stone outcomes are reachable and none is a corner case.
        assertEquals(Set.of("sulfurBand=false stoneBand=false", "sulfurBand=true stoneBand=false",
                "sulfurBand=false stoneBand=true", "sulfurBand=true stoneBand=true"),
                bandCombinations.keySet(),
                "every flag combination must occur; e.g. sulfur-only=" + sulfurIds
                        + " stone-only=" + stoneIds + " both=" + bothIds);
        for (Map.Entry<String, Integer> entry : bandCombinations.entrySet()) {
            assertTrue(entry.getValue() > 100,
                    entry.getKey() + " is too rare: " + entry.getValue() + " of " + dimensions);
        }

        // The nether-forest outcome follows the picks too, and all four outcomes are reachable.
        assertEquals(Set.of(RandomSurfaceRules.NetherForest.NONE,
                        RandomSurfaceRules.NetherForest.CRIMSON,
                        RandomSurfaceRules.NetherForest.WARPED,
                        RandomSurfaceRules.NetherForest.BOTH),
                forestKinds.keySet(), "every forest kind must occur: " + forestKinds);
        for (Map.Entry<RandomSurfaceRules.NetherForest, Integer> entry : forestKinds.entrySet()) {
            if (entry.getKey() != RandomSurfaceRules.NetherForest.NONE) {
                // CRIMSON/WARPED are roughly one draw in seven; BOTH needs both of the two ids in the
                // same 1-3 pick, which is ~1.5% by design (and still not a corner case).
                int minimum = entry.getKey() == RandomSurfaceRules.NetherForest.BOTH ? 20 : 100;
                assertTrue(entry.getValue() > minimum,
                        entry.getKey() + " is too rare: " + entry.getValue() + " of " + dimensions);
            }
        }
        assertTrue(netherDimensions > dimensions / 5,
                "the nether vegetation pair is drawn by only " + netherDimensions + " of "
                        + dimensions + " dimensions");

        // A known seed from the M65 note: 4242 now draws pointed_dripstone + basalt_pillar, so the
        // dimension gets the stone band (dripstone) and no nether-forest surface.
        RandomSurfaceRules.Substrate m65 = RandomSurfaceRules.Substrate.of(
                ModernFeatures.pickIds(4242));
        assertTrue(m65.stoneBand(), "4242 draws pointed_dripstone -> stone band: " + m65.describe());
        assertFalse(m65.sulfurBand());
        assertFalse(m65.hasNetherForest());
    }

    // ---------------------------------------------------------------------------------------
    // The blocks and the y range
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the bands are sulfur (16..48) and stone (8..48) blocks above the world bottom")
    void bandBlocksAndDepthAreTheReviewedOnes() {
        // Verify the exact 26.3 block ids, not just that some block is used.
        assertEquals("minecraft:sulfur", RandomWorldPlan.blockId(Blocks.SULFUR.defaultBlockState()));
        assertEquals("minecraft:stone", RandomWorldPlan.blockId(Blocks.STONE.defaultBlockState()));
        assertEquals(RandomWorldPlan.blockId(Blocks.SULFUR.defaultBlockState()),
                RandomSurfaceRules.SULFUR_BAND_NAME);
        assertEquals(RandomWorldPlan.blockId(Blocks.STONE.defaultBlockState()),
                RandomSurfaceRules.STONE_BAND_NAME);
        assertNotEquals(Blocks.SULFUR.defaultBlockState(), Blocks.STONE.defaultBlockState());

        assertEquals(16, RandomSurfaceRules.SULFUR_BAND_BOTTOM);
        assertEquals(8, RandomSurfaceRules.STONE_BAND_BOTTOM);
        assertEquals(48, RandomSurfaceRules.BAND_TOP);
        assertTrue(RandomSurfaceRules.SULFUR_BAND_BOTTOM < RandomSurfaceRules.BAND_TOP);
        assertTrue(RandomSurfaceRules.STONE_BAND_BOTTOM < RandomSurfaceRules.BAND_TOP);
        // The 1.16-style bedrock floor is the bottom five layers; a band must not paint it.
        assertTrue(RandomSurfaceRules.STONE_BAND_BOTTOM > 5, "the stone band must clear bedrock");
        assertTrue(RandomSurfaceRules.BAND_TOP - RandomSurfaceRules.SULFUR_BAND_BOTTOM >= 32,
                "the sulfur band is the 32 layers the review asked for");
        assertTrue(RandomSurfaceRules.BAND_TOP - RandomSurfaceRules.STONE_BAND_BOTTOM >= 40,
                "the stone band is the 40 layers the review asked for");
        // Anchors are relative to the world bottom, so each preset puts them at a different y.
        // 16 above bottom is y = -48 on the overworld preset (min_y -64) but y = 16 on the
        // 128-high nether/end presets: deep under the surface either way.
        assertEquals("16 above bottom", VerticalAnchor.aboveBottom(16).toString());
        assertEquals("48 above bottom", VerticalAnchor.aboveBottom(48).toString());
    }

    // ---------------------------------------------------------------------------------------
    // The surface records
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("surfaces carry the flags and keep their materials")
    void surfacesCarryTheSubstrateAndKeepTheirMaterials() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        RandomSurfaceRules.Substrate both = new RandomSurfaceRules.Substrate(true, true);

        List<RandomSurfaceRules.BiomeSurface> plain = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground);
        assertEquals(plain, RandomSurfaceRules.surfaces(fixture.generatedKeys(), fixture.oldIds(),
                        ground, false, RandomSurfaceRules.Substrate.NONE),
                "the 3-arg overload must delegate with flags=false");
        for (RandomSurfaceRules.BiomeSurface surface : plain) {
            assertEquals(RandomSurfaceRules.Substrate.NONE, surface.substrate(),
                    "an unflagged surface must not carry a band");
        }

        List<RandomSurfaceRules.BiomeSurface> flagged = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false, both);
        assertEquals(plain.size(), flagged.size(), "flagging must not add or drop biomes");
        for (int i = 0; i < plain.size(); i++) {
            // The bands are an addition, never a replacement: the 20w14 materials are untouched.
            assertEquals(plain.get(i).key(), flagged.get(i).key());
            assertEquals(plain.get(i).topName(), flagged.get(i).topName());
            assertEquals(plain.get(i).fillerName(), flagged.get(i).fillerName());
            assertEquals(plain.get(i).underwaterName(), flagged.get(i).underwaterName());
            assertEquals(plain.get(i).top(), flagged.get(i).top());
            assertEquals(plain.get(i).filler(), flagged.get(i).filler());
            assertEquals(plain.get(i).underwater(), flagged.get(i).underwater());
            assertEquals(both, flagged.get(i).substrate());
        }

        // Lush dimensions get the bands too (the grass surface is above them either way).
        for (RandomSurfaceRules.BiomeSurface surface : RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, true, both)) {
            assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), surface.top());
            assertEquals(both, surface.substrate());
        }
    }

    @Test
    @DisplayName("a nether-forest dimension paints nylium on top and netherrack below")
    void netherForestSurfacePaintsNyliumAndNetherrack() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();

        // Exactly the block ids 26.3's vegetation predicate (#minecraft:nylium) expects.
        assertEquals("minecraft:crimson_nylium",
                RandomWorldPlan.blockId(Blocks.CRIMSON_NYLIUM.defaultBlockState()));
        assertEquals("minecraft:warped_nylium",
                RandomWorldPlan.blockId(Blocks.WARPED_NYLIUM.defaultBlockState()));
        assertEquals("minecraft:netherrack",
                RandomWorldPlan.blockId(Blocks.NETHERRACK.defaultBlockState()));

        List<RandomSurfaceRules.BiomeSurface> crimson = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                RandomSurfaceRules.Substrate.of(List.of("crimson_forest_vegetation")));
        assertEquals(fixture.generatedKeys().size(), crimson.size(),
                "the nether surface must not add or drop biomes");
        for (RandomSurfaceRules.BiomeSurface surface : crimson) {
            assertEquals(RandomSurfaceRules.CRIMSON_NYLIUM_NAME, surface.topName());
            assertEquals(RandomSurfaceRules.NETHER_FILLER_NAME, surface.fillerName());
            assertEquals(RandomSurfaceRules.NETHER_FILLER_NAME, surface.underwaterName());
            assertEquals(Blocks.CRIMSON_NYLIUM.defaultBlockState(), surface.top());
            assertEquals(Blocks.NETHERRACK.defaultBlockState(), surface.filler());
            assertEquals(Blocks.NETHERRACK.defaultBlockState(), surface.underwater());
            assertTrue(surface.substrate().hasNetherForest());
        }

        // A dimension that drew both vegetation features alternates the nylium per biome branch, so
        // it really contains both forests instead of one arbitrary winner.
        List<RandomSurfaceRules.BiomeSurface> both = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                RandomSurfaceRules.Substrate.of(
                        List.of("crimson_forest_vegetation", "warped_forest_vegetation")));
        assertEquals(RandomSurfaceRules.CRIMSON_NYLIUM_NAME, both.get(0).topName());
        assertEquals(RandomSurfaceRules.WARPED_NYLIUM_NAME, both.get(1).topName());
        assertEquals(Blocks.CRIMSON_NYLIUM.defaultBlockState(), both.get(0).top());
        assertEquals(Blocks.WARPED_NYLIUM.defaultBlockState(), both.get(1).top());
        assertEquals(RandomSurfaceRules.NETHER_FILLER_NAME, both.get(0).fillerName());
        assertEquals(RandomSurfaceRules.NETHER_FILLER_NAME, both.get(1).fillerName());

        // A vanilla-keyed biome in the middle of the table is skipped and must not skew the
        // crimson/warped alternation of the generated branches.
        List<ResourceKey<Biome>> mixed = List.of(fixture.generatedKeys().get(0),
                fixture.vanillaKey(), fixture.generatedKeys().get(1));
        List<RandomSurfaceRules.BiomeSurface> mixedSurfaces = RandomSurfaceRules.surfaces(
                mixed, List.of(4242, 7, 123456789), ground, false,
                RandomSurfaceRules.Substrate.of(
                        List.of("crimson_forest_vegetation", "warped_forest_vegetation")));
        assertEquals(2, mixedSurfaces.size(), "the vanilla biome keeps no generated surface");
        assertEquals(RandomSurfaceRules.CRIMSON_NYLIUM_NAME, mixedSurfaces.get(0).topName());
        assertEquals(RandomSurfaceRules.WARPED_NYLIUM_NAME, mixedSurfaces.get(1).topName());

        // The nether flag wins over the lush grass surface: a grass world with a crimson forest is
        // not the look the vanilla vegetation features or the huge fungi need.
        List<RandomSurfaceRules.BiomeSurface> lushNether = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, true,
                RandomSurfaceRules.Substrate.of(List.of("warped_forest_vegetation")));
        for (RandomSurfaceRules.BiomeSurface surface : lushNether) {
            assertEquals(Blocks.WARPED_NYLIUM.defaultBlockState(), surface.top());
            assertEquals(Blocks.NETHERRACK.defaultBlockState(), surface.filler());
        }
    }

    // ---------------------------------------------------------------------------------------
    // The rule tree
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("an unflagged dimension keeps the pre-M13.1 material rule, bit for bit")
    void unflaggedRuleIsIdenticalToThePreChangeTree() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        MaterialRule vanillaRule = MaterialRules.state(Blocks.GRASS_BLOCK.defaultBlockState());
        List<ResourceKey<Biome>> vanillaKeys = List.of(fixture.vanillaKey());
        List<RandomSurfaceRules.BiomeSurface> surfaces = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground);

        MaterialRule expected = preChangeRule(surfaces, vanillaKeys, fixture.registry(), ground,
                vanillaRule);
        MaterialRule actual = RandomSurfaceRules.build(surfaces, vanillaKeys, fixture.registry(),
                ground, vanillaRule).value();
        // Deep equality of the whole tree (records: sequence order, every condition, every state) …
        assertEquals(expected, actual,
                "an unflagged dimension must produce the pre-M13.1 rule");
        // … and the same rendering, i.e. no extra wrapper that equality would tolerate.
        assertEquals(expected.toString(), actual.toString());

        // The old 3-arg overload is the same delegation (no vanilla rule, no bands).
        assertEquals(preChangeRule(surfaces, List.of(), fixture.registry(), ground, null),
                RandomSurfaceRules.build(surfaces, fixture.registry(), ground).value());
    }

    @Test
    void fastInteriorRequiresTheSameFloorDepthAndProtectsEveryBottomLayer() {
        Fixture f = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        var keys = List.of(f.vanillaKey());
        var vanilla = MaterialRules.state(Blocks.SAND.defaultBlockState());
        for (int mask = 0; mask < 8; mask++) {
            boolean floor = (mask & 4) != 0;
            var band = new RandomSurfaceRules.Substrate((mask & 1) != 0, (mask & 2) != 0);
            var surfaces = RandomSurfaceRules.surfaces(f.generatedKeys(), f.oldIds(), ground, false, band);
            var full = RandomSurfaceRules.build(surfaces, keys, f.registry(), ground, vanilla, floor);
            var runtime = RandomSurfaceRules.forTerrain(surfaces, keys, f.registry(), ground, vanilla, floor);
            var root = assertInstanceOf(SequenceRule.class, runtime.value());
            assertEquals(2, root.sequence().size());
            assertEquals(full.value(), root.sequence().get(1));
            MaterialRule first = root.sequence().get(0);
            int start = (mask & 3) != 0 ? 48 : floor ? 5 : 0;
            if (start != 0) {
                var above = assertInstanceOf(ConditionRule.class, first);
                assertEquals(MaterialRules.yBlockCheck(VerticalAnchor.aboveBottom(start), 0), above.ifTrue());
                first = above.thenRun();
            }
            var deep = assertInstanceOf(ConditionRule.class, first);
            assertEquals(MaterialRules.not(MaterialRules.stoneDepthCheck(0, true, 8, CaveSurface.FLOOR)),
                    deep.ifTrue());
            assertEquals(MaterialRules.state(ground), deep.thenRun());
        }
    }

    @Test
    @DisplayName("a nether-forest flag changes the surface blocks but adds no rule")
    void netherForestKeepsTheRuleShape() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        List<RandomSurfaceRules.BiomeSurface> plain = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground);
        List<RandomSurfaceRules.BiomeSurface> forest = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                RandomSurfaceRules.Substrate.of(List.of("crimson_forest_vegetation")));

        MaterialRule plainRule = RandomSurfaceRules.build(plain, fixture.registry(), ground).value();
        MaterialRule forestRule = RandomSurfaceRules.build(forest, fixture.registry(), ground).value();

        // The nylium/netherrack layers are the branch's ordinary top/filler/underwater rules, so the
        // tree has exactly the pre-M14 shape: bedrock floor + one branch per biome + fallback.
        SequenceRule plainTop = assertInstanceOf(SequenceRule.class, plainRule);
        SequenceRule forestTop = assertInstanceOf(SequenceRule.class, forestRule);
        assertEquals(plainTop.sequence().size(), forestTop.sequence().size(),
                "the nether surface must not add a top-level rule");
        for (ResourceKey<Biome> key : fixture.generatedKeys()) {
            assertEquals(0, bandsOf(forestTop, key).sequence().size(),
                    "a nether surface adds no deep band");
        }
        // And the tree is exactly the frozen pre-change tree over the nether materials.
        assertEquals(preChangeRule(forest, List.of(), fixture.registry(), ground, null), forestRule,
                "the nether surface must keep the pre-M14 rule tree");
        assertTrue(forestRule.toString().contains("Block{minecraft:crimson_nylium}"),
                "the nether branch really paints crimson nylium");
        assertFalse(plainRule.toString().contains("minecraft:crimson_nylium"),
                "an unflagged dimension must not paint nylium");
    }

    @Test
    @DisplayName("a sulfur flag adds the sulfur band inside the generated biome branch")
    void sulfurBandSitsInsideTheGeneratedBiomeBranch() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        List<RandomSurfaceRules.BiomeSurface> surfaces = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                new RandomSurfaceRules.Substrate(true, false));

        SequenceRule top = assertInstanceOf(SequenceRule.class,
                RandomSurfaceRules.build(surfaces, fixture.registry(), ground).value());
        // bedrock floor + one branch per generated biome + fallback: the flag adds no top-level rule.
        assertEquals(1 + fixture.generatedKeys().size() + 1, top.sequence().size());

        SequenceRule bands = bandsOf(top, fixture.generatedKeys().get(0));
        assertEquals(1, bands.sequence().size(), "one sulfur band per generated biome");
        assertEquals(Blocks.SULFUR.defaultBlockState(), bandState(bands.sequence().get(0)));
        assertEquals(16, bandBottom(bands.sequence().get(0)));
        assertEquals(48, bandTop(bands.sequence().get(0)));

        // The surface rules still come first, so the top/filler layers always win inside their band.
        SequenceRule branch = assertInstanceOf(SequenceRule.class,
                branchOf(top, fixture.generatedKeys().get(0)).thenRun());
        assertInstanceOf(StoneDepthCondition.class,
                assertInstanceOf(ConditionRule.class, branch.sequence().get(0)).ifTrue());

        // The band really is the new part: the pre-change tree of the same surfaces has no sulfur.
        String reference = preChangeRule(surfaces, List.of(), fixture.registry(), ground, null)
                .toString();
        assertFalse(reference.contains("minecraft:sulfur"), "the pre-change tree has no sulfur rule");
        assertTrue(RandomSurfaceRules.build(surfaces, fixture.registry(), ground).value().toString()
                .contains("Block{minecraft:sulfur}"), "the flagged tree paints sulfur");

        // The fallback is still the unconditional last rule.
        assertEquals(ground, assertInstanceOf(BlockRule.class,
                top.sequence().get(top.sequence().size() - 1)).resultState());
    }

    @Test
    @DisplayName("a dripstone flag adds the stone band; both flags put sulfur first")
    void stoneBandAndTheCombinedOrder() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();

        List<RandomSurfaceRules.BiomeSurface> stone = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                new RandomSurfaceRules.Substrate(false, true));
        SequenceRule top = assertInstanceOf(SequenceRule.class,
                RandomSurfaceRules.build(stone, fixture.registry(), ground).value());
        SequenceRule stoneBands = bandsOf(top, fixture.generatedKeys().get(0));
        assertEquals(1, stoneBands.sequence().size());
        assertEquals(Blocks.STONE.defaultBlockState(), bandState(stoneBands.sequence().get(0)));
        assertEquals(8, bandBottom(stoneBands.sequence().get(0)));
        assertEquals(48, bandTop(stoneBands.sequence().get(0)));

        List<RandomSurfaceRules.BiomeSurface> both = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false,
                new RandomSurfaceRules.Substrate(true, true));
        SequenceRule bothTop = assertInstanceOf(SequenceRule.class,
                RandomSurfaceRules.build(both, fixture.registry(), ground).value());
        SequenceRule bothBands = bandsOf(bothTop, fixture.generatedKeys().get(0));
        assertEquals(2, bothBands.sequence().size(), "sulfur + stone, one rule each");
        assertEquals(Blocks.SULFUR.defaultBlockState(), bandState(bothBands.sequence().get(0)),
                "sulfur is checked first, so it wins the 16..48 overlap");
        assertEquals(Blocks.STONE.defaultBlockState(), bandState(bothBands.sequence().get(1)));
        assertEquals(16, bandBottom(bothBands.sequence().get(0)));
        assertEquals(8, bandBottom(bothBands.sequence().get(1)));
    }

    @Test
    @DisplayName("vanilla-keyed biomes keep the preset's rule, flags or not")
    void vanillaBiomesAreNeverBanded() {
        Fixture fixture = fixture();
        BlockState ground = Blocks.TERRACOTTA.defaultBlockState();
        MaterialRule vanillaRule = MaterialRules.state(Blocks.GRASS_BLOCK.defaultBlockState());
        List<ResourceKey<Biome>> vanillaKeys = List.of(fixture.vanillaKey());
        RandomSurfaceRules.Substrate both = new RandomSurfaceRules.Substrate(true, true);

        // A table with only vanilla biomes has no generated surface at all, so the flags cannot
        // change the rule: it is exactly the pre-M13.1 tree.
        List<RandomSurfaceRules.BiomeSurface> none = RandomSurfaceRules.surfaces(
                vanillaKeys, List.of(7), ground, false, both);
        assertTrue(none.isEmpty(), "a vanilla-keyed biome must not get a generated surface");
        assertEquals(preChangeRule(none, vanillaKeys, fixture.registry(), ground, vanillaRule),
                RandomSurfaceRules.build(none, vanillaKeys, fixture.registry(), ground, vanillaRule)
                        .value());

        // In a mixed dimension the vanilla branch stays the bare ifTrue(surface band, vanillaRule):
        // no band is ever appended to it, while the generated branch does get one.
        List<RandomSurfaceRules.BiomeSurface> generated = RandomSurfaceRules.surfaces(
                fixture.generatedKeys(), fixture.oldIds(), ground, false, both);
        List<ResourceKey<Biome>> allVanilla = List.of(fixture.vanillaKey());
        Holder<MaterialRule> mixed = RandomSurfaceRules.build(generated, allVanilla,
                fixture.registry(), ground, vanillaRule);
        SequenceRule top = assertInstanceOf(SequenceRule.class, mixed.value());
        assertEquals(1 + generated.size() + 1 + 1, top.sequence().size());
        MaterialRule vanillaBranch = branchOf(top, fixture.vanillaKey()).thenRun();
        assertEquals(MaterialRules.ifTrue(
                        MaterialRules.stoneDepthCheck(0, true, 8, CaveSurface.FLOOR), vanillaRule),
                vanillaBranch, "the vanilla branch must be untouched by the substrate flags");
        assertTrue(bandsOf(top, fixture.vanillaKey()).sequence().isEmpty(),
                "no band may be appended after the vanilla rule");
    }

    // ---------------------------------------------------------------------------------------
    // Tree walking helpers
    // ---------------------------------------------------------------------------------------

    /** The top-level biome branch of {@code key}: {@code ifTrue(isBiome(key), …)}. */
    private static ConditionRule branchOf(SequenceRule top, ResourceKey<Biome> key) {
        for (MaterialRule rule : top.sequence()) {
            if (rule instanceof ConditionRule branch && isBiome(branch.ifTrue(), key)) {
                return branch;
            }
        }
        throw new AssertionError("no material-rule branch for " + key.identifier());
    }
    /**
     * The band rules of {@code key}'s branch: {@code sequence(surfaceRule, sequence(bands))} with the
     * band sequence returned; empty for an unflagged branch.
     */
    private static SequenceRule bandsOf(SequenceRule top, ResourceKey<Biome> key) {
        MaterialRule thenRun = branchOf(top, key).thenRun();
        if (thenRun instanceof ConditionRule) {
            // Unflagged: the branch is directly the surface-band ifTrue.
            return new SequenceRule(List.of());
        }
        SequenceRule sequence = assertInstanceOf(SequenceRule.class, thenRun);
        assertEquals(2, sequence.sequence().size(),
                "a flagged branch is the surface rule followed by the bands");
        assertInstanceOf(ConditionRule.class, sequence.sequence().get(0),
                "the surface rules must come first");
        return assertInstanceOf(SequenceRule.class, sequence.sequence().get(1));
    }

    /** The state of {@code ifTrue(y >= bottom, ifTrue(not(y >= top), state))}. */
    private static BlockState bandState(MaterialRule rule) {
        ConditionRule outer = assertInstanceOf(ConditionRule.class, rule);
        assertInstanceOf(YCondition.class, outer.ifTrue(), "a band starts with a yBlockCheck");
        ConditionRule inner = assertInstanceOf(ConditionRule.class, outer.thenRun());
        assertInstanceOf(NotCondition.class, inner.ifTrue(), "a band ends with not(yBlockCheck)");
        return assertInstanceOf(BlockRule.class, inner.thenRun()).resultState();
    }

    /** {@code aboveBottom} offset of the lower bound of a band rule. */
    private static int bandBottom(MaterialRule rule) {
        YCondition condition = assertInstanceOf(YCondition.class,
                assertInstanceOf(ConditionRule.class, rule).ifTrue());
        assertEquals(0, condition.surfaceDepthMultiplier(),
                "a band lower bound must be a plain y check, not a surface-depth multiple");
        return aboveBottomOffset(condition.anchor());
    }

    /** {@code aboveBottom} offset of the upper bound of a band rule. */
    private static int bandTop(MaterialRule rule) {
        ConditionRule outer = assertInstanceOf(ConditionRule.class, rule);
        ConditionRule inner = assertInstanceOf(ConditionRule.class, outer.thenRun());
        NotCondition not = assertInstanceOf(NotCondition.class, inner.ifTrue());
        YCondition condition = assertInstanceOf(YCondition.class, not.target());
        assertEquals(0, condition.surfaceDepthMultiplier());
        return aboveBottomOffset(condition.anchor());
    }

    private static int aboveBottomOffset(VerticalAnchor anchor) {
        return assertInstanceOf(VerticalAnchor.AboveBottom.class, anchor).offset();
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

    // ---------------------------------------------------------------------------------------
    // The frozen pre-M13.1 rule
    // ---------------------------------------------------------------------------------------

    /**
     * The material rule {@link RandomSurfaceRules#build} produced before M13.1, transcribed here so
     * that "an unflagged dimension is byte-identical to today" is a real assertion: bedrock floor,
     * one surface branch per generated biome, the preset rule for vanilla biomes, the ground
     * fallback. Any accidental change to the production tree fails
     * {@link #unflaggedRuleIsIdenticalToThePreChangeTree()}.
     */
    private static MaterialRule preChangeRule(List<RandomSurfaceRules.BiomeSurface> surfaces,
                                              List<ResourceKey<Biome>> vanillaKeys,
                                              HolderGetter<Biome> biomes, BlockState fallback,
                                              @Nullable MaterialRule vanillaRule) {
        List<MaterialRule> rules = new ArrayList<>(surfaces.size() + 2);
        rules.add(MaterialRules.ifTrue(
                MaterialRules.verticalGradient("infinity_bedrock_floor",
                        VerticalAnchor.bottom(), VerticalAnchor.aboveBottom(5)),
                MaterialRules.state(Blocks.BEDROCK.defaultBlockState())));
        for (RandomSurfaceRules.BiomeSurface surface : surfaces) {
            if (biomes.get(surface.key()).isEmpty()) {
                continue;
            }
            rules.add(MaterialRules.ifTrue(
                    MaterialRules.isBiome(biomes, surface.key()),
                    MaterialRules.ifTrue(
                            MaterialRules.stoneDepthCheck(0, true, 8, CaveSurface.FLOOR),
                            MaterialRules.sequence(
                                    MaterialRules.ifTrue(
                                            MaterialRules.stoneDepthCheck(0, false,
                                                    CaveSurface.FLOOR),
                                            MaterialRules.state(surface.top())),
                                    MaterialRules.ifTrue(
                                            MaterialRules.waterBlockCheck(-1, 0),
                                            MaterialRules.state(surface.underwater())),
                                    MaterialRules.ifTrue(
                                            MaterialRules.stoneDepthCheck(0, true, 4,
                                                    CaveSurface.FLOOR),
                                            MaterialRules.state(surface.filler())),
                                    MaterialRules.state(surface.filler())))));
        }
        if (vanillaRule != null) {
            for (ResourceKey<Biome> key : vanillaKeys) {
                if (biomes.get(key).isEmpty()) {
                    continue;
                }
                rules.add(MaterialRules.ifTrue(
                        MaterialRules.isBiome(biomes, key),
                        MaterialRules.ifTrue(
                                MaterialRules.stoneDepthCheck(0, true, 8, CaveSurface.FLOOR),
                                vanillaRule)));
            }
        }
        rules.add(MaterialRules.state(fallback));
        return MaterialRules.sequence(rules);
    }

    // ---------------------------------------------------------------------------------------
    // Fixture
    // ---------------------------------------------------------------------------------------

    /** Two generated biomes plus one vanilla-keyed one, all bound in a local registry. */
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
                Identifier.fromNamespaceAndPath("minecraft", "test_substrate_plains"));
        assertFalse(RandomBiomeRegistry.isGeneratedKey(vanillaKey));
        RegistryBridge.register(registry, vanillaKey, RandomBiomeFactory.create(1));
        return new Fixture(registry, List.copyOf(keys), vanillaKey, oldIds);
    }
}
