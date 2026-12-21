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
    // Keep the largest landmark and its 96-block exclusion zone inside the owning cell
    // when it could touch a city. This also leaves room for the per-chunk write apron.
    private static final int BORDER = 176; // ceil((71 + 96) / 16) chunks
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
        return at(world, wx, wz, false);
    }

    public static CityDistrict at(long world, int wx, int wz, boolean randomized) {
        int a = Math.floorDiv(wx + PITCH / 2, PITCH);
        int b = Math.floorDiv(wz + PITCH / 2, PITCH);
        long hash = Seeds.mix64(world + 0x583ad1e730a687edL + a * 0x9E3779B97F4A7C15L
                + b * 0xC2B2AE3D27D4EB4FL);
        Kind kind;
        boolean turn = false;
        if (!randomized && Math.abs(a) <= 1 && Math.abs(b) <= 1) {
            if (a == 0 && b == 0) kind = Kind.AVENUE;
            else if (a == 1 && b == 0) kind = Kind.FOUNDRY;
            else if (a == -1 && b == 0) kind = Kind.SPONGE;
            else if (a == 0 && b == -1) kind = Kind.DRIFT;
            else if (a == 1 && b == 1) kind = Kind.RING;
            else kind = Kind.HIGHLANDS;
        } else if ((hash & 3) == 0) {
            kind = Kind.HIGHLANDS;
        } else {
            kind = URBAN[Math.floorMod(hash >>> 8, URBAN.length)];
            turn = (hash & 8) != 0;
        }
        int x = a * PITCH, z = b * PITCH;
        if (randomized && kind != Kind.HIGHLANDS) {
            long offsets = Seeds.mix64(hash ^ 0xd6e8feb86659fd93L);
            x += offset((int) offsets, turn ? kind.length : kind.width);
            z += offset((int) (offsets >>> 32), turn ? kind.width : kind.length);
        }
        return new CityDistrict(kind, hash, x, z, turn);
    }

    /** Displace each axis by at least three chunks without clipping rotated city limits. */
    private static int offset(int bits, int halfSpan) {
        int maxChunks = (PITCH / 2 - halfSpan - BORDER) / 16;
        int chunks = 3 + (bits >>> 1) % (maxChunks - 2);
        return (bits & 1) == 0 ? chunks * 16 : -chunks * 16;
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
        return relief(world, wx, wz, width, false);
    }

    double relief(long world, int wx, int wz, double width, boolean randomized) {
        double amount = relief(wx, wz, width);
        if (amount == 0) return 0;
        // The neighbour lookup and its rejection test use the cell grid, even for an
        // off-centre city. Both sides of the seam must consider the same overlapping slopes.
        int cx = randomized ? Math.floorDiv(wx + PITCH / 2, PITCH) * PITCH : x;
        int cz = randomized ? Math.floorDiv(wz + PITCH / 2, PITCH) * PITCH : z;
        int dx = wx - cx, dz = wz - cz;
        // Even at the widest apron a second neighbour along the same axis is out of range.
        double limit = (randomized ? PITCH / 2 + BORDER : PITCH - HALF_WALL) - width - 1;
        boolean eastWest = Math.abs(dx) >= limit, northSouth = Math.abs(dz) >= limit;
        int nx = cx + (dx < 0 ? -PITCH : PITCH), nz = cz + (dz < 0 ? -PITCH : PITCH);
        if (eastWest) amount *= at(world, nx, cz, randomized).relief(wx, wz, width);
        if (northSouth) amount *= at(world, cx, nz, randomized).relief(wx, wz, width);
        if (eastWest && northSouth) amount *= at(world, nx, nz, randomized).relief(wx, wz, width);
        return amount;
    }

    /** Every chunk of a small monument must make the same decision, including border chunks. */
    static boolean allowsMonument(long seed, MegastructureLayout.Site site) {
        return allowsMonument(seed, site, false);
    }

    static boolean allowsMonument(long seed, MegastructureLayout.Site site, boolean randomized) {
        var district = at(seed, site.x(), site.z(), randomized);
        return !district.includes(site.x(), site.z(), site.radius() + 96);
    }
}
