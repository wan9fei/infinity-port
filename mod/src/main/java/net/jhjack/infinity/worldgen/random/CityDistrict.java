package net.jhjack.infinity.worldgen.random;

/**
 * A district spans 192 chunks in each axis. Its axes and envelope are fixed before any
 * chunks exist. Terrain, blocks and the test tour use this same coordinate system.
 */
public record CityDistrict(Kind kind, long seed, int x, int z, boolean turned) {
    public static final int BOTTOM = -64;
    public static final int HEIGHT = 1024;
    public static final int PITCH = 3072;
    public static final int DECK = 48; // block height above sea level
    static final int HALF_WALL = 1280;
    static final int SPONGE = 729;
    private static final Kind[] URBAN = {Kind.AVENUE, Kind.FOUNDRY, Kind.SPONGE, Kind.DRIFT, Kind.RING};

    public enum Kind {
        AVENUE(640, HALF_WALL), FOUNDRY(704, 1024), SPONGE(484, 484), DRIFT(840, 968),
        RING(800, 800), HIGHLANDS(0, 0);

        final int width, length;
        Kind(int width, int length) {
            this.width = width;
            this.length = length;
        }
    }

    public static CityDistrict at(long world, int wx, int wz) {
        int a = Math.floorDiv(wx + PITCH / 2, PITCH);
        int b = Math.floorDiv(wz + PITCH / 2, PITCH);
        long hash = Seeds.mix64(world + 0x583ad1e730a687edL + a * 0x9E3779B97F4A7C15L
                + b * 0xC2B2AE3D27D4EB4FL);
        Kind kind;
        boolean turn = false;
        if (a == 0 && b == 0) kind = Kind.AVENUE;
        else if (a == 1 && b == 0) kind = Kind.FOUNDRY;
        else if (a == -1 && b == 0) kind = Kind.SPONGE;
        else if (a == 0 && b == -1) kind = Kind.DRIFT;
        else if (a == 1 && b == 1) kind = Kind.RING;
        else if ((Math.abs(a) <= 1 && Math.abs(b) <= 1) || (hash & 3) == 0) kind = Kind.HIGHLANDS;
        else {
            kind = URBAN[Math.floorMod(hash >>> 8, URBAN.length)];
            turn = (hash & 8) != 0;
        }
        return new CityDistrict(kind, hash, a * PITCH, b * PITCH, turn);
    }

    int localX(int wx, int wz) { return turned ? z - wz - 1 : wx - x; }
    int localZ(int wx, int wz) { return turned ? wx - x : wz - z; }

    /** Signed distance from the quarter, in blocks. Half-open bounds align with chunk edges. */
    int margin(int wx, int wz) {
        int u = localX(wx, wz), v = localZ(wx, wz);
        return Math.max(Math.max(u, -u - 1) - kind.width, Math.max(v, -v - 1) - kind.length);
    }

    boolean includes(int wx, int wz, int apron) {
        return kind != Kind.HIGHLANDS && margin(wx, wz) < apron;
    }

    /** Round off the outside corners of the basin. Use the same width on either side
     * of a tile boundary, including the neighbouring city's part of the slope. */
    private double relief(int wx, int wz, double width) {
        if (kind == Kind.HIGHLANDS) return 1;
        int u = localX(wx, wz), v = localZ(wx, wz);
        int dx = Math.max(0, Math.max(u, -u - 1) - kind.width);
        int dz = Math.max(0, Math.max(v, -v - 1) - kind.length);
        if (dx >= width || dz >= width) return 1;
        double distance = kind == Kind.RING ? Math.max(0, Math.sqrt(u * u + v * v) - kind.width)
                : Math.sqrt(dx * dx + dz * dz);
        double t = Math.min(1, distance / width);
        return t * t * (3.0 - 2.0 * t);
    }

    double relief(long world, int wx, int wz, double width) {
        double amount = relief(wx, wz, width);
        if (amount == 0) return 0;
        int dx = wx - x, dz = wz - z;
        // Even at the widest apron a second neighbour along the same axis is out of range.
        double limit = PITCH - HALF_WALL - width - 1;
        boolean eastWest = Math.abs(dx) >= limit, northSouth = Math.abs(dz) >= limit;
        int nx = x + (dx < 0 ? -PITCH : PITCH), nz = z + (dz < 0 ? -PITCH : PITCH);
        if (eastWest) amount *= at(world, nx, z).relief(wx, wz, width);
        if (northSouth) amount *= at(world, x, nz).relief(wx, wz, width);
        if (eastWest && northSouth) amount *= at(world, nx, nz).relief(wx, wz, width);
        return amount;
    }

    /** Every chunk of a small monument must make the same decision, including border chunks. */
    static boolean allowsMonument(long seed, MegastructureLayout.Site site) {
        var district = at(seed, site.x(), site.z());
        return !district.includes(site.x(), site.z(), site.radius() + 96);
    }
}
