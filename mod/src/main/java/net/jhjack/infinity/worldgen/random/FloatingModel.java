package net.jhjack.infinity.worldgen.random;

import java.util.Arrays;
import net.jhjack.infinity.worldgen.random.MegaLandforms.Kind;

/**
 * An immutable, material-independent miniature. Fit the original strokes uniformly
 * before voxelising them, so a one-block path survives even at tree scale.
 */
final class FloatingModel {
    private static final Kind[] GIANTS = {Kind.CORONA, Kind.WORMHOLE, Kind.LEVIATHAN, Kind.SHATTER, Kind.SERPENT,
            Kind.PLUME, Kind.FALLS, Kind.KRAKEN, Kind.HARMONIC, Kind.IRIS};
    static final int WILD_COUNT = WildKind.SKY.length;
    static final int MEGA_COUNT = GIANTS.length;
    static final int COUNT = WILD_COUNT + MEGA_COUNT;

    // One short per occupied voxel: role, y above the base, z + 8, x + 8.
    private final short[] pixels;
    private final int height;
    private final int radius;

    static String name(int kind) {
        return kind < WILD_COUNT ? WildKind.SKY[kind].name() : GIANTS[kind - WILD_COUNT].name();
    }

    static FloatingModel make(int kind, long seed, int radius, int height) {
        if (kind < 0 || kind >= COUNT || radius < 3 || radius > 6 || height < 8 || height > 16)
            throw new IllegalArgumentException("invalid miniature kind or bounds");
        if (kind >= WILD_COUNT)
            return pack(MegaNature.make(GIANTS[kind - WILD_COUNT], seed, radius, height));

        WildKind shape = WildKind.SKY[kind];
        if (shape == WildKind.LOTUS_ROOT)
            return pack(lotus(seed, radius, height));
        // These paths start at one end. Give them extra length when they
        // fit after centring. A failed fit rerenders uniformly, never clips.
        if (shape == WildKind.ZIGZAG || shape == WildKind.LOOPS) {
            var wide = pack(shape.build(seed, Math.min(7, radius + 2), height));
            if (wide.radius <= radius)
                return wide;
        }
        return pack(shape.build(seed, radius, height));
    }

    // At this scale the seven drilled channels of the large lotus root coincide
    // with its axis and erase every joint. Keep the nodes, tendrils and end buds.
    private static Growth.Model lotus(long seed, int radius, int height) {
        var g = new Growth(seed);
        int nodes = g.n(2, 4);
        var a = Growth.p(-20 * nodes, 0, 0);
        for (int i = 0; i < nodes; i++) {
            var b = a.add(40, g.signed(21), g.signed(15));
            g.rod(a, b, 7, Growth.BODY);
            g.blob(a.to(b, .5), 18, g.d(11, 20), g.d(11, 20), Growth.TIP);
            for (int j = 0, roots = g.n(2, 4); j < roots; j++)
                g.thread(b, b.add(g.signed(16), -g.d(16, 36), g.signed(18)), Growth.VEIN);
            a = b;
        }
        g.orb(a, 9, Growth.SEED);
        return g.finish(radius, height);
    }

    private static FloatingModel pack(Growth.Model model) {
        var raster = new Raster();
        model.paint(8, 0, 8, 0, 0, raster);
        return new FloatingModel(raster);
    }

    private FloatingModel(Raster raster) {
        if (raster.size == 0)
            throw new IllegalStateException("empty miniature");
        height = raster.maxY - raster.minY + 1;
        int cx = (raster.minX + raster.maxX) / 2, cz = (raster.minZ + raster.maxZ) / 2;
        radius = Math.max(raster.maxX - cx, raster.maxZ - cz);
        pixels = Arrays.copyOf(raster.data, raster.size);
        // Every translated coordinate still fits in its nibble.
        int offset = (8 - cx) + ((8 - cz) << 4) - (raster.minY << 8);
        for (int i = 0; i < pixels.length; i++)
            pixels[i] += offset;
    }

    int size() {
        return pixels.length;
    }
    int dx(int i) {
        return (pixels[i] & 15) - 8;
    }
    int dy(int i) {
        return (pixels[i] >> 8) & 15;
    }
    int dz(int i) {
        return ((pixels[i] >> 4) & 15) - 8;
    }
    int role(int i) {
        return pixels[i] >> 12;
    }
    int height() {
        return height;
    }
    int radius() {
        return radius;
    }

    private static final class Raster implements SkyForms.Voxel {
        private short[] data = new short[64];
        private int size;
        private int minX = 16, minY = 16, minZ = 16, maxX, maxY, maxZ;

        @Override
        public void write(int x, int y, int z, int role) {
            if (size == data.length)
                data = Arrays.copyOf(data, size * 2);
            data[size++] = (short) ((role << 12) | (y << 8) | (z << 4) | x);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
    }
}
