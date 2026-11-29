package net.jhjack.infinity.worldgen.random;

/**
 * Pure, Minecraft-free material <b>selection</b> of the 「直线 / 平面」dimension (M39).
 *
 * <h2>What is decided here, and what is not</h2>
 *
 * <p>The user asked for several blocks per dimension: "for every line/plane randomly, or for a
 * region randomly". This class computes only <b>indexes</b> (a pool permutation, a family's 1–2
 * colours, a 4×4×4 region's colour, the per-biome offset, whether a family takes the dyed accent) from
 * the dimension id and the block position. {@code worldgen/feature/LinePlaneFeature} owns the
 * Minecraft side: it resolves the pool names into real {@code BlockState}s through
 * {@code BlockMapper}/{@code ShapeMaterial.solidFallback} and indexes the list computed here.
 *
 * <p>Keeping the arithmetic here makes two things unit-testable on a bare JVM (no registry bootstrap):
 *
 * <ul>
 *   <li><b>determinism</b> — the same dimension id and position always produce the same index, on
 *       every session and every machine (no {@code Math.random()}, no {@code level.getRandom()});</li>
 *   <li><b>granularity</b> — one index per family ({@link #slotForFamily}) or one index per 4×4×4
 *       region ({@link #slotForRegion}), with the biome offset applied the same way in both modes.</li>
 * </ul>
 *
 * <h2>Why 4×4×4 regions</h2>
 *
 * <p>A 4×4×4 region hash is the smallest cell that still reads as "an area has one colour" while a
 * plane 1–2 blocks thick always contains exactly one region layer per block: a region is never split
 * inside one line. It is also the granularity the task书 names explicitly.
 */
public final class LinePlaneMaterials {

    /** How the colour of one block is derived. */
    public enum Mode {
        /** One material for the whole dimension (the M37 behaviour). */
        SINGLE("single"),
        /** One to two colours per family; every plane/line picks one of them. */
        PER_FAMILY("perFamily"),
        /** One colour per 4×4×4 region. */
        PER_REGION("perRegion");

        private final String id;

        Mode(String id) {
            this.id = id;
        }

        public String id() {
            return this.id;
        }

        /** Lenient parse: an unknown id falls back to {@link #PER_FAMILY} (the documented default). */
        public static Mode parse(String raw) {
            if (raw == null) {
                return PER_FAMILY;
            }
            for (Mode mode : values()) {
                if (mode.id.equalsIgnoreCase(raw.strip())) {
                    return mode;
                }
            }
            return PER_FAMILY;
        }
    }

    /** Where the palette comes from. */
    public enum Pool {
        /** The dimension's {@code GeneratorSpec.groundPool()} (the default). */
        GROUND("ground"),
        /** The {@code SAFE_BLOCKS} pool. */
        SAFE("safe"),
        /** {@code ColoredBlocks.GROUPS}: 8 groups × 16 colours. */
        DYED("dyed");

        private final String id;

        Pool(String id) {
            this.id = id;
        }

        public String id() {
            return this.id;
        }

        /** Lenient parse: an unknown id falls back to {@link #GROUND}. */
        public static Pool parse(String raw) {
            if (raw == null) {
                return GROUND;
            }
            for (Pool pool : values()) {
                if (pool.id.equalsIgnoreCase(raw.strip())) {
                    return pool;
                }
            }
            return GROUND;
        }
    }

    /** Salt of the family colour derivation; independent of the geometry salt. */
    public static final long FAMILY_SALT = 0x4C504D41544552L; // "LPMATER"

    /** Salt of the 4×4×4 region derivation. */
    public static final long REGION_SALT = 0x5245474C504C414EL; // "REGLPLAN"

    /** Salt of the per-biome offset. */
    public static final long BIOME_SALT = 0x42494F4D45534C54L; // "BIOMESLT"

    /** Salt of the dyed-accent coin. */
    public static final long ACCENT_SALT = 0x4459454441434354L; // "DYEDACCT"

    /** Salt of the pool permutation. */
    public static final long ORDER_SALT = 0x4F52444552504C4CL; // "ORDERPLC"

    /** The default region edge (4×4×4). */
    public static final int REGION_SHIFT = 2;

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final long MIX_2 = 0xC2B2AE3D27D4EB4FL;
    private static final long MIX_3 = 0x165667B19E3779F9L;

    private LinePlaneMaterials() {}

    // ---------------------------------------------------------------------------------------
    // Palette
    // ---------------------------------------------------------------------------------------

    /**
     * How many distinct materials the dimension takes from its pool: a deterministic value in
     * {@code [min, max]} (both inclusive) derived from the dimension id, so different dimensions show
     * a different amount of variety.
     */
    public static int paletteSize(int dimensionId, int min, int max) {
        int low = Math.max(1, min);
        int high = Math.max(low, max);
        long state = Seeds.mix64((long) dimensionId * GOLDEN ^ ORDER_SALT);
        return low + Math.floorMod((int) (state >>> 32), high - low + 1);
    }

    /**
     * A deterministic permutation of {@code 0..size-1}: the pool order after the per-dimension
     * shuffle, so two dimensions never start their palette with the same material.
     */
    public static int[] order(int dimensionId, int size) {
        int n = Math.max(0, size);
        int[] indexes = new int[n];
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            indexes[i] = i;
            keys[i] = Seeds.mix64((long) dimensionId * GOLDEN
                    ^ ORDER_SALT
                    ^ (long) (i + 1) * MIX_2);
        }
        // Insertion sort by key: n <= 64 in practice, and it keeps the result independent of the
        // JVM's sort implementation details.
        for (int i = 1; i < n; i++) {
            int index = indexes[i];
            long key = keys[i];
            int j = i - 1;
            while (j >= 0 && keys[j] > key) {
                indexes[j + 1] = indexes[j];
                keys[j + 1] = keys[j];
                j--;
            }
            indexes[j + 1] = index;
            keys[j + 1] = key;
        }
        return indexes;
    }

    // ---------------------------------------------------------------------------------------
    // perFamily
    // ---------------------------------------------------------------------------------------

    /** One family owns one or two colours: deterministic per (dimension, family). */
    public static int familyVariants(int dimensionId, int familyIndex) {
        long state = familySeed(dimensionId, familyIndex);
        return 1 + Math.floorMod((int) (state >>> 33), 2);
    }

    /** Stable seed of one family, for the family's colour decision and the dyed-accent coin. */
    public static long familySeed(int dimensionId, int familyIndex) {
        return Seeds.mix64((long) dimensionId * GOLDEN
                ^ FAMILY_SALT
                ^ (long) (familyIndex + 1) * MIX_3);
    }

    /**
     * The palette index of one block of a family.
     *
     * @param dimensionId dimension id
     * @param familyIndex index in {@code LinePlaneGeometry#families} (the geometry emits it)
     * @param objectKey   identity of the individual plane/line inside the family
     *                    ({@code family.salt ^ k·GOLDEN}): every plane/line is single-coloured and
     *                    picks one of the family's 1–2 colours
     * @param paletteSize number of colours in the palette (always {@code > 0})
     * @param biomeOffset a shift in {@code [0, paletteSize)} from the block's biome (0 when
     *                    {@code linePlane.biomeMaterials=false}), so biome borders are visible while
     *                    a family keeps its 1–2 colours per biome
     */
    public static int slotForFamily(int dimensionId, int familyIndex, long objectKey, int paletteSize,
                                    int biomeOffset) {
        int size = Math.max(1, paletteSize);
        long familyState = familySeed(dimensionId, familyIndex);
        int start = (int) Math.floorMod(familyState >>> 33, (long) size);
        int variants = familyVariants(dimensionId, familyIndex);
        int variant = (int) Math.floorMod(Seeds.mix64(objectKey ^ FAMILY_SALT) >>> 33,
                (long) variants);
        return Math.floorMod(start + biomeOffset + variant, size);
    }

    // ---------------------------------------------------------------------------------------
    // perRegion
    // ---------------------------------------------------------------------------------------

    /** Region coordinate of one block: {@code floorDiv(coordinate, 4)}. */
    public static int regionCoordinate(int coordinate) {
        return Math.floorDiv(coordinate, 1 << REGION_SHIFT);
    }

    /** The palette index of one 4×4×4 region (identical for every block of the region). */
    public static int slotForRegion(int dimensionId, int x, int y, int z, int paletteSize,
                                    int biomeOffset) {
        int size = Math.max(1, paletteSize);
        long state = regionState(dimensionId, regionCoordinate(x), regionCoordinate(y),
                regionCoordinate(z));
        return Math.floorMod((int) (state >>> 33) + biomeOffset, size);
    }

    /** Hash of one 4×4×4 region; also used as the object key of the per-region accent coin. */
    public static long regionState(int dimensionId, int regionX, int regionY, int regionZ) {
        long h = (long) regionX * GOLDEN
                ^ (long) regionY * MIX_2
                ^ (long) regionZ * MIX_3
                ^ REGION_SALT
                ^ ((long) dimensionId * GOLDEN);
        return Seeds.mix64(h);
    }

    // ---------------------------------------------------------------------------------------
    // Per-biome offset and dyed accent
    // ---------------------------------------------------------------------------------------

    /**
     * The palette shift of one biome: a deterministic value in {@code [0, paletteSize)} from the
     * biome's stable hash (the caller passes {@code Seeds.mix64(namespace.hashCode()*31 + path.hashCode())}
     * or any other cross-JVM-stable hash; this method only mixes it, so the caller can cache it once
     * per biome).
     */
    public static int biomeOffset(long biomeHash, int paletteSize) {
        int size = Math.max(1, paletteSize);
        return (int) Math.floorMod(Seeds.mix64(biomeHash ^ BIOME_SALT) >>> 33, (long) size);
    }

    /**
     * Whether a family/region draws its colour from the dyed accent palette.
     *
     * @param chance {@code linePlane.dyedChance} in {@code [0,1]}; {@code 0} never, {@code 1} always
     */
    public static boolean usesAccent(long seed, double chance) {
        if (chance <= 0.0D) {
            return false;
        }
        if (chance >= 1.0D) {
            return true;
        }
        double unit = (Seeds.mix64(seed ^ ACCENT_SALT) >>> 11) * 0x1.0p-53;
        return unit < chance;
    }

    /** Which {@code ColoredBlocks.GROUPS} entry (8 groups of 16 colours) the accent uses. */
    public static int dyedGroupIndex(long seed) {
        return Math.floorMod((int) (Seeds.mix64(seed ^ ACCENT_SALT) >>> 33), 8);
    }
}
