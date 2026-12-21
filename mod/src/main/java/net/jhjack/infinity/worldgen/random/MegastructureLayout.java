package net.jhjack.infinity.worldgen.random;

/**
 * Pure world-coordinate layout. Each site and all of its foundations fit in one 14x14 chunk cell.
 * Sampling a chunk never asks a neighbour to load or depends on generation order.
 */
public final class MegastructureLayout {
    public static final int CELL = 224;
    public static final int EMPTY = CityColumn.EMPTY, BODY = CityColumn.WALL, RIB = CityColumn.FRAME,
            EDGE = CityColumn.TRIM, WINDOW = CityColumn.GLASS, LAMP = CityColumn.LAMP;
    public enum Kind { GATE, ORRERY, ZIGGURAT, COOLING_TOWER, BASILICA, SKYBRIDGE }
    private static final Kind[] KINDS = Kind.values();
    private MegastructureLayout() {}

    public static Site at(MountainField field, int blockX, int blockZ) {
        return site(field, Math.floorDiv(blockX + CELL / 2, CELL), Math.floorDiv(blockZ, CELL));
    }

    public static Site site(MountainField field, int u, int v) {
        long s = Seeds.mix64(field.seed() + u * 0x9E3779B97F4A7C15L + v * 0xC2B2AE3D27D4EB4FL);
        boolean entrance = !field.randomized() && u == 0 && v == 0;
        boolean rear = !field.randomized() && u == 0 && v == -1;
        Kind kind = entrance ? Kind.GATE : rear ? Kind.ORRERY : KINDS[Math.floorMod(s, KINDS.length)];
        int x = u * CELL + (entrance || rear ? 0 : Math.floorMod(s >>> 7, 51) - 25);
        int z = v * CELL + CELL / 2 + (entrance || rear ? 0 : Math.floorMod(s >>> 15, 49) - 24);
        int radius = entrance ? 67 : rear ? 59 : 43 + Math.floorMod(s >>> 22, 29);
        boolean rotated = !entrance && !rear && (s & 256) != 0;
        int center = field.groundAt(x, z);
        int ledge = Math.max(center + 2, field.sea() + 3);
        // A colonnade on a hillside gets a small retaining wall on the low side. Never build
        // cliffs of filler through the whole mountain, or clip the crown at the height limit.
        int target = switch (kind) {
            case GATE -> radius * 11 / 4;
            case ORRERY -> radius * 12 / 5;
            case ZIGGURAT -> radius * 7 / 4;
            case COOLING_TOWER -> radius * 16 / 5;
            case BASILICA -> radius * 9 / 4;
            case SKYBRIDGE -> radius * 3;
        };
        int rise = Math.min(target, field.bottom() + field.height() - ledge - 8);
        if (center < field.sea() - 15 || rise < radius * 7 / 5) return null;
        return new Site(kind, s, x, z, radius, ledge, rise, rotated);
    }

    public record Site(Kind kind, long seed, int x, int z, int radius, int base, int rise, boolean rotated) {
        public Column column(int wx, int wz) {
            int dx = wx - x, dz = wz - z;
            if (Math.max(Math.abs(dx), Math.abs(dz)) > radius) return null;
            return rotated ? new Column(this, -dz, dx) : new Column(this, dx, dz);
        }
    }

    public static final class Column {
        private final Site site;
        private final int x, z, ax, az, r, h, square;
        private final double radial, angle;

        private Column(Site site, int x, int z) {
            this.site = site;
            this.x = x;
            this.z = z;
            ax = Math.abs(x);
            az = Math.abs(z);
            r = site.radius();
            h = site.rise();
            square = Math.max(ax, az);
            radial = Math.sqrt(x * x + z * z);
            angle = Math.atan2(z, x) / (Math.PI * 2);
        }

        /** Position of a rib within a repeating ring, measured in blocks. */
        private double spoke(int repeats) {
            double phase = angle * repeats;
            return Math.abs(phase - Math.rint(phase)) * 2 * Math.PI * radial / repeats;
        }

        public boolean supported() { return block(0) != EMPTY; }

        public int block(int y) {
            if (y < 0 || y > h) return EMPTY;
            return switch (site.kind()) {
                case GATE -> gate(y);
                case ORRERY -> orrery(y);
                case ZIGGURAT -> ziggurat(y);
                case COOLING_TOWER -> coolingTower(y);
                case BASILICA -> basilica(y);
                case SKYBRIDGE -> skybridge(y);
            };
        }

        // Two hollow tapered pylons around a vaulted opening. The crown has a circular oculus.
        private int gate(int y) {
            if (az > r * .32) return EMPTY;
            int spring = h * 51 / 100, span = r * 51 / 100;
            int outer = r - 5 - y / 22;
            int arcY = Math.max(0, y - spring);
            // On a high mountain fit the arch below the oculus, even at minimum headroom.
            double scale = span / (h * .72 - spring);
            double arc = ax * ax + arcY * arcY * Math.max(.68, scale * scale);
            if (arc < span * span) return EMPTY;
            int depth = r / 4 - y / 38;
            if (y < 5 && ax >= span - 2 && az <= depth + 4) return y == 4 ? EDGE : BODY;
            if (ax > outer + 3 || az > depth + 3) return EMPTY;
            int eyeY = y - h * 86 / 100;
            int eye = x * x + eyeY * eyeY;
            int hole = Math.min(r / 7, h / 10);
            if (eye < hole * hole) return EMPTY;
            if (eye <= (hole + 3) * (hole + 3)) return eye <= (hole + 1) * (hole + 1) ? LAMP : RIB;
            int lintel = h - Math.min(11, h / 9);
            if (y > lintel && ax < outer - 8) return EMPTY;
            if (y < 12 && Math.abs(ax - (span + outer) / 2) <= 3) return EMPTY;
            if (arc < (span + 4) * (span + 4) && az <= depth + 2) return arcY > 3 && ax % 13 == 0 ? LAMP : RIB;
            if (y % 24 < 3 || y == lintel) return y % 24 == 1 ? EDGE : RIB;
            if (ax >= outer - 2 || (ax >= span && ax <= span + 2)) return RIB;
            if (az < depth - 2) return y % 12 == 0 && ax < outer ? BODY : EMPTY;
            if (ax % 8 < 2) return EDGE;
            if (az > depth || ax > outer) return EMPTY;
            if (y > spring + 21 || y % 12 < 4) return BODY;
            return ax % 8 == 4 && y % 12 == 9 ? LAMP : WINDOW;
        }

        // A glazed sphere inside two inclined, intersecting orbital rings on a stepped pedestal.
        private int orrery(int y) {
            double aspect = Math.min(1.0, (h - 9) / (2.05 * r));
            int center = Math.min(h * 61 / 100, h - (int) Math.ceil(r * aspect * .95) - 3);
            double dy = (y - center) / aspect;
            double length2 = radial * radial + dy * dy;
            double size = r * .46;
            if (y < 8 && radial <= r * .72 - y) return y % 3 == 0 ? EDGE : BODY;
            if (y < center && radial <= r * .24 + Math.max(0, 20 - y) * .75) {
                if (radial < r * .18 && y % 11 != 0) return EMPTY;
                return y % 11 < 2 ? EDGE : spoke(8) < 1.6 ? RIB : WINDOW;
            }
            if (Math.abs(length2 - size * size) <= 3.4 * size) {
                if (spoke(12) < 1.25 || Math.abs(dy) < 2) return RIB;
                return y % 10 == 0 ? LAMP : WINDOW;
            }
            if (Math.abs(dy) < 1.1 && radial <= size + 6) return EDGE;
            if (radial <= 2 && Math.abs(dy) <= size) return LAMP;
            // Equatorial axles meet each tilted ring exactly where it crosses the horizontal.
            if (Math.abs(y - center) <= 1 && radial < r * .94
                    && (Math.abs(.56 * x - .22 * z) <= 1.15 || Math.abs(.5 * z + .34 * x) <= 1.15)) return EDGE;
            if (Math.abs(length2 - r * r * .89) < 5 * r && Math.abs(dy - .56 * x + .22 * z) <= 2.5) {
                return Math.abs(dy - .56 * x + .22 * z) < .7 ? LAMP : RIB;
            }
            if (Math.abs(length2 - r * r * .61) < 4 * r && Math.abs(dy + .5 * z + .34 * x) <= 2.2) return EDGE;
            int deck = center - (int) (.55 * r * aspect);
            if (Math.abs(y - deck) <= 1 && radial <= r * .66
                    && (radial >= r * .58 || spoke(8) <= 2.5)) return EDGE;
            if (Math.abs(radial - r * .62) <= 2.25 && spoke(8) < 2.5 && y <= deck) {
                return y % 14 < 2 ? LAMP : RIB;
            }
            // Continuous meridian ring ties the legs and both orbital planes together.
            if (Math.abs(length2 - r * r * .89) <= 4 * r && (ax <= 2 || az <= 2)) return RIB;
            return EMPTY;
        }

        private int ziggurat(int y) {
            int tier = Math.max(8, h / 8);
            int limit = r - (y / tier) * (r - 10) / 8;
            if (square > limit) return EMPTY;
            int fromEdge = limit - square;
            int band = y % tier;
            if (y == h || band <= 1) return band == 0 ? RIB : EDGE;
            if (fromEdge < 3 && (ax < 4 || az < 4)) return EMPTY;
            if (fromEdge <= 2 && Math.min(ax, az) % 7 <= 2) return band == tier - 2 ? LAMP : RIB;
            if (fromEdge <= 6 && band >= tier - 3) return BODY;
            if (fromEdge == 6 || fromEdge == 7) return Math.min(ax, az) % 9 < 4 ? WINDOW : BODY;
            if (square < 7) return band == 4 ? LAMP : EDGE;
            return EMPTY;
        }

        // An open hyperboloid with two interlaced families of straight-looking diagonal ribs.
        private int coolingTower(int y) {
            double t = (double) y / h;
            double neck = .32 + 1.53 * (t - .59) * (t - .59);
            double distance = radial - r * neck;
            if (y < 5 && radial < r * .92) return y == 4 ? EDGE : BODY;
            if (y >= h - 5 && Math.abs(distance) <= 5) return y == h - 3 ? LAMP : EDGE;
            if (y % 19 <= 1 && distance <= 4 && distance >= -7) return RIB;
            if (Math.abs(distance) > 2.6) return EMPTY;
            double left = angle * 18 + y / 26.0;
            double right = angle * 18 - y / 26.0;
            boolean a = Math.abs(left - Math.rint(left)) < .126;
            boolean b = Math.abs(right - Math.rint(right)) < .126;
            if (a && b) return LAMP;
            if (a || b) return y < h / 4 ? RIB : EDGE;
            if (y < 14 || Math.abs(distance) > 2) return EMPTY;
            return WINDOW;
        }

        private int basilica(int y) {
            int eave = h * 42 / 100;
            if (y < 7 && radial < r - y) return y % 3 == 0 ? EDGE : BODY;
            if (y < eave && radial < r * .91) {
                if ((Math.abs(radial - r * .81) < 3 || Math.abs(radial - r * .49) < 3)
                        && spoke(20) < 2.6) return y % 15 < 2 ? EDGE : RIB;
                if (radial < 7) return radial < 3 ? LAMP : RIB;
                if (y == eave / 2 && radial > r * .46) return BODY;
                return EMPTY;
            }
            if (y >= eave && y < eave + 5 && radial < r * .9) return y == eave + 1 ? LAMP : EDGE;
            if (y < eave + 5) return EMPTY;
            double t = (y - eave - 5) / (h * .41);
            double below = (y - eave - 6) / (h * .41);
            if (below >= 1) return radial < (y < h - 8 ? 5 : 2) ? (y == h ? LAMP : RIB) : EMPTY;
            // Include the rim of the preceding slice. A thin circle alone leaves air gaps at the pole.
            double roof = r * .82 * Math.sqrt(Math.max(0, 1 - t * t));
            if (radial < roof - 3 || radial > r * .82 * Math.sqrt(1 - below * below) + 3) return EMPTY;
            if (spoke(16) < 1.7) return EDGE;
            return y % 9 == 0 ? RIB : WINDOW;
        }

        private int skybridge(int y) {
            int axis = r * 65 / 100;
            int width = r / 4 - y / 39;
            int edge = Math.max(Math.abs(ax - axis), az);
            int band = y % 12;
            if (edge <= width + 2) {
                if (y < 11 && Math.abs(ax - axis) < 3) return EMPTY;
                if (y >= h - 3 || band <= 1) return band == 0 ? EDGE : BODY;
                if (Math.abs(ax - axis) >= width - 2 && az >= width - 2) return RIB;
                if (edge == width) return band == 2 ? LAMP
                        : az == width ? CityColumn.WINDOW_X : CityColumn.WINDOW_Z;
                if (edge < 3) return RIB;
                return EMPTY;
            }
            if (ax >= axis || az > 10) return EMPTY;
            int dy = Math.floorMod(y - h / 5, Math.max(36, h / 3));
            if (y < h / 5 || dy > 14) return EMPTY;
            if (dy < 2 || dy > 12) return EDGE;
            if (az >= 9 && Math.abs(Math.abs(Math.floorMod(ax, 22) - 11) - dy + 1) <= 1)
                return dy == 2 ? LAMP : RIB;
            return az == 8 ? CityColumn.WINDOW_X : EMPTY;
        }
    }
}
