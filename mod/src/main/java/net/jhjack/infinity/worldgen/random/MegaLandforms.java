package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/**
 * Large outlying formations in the extra-tall megastructure world. Every piece stays
 * in one chunk-aligned sector. No placement, including clearance, reads another chunk.
 */
final class MegaLandforms {
    static final int SIZE = 448;
    private static final int CEILING_GAP = 12;
    private final MountainField field;
    // Large ribbons can span hundreds of chunks. Keep a small, dimension-local cache
    // of immutable geometry. A miss or concurrent eviction simply repeats the same plan.
    private final AtomicReferenceArray<Cell> cache = new AtomicReferenceArray<>(16);

    MegaLandforms(MountainField field) {
        this.field = field;
    }

    enum Kind {
        PILLARS,
        CRYSTALS,
        RIBBON,
        DNA,
        CHAIN,
        METEOR,
        NEBULA,
        CORONA,
        WORMHOLE,
        LEVIATHAN,
        SHATTER,
        SERPENT,
        PLUME,
        FALLS,
        KRAKEN,
        HARMONIC,
        IRIS
    }
    private static final Kind[] KINDS = {Kind.PILLARS, Kind.CRYSTALS, Kind.RIBBON};

    @FunctionalInterface
    interface Writer {
        void set(int x, int y, int z, int material);
    }

    interface Piece {
        int x();
        int z();
        int extent();
        default boolean intersects(int x0, int z0) {
            int r = extent();
            return x() + r >= x0 && x() - r < x0 + 16 && z() + r >= z0 && z() - r < z0 + 16;
        }
        void draw(MountainField field, int x0, int z0, Writer out);
    }

    record Sector(int u, int v, long seed, Kind kind, List<Piece> pieces) {
        boolean intersects(int x0, int z0) {
            for (Piece part : pieces)
                if (part.intersects(x0, z0))
                    return true;
            return false;
        }
        void draw(MountainField field, int x0, int z0, Writer out) {
            for (Piece part : pieces)
                if (part.intersects(x0, z0))
                    part.draw(field, x0, z0, out);
        }
    }

    record Cell(Sector primary, Sector sky) {}

    Cell cell(int x0, int z0) {
        int u = Math.floorDiv(x0, SIZE), v = Math.floorDiv(z0, SIZE);
        int key = (u & 3) + 4 * (v & 3);
        Cell cell = cache.get(key);
        if (cell == null || cell.primary.u != u || cell.primary.v != v) {
            var primary = plan(field, u, v);
            cell = new Cell(primary, MegaSky.plan(field, primary));
            cache.set(key, cell);
        }
        return cell;
    }

    static Sector plan(MountainField field, int u, int v) {
        long seed =
                Seeds.mix64(field.seed() ^ 0x785a7362200dfe33L ^ (u * 0xb514b93d3539431bL + v * 0x87f98bee37d92115L));
        var random = new SplittableRandom(seed);
        Kind kind = KINDS[random.nextInt(KINDS.length)];
        int x = u * SIZE + SIZE / 2, z = v * SIZE + SIZE / 2;
        List<Piece> pieces = new ArrayList<>();
        if (field.height() == CityDistrict.HEIGHT) {
            switch (kind) {
                case PILLARS -> pillars(field, x, z, random, pieces);
                case CRYSTALS -> crystals(field, x, z, random, pieces);
                case RIBBON -> ribbon(field, x, z, random, pieces);
            }
        }
        return new Sector(u, v, seed, kind, List.copyOf(pieces));
    }

    // A footprint can straddle two district cells along either axis. Check all
    // relevant cities against the whole square, including the urban write apron.
    static boolean city(MountainField field, int x, int z, int r) {
        for (int dx = -r; dx <= r; dx += 2 * r)
            for (int dz = -r; dz <= r; dz += 2 * r) {
                var district = CityDistrict.at(field.seed(), x + dx, z + dz, field.randomized());
                if (district.includes(x, z, r + 32))
                    return true;
            }
        return false;
    }

    /** Highest existing monument in the footprint, using its full envelope even at the edges. */
    private static int roof(MountainField field, int x, int z, int r) {
        int cell = MegastructureLayout.CELL;
        int highest = Integer.MIN_VALUE;
        for (int u = Math.floorDiv(x - r + cell / 2, cell); u <= Math.floorDiv(x + r + cell / 2, cell); u++)
            for (int v = Math.floorDiv(z - r, cell); v <= Math.floorDiv(z + r, cell); v++) {
                var site = MegastructureLayout.site(field, u, v);
                if (site != null && Math.max(Math.abs(x - site.x()), Math.abs(z - site.z())) <= r + site.radius()
                        && CityDistrict.allowsMonument(field.seed(), site, field.randomized())) {
                    highest = Math.max(highest, site.base() + site.rise());
                }
            }
        return highest;
    }

    static int airFloor(MountainField field, int x, int z, int r) {
        int top = Math.max(field.sea(), roof(field, x, z, r));
        // Sample mountain relief once per sector, not once per chunk or per fragment.
        for (int i = -r; i <= r; i += 32)
            for (int j = -r; j <= r; j += 32) {
                top = Math.max(top, field.groundAt(x + i, z + j));
            }
        return top + 36;
    }

    private static void pillars(MountainField field, int x, int z, SplittableRandom random, List<Piece> out) {
        int count = random.nextInt(3, 7);
        for (int i = 0; i < 32 && out.size() < count; i++) {
            int cx = x + random.nextInt(-182, 183), cz = z + random.nextInt(-182, 183);
            // Alternate needle and massive shaft silhouettes, including within the same group.
            int radius = out.size() % 2 == 0 ? random.nextInt(17, 32) : random.nextInt(6, 15);
            int buffer = radius + 15;
            if (city(field, cx, cz, buffer) || roof(field, cx, cz, buffer) != Integer.MIN_VALUE)
                continue;
            boolean touches = false;
            for (Piece p : out) {
                if (Math.max(Math.abs(p.x() - cx), Math.abs(p.z() - cz)) < p.extent() + buffer)
                    touches = true;
            }
            if (touches)
                continue;
            int ground = Math.max(field.sea(), field.groundAt(cx, cz));
            int top = Math.min(field.bottom() + field.height() - CEILING_GAP, ground + random.nextInt(175, 455));
            if (top - ground >= 135) {
                long salt = Seeds.mix64(field.seed() ^ ((long) cx << 32) ^ Integer.toUnsignedLong(cz));
                var fault = PlanTuning.megaNature() ? Fracture.plan(salt, ground, top, radius) : null;
                out.add(new Pillar(cx, cz, top, radius, random.nextInt(40, 82), fault));
            }
        }
    }

    // Hollow, bevelled shafts, stepped crowns and occasional cantilevered collars.
    record Pillar(int x, int z, int top, int radius, int period, Fracture fault) implements Piece {
        @Override
        public int extent() {
            return radius + (fault == null ? 3 : 9);
        }

        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            for (int wx = x0; wx < x0 + 16; wx++)
                for (int wz = z0; wz < z0 + 16; wz++) {
                    int a = Math.abs(wx - x), b = Math.abs(wz - z);
                    int edge = Math.max(Math.max(a, b), (a + b) * 7 / 10);
                    int inset = radius - edge;
                    if (inset < -3)
                        continue;
                    int low = Math.max(field.bottom() + 1, field.groundAt(wx, wz) - 5);
                    int cap = top - Math.max(0, 4 - inset);
                    int split = fault == null ? low - 1 : fault.surface(wx - x, wz - z);
                    int gap = fault == null ? 0 : fault.gap;
                    if (inset >= 3) {
                        for (int y = Math.max(low, cap - 2); y <= cap; y++)
                            out.set(wx, y, wz, ROOF);
                        continue;
                    }
                    if (inset < 0) {
                        for (int y = top - 12; y >= low; y -= period) {
                            if (Math.abs(y - split) < gap)
                                continue;
                            out.set(wx, y, wz, FRAME);
                            if (y > low && Math.abs(y - 1 - split) >= gap)
                                out.set(wx, y - 1, wz, TRIM);
                        }
                        continue;
                    }
                    boolean groove = Math.min(a, b) % 7 < 2;
                    for (int y = low; y <= cap; y++) {
                        int distance = Math.abs(y - split);
                        if (distance < gap)
                            continue;
                        if (gap > 0 && distance <= gap + 1) {
                            out.set(wx, y, wz, distance == gap ? DARK : TRIM);
                            continue;
                        }
                        int band = Math.floorMod(top - y - 12, period);
                        int slot = band <= 2 ? TRIM : groove ? FRAME : WALL;
                        if (inset == 0 && groove && band == 3)
                            slot = BACKING_LIGHT;
                        out.set(wx, y, wz, slot);
                    }
                }
            if (fault != null)
                fault.draw(x, z, x0, z0, out);
        }
    }

    /** Fragments are inert blocks of the column, independent of neighbouring chunks. */
    record Chip(int dx, int dy, int dz, int size, int slot) {}
    record Fracture(int height, int gap, double slopeX, double slopeZ, long seed, List<Chip> chips) {
        static Fracture plan(long seed, int ground, int top, int radius) {
            var rand = new SplittableRandom(seed);
            if (rand.nextInt(100) >= 43)
                return null;
            int height = ground + (int) ((top - ground) * rand.nextDouble(.36, .64));
            int gap = rand.nextInt(10, 21), count = rand.nextInt(10, 24);
            double a = rand.nextDouble(Math.TAU), slope = rand.nextDouble(.21, .54);
            var chips = new ArrayList<Chip>();
            for (int j = 0; j < count; j++) {
                double angle = j * Math.TAU / count + rand.nextDouble(-.22, .22);
                double distance = radius + rand.nextDouble(-3, 5);
                int size = rand.nextInt(1, Math.min(5, gap / 4 + 1));
                chips.add(new Chip((int) Math.round(distance * Math.cos(angle)), rand.nextInt(-gap / 2, gap / 2 + 1),
                        (int) Math.round(distance * Math.sin(angle)), size,
                        j % 4 == 0           ? TRIM
                                : j % 2 == 0 ? FRAME
                                             : WALL));
            }
            return new Fracture(height, gap, slope * Math.cos(a), slope * Math.sin(a), seed, List.copyOf(chips));
        }

        int surface(int dx, int dz) {
            int step = Math.floorMod(Seeds.mix64(seed ^ dx * 1237L ^ dz * 3803L), 7) - 3;
            return height + (int) Math.round(dx * slopeX + dz * slopeZ) + step;
        }

        void draw(int x, int z, int x0, int z0, Writer out) {
            for (var chip : chips) {
                int cx = x + chip.dx, cz = z + chip.dz, r = chip.size;
                if (cx + r < x0 || cx - r >= x0 + 16 || cz + r < z0 || cz - r >= z0 + 16)
                    continue;
                int cy = surface(chip.dx, chip.dz) + chip.dy;
                for (int dx = -r; dx <= r; dx++)
                    for (int dz = -r; dz <= r; dz++) {
                        int wx = cx + dx, wz = cz + dz;
                        if (wx < x0 || wx >= x0 + 16 || wz < z0 || wz >= z0 + 16)
                            continue;
                        int split = surface(wx - x, wz - z);
                        for (int dy = -r; dy <= r; dy++) {
                            if (Math.abs(dy + dx + dz) > r + 1 || Math.abs(cy + dy - split) >= gap - 1)
                                continue;
                            out.set(wx, cy + dy, wz, chip.slot);
                        }
                    }
            }
        }
    }

    private static void crystals(MountainField field, int x, int z, SplittableRandom random, List<Piece> out) {
        x += random.nextInt(-101, 102);
        z += random.nextInt(-101, 102);
        if (city(field, x, z, 112))
            return;
        int floor = airFloor(field, x, z, 112) + random.nextInt(32);
        int half = Math.min(random.nextInt(77, 122), (field.bottom() + field.height() - CEILING_GAP - floor) / 2);
        if (half < 60)
            return;
        int y = floor + half;
        out.add(new Crystal(x, y, z, half, random.nextInt(18, 33), random.nextInt(-15, 16), random.nextInt(-15, 16)));
        int count = random.nextInt(4, 8);
        double start = random.nextDouble(Math.TAU);
        for (int i = 0; i < count; i++) {
            double angle = start + i * Math.TAU / count + random.nextDouble(-.18, .18);
            double c = Math.cos(angle), s = Math.sin(angle);
            int distance = random.nextInt(29, 60), lean = random.nextInt(11, 29);
            out.add(new Crystal(x + (int) (c * distance), y + random.nextInt(-half / 4, half / 4 + 1),
                    z + (int) (s * distance), random.nextInt(34, half * 3 / 4 + 1), random.nextInt(7, 18),
                    (int) (c * lean), (int) (s * lean)));
        }
    }

    /** Double-ended hexagonal prisms. Each facet follows the tilted axis through both tips. */
    record Crystal(int x, int y, int z, int half, int radius, int leanX, int leanZ) implements Piece {
        @Override
        public int extent() {
            return (int) Math.ceil(radius * 1.16) + Math.max(Math.abs(leanX), Math.abs(leanZ));
        }

        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            for (int dy = -half; dy <= half; dy++) {
                double t = (double) dy / half;
                double cx = x + t * leanX, cz = z + t * leanZ;
                double r = Math.max(1, radius * Math.min(1, (1 - Math.abs(t)) * 2.95));
                int x1 = Math.min(x0 + 15, (int) Math.floor(cx + r));
                int z1 = Math.min(z0 + 15, (int) Math.floor(cz + 1.16 * r));
                for (int wx = Math.max(x0, (int) Math.ceil(cx - r)); wx <= x1; wx++) {
                    double dx = wx - cx;
                    for (int wz = Math.max(z0, (int) Math.ceil(cz - 1.16 * r)); wz <= z1; wz++) {
                        double dz = wz - cz;
                        double slope = .8660254 * Math.abs(dz) + .5 * Math.abs(dx);
                        double edge = Math.max(slope, Math.abs(dx));
                        if (edge > r)
                            continue;
                        int slot;
                        if (edge <= 1.5)
                            slot = dy % 12 == 0 ? BACKING_LIGHT : ACCENT;
                        else if (edge < r - 2.5)
                            continue;
                        else if (Math.abs(Math.abs(dx) - slope) < 1.2 || Math.abs(dx) < 1)
                            slot = TRIM;
                        else if (edge > slope)
                            slot = GLASS;
                        else
                            slot = dx * dz > 0 ? WALL : FRAME;
                        out.set(wx, y + dy, wz, slot);
                    }
                }
            }
        }
    }

    private static void ribbon(MountainField field, int x, int z, SplittableRandom random, List<Piece> out) {
        x += random.nextInt(-12, 13);
        z += random.nextInt(-12, 13);
        if (city(field, x, z, 208))
            return;
        int y = airFloor(field, x, z, 208) + 74 + random.nextInt(40);
        if (y + 74 > field.bottom() + field.height() - CEILING_GAP)
            return;
        double angle = random.nextDouble(Math.TAU), phase = random.nextDouble(Math.TAU);
        double c = Math.cos(angle), s = Math.sin(angle);
        int half = random.nextInt(18, 24), lanes = random.nextInt(3, 5);
        for (int i = -half; i <= half; i++) {
            // The cross-axis winds around the carrier curve. As the band turns edge-on,
            // the same lanes change from a broad horizontal train to a vertical curtain.
            double along = 8 * i, twist = phase + along * .022;
            double bend = 32 * Math.sin(phase + along * .016);
            double rise = 34 * Math.cos(phase + along * .019);
            for (int j = -lanes; j <= lanes; j++) {
                if (random.nextInt(100) < (Math.abs(j) == lanes ? 36 : 11))
                    continue;
                double side = bend + 8 * j * Math.cos(twist);
                int px = x + (int) Math.round(c * along - s * side);
                int pz = z + (int) Math.round(s * along + c * side);
                int py = y + (int) Math.round(rise + 8 * j * Math.sin(twist));
                int radius = random.nextInt(1, 5);
                int slot = j == 0 ? ACCENT : Math.abs(j) == lanes ? FRAME : j < 0 ? DARK : WALL;
                out.add(new Fragment(px, py, pz, radius, slot));
            }
        }
    }

    record Fragment(int x, int y, int z, int extent, int material) implements Piece {
        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            for (int wx = Math.max(x0, x - extent); wx <= Math.min(x0 + 15, x + extent); wx++)
                for (int wz = Math.max(z0, z - extent); wz <= Math.min(z0 + 15, z + extent); wz++) {
                    for (int wy = y - extent; wy <= y + extent; wy++)
                        out.set(wx, wy, wz, material);
                }
        }
    }
}
