package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static java.lang.Math.*;

/**
 * Deterministic brush strokes for porous rocks, torn membranes, paths and branching growths.
 * Models are planned once in local coordinates. Only a clipped 16 x 16 window is rasterised;
 * a negative role punches a hole in this model, never in the actual world.
 */
class Growth {
    static final int CUT = -1, BODY = 1, VEIN = 2, TIP = 3, SEED = 4;
    static final V O = new V(0, 0, 0);

    record V(double x, double y, double z) {
        V add(V b) {
            return new V(x + b.x, y + b.y, z + b.z);
        }
        V add(double u, double v, double w) {
            return new V(x + u, y + v, z + w);
        }
        V sub(V b) {
            return new V(x - b.x, y - b.y, z - b.z);
        }
        V mul(double t) {
            return new V(t * x, t * y, t * z);
        }
        V to(V b, double t) {
            return add((b.x - x) * t, (b.y - y) * t, (b.z - z) * t);
        }
        V turn(double c, double s) {
            return new V(x * c - z * s, y, x * s + z * c);
        }
    }
    static V p(double x, double y, double z) {
        return new V(x, y, z);
    }
    static V up(double y) {
        return new V(0, y, 0);
    }
    static V polar(double angle, double radius, double height) {
        return new V(radius * cos(angle), height, radius * sin(angle));
    }
    static V cubic(V a, V b, V c, V d, double t) {
        double v = 1 - t;
        return a.mul(v * v * v).add(b.mul(3 * v * v * t)).add(c.mul(3 * v * t * t)).add(d.mul(t * t * t));
    }

    private final SplittableRandom random;
    private final List<Part> parts = new ArrayList<>();
    private final double cosYaw, sinYaw;
    final double phase;
    final int hand;

    Growth(long seed) {
        random = new SplittableRandom(seed);
        double yaw = random.nextDouble(TAU);
        cosYaw = cos(yaw);
        sinYaw = sin(yaw);
        phase = random.nextDouble(TAU);
        hand = random.nextBoolean() ? 1 : -1;
    }
    double d(double lo, double hi) {
        return lo + (hi - lo) * random.nextDouble();
    }
    double signed(double k) {
        return d(-k, k);
    }
    boolean chance(double p) {
        return random.nextDouble() < p;
    }
    int n(int lo, int hi) {
        return random.nextInt(lo, hi + 1);
    }
    V jitter(double xz, double y) {
        return p(signed(xz), signed(y), signed(xz));
    }
    private V turn(V a) {
        return a.turn(cosYaw, sinYaw);
    }

    // Spherical/capsule strokes and irregular ellipsoids. The zero thickness
    // path uses a face-connected one-voxel traversal instead of capsules.
    void thread(V a, V b, int role) {
        taper(a, b, 0, 0, role);
    }
    void rod(V a, V b, double r, int role) {
        taper(a, b, r, r, role);
    }
    void taper(V a, V b, double r, double t, int role) {
        parts.add(new Stroke(turn(a), turn(b), r, t, role));
    }
    void curve(V a, V b, V c, V end, double r, double t, int role) {
        V prev = a;
        for (int i = 1; i <= 12; i++) {
            V next = cubic(a, b, c, end, i / 12.);
            taper(prev, next, r + (t - r) * (i - 1) / 12., r + (t - r) * i / 12., role);
            prev = next;
        }
    }
    void orb(V a, double r, int role) {
        blob(a, r, r, r, role);
    }
    void blob(V a, double rx, double ry, double rz, int role) {
        parts.add(new Nodule(turn(a), p(rx, ry, rz), 0, 0, role));
    }
    void rock(V a, double rx, double ry, double rz, int role) {
        parts.add(new Nodule(turn(a), p(rx, ry, rz), d(.13, .30), d(0, TAU), role));
    }

    /** A vertical stack of individually bent, tapered strata. */
    void strata(V a, V b, double low, double high, int steps, double sway, int role) {
        double angle = d(0, TAU);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps, width = (low + (high - low) * t) * d(.91, 1.09);
            V center = a.to(b, t).add(polar(angle + t * 4, sway * sin(PI * t), 0));
            rock(center, width, abs(a.y - b.y) / steps * .85 + 1, width * d(.82, 1.1), i == steps ? TIP : role);
        }
    }

    /** Fit before placing. A model never ends abruptly on a sector or build-height boundary. */
    Model finish(int halfWidth, int maxHeight) {
        if (parts.isEmpty() || halfWidth < 2 || maxHeight < 3)
            throw new IllegalArgumentException("empty growth or invalid bounds");
        double min = Double.POSITIVE_INFINITY, max = -min, span = 0;
        for (var part : parts) {
            min = min(min, part.low());
            max = max(max, part.high());
            span = max(span, part.radius());
        }
        double scale = min((halfWidth - .51) / max(1, span), (maxHeight - 2.) / max(1, max - min));
        List<Part> fitted = new ArrayList<>(parts.size());
        for (var part : parts)
            fitted.add(part.transform(scale, .6 - min * scale));
        return new Model(halfWidth, min(maxHeight, (int) ceil((max - min) * scale) + 2), List.copyOf(fitted));
    }

    record Model(int radius, int height, List<Part> parts) {
        void paint(int x, int y, int z, int x0, int z0, SkyForms.Voxel out) {
            if (x + radius < x0 || z + radius < z0 || x - radius >= x0 + 16 || z - radius >= z0 + 16)
                return;
            var plot = new Window(x0 - x, z0 - z, height);
            for (Part b : parts)
                b.draw(plot);
            if (plot.cells == null)
                return;
            for (int j = plot.minIndex; j <= plot.maxIndex; j++) {
                int role = plot.cells[j];
                if (role > 0)
                    out.write(x0 + (j & 15), y + (j >> 8), z0 + ((j >> 4) & 15), role);
            }
        }
    }
    private static final class Window {
        final int x0, z0, x1, z1, height;
        byte[] cells;
        int minIndex = Integer.MAX_VALUE, maxIndex = -1;
        Window(int x, int z, int h) {
            x0 = x;
            z0 = z;
            x1 = x + 15;
            z1 = z + 15;
            height = h;
        }
        void set(int x, int y, int z, int role) {
            if (x < x0 || x > x1 || z < z0 || z > z1 || y < 0 || y >= height)
                return;
            if (cells == null)
                cells = new byte[height << 8];
            int j = (y << 8) + ((z - z0) << 4) + x - x0;
            cells[j] = (byte) role;
            minIndex = min(minIndex, j);
            maxIndex = max(maxIndex, j);
        }
    }
    sealed interface Part permits Stroke, Nodule {
        double radius();
        double low();
        double high();
        Part transform(double scale, double dy);
        void draw(Window w);
    }
    private static double span(V a) {
        return max(abs(a.x), abs(a.z));
    }
    private static int ir(double t) {
        return (int) floor(t + .5);
    }

    private record Stroke(V a, V b, double r, double s, int role) implements Part {
        public double radius() {
            return max(span(a) + r, span(b) + s);
        }
        public double low() {
            return min(a.y - r, b.y - s);
        }
        public double high() {
            return max(a.y + r, b.y + s);
        }
        public Part transform(double f, double dy) {
            return new Stroke(a.mul(f).add(0, dy, 0), b.mul(f).add(0, dy, 0), r * f, s * f, role);
        }
        public void draw(Window p) {
            double edge = max(r, s);
            if (max(a.x, b.x) + edge < p.x0 - 1 || min(a.x, b.x) - edge > p.x1 + 1 || max(a.z, b.z) + edge < p.z0 - 1
                    || min(a.z, b.z) - edge > p.z1 + 1)
                return;
            if (min(r, s) < .88)
                line(p);
            if (edge < .51)
                return;
            double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
            double inv = 1 / max(1e-12, dx * dx + dy * dy + dz * dz);
            int x0 = max(p.x0, (int) ceil(min(a.x - r, b.x - s))), x1 = min(p.x1, (int) floor(max(a.x + r, b.x + s)));
            int z0 = max(p.z0, (int) ceil(min(a.z - r, b.z - s))), z1 = min(p.z1, (int) floor(max(a.z + r, b.z + s)));
            int y0 = (int) ceil(min(a.y - r, b.y - s)), y1 = (int) floor(max(a.y + r, b.y + s));
            for (int z = z0; z <= z1; z++)
                for (int x = x0; x <= x1; x++) {
                    double u = x - a.x, w = z - a.z, proj = u * dx + w * dz;
                    // Intersect the XZ cylinder first. Long diagonal strokes otherwise
                    // examine an entire cubic bounding box.
                    double len = dx * dx + dz * dz;
                    int lo = y0, hi = y1;
                    if (len > 1e-8) {
                        double cross = dx * w - dz * u, q = edge * edge * len - cross * cross;
                        if (q < -.00001)
                            continue;
                        double mid = a.y + dy * proj / len, half = edge + abs(dy) * sqrt(max(0, q)) / len;
                        lo = max(lo, (int) ceil(mid - half));
                        hi = min(hi, (int) floor(mid + half));
                    }
                    for (int y = lo; y <= hi; y++) {
                        double v = y - a.y;
                        double t = clamp((proj + dy * v) * inv, 0., 1.);
                        double h = r + (s - r) * t, cx = u - t * dx, cz = w - t * dz, cy = v - t * dy;
                        if (cx * cx + cy * cy + cz * cz <= h * h)
                            p.set(x, y, z, role);
                    }
                }
        }
        // Visit the next nearest grid plane, breaking ties in a fixed order at corners.
        private void line(Window p) {
            int x = ir(a.x), y = ir(a.y), z = ir(a.z);
            int endX = ir(b.x), endY = ir(b.y), endZ = ir(b.z);
            int sx = Integer.compare(endX, x), sy = Integer.compare(endY, y), sz = Integer.compare(endZ, z);
            double dx = 1 / abs(b.x - a.x), dy = 1 / abs(b.y - a.y), dz = 1 / abs(b.z - a.z);
            double tx = (.5 + sx * (x - a.x)) * dx, ty = (.5 + sy * (y - a.y)) * dy, tz = (.5 + sz * (z - a.z)) * dz;
            while (true) {
                p.set(x, y, z, role);
                if (x == endX && y == endY && z == endZ)
                    break;
                if (x == endX)
                    tx = Double.POSITIVE_INFINITY;
                if (y == endY)
                    ty = Double.POSITIVE_INFINITY;
                if (z == endZ)
                    tz = Double.POSITIVE_INFINITY;
                if (tx <= ty && tx <= tz) {
                    x += sx;
                    tx += dx;
                } else if (ty <= tz) {
                    y += sy;
                    ty += dy;
                } else {
                    z += sz;
                    tz += dz;
                }
            }
        }
    }

    private record Nodule(V c, V dims, double rough, double phase, int role) implements Part {
        public double radius() {
            return max(abs(c.x) + dims.x, abs(c.z) + dims.z);
        }
        public double low() {
            return c.y - dims.y;
        }
        public double high() {
            return c.y + dims.y;
        }
        public Part transform(double f, double dy) {
            V v = dims.mul(f);
            return new Nodule(
                    c.mul(f).add(0, dy, 0), p(max(.88, v.x), max(.88, v.y), max(.88, v.z)), rough, phase, role);
        }
        public void draw(Window p) {
            int x0 = max(p.x0, (int) ceil(c.x - dims.x)), x1 = min(p.x1, (int) floor(c.x + dims.x));
            int z0 = max(p.z0, (int) ceil(c.z - dims.z)), z1 = min(p.z1, (int) floor(c.z + dims.z));
            if (x0 > x1 || z0 > z1)
                return;
            for (int z = z0; z <= z1; z++)
                for (int x = x0; x <= x1; x++) {
                    double u = (x - c.x) / dims.x, w = (z - c.z) / dims.z;
                    double q = 1 - u * u - w * w;
                    if (q <= 0)
                        continue;
                    double off = 0;
                    if (rough > 0) {
                        double ridge = sin(5 * u + phase) * cos(4 * w - phase) + .5 * sin(7 * (u - w) + phase);
                        q -= rough * (.75 + .45 * ridge) * (u * u + w * w);
                        if (q <= 0)
                            continue;
                        off = rough * (.48 * sin(4 * w + phase) + .24 * cos(6 * u - phase)) * (1 - q);
                    }
                    double h = sqrt(q);
                    int y0 = (int) ceil(c.y + dims.y * max(-1, off - h));
                    int y1 = (int) floor(c.y + dims.y * min(1, off + h));
                    for (int y = y0; y <= y1; y++)
                        p.set(x, y, z, role);
                }
            if (min(dims.x, min(dims.y, dims.z)) < 1.5)
                p.set(ir(c.x), ir(c.y), ir(c.z), role);
        }
    }
}
