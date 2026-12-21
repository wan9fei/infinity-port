package net.jhjack.infinity.worldgen.random;

import java.util.Arrays;

/**
 * One reusable vertical span per executing chunk. Everything is relative to the district deck.
 * No reads from neighbouring chunks, no cross-chunk feature writes or generation-time tickets.
 */
final class CityColumn {
    static final byte EMPTY = 0, WALL = 1, FRAME = 2, TRIM = 3, GLASS = 4, LAMP = 5,
            DARK = 6, ROOF = 7, ACCENT = 8, STAIR = 9, RETURN = 10, CLEAR = 11,
            WINDOW_X = 12, WINDOW_Z = 13, BACKING_LIGHT = 14;
    static final int BELOW = 32;
    static final int HIGH = 767;
    private final byte[] blocks = new byte[HIGH + BELOW + 1];
    private int start = HIGH + 1, end = -BELOW - 1;
    private final CityDistrict site;

    CityColumn(CityDistrict district) { this.site = district; }

    int start() { return start; }
    int end() { return end; }
    int material(int h) { return blocks[h + BELOW]; }

    void put(int h, byte material) {
        start = Math.min(start, h);
        end = Math.max(end, h);
        blocks[h + BELOW] = material;
    }

    void span(int from, int to, byte material) {
        if (from > to) return;
        start = Math.min(start, from);
        end = Math.max(end, to);
        Arrays.fill(blocks, from + BELOW, to + BELOW + 1, material);
    }

    /** The street continues past the walls and connects the base of the structural bays. */
    void build(int wx, int wz) {
        if (start <= end) Arrays.fill(blocks, start + BELOW, end + BELOW + 1, EMPTY);
        start = HIGH + 1;
        end = -BELOW - 1;
        if (!site.includes(wx, wz, 0)) return;
        int x = site.localX(wx, wz), z = site.localZ(wx, wz);
        switch (site.kind()) {
            case AVENUE -> Avenue.build(this, site.seed(), x, z);
            case FOUNDRY -> Foundry.build(this, site.seed(), x, z);
            case SPONGE -> GiantLattice.build(this, site.seed(), x, z);
            case DRIFT -> HangingCity.build(this, site.seed(), x, z);
            case RING -> RingCity.build(this, site.seed(), x, z);
            case HIGHLANDS -> {}
        }
    }

    /** Hollow square truss with corner posts, cross braces, service platforms and marker lights. */
    void truss(int x, int z, int half, int low, int high) {
        int a = Math.max(Math.abs(x), Math.abs(z));
        int b = Math.min(Math.abs(x), Math.abs(z));
        if (a > half + 1) return;
        if (a <= half && b >= half - 2) {
            span(low, high, FRAME);
        } else if (a == half || a == half - 1) {
            for (int y = low; y <= high; y++) {
                int k = Math.floorMod(y, 2 * half);
                if (Math.abs(Math.abs(k - half) - b) <= 1) put(y, TRIM);
            }
        }
        for (int y = Math.max(0, low); y <= high; y += 2 * half) {
            if (a >= half - 2) put(y, a == half + 1 && b == 0 ? LAMP : WALL);
            else if (a >= half - 4 || y == 0) put(y, FRAME);
        }
    }

    /** A through truss. The walking surface, parapets and overhead braces are separate. */
    void gantry(int along, int side, int half, int deck, int depth, boolean roof) {
        int across = Math.abs(side);
        if (across > half + 1) return;
        if (across <= half) {
            put(deck - 1, FRAME);
            put(deck, across == half - 1 ? (along & 15) == 0 ? LAMP : TRIM : WALL);
            if (along % 8 == 0 || across >= half - 1) span(deck - 3, deck - 2, FRAME);
            if (roof || Math.floorMod(along, 12) < 2) put(deck + depth, FRAME);
        }
        if (across == half) {
            span(deck + 1, deck + 2, FRAME);
            int step = Math.floorMod(along, depth);
            if (step <= 1) span(deck + 2, deck + depth, FRAME);
            else {
                span(deck + step - 1, deck + step + 1, TRIM);
                span(deck + depth - step - 1, deck + depth - step + 1, TRIM);
                if (roof && depth > 6) put(deck + depth - 2, ACCENT);
            }
            put(deck + depth, FRAME);
        } else if (across == half + 1 && Math.floorMod(along, 24) < 3) {
            span(deck - 4, deck + depth + 1, FRAME);
            if (Math.floorMod(along, 24) == 1) put(deck + 4, LAMP);
        }
    }
}
