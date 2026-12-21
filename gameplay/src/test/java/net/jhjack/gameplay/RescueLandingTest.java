package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RescueLandingTest {
    private static final Vec3 EDGE = new Vec3(21.29999, 117, 29.30);
    private static final BlockPos GRASS = new BlockPos(20, 116, 29);

    @Test
    void cliffFromTheFortySixthStressRound() {
        Vec3 ground = new Vec3(20.5, 117, 29.5);
        Vec3 result = RescueLanding.find(EDGE, GRASS, p -> p.x < 21 && p.y == 117);
        assertEquals(ground, result);
        assertEquals(ground, RescueLanding.find(EDGE, null, p -> p.x < 21 && p.y == 117));
    }

    @Test
    void validCoordinatesAreExactIncludingHalfSlabs() {
        Vec3 slab = new Vec3(-1.75, 85.5, -0.2);
        assertSame(slab, RescueLanding.find(slab, null, p -> true));
        assertEquals(new Vec3(-1.5, 85.5, -0.5), RescueLanding.find(slab,
                new BlockPos(-2, 85, -1), p -> p.x == -1.5 && p.y == 85.5));
    }

    @Test
    void brokenSupportOrObstructedBodySearchLocallyThenDeferToSpawn() {
        Vec3 neighbor = new Vec3(20.5, 116, 28.5);
        assertEquals(neighbor, RescueLanding.find(EDGE, GRASS, neighbor::equals));
        assertNull(RescueLanding.find(EDGE, GRASS, p -> false));
        assertNull(RescueLanding.find(EDGE, new BlockPos(-300, 116, 29), p -> p.x < -30));
    }
}
