package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainPoiTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void onlyPoiMaterialsInTheGroundPoolUseCheckedRemoval() {
        String key = GeneratorSpec.PALETTE_PROPERTY;
        String old = System.getProperty(key);
        try {
            for (String mode : List.of("all", "116")) {
                System.setProperty(key, mode);
                int found = 0;
                for (String name : GeneratorSpec.groundPool()) {
                    var state = BlockMapper.resolve(name);
                    assertEquals(PoiTypes.hasPoi(state), TerrainPoi.inTerrainPool(state), name);
                    if (TerrainPoi.inTerrainPool(state)) found++;
                }
                assertEquals(mode.equals("all") ? 5 : 0, found);
            }
        } finally {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
        }
    }

    @Test
    void unrelatedVillageBlocksKeepVanillaRemoval() {
        for (var block : List.of(Blocks.BLAST_FURNACE, Blocks.COMPOSTER, Blocks.BARREL,
                Blocks.BELL, Blocks.STRAW_BED, Blocks.BEE_NEST, BlockMapper.resolve("lightning_rod").getBlock())) {
            assertFalse(TerrainPoi.inTerrainPool(block.defaultBlockState()), block.toString());
        }
    }
}
