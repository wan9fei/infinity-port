package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTestType;

/**
 * Keep the broad random-palette targets, including air in floating worlds. A vanilla ore vein
 * writes directly to a section, bypassing the block entity and point-of-interest lifecycle.
 * Leave those positions to the original structure or earlier decoration.
 */
public final class DecorationTargetTest extends RuleTest {
    public static final DecorationTargetTest INSTANCE = new DecorationTargetTest();
    private static final MapCodec<DecorationTargetTest> CODEC = MapCodec.unit(INSTANCE);
    public static final RuleTestType<DecorationTargetTest> TYPE = () -> CODEC;

    private DecorationTargetTest() {}

    public static boolean canReplace(BlockState state) {
        return !state.is(Blocks.VOID_AIR) && !OrePalette.indexed(state);
    }

    @Override
    public boolean test(BlockState state, BlockPos pos, RandomSource random) {
        return canReplace(state);
    }

    @Override
    protected RuleTestType<?> getType() {
        return TYPE;
    }
}
