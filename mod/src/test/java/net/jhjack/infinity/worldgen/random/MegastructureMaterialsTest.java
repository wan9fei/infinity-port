package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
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
    void differentBiomesChangeEveryRoleWithoutLosingItsFunction() {
        for (long seed : new long[]{0, 1251, -428381322, Long.MAX_VALUE}) {
            var materials = new MegastructureMaterials(seed, Blocks.STONE.defaultBlockState(), 24);
            var again = new MegastructureMaterials(seed, Blocks.STONE.defaultBlockState(), 24);
            for (boolean turned : new boolean[]{true, false}) {
                BlockState[][] palettes = new BlockState[24][];
                for (int i = 0; i < palettes.length; i++) {
                    var p = palettes[i] = materials.palette(WORLD, i, turned);
                    assertArrayEquals(p, again.palette(WORLD, i, turned));
                    assertEquals(turned ? Direction.EAST : Direction.SOUTH, p[STAIR].getValue(StairBlock.FACING));
                    assertEquals(p[STAIR].getValue(StairBlock.FACING).getOpposite(), p[RETURN].getValue(StairBlock.FACING));
                    assertTrue(p[LAMP].getLightEmission() > 0);
                    assertFalse(p[GLASS].canOcclude());
                    assertFalse(p[CLEAR].canOcclude());
                    var structure = new HashSet<BlockState>();
                    for (int slot : new int[]{WALL, FRAME, TRIM, DARK, ROOF, ACCENT}) {
                        assertTrue(MegastructureMaterials.eligible(p[slot]), p[slot]::toString);
                        assertTrue(structure.add(p[slot]));
                    }
                }
                for (int slot = WALL; slot <= CLEAR; slot++) {
                    Set<BlockState> distinct = new HashSet<>();
                    for (var p : palettes) distinct.add(p[slot]);
                    int expected = switch (slot) {
                        case LAMP -> 6;
                        case GLASS, CLEAR, STAIR, RETURN -> 16;
                        default -> palettes.length;
                    };
                    assertEquals(expected, distinct.size(), "role " + slot);
                }
            }
        }
    }

    @Test
    void mixedColumnsMatchVanillaZoomAtEveryHeightAcrossChunkEdges() {
        var material = new MegastructureMaterials(WORLD, Blocks.STONE.defaultBlockState(), 3);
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
                    int slot = 1 + Math.floorMod(y, CLEAR);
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
}
