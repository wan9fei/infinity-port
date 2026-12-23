package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.feature.MicroLandforms.Kind;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MicroLandformsTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int dense(Kind kind) {
        for (int i = 0; i < 10000; i++) {
            if (MicroLandforms.kind(i) == kind && MicroLandforms.attempts(i, 4) == 2) return i;
        }
        throw new AssertionError(kind);
    }

    // A negative chunk origin and a floor at 64. Any read or write outside the chunk fails.
    private static Map<BlockPos, BlockState> generate(Kind kind, int ceiling, int blockedY, long seed) {
        int biome = dense(kind);
        var owner = Holder.Reference.createStandAlone(new HolderOwner<>() {}, RandomBiomeRegistry.keyFor(biome));
        var output = new HashMap<BlockPos, BlockState>();
        var level = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMinY" -> -64;
                    case "getMaxY" -> 127;
                    case "getSeaLevel" -> 63;
                    case "getHeight" -> ceiling < 128 ? 128 : 64;
                    case "getBiome" -> owner;
                    case "getBlockState" -> {
                        var pos = (BlockPos) args[0];
                        checkBounds(pos);
                        var state = pos.getY() < 64 || pos.getY() >= ceiling ? Blocks.STONE
                                : pos.getY() == blockedY ? Blocks.CHEST : Blocks.AIR;
                        yield output.getOrDefault(pos, state.defaultBlockState());
                    }
                    case "setBlock" -> {
                        var pos = ((BlockPos) args[0]).immutable();
                        checkBounds(pos);
                        assertTrue(pos.getY() >= 64 && pos.getY() < ceiling);
                        assertNotEquals(blockedY, pos.getY());
                        assertEquals(Block.UPDATE_CLIENTS, args[2]);
                        var state = (BlockState) args[1];
                        assertTrue(BasaltCoralPalettes.isPlaceable(state));
                        assertNull(output.put(pos, state));
                        yield true;
                    }
                    default -> throw new AssertionError(method.getName());
                });
        MicroLandforms.decorate(level, -32, 16, seed);
        return output;
    }

    private static void checkBounds(BlockPos pos) {
        assertEquals(-2, pos.getX() >> 4);
        assertEquals(1, pos.getZ() >> 4);
        assertTrue(pos.getY() >= -64 && pos.getY() <= 127);
    }

    @Test void densityAndShapeAreBiomeSpecificAndLeaveMostBiomesAlone() {
        assertNull(MicroLandforms.kind(RandomBiomeRegistry.UNKNOWN_OLD_ID));
        int[] counts = new int[Kind.values().length];
        int total = 0, sparse = 0, dense = 0;
        for (int i = 0; i < 24000; i++) {
            Kind kind = MicroLandforms.kind(i);
            if (kind == null) continue;
            total++;
            counts[kind.ordinal()]++;
            if (MicroLandforms.attempts(i, 1) == 0) sparse++;
            if (MicroLandforms.attempts(i, 4) == 2) dense++;
        }
        for (int n : counts) assertTrue(n > 850 && n < 1150);
        assertTrue(total > 7600 && total < 8400);
        assertTrue(sparse > 1800 && sparse < 2200);
        assertTrue(dense > 1800 && dense < 2200);
    }

    @Test void bothVariantsFitWithoutClippingOrOverwritingAndSurviveARoof() {
        for (Kind kind : Kind.values()) {
            for (int seed = 0; seed < 16; seed++) {
                var open = generate(kind, 128, -1, seed);
                assertEquals(open, generate(kind, 120, -1, seed));
                assertTrue(open.size() >= 4 && open.size() <= 94);
                int bottom = open.keySet().stream().mapToInt(BlockPos::getY).min().orElseThrow();
                if (kind.floating) assertTrue(bottom >= 72);
                else assertEquals(64, bottom);
                if (kind == Kind.RAINBOW) {
                    assertEquals(7, open.values().stream().distinct().count());
                    assertEquals(0, open.size() % 7);
                }
                if (kind == Kind.BAR) {
                    assertTrue(open.size() <= 6);
                    for (var p : open.keySet()) {
                        assertTrue(open.containsKey(p.east()) || open.containsKey(p.west())
                                || open.containsKey(p.north()) || open.containsKey(p.south()));
                    }
                }
            }
        }
    }

    @Test void floatingAccentsDoNotNeedSupportOrTick() {
        var stable = ColoredBlocks.GLAZED_TERRACOTTA.get(11).defaultBlockState();
        assertSame(stable, MicroLandforms.stableMaterial(stable));
        for (Block b : new Block[]{ColoredBlocks.CARPETS.get(8), Blocks.SAND, Blocks.ICE, Blocks.CHEST,
                Blocks.SEA_LANTERN, Blocks.AIR}) {
            assertSame(ColoredBlocks.WOOLS.get(8).defaultBlockState(), MicroLandforms.stableMaterial(b.defaultBlockState()));
        }
    }

    @Test void obstructionNearTheTopCancelsTheEntirePiece() {
        assertTrue(generate(Kind.RAINBOW, 128, 70, 13).isEmpty());
        assertTrue(generate(Kind.PINWHEEL, 128, 69, 13).isEmpty());
        for (Kind kind : Kind.values()) assertTrue(generate(kind, 67, -1, 13).isEmpty());
    }
}
