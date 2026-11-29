package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.GeneratorSpec.PaletteMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the two 26.3 block palettes and the {@code infinity.palette} / {@code infinity.palette.safe}
 * selectors.
 *
 * <p>Pure JVM, like every other {@code core} test: the pools are classpath resources and the selectors
 * are system properties, so no Minecraft registry and no Fabric loader is needed.
 *
 * <p><b>M65:</b> a fresh install (and a config that does not mention the keys) now resolves both
 * selectors to {@code all}, i.e. the full 26.3 pools - {@link InfinityConfig#DEFAULT_PALETTE}. The
 * loader default is asserted through that constant; the pool <i>contents</i> are always asserted with
 * an explicit selector, because {@code GeneratorSpec} itself keeps {@code 116} as its registry-free
 * fallback for a plain JVM without the loader bridge. {@code 116} stays fully supported: every
 * existing golden vector (and every pre-M65 world) was produced with the two 1.16 pools, which are
 * pinned entry by entry below - the RNG draws an <i>index</i>, so any reordering or resizing would
 * silently change the ground block of an already-generated dimension.
 *
 * <p>The selector tests write {@code infinity.palette*} system properties; {@link #clearSelectors()}
 * removes them after every test so the golden-vector tests in the same JVM always see their own
 * explicit value. {@code GeneratorSpec} caches one list per {@link PaletteMode}, so switching the
 * property back and forth is cheap and never reloads a resource.
 */
class BlockPaletteTest {

    private static final String PALETTE = GeneratorSpec.PALETTE_PROPERTY;
    private static final String SAFE = GeneratorSpec.SAFE_PALETTE_PROPERTY;

    /** The 1.16 {@code GROUND_BLOCKS} first/last entries ({@code 10-block-pools-116.jsonl}). */
    private static final String GROUND_116_FIRST = "end_stone";
    private static final String GROUND_116_LAST = "wet_sponge";

    @AfterEach
    void clearSelectors() {
        System.clearProperty(PALETTE);
        System.clearProperty(SAFE);
    }

    // ---------------------------------------------------------------------------------------
    // Default: the loader selects the full 26.3 pools (M65)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("loader default palette is 'all' (both selectors), 116 stays a documented choice")
    void loaderDefaultIsTheFull263Palette() {
        assertEquals(GeneratorSpec.PALETTE_ALL, InfinityConfig.DEFAULT_PALETTE,
                "M65: a fresh config must default to the full 26.3 palette");
        assertEquals(PaletteMode.ALL, PaletteMode.of(InfinityConfig.DEFAULT_PALETTE));
        // The bit-faithful value must remain selectable and documented.
        assertEquals("116", GeneratorSpec.PALETTE_116);
        assertEquals(PaletteMode.V116, PaletteMode.of(GeneratorSpec.PALETTE_116));
        assertEquals(408, GeneratorSpec.GROUND_POOL_263_SIZE);
        assertEquals(1200, GeneratorSpec.SAFE_POOL_263_SIZE);
    }

    @Test
    @DisplayName("palette=all: groundPool is the 408-entry 26.3 full-collision list")
    void defaultGroundPoolIsTheFull263List() {
        System.setProperty(PALETTE, InfiniteConfigDefault());
        assertEquals(PaletteMode.ALL, GeneratorSpec.paletteMode(), "the loader default is 'all'");
        List<String> pool = GeneratorSpec.groundPool();
        assertEquals(GeneratorSpec.GROUND_POOL_263_SIZE, pool.size(), "26.3 ground pool size");
        assertEquals("stone", pool.get(0), "registry order starts with stone");
        assertEquals("pale_moss_block", pool.get(pool.size() - 1),
                "registry order ends with the newest full-cube block");
        assertEquals("/data/infinity/generator/block_pool_263_ground.json",
                PaletteMode.ALL.groundResource());
    }

    @Test
    @DisplayName("palette=all: safePool is the 1200-entry 26.3 list, air first")
    void defaultSafePoolIsTheFull263List() {
        System.setProperty(SAFE, InfiniteConfigDefault());
        assertEquals(PaletteMode.ALL, GeneratorSpec.safePaletteMode());
        List<String> pool = GeneratorSpec.safePool();
        assertEquals(GeneratorSpec.SAFE_POOL_263_SIZE, pool.size(), "26.3 safe pool size");
        assertEquals("air", pool.get(0), "air must stay index 0 (BlockStateProvider draws it)");
        assertEquals(1, pool.stream().filter("air"::equals).count(), "air appears exactly once");
        assertEquals("/data/infinity/generator/block_pool_263_safe.json",
                PaletteMode.ALL.safeResource());
    }

    /** The loader default as a selector value ({@code InfinityConfig.DEFAULT_PALETTE}, "all"). */
    private static String InfiniteConfigDefault() {
        return InfinityConfig.DEFAULT_PALETTE;
    }

    // ---------------------------------------------------------------------------------------
    // palette=116: the bit-faithful 1.16 pools (compatibility, unchanged)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("palette=116: groundPool is the 252-entry 1.16 GROUND_BLOCKS list, in order")
    void palette116GroundPoolIsUnchanged() {
        System.setProperty(PALETTE, GeneratorSpec.PALETTE_116);
        assertEquals(PaletteMode.V116, GeneratorSpec.paletteMode(),
                "the explicit 116 selector must win over the loader default");
        List<String> pool = GeneratorSpec.groundPool();
        assertEquals(GeneratorSpec.GROUND_POOL_116_SIZE, pool.size(), "1.16 ground pool size");
        assertEquals(252, pool.size(), "the historical 1.16 GROUND_BLOCKS size");
        assertEquals(GROUND_116_FIRST, pool.get(0), "1.16 ground pool first entry");
        assertEquals(GROUND_116_LAST, pool.get(pool.size() - 1), "1.16 ground pool last entry");
        assertEquals("/data/infinity/generator/block_pool_116.json",
                PaletteMode.V116.groundResource());
    }

    @Test
    @DisplayName("palette=116: safePool is the 436-entry 1.16 SAFE_BLOCKS list, air first")
    void palette116SafePoolIsUnchanged() {
        System.setProperty(SAFE, GeneratorSpec.PALETTE_116);
        assertEquals(PaletteMode.V116, GeneratorSpec.safePaletteMode());
        List<String> pool = GeneratorSpec.safePool();
        assertEquals(GeneratorSpec.SAFE_POOL_116_SIZE, pool.size(), "1.16 safe pool size");
        assertEquals(436, pool.size(), "the historical 1.16 SAFE_BLOCKS size");
        assertEquals("air", pool.get(0), "1.16 SAFE_BLOCKS starts with air");
        assertEquals("/data/infinity/generator/block_pool_safe_116.json",
                PaletteMode.V116.safeResource());
    }

    @Test
    @DisplayName("palette=116: derive() still draws from the 1.16 pool")
    void palette116DeriveDrawsFrom116Pool() {
        System.setProperty(PALETTE, GeneratorSpec.PALETTE_116);
        System.setProperty(SAFE, GeneratorSpec.PALETTE_116);
        List<String> ground = GeneratorSpec.groundPool();
        List<String> safe = GeneratorSpec.safePool();
        for (int seed = 0; seed < 200; seed++) {
            GeneratorSpec spec = GeneratorSpec.derive(seed, DimensionSpec.GENERATOR_SURFACE);
            assertTrue(ground.contains(spec.groundBlock()),
                    "seed " + seed + " ground " + spec.groundBlock() + " is not in the 1.16 pool");
            if (!spec.liquidIsFluid()) {
                assertTrue(ground.contains(spec.liquidBlock()),
                        "seed " + seed + " solid liquid " + spec.liquidBlock());
            }
            assertTrue(safe.contains("air"));
        }
        // Spot-check a documented vector: id 0 -> light_blue_terracotta / lava.
        assertEquals("light_blue_terracotta", GeneratorSpec.from(DimensionSpec.from(0)).groundBlock());
    }

    // ---------------------------------------------------------------------------------------
    // palette=all: the generated 26.3 pools
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("palette=all: ground pool loads, 408 full-collision entries, first stone")
    void allGroundPoolLoads() throws Exception {
        System.setProperty(PALETTE, "all");
        assertEquals(PaletteMode.ALL, GeneratorSpec.paletteMode());
        List<String> pool = GeneratorSpec.groundPool();
        assertEquals(GeneratorSpec.GROUND_POOL_263_SIZE, pool.size(), "26.3 ground pool size");
        assertEquals(408, pool.size(), "the generated 26.3 ground pool size");
        assertEquals("stone", pool.get(0), "registry order starts with stone");
        assertEquals("pale_moss_block", pool.get(pool.size() - 1),
                "registry order ends with the newest full-cube block");
        assertEquals("/data/infinity/generator/block_pool_263_ground.json",
                PaletteMode.ALL.groundResource());
        assertWellFormed(pool, "26.3 ground");
    }

    @Test
    @DisplayName("palette=all: ground pool keeps full cubes (glass/leaves/barrier) and drops partials")
    void allGroundPoolFilterPolicy() {
        System.setProperty(PALETTE, "all");
        List<String> pool = GeneratorSpec.groundPool();
        // Full-cube collision blocks only. glass/leaves/barrier are non-occluding or invisible but
        // they are still solid cubes, so they stay - exactly like the 1.16 GROUND_BLOCKS list.
        for (String kept : List.of("glass", "jungle_leaves", "barrier", "oak_planks", "snow_block",
                "polished_basalt", "end_stone", "sponge", "stone_bricks")) {
            assertTrue(pool.contains(kept), "the 26.3 ground pool must keep " + kept);
        }
        // Partial shapes (slab/stair/wall/fence/pane/carpet/snow layer/pot/plant) would leave
        // half-block holes or thin layers as a whole dimension's terrain.
        for (String dropped : List.of("oak_slab", "oak_stairs", "cobblestone_wall", "oak_fence",
                "glass_pane", "white_carpet", "snow", "flower_pot", "dirt_path", "light",
                "oak_sapling", "short_grass", "torch", "ladder", "farmland", "soul_sand",
                "oak_door", "oak_trapdoor", "scaffolding", "lantern")) {
            assertFalse(pool.contains(dropped), "the 26.3 ground pool must drop " + dropped);
        }
        // The technical blocks stay out for their own reasons.
        for (String dropped : List.of("air", "cave_air", "void_air", "water", "lava", "fire",
                "soul_fire", "nether_portal", "end_portal", "end_gateway", "moving_piston",
                "piston_head", "structure_void", "jigsaw", "structure_block",
                "command_block", "chain_command_block", "repeating_command_block", "bedrock",
                "spawner", "trial_spawner", "vault", "chest", "furnace", "hopper")) {
            assertFalse(pool.contains(dropped), "the 26.3 ground pool must drop " + dropped);
        }
    }

    @Test
    @DisplayName("palette=all: safe pool is 1200 entries with air at index 0 and water/lava in it")
    void allSafePoolLoads() {
        // The two selectors are independent: pin the ground palette to 116 so only the safe switch
        // is under test (M65 moved the loader default to all, so it must be stated explicitly).
        System.setProperty(PALETTE, GeneratorSpec.PALETTE_116);
        System.setProperty(SAFE, "all");
        assertEquals(PaletteMode.ALL, GeneratorSpec.safePaletteMode());
        assertEquals(PaletteMode.V116, GeneratorSpec.paletteMode(),
                "the two selectors are independent: palette stays 116");
        List<String> pool = GeneratorSpec.safePool();
        assertEquals(GeneratorSpec.SAFE_POOL_263_SIZE, pool.size(), "26.3 safe pool size");
        assertEquals(1200, pool.size(), "the generated 26.3 safe pool size");
        assertEquals("air", pool.get(0), "air must stay index 0 (BlockStateProvider draws it)");
        assertEquals(1, pool.stream().filter("air"::equals).count(), "air appears exactly once");
        for (String kept : List.of("water", "lava", "glass", "chest", "furnace", "stone")) {
            assertTrue(pool.contains(kept), "the 26.3 safe pool must keep " + kept);
        }
        for (String dropped : List.of("bedrock", "light", "jigsaw", "structure_void", "spawner")) {
            assertFalse(pool.contains(dropped), "the 26.3 safe pool must drop " + dropped);
        }
        assertWellFormed(pool, "26.3 safe");
        // The 1.16 ground pool must not have been touched by the safe switch.
        assertEquals(252, GeneratorSpec.groundPool().size());
    }

    @Test
    @DisplayName("palette=all: derive() draws its ground from the 26.3 pool")
    void allDeriveDrawsFromAllPool() {
        System.setProperty(PALETTE, "all");
        System.setProperty(SAFE, "all");
        List<String> ground = GeneratorSpec.groundPool();
        List<String> safe = GeneratorSpec.safePool();
        Set<String> distinct = new LinkedHashSet<>();
        for (int seed = 0; seed < 200; seed++) {
            GeneratorSpec spec = GeneratorSpec.derive(seed, DimensionSpec.GENERATOR_CAVES);
            assertTrue(ground.contains(spec.groundBlock()),
                    "seed " + seed + " ground " + spec.groundBlock() + " is not in the 26.3 pool");
            if (!spec.liquidIsFluid()) {
                assertTrue(ground.contains(spec.liquidBlock()), "seed " + seed + " solid liquid");
            }
            distinct.add(spec.groundBlock());
        }
        assertTrue(distinct.size() > 100,
                "200 seeds over a 1017-entry pool must not collapse to " + distinct.size() + " blocks");
        assertTrue(safe.contains("air"));
        assertFalse(ground.contains("light"));
    }

    @Test
    @DisplayName("the generated pool resources are single-line UTF-8 without BOM, in generator order")
    void poolResourceFormat() throws Exception {
        for (String resource : List.of(GeneratorSpec.GROUND_POOL_ALL_RESOURCE,
                GeneratorSpec.SAFE_POOL_ALL_RESOURCE)) {
            byte[] bytes;
            try (InputStream in = GeneratorSpec.class.getResourceAsStream(resource)) {
                assertTrue(in != null, "missing resource " + resource);
                bytes = in.readAllBytes();
            }
            String json = new String(bytes, StandardCharsets.UTF_8);
            assertFalse(json.startsWith("\uFEFF"), resource + " must not start with a BOM");
            assertFalse(json.contains("\n") || json.contains("\r"), resource + " must be one line");
            assertTrue(json.startsWith("{\"blocks\":[\""), resource + " must use the pool format");
            assertTrue(json.endsWith("\"]}"), resource + " must close the array");
            // The in-memory list must be exactly the file order.
            List<String> fromFile = GeneratorSpec.parseBlocks(json, resource);
            List<String> fromApi = resource.equals(GeneratorSpec.GROUND_POOL_ALL_RESOURCE)
                    ? allGround() : allSafe();
            assertEquals(fromFile, fromApi, resource + " order must match the loaded list");
        }
    }

    // ---------------------------------------------------------------------------------------
    // Selector parsing
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("selector parsing: 116 / all / ALL / unknown")
    void selectorParsing() {
        assertEquals(PaletteMode.V116, PaletteMode.of("116"));
        assertEquals(PaletteMode.V116, PaletteMode.of(" 116 "));
        assertEquals(PaletteMode.ALL, PaletteMode.of("all"));
        assertEquals(PaletteMode.ALL, PaletteMode.of("ALL"));
        assertEquals(PaletteMode.ALL, PaletteMode.of(" All "));
        assertNull(PaletteMode.of("263"));
        assertNull(PaletteMode.of("everything"));
        assertNull(PaletteMode.of(""));
        assertNull(PaletteMode.of(null));
        assertEquals("116", PaletteMode.V116.id());
        assertEquals("all", PaletteMode.ALL.id());
    }

    @Test
    @DisplayName("an unrecognised selector falls back to 116 (system property and safe switch)")
    void unknownSelectorFallsBack() {
        System.setProperty(PALETTE, "everything");
        System.setProperty(SAFE, "-1");
        assertEquals(PaletteMode.V116, GeneratorSpec.paletteMode(), "bad palette -> 116");
        assertEquals(PaletteMode.V116, GeneratorSpec.safePaletteMode(), "bad palette.safe -> 116");
        assertEquals(252, GeneratorSpec.groundPool().size());
        assertEquals(436, GeneratorSpec.safePool().size());
    }

    @Test
    @DisplayName("the two selects are independent and each pool is cached per mode")
    void selectorsAreIndependentAndCached() {
        System.setProperty(PALETTE, "all");
        assertEquals(408, GeneratorSpec.groundPool().size());
        assertEquals(436, GeneratorSpec.safePool().size(), "safe stays 1.16");
        List<String> cached = GeneratorSpec.groundPool();
        assertSame(cached, GeneratorSpec.groundPool(), "the loaded list must be cached");

        System.setProperty(SAFE, "all");
        assertEquals(1200, GeneratorSpec.safePool().size(), "safe switch is now all");
        assertEquals(408, GeneratorSpec.groundPool().size());

        System.setProperty(PALETTE, GeneratorSpec.PALETTE_116);
        assertEquals(252, GeneratorSpec.groundPool().size(), "switching back must give the 1.16 list");
        assertEquals(1200, GeneratorSpec.safePool().size(), "and must not disturb the safe pool");
    }

    @Test
    @DisplayName("a broken configuration bridge falls back to the 116 pool instead of failing")
    void brokenBridgeFallsBack() {
        // InfinityConfig installs its bridge when any worldgen test touches DrawContext; in a plain
        // JVM it cannot read <game-dir>/config and must degrade to the registry-free fallback, not
        // throw. M65: the loader default is 'all', but a bridge that cannot answer keeps the
        // bit-faithful 116 pool (the conservative choice, see GeneratorSpec#resolveMode).
        GeneratorSpec.paletteSource(key -> {
            throw new IllegalStateException("no Fabric loader in this JVM");
        });
        try {
            assertEquals(PaletteMode.V116, GeneratorSpec.paletteMode());
            assertEquals(PaletteMode.V116, GeneratorSpec.safePaletteMode());
            assertEquals(252, GeneratorSpec.groundPool().size());
            assertEquals(436, GeneratorSpec.safePool().size());
        } finally {
            GeneratorSpec.paletteSource(null);
        }
    }

    @Test
    @DisplayName("the pools are immutable and hold no blank or duplicate names")
    void poolsAreImmutable() {
        System.setProperty(PALETTE, "all");
        System.setProperty(SAFE, "all");
        assertThrows(UnsupportedOperationException.class, () -> GeneratorSpec.groundPool().add("stone"));
        assertThrows(UnsupportedOperationException.class, () -> GeneratorSpec.safePool().add("stone"));
        assertNoDuplicates(GeneratorSpec.groundPool());
        assertNoDuplicates(GeneratorSpec.safePool());
    }

    // ---------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------

    private static List<String> allGround() {
        return withProperty(PALETTE, "all", GeneratorSpec::groundPool);
    }

    private static List<String> allSafe() {
        return withProperty(SAFE, "all", GeneratorSpec::safePool);
    }

    /** Reads a pool with one selector forced, restoring the previous property value afterwards. */
    private static List<String> withProperty(String property, String value,
                                             java.util.function.Supplier<List<String>> pool) {
        String previous = System.getProperty(property);
        System.setProperty(property, value);
        try {
            return List.copyOf(pool.get());
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }

    private static void assertWellFormed(List<String> pool, String kind) {
        assertNoDuplicates(pool);
        List<String> bad = new ArrayList<>();
        for (String name : pool) {
            if (name == null || name.isBlank() || name.indexOf(' ') >= 0 || name.startsWith(":")
                    || name.endsWith(":")) {
                bad.add(String.valueOf(name));
            }
        }
        assertTrue(bad.isEmpty(), kind + " pool holds malformed names: " + bad);
    }

    private static void assertNoDuplicates(List<String> pool) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> duplicates = new ArrayList<>();
        for (String name : pool) {
            if (!seen.add(name)) {
                duplicates.add(name);
            }
        }
        assertTrue(duplicates.isEmpty(), "duplicate block names: " + duplicates);
    }
}
