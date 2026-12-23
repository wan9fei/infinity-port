package net.jhjack.infinity.worldgen.random;

import java.util.SplittableRandom;
import static java.lang.Math.*;

/**
 * A separate stream for each formation, independent of the region, orientation
 * and palette rolls. Trig and per-ring bases are computed once per chunk.
 */
record SkyVariation(double core, double innerGap, double outerGap, double discDepth, int rings, double linkSpacing,
        double linkTube, double middleAngle, double innerAngle, double middleCos, double middleSin, double innerCos,
        double innerSin, int petals, double curl, double width, int teeth, int struts, double aspect,
        double chirality, double turns) {
    static SkyVariation of(long local) {
        var rng = new SplittableRandom(Seeds.mix64(local ^ 0x582a271886bb7a9fL));
        double mid = rng.nextDouble(.46, 2.68);
        double inner = rng.nextDouble(.42, 2.72);
        return new SkyVariation(rng.nextDouble(.14, .48), rng.nextDouble(.52, .66), rng.nextDouble(.76, .855),
                rng.nextDouble(.74, 1.35), rng.nextInt(2, 7), rng.nextDouble(1.28, 1.53), rng.nextDouble(.16, .215),
                mid, inner, cos(mid), sin(mid), cos(inner), sin(inner), rng.nextInt(4, 14), rng.nextDouble(.21, .5),
                rng.nextDouble(.78, 1.15), rng.nextInt(9, 25), rng.nextInt(2, 6), rng.nextDouble(.72, 1.0),
                rng.nextBoolean() ? 1.0 : -1.0, rng.nextDouble(1.62, 3.16));
    }

    int disc(double x, double y, double z) {
        double d = x * x + z * z;
        if (d + y * y < core * core)
            return abs(y) < core * .16 ? 4 : 3;
        double h = abs(y) / discDepth;
        if (h > .057 || d > 1)
            return 0;
        double r = sqrt(d);
        if (r >= outerGap + .064)
            return h <= .031 ? (r > .958 ? 4 : 2) : 0;
        if (r > outerGap || r > innerGap && r < innerGap + .046)
            return 0;
        if (r > innerGap && h > .031)
            return 0;
        return r < core + .045 || r > outerGap - .056 ? 2 : 1;
    }

    int links(double x, double y, double z) {
        // The nearest ring and both neighbours are enough; further rings cannot reach x.
        double radius = .985 / (1 + (rings - 1) * .5 * linkSpacing + linkTube);
        double offset = x / radius + (rings - 1) * .5 * linkSpacing;
        int first = (int) round(offset / linkSpacing);
        double tube = radius * linkTube;
        for (int i = max(first - 1, 0); i <= min(first + 1, rings - 1); ++i) {
            double h = (i & 1) == 0 ? z : y;
            if (abs(h) > tube)
                continue;
            double v = (i & 1) == 0 ? y : z;
            double u = radius * (offset - i * linkSpacing);
            double d = sqrt(u * u + v * v) - radius;
            if (d * d + h * h <= tube * tube)
                return abs(u) < tube * .75 ? 4 : i % 3 + 1;
        }
        return 0;
    }

    int gyroscope(double x, double y, double z) {
        double r = x * x + y * y + z * z;
        if (r < .018 + .096 * core)
            return 4;
        // Middle rotates around the outer ring's vertical pivot. Inner rotates
        // around the local z axis of the middle frame, not the world z axis.
        if (abs(x) < .054 && abs(r - .79) < .078)
            return 1;
        double mx = x * middleCos + z * middleSin, mz = z * middleCos - x * middleSin;
        if (abs(mx) < .05 && abs(r - .44) < .061)
            return 2;
        double ix = mx * innerCos + y * innerSin, iy = y * innerCos - mx * innerSin;
        if (abs(ix) < .045 && abs(r - .18) < .042)
            return 3;
        if (r > .37 && r < .81 && x * x + z * z < .00165)
            return 4;
        if (r > .14 && r < .48 && mx * mx + y * y < .00165)
            return 4;
        return r < .195 && ix * ix + mz * mz < .00165 && abs(iy) < .45 ? 4 : 0;
    }
}
