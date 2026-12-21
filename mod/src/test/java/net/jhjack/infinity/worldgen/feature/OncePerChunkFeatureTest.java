package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import java.lang.reflect.Proxy;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import org.junit.jupiter.api.Test;

class OncePerChunkFeatureTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test void protectsLootOnAnOuterCornerWithoutExceedingTheWriteRegion() {
        var level = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMinY" -> -64;
                    case "getMaxY" -> 319;
                    case "ensureCanWrite" -> ((BlockPos) args[0]).getX() <= 7;
                    case "getBlockState" -> new BlockPos(-1, 2, 1).equals(args[0])
                            ? Blocks.CHEST.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    default -> throw new AssertionError(method.getName());
                });
        assertFalse(OncePerChunkFeature.canPlaceGateway(level, BlockPos.ZERO));
        assertFalse(OncePerChunkFeature.canPlaceGateway(level, new BlockPos(7, 0, 0)));
        assertFalse(OncePerChunkFeature.canPlaceGateway(level, new BlockPos(0, -63, 0)));
        assertTrue(OncePerChunkFeature.canPlaceGateway(level, new BlockPos(3, 0, 0)));
    }
    static class CountingFeature implements Feature {
        int attempts;
        public MapCodec<CountingFeature> codec() { return MapCodec.unit(this); }
        public boolean place(WorldGenLevel level, ChunkGenerator gen, RandomSource random, BlockPos pos) {
            return ++attempts > 1;
        }
    }

    @Test void sharesLimitAcrossSelectorsButNeverAcrossChunksOrKinds() {
        var f = new CountingFeature();
        var level = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMinY" -> -64;
                    case "getMaxY" -> 319;
                    case "ensureCanWrite" -> true;
                    case "getBlockState" -> Blocks.AIR.defaultBlockState();
                    default -> throw new AssertionError(method.getName());
                });
        var g = new OncePerChunkFeature(OncePerChunkFeature.Kind.GATEWAY, f);
        var other = new OncePerChunkFeature(OncePerChunkFeature.Kind.GATEWAY, f);
        var chest = new OncePerChunkFeature(OncePerChunkFeature.Kind.BONUS_CHEST, f);
        OncePerChunkFeature.decorate(() -> {
            assertFalse(g.place(level, null, null, BlockPos.ZERO));
            assertTrue(g.place(level, null, null, BlockPos.ZERO));
            for (int i = 0; i < 200; i++) assertFalse(other.place(level, null, null, BlockPos.ZERO));
            assertTrue(chest.place(level, null, null, BlockPos.ZERO));
            assertEquals(3, f.attempts);
        });
        OncePerChunkFeature.decorate(() -> assertTrue(other.place(level, null, null, BlockPos.ZERO)));
        assertEquals(4, f.attempts);
    }
}
