package net.jhjack.infinity.worldgen.random;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkyFormsTest {
    @Test void regionsHaveStableCentersIncludingNegativeCoordinates() {
        int active = 0;
        for (int x=-50;x<50;x++) for (int z=-50;z<50;z++) {
            var a=SkyForms.anchor(91L,x*192,z*192);
            assertEquals(a,SkyForms.anchor(91L,x*192+176,z*192+176));
            if (a==null) continue;
            active++;
            var site=SkyForms.site(a,114317,0,127,63,true);
            assertNotNull(site);
            var open = SkyForms.site(a,114317,-64,319,63,false);
            assertTrue(open.y() - open.radius() >= 63 + 54);
            assertTrue(open.y() + open.radius() <= 319);
            assertTrue(site.y()-site.radius()>=0 && site.y()+site.radius()<128);
            assertTrue(Math.floorMod(site.x(),192)>=site.radius());
            assertTrue(Math.floorMod(site.z(),192)<=191-site.radius());
        }
        assertTrue(active>5800 && active<6200, ""+active);
    }

    @Test void everySilhouetteIsLargeBoundedAndIndependentOfChunkOrder() {
        var seen = EnumSet.noneOf(SkyForms.Kind.class);
        for (int x=-2048;x<0 && seen.size()<SkyForms.KINDS.length;x++) {
            var a=SkyForms.anchor(5600263L,x*192,0);
            if (a==null) continue;
            var site=SkyForms.site(a, x+181, -64,319,63,false);
            if (!seen.add(site.kind())) continue;
            Map<Long,Integer> first = collect(site,false);
            assertEquals(first,collect(site,true));
            assertTrue(first.size()>350 && first.size()<80000, site.kind()+" "+first.size());
            assertTrue(new java.util.HashSet<>(first.values()).size()>=2,site.kind().name());
        }
        assertEquals(24,seen.size());
    }

    private static Map<Long,Integer> collect(SkyForms.Site s, boolean reverse) {
        var blocks = new HashMap<Long,Integer>();
        for (int i=0;i<144;i++) {
            int tile=reverse ? 143-i : i;
            int x0=Math.floorDiv(s.x(),192)*192+(tile%12)*16;
            int z0=Math.floorDiv(s.z(),192)*192+(tile/12)*16;
            s.raster(x0,z0,(x,y,z,b)->{
                assertTrue(x>=x0 && x<x0+16 && z>=z0 && z<z0+16);
                assertTrue(y>=-64 && y<=319);
                long id=((long)x<<32) | (long)(y+64)<<16 | z;
                assertNull(blocks.put(id,b));
            });
        }
        return blocks;
    }
}
