package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A random count decorator, a nested selector and several touching biomes can independently
 * multiply one feature. Give each kind a single successful placement per decorating chunk.
 * This wrapper is used only in the random palette, never for ordinary structures or The End.
 */
public record OncePerChunkFeature(Kind kind, Feature delegate) implements Feature {
    public enum Kind { GATEWAY, BONUS_CHEST, ICEBERG }

    private static final ScopedValue<Budget> ACTIVE = ScopedValue.newInstance();
    private static final class Budget {
        int used;
    }

    public static void decorate(Runnable decoration) {
        ScopedValue.where(ACTIVE, new Budget()).run(decoration);
    }

    @Override
    public MapCodec<OncePerChunkFeature> codec() {
        return MapCodec.unit(this);
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        if (!ACTIVE.isBound()) return delegate.place(level, generator, random, pos);
        var budget = ACTIVE.get();
        int flag = 1 << kind.ordinal();
        if ((budget.used & flag) != 0) return false;
        // A packed void has its nominal sea at the build limit. Vanilla icebergs are always
        // centred on sea level, so an underwater half can never fit there.
        if (kind == Kind.ICEBERG && generator.getSeaLevel() <= level.getMinY()) return false;
        if (kind == Kind.GATEWAY && !canPlaceGateway(level, pos)) return false;
        if (!delegate.place(level, generator, random, pos)) return false;
        budget.used |= flag;
        return true;
    }

    static boolean canPlaceGateway(WorldGenLevel level, BlockPos center) {
        if (center.getY() - 2 < level.getMinY() || center.getY() + 2 > level.getMaxY()) return false;
        var lo = center.offset(-1, -2, -1);
        var hi = center.offset(1, 2, 1);
        if (!level.ensureCanWrite(lo) || !level.ensureCanWrite(hi)) return false;
        // The vanilla frame also clears the air cells around its core. Protect structure loot,
        // archaeology and already placed gateways across the whole 3 x 5 x 3 footprint.
        for (var pos : BlockPos.betweenClosed(lo, hi)) {
            if (OrePalette.indexed(level.getBlockState(pos))) return false;
        }
        return true;
    }
}
