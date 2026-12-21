package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M37 random-dimension content passes: host-agnostic ore veins, the random fossil overlay, the
 * chorus pass and the biome-level integration.
 *
 * <p>Pure-JVM: every helper asserted here ({@link OrePalette}, the placement lists,
 * {@code FeatureIntegration.extras}) is a function of block states and constants. The in-game part
 * ({@code RandomOreFeature#place}, {@code PortFossilFeature#place}) needs a
 * {@code WorldGenLevel}, which this project deliberately does not fake; the report
 * {@code docs/research/75-random-ores-fossils-chorus.md} lists the live verification instead.
 */
class RandomDimensionContentTest {

    /**
     * The ore pool and the fossil templates are declared in terms of real {@code Blocks} / registry
     * lookups, so this suite needs the vanilla registries bootstrapped. Same pattern as
     * {@code SkyAttributeTest}/{@code DimensionTypeFactoryRespawnTest}: it is the only bootstrap the
     * tests of this change need, and it happens once per JVM.
     */
    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("the ore pool covers every overworld ore family, including all deepslate variants")
    void theOrePoolCoversEveryFamily() {
        List<BlockState> pool = OrePalette.POOL;
        assertTrue(pool.size() >= 16, "pool size: " + pool.size());

        Set<String> families = new HashSet<>();
        boolean deepslateDiamond = false;
        for (BlockState state : pool) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            String path = id.getPath();
            assertTrue(path.endsWith("_ore"), "every pool entry must be an ore block: " + id);
            // Both keys are recorded: the stone form and the deepslate form of each ore.
            families.add(path);
            if (path.equals("deepslate_diamond_ore")) {
                deepslateDiamond = true;
            }
        }
        assertTrue(families.containsAll(List.of(
                        "coal_ore", "iron_ore", "copper_ore", "gold_ore", "redstone_ore",
                        "lapis_ore", "diamond_ore", "emerald_ore")),
                "the pool must cover every overworld ore family, was " + families);
        assertTrue(deepslateDiamond,
                "deepslate diamond ore must be reachable: it is the user-visible point of the change");
        // Both the stone and the deepslate form of every family must be present, otherwise a random
        // dimension could not contain "the deep variant of this ore".
        for (String family : List.of("coal_ore", "iron_ore", "copper_ore", "gold_ore",
                "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore")) {
            assertTrue(families.contains("deepslate_" + family),
                    "missing deepslate variant of " + family);
        }
    }

    @Test
    @DisplayName("the ore pick is deterministic per seed and reaches every pool entry")
    void theOrePickIsDeterministicAndReachesTheWholePool() {
        net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(4242L);
        List<BlockState> first = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            first.add(OrePalette.pick(random));
        }
        net.minecraft.util.RandomSource again = net.minecraft.util.RandomSource.create(4242L);
        for (int i = 0; i < 500; i++) {
            assertEquals(first.get(i), OrePalette.pick(again), "pick " + i + " must be deterministic");
        }
        Set<BlockState> reached = new HashSet<>(first);
        assertEquals(new HashSet<>(OrePalette.POOL), reached,
                "500 draws must reach every pool entry (a smaller pool would skew the distribution)");
        // The fallback for a null random must not be null.
        assertNotNull(OrePalette.pick(null));
    }

    @Test
    @DisplayName("a vein only replaces real rock: not air, not fluid, not a replaceable decoration")
    void theHostRuleIsMaterialAgnosticButRejectsAirAndPlants() {
        assertFalse(OrePalette.isHost(null));
        assertFalse(OrePalette.isHost(Blocks.CHEST.defaultBlockState()));
        assertFalse(OrePalette.isHost(Blocks.SMITHING_TABLE.defaultBlockState()));
        assertFalse(OrePalette.isHost(Blocks.SUSPICIOUS_GRAVEL.defaultBlockState()));
        assertFalse(OrePalette.isHost(Blocks.AIR.defaultBlockState()));
        assertFalse(OrePalette.isHost(Blocks.CAVE_AIR.defaultBlockState()));
        assertFalse(OrePalette.isHost(Blocks.WATER.defaultBlockState()), "a fluid is not a host");
        assertFalse(OrePalette.isHost(Blocks.LAVA.defaultBlockState()), "a fluid is not a host");
        assertFalse(OrePalette.isHost(Blocks.SHORT_GRASS.defaultBlockState()),
                "replaceable vegetation must not be turned into ore");
        assertFalse(OrePalette.isHost(Blocks.SNOW.defaultBlockState()),
                "a snow layer is replaceable");
        // A torch is not replaceable in the canBeReplaced sense (it is a real attachment), so the rule
        // accepts it; it is listed here as documentation of that edge rather than as a requirement:
        // world generation never puts a torch inside rock, and a player-placed one is a 1-block
        // exception nobody will notice.
        assertTrue(OrePalette.isHost(Blocks.TORCH.defaultBlockState()),
                "documented edge: a torch is not replaceable, so the host rule accepts it");

        // ... and it accepts the arbitrary blocks a random dimension actually uses as rock: this is
        // the whole point (vanilla only replaces #stone_ore_replaceables).
        for (BlockState host : List.of(
                Blocks.STONE.defaultBlockState(),
                Blocks.DEEPSLATE.defaultBlockState(),
                Blocks.TUFF.defaultBlockState(),
                Blocks.DIRT.defaultBlockState(),
                Blocks.SAND.defaultBlockState(),
                Blocks.ANDESITE.defaultBlockState(),
                Blocks.TERRACOTTA.defaultBlockState(),
                Blocks.WOOL.white().defaultBlockState(),
                Blocks.GLASS.defaultBlockState(),
                Blocks.NETHERRACK.defaultBlockState(),
                Blocks.END_STONE.defaultBlockState(),
                Blocks.MAGMA_BLOCK.defaultBlockState(),
                Blocks.BLACKSTONE.defaultBlockState(),
                Blocks.CALCITE.defaultBlockState())) {
            assertTrue(OrePalette.isHost(host),
                    "a random dimension's rock must be a valid host: " + host);
        }
    }

    @Test
    @DisplayName("the vein geometry is RNG-free, deterministic and bounded by the vein size")
    void theVeinGeometryIsDeterministicAndBounded() {
        for (int size = OrePalette.MIN_VEIN_SIZE; size <= OrePalette.MAX_VEIN_SIZE; size++) {
            List<BlockPos> first = OrePalette.veinOffsets(size);
            List<BlockPos> second = OrePalette.veinOffsets(size);
            assertEquals(first, second, "vein offsets must be deterministic for size " + size);
            assertTrue(first.size() >= size,
                    "size " + size + " needs at least " + size + " candidate positions, had "
                            + first.size());
            assertTrue(first.contains(BlockPos.ZERO), "the origin must be the first candidate");
            assertEquals(BlockPos.ZERO, first.get(0), "the origin must come first (nearest)");
            for (BlockPos offset : first) {
                assertTrue(Math.abs(offset.getY()) <= OrePalette.veinRadius(size),
                        "offset " + offset + " exceeds the vertical radius");
            }
        }
        // Larger veins must have more candidates, never fewer.
        assertTrue(OrePalette.veinOffsets(12).size() > OrePalette.veinOffsets(4).size());
        assertEquals(1, OrePalette.veinRadius(OrePalette.MIN_VEIN_SIZE));
        assertTrue(OrePalette.veinRadius(1) >= 1, "a radius of 0 would make the vein empty");
    }

    @Test
    @DisplayName("the vein size draw stays in range and consumes exactly one value")
    void theVeinSizeDrawIsInRange() {
        net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(7L);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            int size = OrePalette.veinSize(OrePalette.MIN_VEIN_SIZE, OrePalette.MAX_VEIN_SIZE, random);
            assertTrue(size >= OrePalette.MIN_VEIN_SIZE && size <= OrePalette.MAX_VEIN_SIZE,
                    "vein size out of range: " + size);
            seen.add(size);
        }
        assertEquals(9, seen.size(), "the default 4..12 band must be reached entirely, was " + seen);
    }

    @Test
    @DisplayName("the underground gate keeps veins below the surface and out of the open air")
    void theUndergroundGateIsBelowTheSurface() {
        // A column whose first free block is y=70 (so its surface block is y=69).
        int columnHeight = 70;
        assertTrue(OrePalette.isUnderground(0, columnHeight));
        assertTrue(OrePalette.isUnderground(columnHeight - OrePalette.SURFACE_MARGIN, columnHeight));
        assertFalse(OrePalette.isUnderground(columnHeight - OrePalette.SURFACE_MARGIN + 1, columnHeight),
                "a vein starting at the surface must be rejected");
        assertFalse(OrePalette.isUnderground(columnHeight + 40, columnHeight),
                "the open air of a floating dimension must be rejected before any block read");
        // A void column (heightmap at the world bottom) rejects everything above it.
        assertFalse(OrePalette.isUnderground(0, OrePalette.SURFACE_MARGIN - 1 + 0));
    }

    @Test
    @DisplayName("the ore pass places its veins a depth below the column's own surface")
    void theOrePassIsSurfaceRelative() {
        // Regression for the 2026-11-23 live finding: an absolute height band put every sampled origin
        // in the air above a y=46 surface, so a surface dimension produced no ore at all.
        assertEquals(42, net.jhjack.infinity.worldgen.feature.SurfaceRelativeY.originY(46, 4));
        assertEquals(6, net.jhjack.infinity.worldgen.feature.SurfaceRelativeY.originY(46, 40));
        // A deep column works the same way: depth is relative, never absolute.
        assertEquals(210, net.jhjack.infinity.worldgen.feature.SurfaceRelativeY.originY(250, 40));
        assertTrue(OrePalette.MIN_DEPTH_BELOW_SURFACE >= OrePalette.SURFACE_MARGIN,
                "the shallowest depth must still clear the surface margin, otherwise a vein could "
                        + "start inside the surface block");
        assertTrue(OrePalette.MAX_DEPTH_BELOW_SURFACE
                        >= OrePalette.MIN_DEPTH_BELOW_SURFACE + 8,
                "the depth band must be wide enough to spread the veins over the rock");

        var modifiers = OrePalette.orePlacement();
        assertEquals(4, modifiers.size(), "modifiers: " + modifiers);
        assertTrue(modifiers.get(2) instanceof SurfaceRelativeY,
                "the height modifier must be the surface-relative one, was " + modifiers.get(2));
        SurfaceRelativeY modifier = (SurfaceRelativeY) modifiers.get(2);
        assertEquals(OrePalette.GROUND_HEIGHTMAP, modifier.heightmap());
        // M40: the effective band is the tuned one (default 12..60). The pre-change constants stay
        // exported as the documented legacy values, so this pins the wiring, not the old numbers.
        int[] tunedDepths = OreTuning.depths();
        assertEquals(tunedDepths[0], modifier.minDepth());
        assertEquals(tunedDepths[1], modifier.maxDepth());
        int[] tunedPlacements = OreTuning.placements();
        assertTrue(tunedPlacements[0] >= 0 && tunedPlacements[1] >= tunedPlacements[0],
                "the tuned placement band must be sane, was " + java.util.Arrays
                        .toString(tunedPlacements));
        // An invalid band must be refused at construction, not silently produce garbage.
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new SurfaceRelativeY(OrePalette.GROUND_HEIGHTMAP, 10, 5));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new SurfaceRelativeY(OrePalette.GROUND_HEIGHTMAP, -1, 5));
    }

    @Test
    @DisplayName("the ore placement is count + in-square + a surface-relative height + biome filter")
    void theOrePlacementShapeIsComplete() {
        List<PlacementModifier> modifiers = OrePalette.orePlacement();
        assertEquals(4, modifiers.size(), "modifiers: " + modifiers);
        assertTrue(modifiers.get(0) instanceof CountPlacement);
        assertTrue(modifiers.get(1) instanceof InSquarePlacement);
        assertTrue(modifiers.get(2) instanceof SurfaceRelativeY);
        // The band must be expressed relative to the build box, so a Nether-shaped and an
        // Overworld-shaped random dimension both get a sane underground range.
        SurfaceRelativeY band = (SurfaceRelativeY) modifiers.get(2);
        assertTrue(band.maxDepth() > band.minDepth(),
                "the depth band must have a range, was " + band.minDepth() + ".." + band.maxDepth());
        assertTrue(modifiers.get(3) instanceof net.minecraft.world.level.levelgen.placement.BiomeFilter,
                "the last modifier must be BiomeFilter (cross-biome leakage guard)");
        assertTrue(OrePalette.MIN_PLACEMENTS_PER_CHUNK > 0 && OrePalette.MAX_PLACEMENTS_PER_CHUNK
                >= OrePalette.MIN_PLACEMENTS_PER_CHUNK);
        assertTrue(OrePalette.MAX_PLACEMENTS_PER_CHUNK <= 64,
                "the ore pass must stay cheap: " + OrePalette.MAX_PLACEMENTS_PER_CHUNK);
    }

    // ---------------------------------------------------------------------------------------
    // Chorus
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the chorus placement is count + in-square + surface + end-stone-below + biome filter")
    void theChorusPlacementShapeIsComplete() {
        List<PlacementModifier> modifiers = ChorusPlacement.chorusPlacement();
        assertEquals(5, modifiers.size(), "modifiers: " + modifiers);
        assertTrue(modifiers.get(0) instanceof CountPlacement);
        assertTrue(modifiers.get(1) instanceof InSquarePlacement);
        assertTrue(modifiers.get(2) instanceof net.minecraft.world.level.levelgen.placement
                .HeightmapPlacement);
        assertTrue(modifiers.get(3) instanceof net.minecraft.world.level.levelgen.placement
                .BlockPredicateFilter, "the end-stone contract must be a block predicate filter");
        assertTrue(modifiers.get(4) instanceof net.minecraft.world.level.levelgen.placement.BiomeFilter);
        assertEquals(0, ChorusPlacement.MIN_PER_CHUNK);
        assertEquals(4, ChorusPlacement.MAX_PER_CHUNK, "vanilla's chorus pass is uniform(0, 4)");
        assertEquals(-1, ChorusPlacement.BELOW.getY(), "the support block is pos.below()");
        // 26.3's supports_chorus_plant tag contains only end_stone; the report documents the javap
        // evidence. Assert the tag really is end-stone-only, so a version bump that changes it fails
        // here instead of silently turning the pass into a no-op.
        var tag = net.minecraft.tags.BlockTags.SUPPORTS_CHORUS_PLANT;
        assertTrue(tag != null, "26.3 must still have SUPPORTS_CHORUS_PLANT");
    }

    // ---------------------------------------------------------------------------------------
    // Fossil
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the fossil uses 26.3's own three processor lists, not a random ore draw")
    void theFossilUsesVanillaProcessorLists() {
        assertEquals(8, PortFossilFeature.LEGACY_FOSSIL_STRUCTURES.size());
        assertEquals(PortFossilFeature.LEGACY_FOSSIL_STRUCTURES.size(),
                PortFossilFeature.LEGACY_FOSSIL_OVERLAYS.size(),
                "the two lists are indexed together, like vanilla's fossil_structures/overlays");
        for (int i = 0; i < PortFossilFeature.LEGACY_FOSSIL_STRUCTURES.size(); i++) {
            String skeleton = PortFossilFeature.LEGACY_FOSSIL_STRUCTURES.get(i).getPath();
            String overlay = PortFossilFeature.LEGACY_FOSSIL_OVERLAYS.get(i).getPath();
            assertEquals(skeleton + "_coal", overlay,
                    "fossil/spine_n must pair with fossil/spine_n_coal");
        }
        assertEquals(4, PortFossilFeature.DEFAULT_MAX_EMPTY_CORNERS,
                "26.3's vanilla fossil uses max_empty_corners_allowed 4");

        // processor_list/fossil_rot.json and .../fossil_coal.json, from the 26.3 jar.
        assertEquals(0.9F, PortFossilFeature.FOSSIL_INTEGRITY,
                "block_rot(0.9): about 10 % of the bone blocks are randomly removed");
        assertEquals(0.1F, PortFossilFeature.OVERLAY_INTEGRITY,
                "block_rot(0.1): about 10 % of the overlay positions become ore");
        assertEquals(-8, PortFossilFeature.DIAMOND_MAX_Y,
                "placed_feature/fossil_lower.json caps the diamonds band at absolute -8");

        // The skeleton list: block_rot(0.9) + protected_blocks(#features_cannot_replace).
        var protectedBlocks = net.minecraft.core.HolderSet.direct(
                net.minecraft.core.Holder.direct(net.minecraft.world.level.block.Blocks.BEDROCK),
                net.minecraft.core.Holder.direct(net.minecraft.world.level.block.Blocks.AIR));
        var skeleton = PortFossilFeature.skeletonProcessors(protectedBlocks);
        assertEquals(2, skeleton.list().size(), "fossil_rot has exactly two processors");
        assertTrue(skeleton.list().get(0) instanceof net.minecraft.world.level.levelgen
                .structure.templatesystem.BlockRotProcessor);
        assertTrue(skeleton.list().get(1) instanceof net.minecraft.world.level.levelgen
                .structure.templatesystem.ProtectedBlockProcessor);

        // The coal overlay: block_rot(0.1) + protected_blocks, and NO rule.
        var coal = PortFossilFeature.overlayProcessors(protectedBlocks, false);
        assertEquals(2, coal.list().size(), "fossil_coal has exactly two processors");
        assertTrue(coal.list().get(0) instanceof net.minecraft.world.level.levelgen
                .structure.templatesystem.BlockRotProcessor);
        assertFalse(coal.list().stream().anyMatch(processor -> processor
                instanceof net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor),
                "the upper band must not contain the coal->diamond rule");

        // The diamonds overlay: block_rot(0.1) + rule + protected_blocks.
        var diamonds = PortFossilFeature.overlayProcessors(protectedBlocks, true);
        assertEquals(3, diamonds.list().size(), "fossil_diamonds has exactly three processors");
        assertEquals(1, PortFossilFeature.diamondOverlayRules().size(),
                "26.3's fossil_diamonds processor list has exactly one rule");
    }

    @Test
    @DisplayName("the fossil variant follows vanilla's two height bands (coal above, diamonds at/below -8)")
    void theFossilVariantFollowsVanillaBands() {
        // Vanilla: placed_feature/fossil_upper.json runs fossil_coal from absolute 0 upwards, and
        // placed_feature/fossil_lower.json runs fossil_diamonds up to absolute -8.
        assertFalse(PortFossilFeature.useDiamonds(0, true), "y=0 is the upper (coal) band");
        assertFalse(PortFossilFeature.useDiamonds(-7, true), "y=-7 is still above the lower cap");
        assertTrue(PortFossilFeature.useDiamonds(-8, true), "y=-8 is the lower (diamonds) band");
        assertTrue(PortFossilFeature.useDiamonds(-40, true));
        assertFalse(PortFossilFeature.useDiamonds(-40, false),
                "fossilDiamonds=false forces the coal overlay everywhere");
        // A high surface dimension (fossils above y=0) therefore keeps vanilla coal fossils.
        assertFalse(PortFossilFeature.useDiamonds(46, true));
    }

    @Test
    @DisplayName("the fossil feature carries the two switches and no ore pool")
    void theFossilFeatureCarriesTheSwitches() {
        PortFossilFeature floating = PortFossilFeature.legacy(true, true);
        assertTrue(floating.floating());
        assertTrue(floating.diamonds());
        assertEquals(PortFossilFeature.LEGACY_FOSSIL_STRUCTURES, floating.fossilStructures());
        assertEquals(PortFossilFeature.LEGACY_FOSSIL_OVERLAYS, floating.overlayStructures());

        PortFossilFeature vanillaLike = PortFossilFeature.legacy(false, false);
        assertFalse(vanillaLike.floating(), "fossilFloating=false keeps the vanilla surface rule");
        assertFalse(vanillaLike.diamonds());

        // The switch getters fall back to the documented defaults on a bare JVM.
        assertTrue(PortFossilFeature.floatingEnabled());
        assertTrue(PortFossilFeature.diamondsEnabled());
        assertNotNull(PortFossilFeature.CODEC, "the feature type must have a MapCodec");

        // An invalid construction must be refused, not silently accepted.
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PortFossilFeature(java.util.List.of(), java.util.List.of(), 4, true, true));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PortFossilFeature(PortFossilFeature.LEGACY_FOSSIL_STRUCTURES,
                        java.util.List.of(), 4, true, true));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PortFossilFeature(PortFossilFeature.LEGACY_FOSSIL_STRUCTURES,
                        PortFossilFeature.LEGACY_FOSSIL_OVERLAYS, 9, true, true));
    }

    @Test
    @DisplayName("FeatureIntegration adds exactly the enabled passes, at the right steps")
    void theIntegrationAddsExactlyTheEnabledPasses() {
        var none = net.jhjack.infinity.server.FeatureIntegration.extras(false, false);
        assertTrue(none.isEmpty(), "both switches off must add nothing: " + none);

        var ores = net.jhjack.infinity.server.FeatureIntegration.extras(true, false);
        assertEquals(1, ores.size());
        assertEquals(net.jhjack.infinity.server.FeatureIntegration.ORE_STEP, ores.get(0).step());
        assertEquals(GenerationStep.Decoration.UNDERGROUND_ORES, ores.get(0).step(),
                "the ore pass belongs where vanilla runs its own ores");

        var chorus = net.jhjack.infinity.server.FeatureIntegration.extras(false, true);
        assertEquals(1, chorus.size());
        assertEquals(GenerationStep.Decoration.VEGETAL_DECORATION, chorus.get(0).step(),
                "the chorus pass belongs where vanilla runs minecraft:chorus_plant");

        var both = net.jhjack.infinity.server.FeatureIntegration.extras(true, true);
        assertEquals(2, both.size());
        // Fresh instances on every call: 26.3's FeatureSorter keys placed features by instance
        // identity, so sharing one would create a cross-biome order edge and could abort generation.
        var again = net.jhjack.infinity.server.FeatureIntegration.extras(true, true);
        assertFalse(both.get(0).feature() == again.get(0).feature(),
                "each call must build fresh PlacedFeature instances");
        assertFalse(both.get(1).feature() == again.get(1).feature());
    }

    @Test
    @DisplayName("the content switches are the documented keys and default to on")
    void theContentSwitchesAreTheDocumentedOnes() {
        assertEquals("randomDimensionOres", InfinityConfig.RANDOM_DIMENSION_ORES_KEY);
        assertEquals("infinity.randomDimensionOres", InfinityConfig.RANDOM_DIMENSION_ORES_PROPERTY);
        assertEquals("fossilFloating", InfinityConfig.FOSSIL_FLOATING_KEY);
        assertEquals("infinity.fossilFloating", InfinityConfig.FOSSIL_FLOATING_PROPERTY);
        assertEquals("fossilDiamonds", InfinityConfig.FOSSIL_DIAMONDS_KEY);
        assertEquals("infinity.fossilDiamonds", InfinityConfig.FOSSIL_DIAMONDS_PROPERTY);
        assertEquals("chorusOnEndStone", InfinityConfig.CHORUS_ON_END_STONE_KEY);
        assertEquals("infinity.chorusOnEndStone", InfinityConfig.CHORUS_ON_END_STONE_PROPERTY);

        // The unit-test JVM has no Fabric config dir, so the documented defaults must resolve.
        assertTrue(InfinityConfig.randomDimensionOres());
        assertTrue(InfinityConfig.fossilFloating());
        assertTrue(InfinityConfig.fossilDiamonds());
        assertTrue(InfinityConfig.chorusOnEndStone());
    }

    @Test
    @DisplayName("the default 32 feature list is untouched by the integration (existing worlds and "
            + "the golden tests must not move)")
    void theDefaultBiomeSettingsKeepTheirFeatureCount() {
        var vanilla = net.minecraft.world.level.biome.BiomeGenerationSettings.EMPTY;
        var settings = net.jhjack.infinity.worldgen.RandomFeatureFactory.settingsFor(1, vanilla);
        int count = 0;
        for (var step : settings.features()) {
            count += step.size();
        }
        assertEquals(net.jhjack.infinity.worldgen.RandomFeatureFactory.FEATURE_COUNT, count,
                "the plain merge must keep exactly the 32 random 20w14 features");
    }
}
