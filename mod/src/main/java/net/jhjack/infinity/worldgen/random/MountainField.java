package net.jhjack.infinity.worldgen.random;

/**
 * Slowly warped drainage basins and ridgelines. Only horizontal coordinates enter the field.
 * Heights scale with the dimension's build range. Distances stay in blocks for walkable valleys.
 */
public record MountainField(long seed, int bottom, int height, int sea, boolean randomized) {
    public MountainField(long seed, int bottom, int height, int sea) {
        this(seed, bottom, height, sea, false);
    }

    public MountainField {
        if (height < 16 || sea < bottom || sea >= bottom + height) throw new IllegalArgumentException("terrain box");
    }

    /** Elevation of the last solid block, before caves, structures and decoration. */
    public double elevation(int wx, int wz) {
        if (height == CityDistrict.HEIGHT) {
            var district = CityDistrict.at(seed, wx, wz, randomized);
            double width = Math.clamp(690 + 98 * noise(26, wx, wz, 768), 540, 840);
            double relief = district.relief(seed, wx, wz, width, randomized);
            if (relief < 1) {
                double basin = sea + CityDistrict.DECK - 7 + 4.2 * noise(24, wx, wz, 255)
                        + 1.5 * noise(25, wx, wz, 101);
                if (relief == 0) return basin;
                return mix(basin, natural(wx, wz), relief);
            }
        }
        return natural(wx, wz);
    }

    private double natural(int wx, int wz) {
        // A taller world also needs broader catchments. Retain the original slope distribution.
        double scale = Math.min(1.0, 384.0 / height);
        double x = wx * scale;
        double z = wz * scale;
        double u = 0.8 * x - 0.6 * z;
        double v = 0.6 * x + 0.8 * z;
        double a = u + 295 * noise(1, u, v, 1050) + 42 * noise(2, u, v, 277);
        double b = v + 253 * noise(3, u, v, 868) + 38 * noise(4, u, v, 212);

        // Wide shelves descend into deep ocean. Lowland relief is deliberately very small.
        double land = noise(5, a, b, 2190) + .34 * noise(6, a, b, 830);
        double shelf = smooth(-.57, -.13, land);
        double shore = smooth(-.31, -.04, land);
        double plains = .023 + .017 * noise(7, u, v, 428) + .005 * noise(8, u, v, 117);
        double basin = -.194 + .036 * noise(9, a, b, 552);
        double base = mix(basin, plains, shelf);

        // A long crest, branching spurs, then finer gullies. The finer octaves are masked
        // by the mountain envelope so the plain never acquires a blanket of small bumps.
        double belt = smooth(-.28, .47, noise(10, a, b, 1270) + .3 * noise(11, b, -a, 562));
        double fold = ridge(noise(12, a, b * 1.54, 717));
        double spur = ridge(noise(13, b, -a, 278));
        double rock = ridge(noise(14, u, v, 106));
        double mass = .103 + .361 * fold * fold + .116 * spur + .056 * spur * rock;
        double mountain = belt * belt * mass;
        double hills = (1 - belt) * (.068 + .065 * noise(15, a, b, 638));
        double river = Math.abs(noise(16, a, b, 1134) + .095 * noise(17, a, b, 228));
        double valley = smooth(.024, .43, river);
        double surface = base + shore * ((mountain + hills) * valley
                + .008 * noise(18, x, z, 66) * belt - .052 * (1 - smooth(.014, .109, river)));

        // Enter on an uninterrupted valley floor. A high headwall behind the first colonnade
        // gives a sense of scale inside normal server view distances. Blend into the field.
        double distance = Math.sqrt(x * x + z * z);
        if (!randomized && distance < 720) {
            double apron = .046 + .009 * noise(19, x, z, 167);
            double scarp = smooth(82, 388, distance + .19 * z + 54 * noise(20, u, v, 266));
            double wall = .41 + .14 * fold + .097 * spur + .023 * rock;
            double pass = smooth(28, 241, Math.abs(x + 143 * noise(21, x, z, 531)));
            double valleyFloor = apron + scarp * wall * (.25 + .75 * pass);
            surface = mix(valleyFloor, surface, smooth(273, 720, distance));
        }
        return Math.clamp(sea + height * surface, bottom + 5.0, bottom + height - 6.0);
    }

    public int groundAt(int x, int z) {
        return (int) Math.floor(elevation(x, z) + .5);
    }

    private static double ridge(double value) {
        return Math.max(0, 1.018 - Math.sqrt(value * value + .0004));
    }

    private double noise(int layer, double x, double z, double scale) {
        // Offset the sample lattice as well as the gradients to avoid aligned zeroes.
        double a = x / scale + 19.317 * layer;
        double b = z / scale - 41.729 * layer;
        int i = (int) Math.floor(a);
        int j = (int) Math.floor(b);
        double dx = a - i, dz = b - j, fx = fade(dx), fz = fade(dz);
        long hash = seed + 0xD1342543DE82EF95L * layer + 0x9E3779B97F4A7C15L * i + 0xC2B2AE3D27D4EB4FL * j;
        long next = hash + 0xC2B2AE3D27D4EB4FL;
        return 1.55 * mix(
                mix(dot(hash, dx, dz), dot(hash + 0x9E3779B97F4A7C15L, dx - 1, dz), fx),
                mix(dot(next, dx, dz - 1), dot(next + 0x9E3779B97F4A7C15L, dx - 1, dz - 1), fx), fz);
    }

    private static double dot(long hash, double x, double z) {
        return switch ((int) (Seeds.mix64(hash) & 7)) {
            case 0 -> x;
            case 1 -> -x;
            case 2 -> z;
            case 3 -> -z;
            case 4 -> (x + z) * .707106781187;
            case 5 -> (x - z) * .707106781187;
            case 6 -> (-x + z) * .707106781187;
            default -> (-x - z) * .707106781187;
        };
    }
    private static double fade(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }
    private static double mix(double a, double b, double t) { return a + (b - a) * t; }
    private static double smooth(double start, double end, double value) {
        double t = Math.clamp((value - start) / (end - start), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }
}
