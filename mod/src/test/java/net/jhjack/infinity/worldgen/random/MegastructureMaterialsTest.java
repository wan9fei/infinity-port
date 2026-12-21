package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.UpgradeData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MegastructureMaterialsTest {
    private static final long WORLD = 8520531L;
    private static List<Holder<Biome>> biomes;

    @BeforeAll
    static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        biomes = List.of(Holder.direct(RandomBiomeFactory.create(7)), Holder.direct(RandomBiomeFactory.create(19)),
                Holder.direct(RandomBiomeFactory.create(23)));
    }

    @Test
    void eachBuildingRoleUsesTheCompleteTerrainPoolIncludingGlassAndLight() {
        String key = GeneratorSpec.PALETTE_PROPERTY;
        String old = System.getProperty(key);
        try {
            for (String mode : List.of("all", "116")) {
                System.setProperty(key, mode);
                var pool = GeneratorSpec.groundPool();
                var expected = new HashSet<Block>();
                for (String name : pool) expected.add(BlockMapper.resolve(name).getBlock());
                var materials = new MegastructureMaterials(WORLD);
                var again = new MegastructureMaterials(WORLD);
                var palettes = new BlockState[pool.size()][];
                for (int i = 0; i < palettes.length; i++) {
                    palettes[i] = materials.palette(55, i, false);
                    assertArrayEquals(palettes[i], again.palette(55, i, false));
                }
                for (int role : new int[]{WALL, FRAME, TRIM, DARK, ROOF, ACCENT, STAIR, RETURN}) {
                    var seen = new HashSet<Block>();
                    for (var palette : palettes) {
                        var state = palette[role];
                        seen.add(state.getBlock());
                        if (state.getBlock() instanceof LeavesBlock) assertTrue(state.getValue(LeavesBlock.PERSISTENT));
                        if (mode.equals("all")) {
                            assertTrue(state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                            assertFalse(state.hasBlockEntity());
                        }
                    }
                    assertEquals(expected, seen, "terrain mode " + mode + ", role " + role);
                    if (mode.equals("all")) {
                        assertEquals(408, seen.size());
                        assertTrue(seen.containsAll(Set.of(Blocks.GLASS, Blocks.GLOWSTONE, Blocks.SEA_LANTERN)));
                    }
                }
                if (mode.equals("all")) for (var palette : palettes) {
                    Set<Block> unique = new HashSet<>();
                    for (int role : new int[]{WALL, FRAME, TRIM, DARK, ROOF, ACCENT, STAIR, RETURN}) {
                        assertTrue(unique.add(palette[role].getBlock()));
                    }
                }
            }
        } finally {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
        }
    }

    @Test
    void lightAndGlassFamiliesCycleIndependentlyAndPanesFollowTheWall() {
        var materials = new MegastructureMaterials(WORLD);
        var windows = new HashSet<Block>();
        var lights = new HashSet<Block>();
        var roofs = new HashSet<Block>();
        int panes = 0;
        for (int i = 0; i < 94; i++) {
            var p = materials.palette(219, i, false);
            var rotated = materials.palette(219, i, true);
            assertSame(p[WINDOW_X], rotated[WINDOW_Z]);
            assertSame(p[WINDOW_Z], rotated[WINDOW_X]);
            assertNotSame(p[GLASS], p[CLEAR]);
            for (int slot : new int[]{GLASS, CLEAR}) {
                var glass = p[slot];
                assertTrue(glass.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                assertFalse(glass.canOcclude());
                assertFalse(glass.is(Blocks.TINTED_GLASS));
            }
            if (i < 25) assertTrue(roofs.add(p[GLASS].getBlock()));
            if (i < 55) assertTrue(windows.add(p[WINDOW_X].getBlock()));
            if (p[WINDOW_X].getBlock() instanceof CrossCollisionBlock) {
                if (i < 55) panes++;
                for (int slot : new int[]{WINDOW_X, WINDOW_Z}) {
                    var pane = p[slot];
                    assertEquals(slot == WINDOW_X, pane.getValue(CrossCollisionBlock.EAST));
                    assertEquals(slot == WINDOW_X, pane.getValue(CrossCollisionBlock.WEST));
                    assertEquals(slot == WINDOW_Z, pane.getValue(CrossCollisionBlock.NORTH));
                    assertEquals(slot == WINDOW_Z, pane.getValue(CrossCollisionBlock.SOUTH));
                    assertTrue(pane.getFluidState().isEmpty());
                }
            }
            assertTrue(p[LAMP].getLightEmission() > 0);
            assertTrue(MegastructureLights.stable(p[BACKING_LIGHT]));
            assertTrue(lights.add(p[LAMP].getBlock()));
        }
        assertEquals(26, panes);
        assertTrue(windows.containsAll(Blocks.STAINED_GLASS_PANE.asList()));
        assertTrue(windows.containsAll(Blocks.STAINED_GLASS.asList()));
        assertTrue(windows.containsAll(Set.of(Blocks.GLASS, Blocks.TINTED_GLASS, Blocks.GLASS_PANE)));
        assertTrue(windows.containsAll(roofs));
    }

    @Test
    void mixedColumnsMatchVanillaZoomAtEveryHeightAcrossChunkEdges() {
        var material = new MegastructureMaterials(WORLD);
        var palettes = new BlockState[3][];
        for (int i = 0; i < 3; i++) palettes[i] = material.palette(82L, i, true);
        IntBinaryOperator climate = (qx, qz) -> qx < 0 ? 0 : qz < 0 ? 1 : 2;
        var vanilla = new BiomeManager((x,y,z) -> biomes.get(climate.applyAsInt(x,z)), WORLD);
        var guard = new BiomeManager((x,y,z) -> {throw new AssertionError("neighbour lookup");}, WORLD);
        AtomicInteger lookups = new AtomicInteger();
        var grid = new MegastructureBiomes(biomes, (qx, qz) -> {
            lookups.incrementAndGet();
            return climate.applyAsInt(qx, qz);
        });
        int mixed = 0, verticalChanges = 0;
        for (int x0 : new int[]{0, -16}) for (int z0 : new int[]{-16, 0}) {
            lookups.set(0);
            var window = grid.window(x0, z0, guard, i -> palettes[i]);
            for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                var constant = window.uniformColumn(x, z);
                if (constant == null) mixed++;
                int last = -1;
                for (int y = -64; y <= 959; y++) {
                    int index = biomes.indexOf(vanilla.getBiome(x, y, z));
                    if (last >= 0 && last != index) verticalChanges++;
                    last = index;
                    int slot = 1 + Math.floorMod(y, BACKING_LIGHT);
                    assertSame(palettes[index][slot], window.at(constant, x, y, z, slot));
                }
            }
            assertEquals(36, lookups.get());
        }
        assertTrue(mixed > 0 && mixed < 1024);
        assertTrue(verticalChanges > 0);
    }

    @Test
    void oneBiomeDoesNotSampleNoiseOrNeighboursAndReusesOnePalette() {
        var grid = new MegastructureBiomes(biomes.subList(0, 1), (x,z) -> {throw new AssertionError();});
        var manager = new BiomeManager((x,y,z) -> {throw new AssertionError();}, WORLD);
        AtomicInteger created = new AtomicInteger();
        var window = grid.window(-32, 16, manager, i -> {
            created.incrementAndGet();
            return new BlockState[]{null, Blocks.BRICKS.defaultBlockState()};
        });
        for (int x = -32; x < -16; x++) for (int z = 16; z < 32; z++) {
            var constant = window.uniformColumn(x, z);
            assertSame(Blocks.BRICKS.defaultBlockState(), window.at(constant, x, 525, z, WALL));
        }
        assertEquals(1, created.get());
    }

    private static ProtoChunk chunk() {
        var ids = new IdMapper<Holder<Biome>>();
        ids.add(biomes.getFirst());
        var factory = new PalettedContainerFactory(Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY),
                Blocks.AIR.defaultBlockState(), null, Strategy.createForBiomes(ids), biomes.getFirst(), null);
        return new ProtoChunk(new ChunkPos(-1, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 1024),
                factory, null);
    }

    private static void fittings(ProtoChunk chunk, BlockState lamp, List<BlockPos> positions) {
        var grid = new MegastructureBiomes(biomes.subList(0, 1), (x, z) -> 0);
        var manager = new BiomeManager((x, y, z) -> biomes.getFirst(), WORLD);
        var palette = new BlockState[BACKING_LIGHT + 1];
        palette[LAMP] = lamp;
        palette[BACKING_LIGHT] = Blocks.SEA_LANTERN.defaultBlockState();
        var fixtures = new MegastructureFixtures(chunk, grid.window(-16, 0, manager, i -> palette));
        for (var pos : positions) fixtures.place(pos, palette, LAMP);
        fixtures.finish();
    }

    @Test
    void unsupportedLightsKeepSolidLampsAndBlockEntitiesGetDeferredData() {
        var chunk = chunk();
        var p = new BlockPos(-7, 730, 2);
        var q = p.east();
        chunk.setBlockState(p.below(), Blocks.STONE.defaultBlockState());
        fittings(chunk, Blocks.TORCH.defaultBlockState(), List.of(p, q));
        assertTrue(chunk.getBlockState(p).is(Blocks.TORCH));
        assertTrue(chunk.getBlockState(q).is(Blocks.SEA_LANTERN));
        var first = p.above(10);
        var second = first.above(48);
        fittings(chunk, Blocks.BEACON.defaultBlockState(), List.of(first, second));
        assertTrue(chunk.getBlockState(first).is(Blocks.BEACON));
        assertTrue(chunk.getBlockState(second).is(Blocks.SEA_LANTERN));
        assertEquals(Set.of(first), chunk.getBlockEntityNbts().keySet());
        var tag = chunk.getBlockEntityNbts().get(first);
        assertEquals("DUMMY", tag.getString("id").orElseThrow());
        assertEquals(first.getY(), tag.getInt("y").orElseThrow());
    }

    @Test
    void waterloggedLightsStayInsideDryWalledPocketsAndCannotReadAcrossChunks() {
        var chunk = chunk();
        var p = new BlockPos(-6, 90, 8);
        var edge = new BlockPos(-1, 90, 8);
        var pickle = Blocks.SEA_PICKLE.defaultBlockState();
        assertFalse(pickle.getFluidState().isEmpty());
        for (var pos : List.of(p, edge)) {
            chunk.setBlockState(pos.below(), Blocks.STONE.defaultBlockState());
            assertFalse(MegastructureFixtures.supported(chunk, pos, pickle));
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var neighbor = pos.relative(side);
                if (chunk.getPos().contains(neighbor)) chunk.setBlockState(neighbor, Blocks.GLASS.defaultBlockState());
            }
        }
        assertTrue(MegastructureFixtures.supported(chunk, p, pickle));
        assertFalse(MegastructureFixtures.supported(chunk, edge, pickle));
        fittings(chunk, pickle, List.of(edge, p));
        assertTrue(chunk.getBlockState(edge).is(Blocks.SEA_LANTERN));
        assertTrue(chunk.getBlockState(p).is(Blocks.SEA_PICKLE));
    }
}
