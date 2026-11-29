package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The replacement pools of the vanilla-shaped ore pass.
 *
 * <p>Pins the user-visible contract: the default pool is the <b>dimension's own ground palette</b>
 * (the same list the terrain generator draws its ground block from), so a vein is made of the
 * dimension's rock materials, not the sixteen real ores; the pool also contains ore blocks, which is
 * exactly the user's "a diamond ore may be replaced by a random block that happens to be diamond
 * ore" example.
 *
 * <p>The derivation must be the same chain the terrain uses
 * ({@code DimensionSpec.from(id)} -> {@code GeneratorSpec.from(spec)} -> {@code groundPool()});
 * asserting equality with {@code OrePool.statesOf(GeneratorSpec.groundPool())} is what keeps the ore
 * pass and the terrain pass from drifting apart in a future change.
 */
class OrePoolTest {

    private static final List<Integer> IDS = List.of(0, 1, 42, -7, 12_345, 2_000_000);

    @BeforeAll
    static void bootstrap() {
        OreTestSupport.bootstrap();
    }

    @Test
    @DisplayName("the ground pool of a dimension is exactly that dimension's GeneratorSpec ground pool")
    void theGroundPoolIsTheDimensionTerrainPalette() {
        for (int id : IDS) {
            GeneratorSpec generator = GeneratorSpec.from(DimensionSpec.from(id));
            List<BlockState> expected = OrePool.statesOf(generator.groundPool());
            List<BlockState> actual = OrePool.forDimension(id, OrePool.Kind.GROUND);
            assertEquals(expected, actual, "ground pool mismatch for dimension " + id);
            assertEquals(GeneratorSpec.groundPool().size(), actual.size(),
                    "the ore pool must be the whole ground palette, not a filtered subset");
            assertTrue(!actual.isEmpty(), "a pool must never be empty");
        }
        // Same id -> same cached list instance (the hot path must not rebuild 252/408 state lookups).
        assertSame(OrePool.forDimension(42, OrePool.Kind.GROUND),
                OrePool.forDimension(42, OrePool.Kind.GROUND));
        assertNotSame(OrePool.forDimension(42, OrePool.Kind.GROUND),
                OrePool.forDimension(43, OrePool.Kind.GROUND),
                "different dimensions must not silently share a cache entry");
    }

    @Test
    @DisplayName("the safe pool is the safe palette (air at index 0, 436/1200 entries)")
    void theSafePoolIsTheSafePalette() {
        List<BlockState> safe = OrePool.forDimension(0, OrePool.Kind.SAFE);
        assertEquals(OrePool.statesOf(GeneratorSpec.safePool()), safe);
        assertEquals(GeneratorSpec.safePool().size(), safe.size());
        assertEquals(Blocks.AIR.defaultBlockState(), safe.get(0),
                "the 1.16/26.3 SAFE_BLOCKS lists both start with air, 20w14 semantics");
        assertTrue(safe.size() > 1, "the safe palette is hundreds of entries, was " + safe.size());
    }

    @Test
    @DisplayName("the ORE pool is the sixteen real ores and needs no dimension derivation")
    void theOrePoolIsTheLegacyRealOrePool() {
        List<BlockState> ore = OrePool.forDimension(42, OrePool.Kind.ORE);
        assertEquals(16, ore.size(), "the real-ore pool is the pre-change 16-entry OrePalette pool");
        assertEquals(OrePalette.POOL, ore);
        assertEquals(OrePalette.POOL, OrePool.forDimension(-7, OrePool.Kind.ORE),
                "the ORE pool is dimension independent");
        for (BlockState state : ore) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            assertTrue(id.getPath().endsWith("_ore"),
                    "every ORE pool entry must be an ore block, was " + id);
        }
    }

    @Test
    @DisplayName("the default ground pool contains ore blocks, so 'random block == the ore itself' works")
    void theGroundPoolContainsOres() {
        List<BlockState> ground = OrePool.forDimension(42, OrePool.Kind.GROUND);
        boolean diamond = ground.stream().anyMatch(state ->
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals("diamond_ore"));
        assertTrue(diamond,
                "the dimension's ground palette must contain diamond_ore: that is the user's own "
                        + "example of a diamond vein replaced by a random pool block");
        long oreEntries = ground.stream().filter(state ->
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("_ore")).count();
        assertTrue(oreEntries >= 9,
                "the 1.16 ground palette has nine ore entries, was " + oreEntries);
    }

    @Test
    @DisplayName("pool and scope names are parsed strictly, and the defaults are the documented ones")
    void thePoolNamesAreStrictAndTheirDefaultsAreDocumented() {
        for (OrePool.Kind kind : OrePool.Kind.values()) {
            assertEquals(kind, OrePool.Kind.of(kind.id()));
            assertEquals(kind, OrePool.Kind.of("  " + kind.id().toUpperCase() + " "));
            assertEquals(kind, OrePool.Kind.ofOrDefault("nonsense", kind));
        }
        assertEquals(OrePool.Kind.GROUND, OrePool.Kind.ofOrDefault("nonsense", OrePool.Kind.GROUND));
        assertThrows(IllegalArgumentException.class, () -> OrePool.Kind.of("bogus"));
        for (OrePool.Scope scope : OrePool.Scope.values()) {
            assertEquals(scope, OrePool.Scope.of(scope.id()));
        }
        assertEquals(OrePool.Scope.PER_BLOCK, OrePool.Scope.ofOrDefault("bogus",
                OrePool.Scope.PER_BLOCK));
        assertThrows(IllegalArgumentException.class, () -> OrePool.Scope.of("bogus"));
        assertEquals(OrePool.Kind.GROUND, OreTuning.DEFAULT_POOL);
        assertEquals(OrePool.Scope.PER_BLOCK, OreTuning.DEFAULT_SCOPE);
    }

    @Test
    @DisplayName("the dyed helper draws from the eight ColoredBlocks families in bounds")
    void theDyedHelperDrawsFromColouredFamilies() {
        net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(7L);
        java.util.Set<BlockState> seen = new java.util.HashSet<>();
        for (int i = 0; i < 500; i++) {
            BlockState state = OrePool.dyed(random);
            seen.add(state);
            boolean known = false;
            for (List<net.minecraft.world.level.block.Block> family
                    : net.jhjack.infinity.worldgen.shape.ColoredBlocks.GROUPS) {
                if (family.stream().anyMatch(block -> block == state.getBlock())) {
                    known = true;
                    break;
                }
            }
            assertTrue(known, "dyed block " + state + " is not in any ColoredBlocks family");
        }
        assertTrue(seen.size() > 60, "500 dyed draws must reach a healthy part of the 128 blocks, "
                + "reached only " + seen.size());
    }
}
