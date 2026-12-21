package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

class DecorationTargetRuleTest {
    @Test void previouslyGeneratedInventoriesAndPointsOfInterestSurviveEveryPalette() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var target = DecorationTargetTest.INSTANCE;
        var random = RandomSource.create(7924);
        for (var block : List.of(Blocks.CHEST, Blocks.END_GATEWAY, Blocks.SUSPICIOUS_SAND,
                Blocks.BLAST_FURNACE, Blocks.SMITHING_TABLE, Blocks.LODESTONE, Blocks.VOID_AIR)) {
            assertFalse(target.test(block.defaultBlockState(), BlockPos.ZERO, random), block.toString());
        }
        for (var block : List.of(Blocks.STONE, Blocks.BLACKSTONE, Blocks.AIR, Blocks.GLASS)) {
            assertTrue(target.test(block.defaultBlockState(), BlockPos.ZERO, random), block.toString());
        }
        assertEquals(RandomSource.create(7924).nextLong(), random.nextLong());
        var codec = target.getType().codec().codec();
        assertSame(target, codec.parse(JsonOps.INSTANCE, new com.google.gson.JsonObject()).getOrThrow());
    }
}
