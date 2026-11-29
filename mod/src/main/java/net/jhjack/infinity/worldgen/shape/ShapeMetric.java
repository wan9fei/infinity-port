package net.jhjack.infinity.worldgen.shape;

/**
 * The three distance functions of 20w14inf's {@code ShapeConfiguration.Metric}.
 *
 * <p>The original enum is:
 *
 * <pre>
 * EUCLIDIAN  ("euclidian")  -&gt; Mth.sqrt(blockpos.j(blockpos1))   // dx*dx + dy*dy + dz*dz
 * TAXICAB    ("taxicab")    -&gt; blockpos.k(blockpos1)            // |dx| + |dy| + |dz|
 * CHESSBOARD ("chessboard") -&gt; max(|dx|, max(|dy|, |dz|))
 * </pre>
 *
 * <p>Because {@code ShapeFeature} fills {@code metric.distance(pos, center) < radius}, the three
 * metrics produce the three solids the wiki calls out: a <b>sphere</b> (euclidian), an
 * <b>octahedron</b> (taxicab — the L1 ball), and a <b>cube</b> (chessboard — the L∞ ball). The names
 * here are the wire names of the original ({@code "euclidian"}), typos included: they are what a
 * 20w14 world preset would contain and what the golden tests compare against.
 */
public enum ShapeMetric {

    /** Sphere: {@code sqrt(dx² + dy² + dz²)}. Original {@code "euclidian"}. */
    EUCLIDIAN("euclidian") {
        @Override
        public double distance(int dx, int dy, int dz) {
            return Math.sqrt((double) (dx * dx + dy * dy + dz * dz));
        }
    },

    /** Octahedron: {@code |dx| + |dy| + |dz|}. Original {@code "taxicab"}. */
    TAXICAB("taxicab") {
        @Override
        public double distance(int dx, int dy, int dz) {
            return Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
        }
    },

    /** Cube: {@code max(|dx|, |dy|, |dz|)}. Original {@code "chessboard"}. */
    CHESSBOARD("chessboard") {
        @Override
        public double distance(int dx, int dy, int dz) {
            return Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        }
    };

    private final String id;

    ShapeMetric(String id) {
        this.id = id;
    }

    /** The exact string the original serializes ({@code euclidian}, {@code taxicab}, {@code chessboard}). */
    public String id() {
        return id;
    }

    /** Farthest face neighbour: for all three norms, stepping outward along a largest axis maximises distance. */
    double farthestFaceDistance(int dx, int dy, int dz) {
        int x = Math.abs(dx), y = Math.abs(dy), z = Math.abs(dz);
        if (x >= y && x >= z) return distance(x + 1, y, z);
        if (y >= z) return distance(x, y + 1, z);
        return distance(x, y, z + 1);
    }

    /** Distance between two offsets from the shape centre. */
    public abstract double distance(int dx, int dy, int dz);

    /** {@code ShapeConfiguration.Metric.fromId}; unknown names are a hard error, as in the original. */
    public static ShapeMetric fromId(String id) {
        for (ShapeMetric metric : values()) {
            if (metric.id.equals(id)) {
                return metric;
            }
        }
        throw new IllegalArgumentException("unknown shape metric: " + id);
    }

    /**
     * True when this metric's solid is the L1 ball (the octahedron). Kept for the wiki-facing
     * documentation and for {@code /infinity shapes} output.
     */
    public boolean isOctahedron() {
        return this == TAXICAB;
    }
}
