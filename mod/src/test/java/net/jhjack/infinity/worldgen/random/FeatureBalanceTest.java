package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.jhjack.infinity.worldgen.feature.glyph.CharFeature;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;

class FeatureBalanceTest {
    @AfterEach void reset() {
        TuningSupport.clearOverrides();
        RandomFeatureFactory.clearCacheForTests();
    }

    @Test void equalSharesDoNotChangeOtherSlotsOrReviveDisabledShapes() {
        int[] counts = new int[4];
        for (int i=0;i<10000;i++) {
            for (int j=0;j<75;j++) {
                long salt=Seeds.of(i,j);
                int id=FeatureBalance.choose(j,salt,true);
                if (!FeatureBalance.canopy(j)) assertEquals(j,id);
                else assertNotEquals(73, FeatureBalance.choose(j,salt,false));
                if (id>=18 && id<=24) counts[0]++;
                if (id==34 || id==35 || id==59) counts[1]++;
                if (id==73) counts[2]++;
                if (id==74) counts[3]++;
            }
        }
        for (int n:counts) assertEquals(25000,n,650);
    }

    @Test void compareRootDrawsOverSameSeededBiomes() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        int[][] counts=new int[2][5];
        for (int mode=0;mode<2;mode++) {
            TuningSupport.override("feature.balanceFamilies",String.valueOf(mode!=0));
            RandomFeatureFactory.clearCacheForTests();
            for (int biome=0;biome<1000;biome++) {
                for (var p: RandomFeatureFactory.plan(biome)) {
                    int id=p.featureIndex();
                    if (id>=18 && id<=24) counts[mode][0]++;
                    if (id==34 || id==35 || id==59) counts[mode][1]++;
                    if (id==73) counts[mode][2]++;
                    if (id==74) counts[mode][3]++;
                    if (p.feature().feature().value() instanceof CharFeature glyph) {
                        counts[mode][4]++;
                        assertTrue(p.feature().placement().isEmpty());
                        assertEquals(biome,glyph.biomeId());
                    }
                }
            }
        }
        System.out.println("tree/fungus/shape/text/single-letter slots " + java.util.Arrays.deepToString(counts));
        assertTrue(counts[1][0] < counts[0][0]/2);
        assertTrue(counts[1][1] < counts[0][1]);
        assertTrue(counts[1][2] > counts[0][2]*2);
        assertTrue(counts[1][4] > counts[0][4]*2);
    }
}
