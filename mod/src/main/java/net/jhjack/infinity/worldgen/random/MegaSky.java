package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;
import static net.jhjack.infinity.worldgen.random.MegaLandforms.*;

/** Independent, airborne formations. The original ground layer keeps its random stream. */
final class MegaSky {
    private MegaSky() {}
    private static final Kind[] KINDS = {Kind.DNA, Kind.CHAIN, Kind.METEOR, Kind.NEBULA};
    private static final int COMPACT_RADIUS = 88;

    static Sector plan(MountainField field, Sector primary) {
        long seed = Seeds.mix64(primary.seed() ^ 0x53a47896c40f12b3L);
        var rng = new SplittableRandom(seed);
        Kind kind = KINDS[rng.nextInt(KINDS.length)];
        if (PlanTuning.megaNature()) {
            var extra = MegaNature.select(seed);
            if (extra != null)
                return natural(field, primary, seed, extra, rng);
        }
        int r = switch (kind) {
            case DNA -> 42;
            case CHAIN -> 30;
            case METEOR -> 148;
            case NEBULA -> 156;
            default -> throw new AssertionError(kind);
        };
        int top = field.bottom() + field.height() - 3;
        int required = switch (kind) {
            case DNA -> 202;
            case CHAIN -> 186;
            case METEOR -> 147;
            default -> 160;
        };
        List<Piece> parts = new ArrayList<>();
        if (field.height() == CityDistrict.HEIGHT) {
            boolean bounded = kind == Kind.METEOR || kind == Kind.NEBULA;
            var site = lowestGap(field, primary, rng, r, required, bounded);
            // A full 300-block footprint too often clears several towers at once. Keep
            // some high panoramas but try a smaller opening in crowded valleys.
            if (bounded && (site == null || (site.clearance > 214 && rng.nextInt(5) != 0))) {
                var low = lowestGap(field, primary, rng, COMPACT_RADIUS, 98, true);
                if (low != null && (site == null || low.clearance < site.clearance))
                    site = low;
            }
            if (site != null) {
                switch (kind) {
                    case DNA ->
                        parts.add(new Helix(site.x, site.y, site.z, Math.min(top - site.y, rng.nextInt(241, 358)),
                                rng.nextInt(24, 38), rng.nextInt(104, 148), rng.nextDouble(Math.TAU)));
                    case CHAIN -> chain(site, top, rng, parts);
                    case METEOR -> meteor(site, rng, parts);
                    case NEBULA -> nebula(site, rng, parts);
                    default -> throw new AssertionError(kind);
                }
            }
        }
        return new Sector(primary.u(), primary.v(), seed, kind, List.copyOf(parts));
    }

    private static Sector natural(MountainField field, Sector primary, long seed, Kind kind, SplittableRandom rng) {
        List<Piece> pieces = List.of();
        if (field.height() == CityDistrict.HEIGHT) {
            int radius = rng.nextInt(113, 156);
            int height = rng.nextInt(195, 276);
            var site = lowestGap(field, primary, rng, radius, height, true);
            if (site == null) {
                radius = 94;
                height = 175;
                site = lowestGap(field, primary, rng, radius, height, true);
            }
            if (site != null) {
                var m = MegaNature.make(kind, seed, radius, height);
                int offset = rng.nextInt(0, Math.max(1, height - m.height() + 1));
                pieces = List.of(new Giant(site.x, site.y + offset, site.z, m));
            }
        }
        return new Sector(primary.u(), primary.v(), seed, kind, pieces);
    }

    record Giant(int x, int y, int z, Growth.Model model) implements Piece {
        @Override
        public int extent() {
            return model.radius();
        }
        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            model.paint(x, y, z, x0, z0, (wx, wy, wz, role) -> out.set(wx, wy, wz, switch (role) {
                case Growth.BODY -> WALL;
                case Growth.VEIN -> FRAME;
                case Growth.TIP -> TRIM;
                case Growth.SEED -> ACCENT;
                default -> throw new IllegalStateException("unknown growth role");
            }));
        }
    }

    private record Gap(int x, int y, int z, int clearance, boolean compact) {
        void orb(List<Piece> out, int dx, int dy, int dz, int r, int material) {
            if (compact) {
                dx = (int) Math.round(dx * .55);
                dy = (int) Math.round(dy * .55);
                dz = (int) Math.round(dz * .55);
                r = Math.max(1, (int) Math.round(r * .7));
            }
            out.add(new Orb(x + dx, y + dy, z + dz, r, material));
        }
    }

    /** Prefer a low, visible opening between buildings. Raised sites clear the entire first layer. */
    private static Gap lowestGap(
            MountainField field, Sector primary, SplittableRandom rng, int r, int required, boolean bounded) {
        int top = field.bottom() + field.height() - 3;
        int maxY = top - required;
        int x0 = primary.u() * SIZE, z0 = primary.v() * SIZE;
        Gap best = null;
        int score = Integer.MAX_VALUE;
        for (int i = 0; i < 9; i++) {
            int x = x0 + rng.nextInt(r, SIZE - r), z = z0 + rng.nextInt(r, SIZE - r);
            if (city(field, x, z, r))
                continue;
            int floor = airFloor(field, x, z, r);
            int skyMin = Integer.MAX_VALUE, skyMax = Integer.MIN_VALUE;
            for (Piece p : primary.pieces()) {
                if (Math.max(Math.abs(x - p.x()), Math.abs(z - p.z())) > r + p.extent())
                    continue;
                if (p instanceof Pillar pillar)
                    floor = Math.max(floor, pillar.top() + 20);
                if (p instanceof Crystal crystal) {
                    skyMin = Math.min(skyMin, crystal.y() - crystal.half());
                    skyMax = Math.max(skyMax, crystal.y() + crystal.half());
                }
                if (p instanceof Fragment block) {
                    skyMin = Math.min(skyMin, block.y() - block.extent());
                    skyMax = Math.max(skyMax, block.y() + block.extent());
                }
            }
            // Only the meteor and nebula have a fixed upper envelope and can pass below.
            if (!bounded || floor + required + 14 > skyMin)
                floor = Math.max(floor, skyMax + 20);
            if (floor > maxY)
                continue;
            int distance = floor - Math.max(field.sea(), field.groundAt(x, z));
            if (distance < score) {
                score = distance;
                best = new Gap(x, floor, z, distance, r == COMPACT_RADIUS);
                if (distance < 58)
                    break;
            }
        }
        return best;
    }

    /** Two contrasting backbones with bi-coloured base pairs normal to the vertical axis. */
    record Helix(int x, int y, int z, int height, int radius, int pitch, double phase) implements Piece {
        @Override
        public int extent() {
            return radius + 5;
        }

        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            for (int h = 0; h <= height; h++) {
                double angle = phase + h * Math.TAU / pitch;
                double c = Math.cos(angle), s = Math.sin(angle);
                double dx = radius * c, dz = radius * s;
                int band = h % 12;
                for (int sign = -1; sign <= 1; sign += 2) {
                    int slot = band < 3 ? TRIM : sign > 0 ? WALL : FRAME;
                    disc(out, x0, z0, x + sign * dx, y + h, z + sign * dz, 4.35, slot);
                }
                if (band > 2)
                    continue;
                int index = h / 12;
                for (int t = -radius + 3; t <= radius - 3; t++) {
                    int slot = Math.abs(t) < 2 ? BACKING_LIGHT
                            : (index & 1) == 0 ? (t > 0 ? ACCENT : DARK)
                                               : (t > 0 ? ROOF : RETURN);
                    disc(out, x0, z0, x + t * c, y + h, z + t * s, 1.75, slot);
                }
            }
        }
    }

    private static void chain(Gap site, int top, SplittableRandom random, List<Piece> out) {
        int radius = random.nextInt(13, 22), tube = random.nextInt(4, 7);
        int straight = random.nextInt(14, 25);
        int half = radius + tube + straight;
        int spacing = 2 * (straight + radius - tube - 1);
        // Thread each elongated oval through its predecessor in the perpendicular plane.
        boolean turned = random.nextBoolean();
        for (int y = top - half; y >= site.y + half; y -= spacing) {
            out.add(new Link(site.x, y, site.z, radius, tube, straight, turned));
            turned = !turned;
        }
    }

    record Link(int x, int y, int z, int radius, int tube, int straight, boolean turned) implements Piece {
        @Override
        public int extent() {
            return radius + tube;
        }
        @Override
        public boolean intersects(int x0, int z0) {
            int a = turned ? tube : extent(), b = turned ? extent() : tube;
            return x + a >= x0 && x - a < x0 + 16 && z + b >= z0 && z - b < z0 + 16;
        }

        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            int half = straight + extent();
            int a = turned ? z0 - z : x0 - x, b = turned ? x0 - x : z0 - z;
            for (int h = -half; h <= half; h++) {
                int end = Math.max(0, Math.abs(h) - straight);
                for (int u = Math.max(-extent(), a); u <= Math.min(extent(), a + 15); u++) {
                    double d = Math.sqrt(u * u + end * end) - radius;
                    if (Math.abs(d) > tube)
                        continue;
                    for (int v = Math.max(-tube, b); v <= Math.min(tube, b + 15); v++) {
                        if (d * d + v * v > tube * tube)
                            continue;
                        int slot = Math.abs(h) < 3 ? TRIM : d < -2 ? DARK : turned ? FRAME : WALL;
                        if (h == 0 && d > tube - 2)
                            slot = BACKING_LIGHT;
                        out.set(x + (turned ? v : u), y + h, z + (turned ? u : v), slot);
                    }
                }
            }
        }
    }

    private static void meteor(Gap site, SplittableRandom random, List<Piece> out) {
        double angle = random.nextDouble(Math.TAU), c = Math.cos(angle), s = Math.sin(angle);
        double slope = random.nextDouble(.22, .45);
        int radius = random.nextInt(18, 27);
        // The irregular, faceted head leads a bundle of diverging streams of smaller embers.
        int y = radius + 7;
        site.orb(out, -(int) (c * 100), y, -(int) (s * 100), radius, DARK);
        for (int j = -3; j <= 3; j++) {
            for (int i = 12; i < 222 - Math.abs(j) * 13; i += random.nextInt(4, 10)) {
                double width = i / 222.0;
                double side = j * (3.1 + width * 4) + Math.sin(i * .057 + j) * 2 + random.nextDouble(-1.5, 1.5);
                int x = (int) (c * (i - 100) - s * side);
                int z = (int) (s * (i - 100) + c * side);
                int h = y + (int) (slope * i + Math.cos(j * 2 + i * .038) * 6) + random.nextInt(-3, 4);
                int size = Math.max(1, (int) ((8 - Math.abs(j)) * (1 - width)) + random.nextInt(-1, 2));
                int slot = j == 0 ? ACCENT : Math.abs(j) >= 2 ? TRIM : GLASS;
                site.orb(out, x, h, z, size, slot);
            }
        }
    }

    private static void nebula(Gap site, SplittableRandom random, List<Piece> out) {
        int arms = random.nextInt(2, 5), radius = random.nextInt(116, 141);
        double lean = random.nextDouble(.22, .47), heading = random.nextDouble(Math.TAU);
        double c = Math.cos(heading), s = Math.sin(heading);
        int center = 79;
        site.orb(out, 0, center, 0, 14, ACCENT);
        // Increase angular resolution with distance so the arm tips remain visible.
        for (int j = 0; j < arms; j++) {
            for (double t = 0; t <= 1; t += .005) {
                double distance = 11 + (radius - 11) * t;
                double angle = j * Math.TAU / arms + 6.6 * Math.sqrt(t);
                double radial = distance + random.nextDouble(-6, 6);
                double u = radial * Math.cos(angle), v = radial * Math.sin(angle);
                int x = (int) (u * c - v * s);
                int z = (int) (u * s + v * c);
                int y = center + (int) (v * lean) + random.nextInt(-6, 7);
                int size = random.nextInt(1, 6) + (t < .35 ? 1 : 0);
                int slot = random.nextInt(8) == 0 ? ACCENT : j % 2 == 0 ? FRAME : GLASS;
                site.orb(out, x, y, z, size, slot);
            }
        }
    }

    record Orb(int x, int y, int z, int extent, int material) implements Piece {
        @Override
        public void draw(MountainField field, int x0, int z0, Writer out) {
            if (material == DARK) {
                // Coarse chipped facets and intermittent hot seams on a rocky meteor shell.
                for (int wx = x0; wx < x0 + 16; wx++)
                    for (int wz = z0; wz < z0 + 16; wz++) {
                        int a = Math.abs(wx - x), b = Math.abs(wz - z);
                        for (int h = -extent; h <= extent; h++) {
                            int d = a * a + b * b + h * h + Math.abs(a - b - h) * 2;
                            if (d > extent * extent || d < (extent - 3) * (extent - 3))
                                continue;
                            int crack = Math.floorMod(wx * 3 + wz * 2 + h + a * b / 11, 37);
                            out.set(wx, y + h, wz, crack < 2 ? BACKING_LIGHT : crack < 6 ? TRIM : DARK);
                        }
                    }
                return;
            }
            for (int h = -extent; h <= extent; h++) {
                double radius = Math.sqrt(extent * extent - h * h);
                int slot = h == extent && material == ACCENT ? BACKING_LIGHT : material;
                disc(out, x0, z0, x, y + h, z, radius, slot);
            }
        }
    }

    private static void disc(Writer out, int x0, int z0, double x, int y, double z, double radius, int slot) {
        if (x + radius < x0 || x - radius >= x0 + 16 || z + radius < z0 || z - radius >= z0 + 16)
            return;
        int z1 = Math.min(z0 + 15, (int) Math.floor(z + radius));
        int x1 = Math.min(x0 + 15, (int) Math.floor(x + radius));
        for (int wx = Math.max(x0, (int) Math.ceil(x - radius)); wx <= x1; wx++)
            for (int wz = Math.max(z0, (int) Math.ceil(z - radius)); wz <= z1; wz++) {
                double dx = wx - x, dz = wz - z;
                if (dx * dx + dz * dz <= radius * radius)
                    out.set(wx, y, wz, slot);
            }
    }
}
