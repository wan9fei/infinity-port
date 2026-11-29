package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure decision arithmetic behind {@link SpawnFinder}'s expanded search (M30).
 *
 * <p>{@link SpawnFinder} itself needs a {@code ServerLevel}: it reads blocks, may generate a chunk
 * and finally writes a platform. Everything that can be decided from plain numbers was therefore
 * extracted here so that it is unit-testable without a server:
 *
 * <ul>
 *   <li>{@link #ring} — the deterministic chunk ring of the wide search (radius 1..N);</li>
 *   <li>{@link #familyOf} — the terrain family of a generator ({@code SURFACE}/{@code CAVES}/
 *       {@code FLOATING}/foreign), from the generator type and the world shape;</li>
 *   <li>{@link #looksDry} — the {@code WORLD_SURFACE_WG} prefilter of the wide search: a heightmap
 *       estimate (which never generates a chunk) decides whether a column is worth a real scan;</li>
 *   <li>{@link #compare} / {@link #best} / {@link #sorted} — the candidate ranking: tier first,
 *       then distance to the terrain estimate, then distance to {@code (0,0)}, then the higher
 *       position;</li>
 *   <li>{@link #platformY} — the last-resort platform height per dimension family, so a platform is
 *       no longer placed at {@code seaLevel + 1} (which is the void floor for a {@code FLOATING}
 *       dimension and the lava sea top for a {@code CAVES} one);</li>
 *   <li>{@link #platformFeetY} / {@link #landingDry} / {@link #platformDry} — the M40 item 1
 *       fluid-safety contract: a landing/platform is never placed at or next to a fluid (the
 *       playtest landed a 3×3 stone platform inside a void preset's lava sea).</li>
 * </ul>
 *
 * <p>The constants are all passed in (they live in the generator/dimension classes this package must
 * not load in a plain unit test), so this class has no Minecraft dependency at all.
 */
public final class SpawnSearchMath {

    /** Start of the last-resort platform's lava rule: {@code InfinityChunkGenerator.CAVES_LAVA_Y}. */
    public static final int LAVA_SEA_TOP = 31;

    /** A {@code FLOATING} column is "dry" when its heightmap is this far above the world bottom. */
    public static final int FLOATING_DRY_MARGIN = 8;

    /** A {@code SURFACE} column is "dry" when its heightmap is above {@code seaLevel + 1}. */
    public static final int SURFACE_DRY_MARGIN = 1;

    /**
     * The last-resort platform never sits closer than this to the world bottom.
     *
     * <p>Mirrors {@code SpawnFinder.MIN_ABOVE_BOTTOM}: the pre-fix fallback placed platforms at y=1
     * and y=-54 in the saved test worlds (both inside the bedrock/void band of a 384-block
     * dimension), which is the "absurd height" the player reported.
     */
    public static final int MIN_ABOVE_BOTTOM = 8;

    private SpawnSearchMath() {}

    // ---------------------------------------------------------------------------------------
    // Candidate quality
    // ---------------------------------------------------------------------------------------

    /**
     * How good an arrival candidate is; smaller wins.
     *
     * <ul>
     *   <li>{@link #CLEAN}: feet and head are both <b>air</b> and below is a real floor. This is
     *       also the tier that keeps {@code GameplaySupport#ensureFooting}'s {@code isAir()}
     *       check from paving a 3×3 stone platform on real ground;</li>
     *   <li>{@link #PASSABLE}: one of the two blocks is non-air but passable ({@code short_grass},
     *       a fern, a vine); the finder clears those two blocks right before returning;</li>
     *   <li>{@link #STEP}: a step-up onto a solid-but-short block (snow layer, slab), the ground
     *       found under a canopy/overhang, a brittle floor (leaves/logs/saplings) or a large
     *       deviation from the heightmap estimate;</li>
     *   <li>{@link #CAVE}: a cave floor under a ceiling, or a hole bottom that is far below the
     *       estimate;</li>
     *   <li>{@link #PLATFORM}: nothing was found; only the 3×3 platform remains.</li>
     * </ul>
     */
    public enum Tier {
        CLEAN(0),
        PASSABLE(1),
        STEP(2),
        CAVE(3),
        PLATFORM(4);

        private final int level;

        Tier(int level) {
            this.level = level;
        }

        public int level() {
            return level;
        }
    }

    /** One column's answer: the feet position, its tier and the column's terrain estimate. */
    public record Pick(int x, int y, int z, Tier tier, @Nullable Integer estimate) {}

    // ---------------------------------------------------------------------------------------
    // Terrain family / dryness
    // ---------------------------------------------------------------------------------------

    /** The four terrain shapes the fallbacks differ for. */
    public enum Family {
        SURFACE,
        FLOATING,
        CAVES,
        OTHER
    }

    /** The wide-search prefilter verdict of one heightmap column. */
    public enum Dryness {
        /** The estimate says this is land worth a real column scan. */
        DRY,
        /** The estimate says this is a sea/lava sea (or an island too low to be worth it). */
        WET,
        /** The estimate is the very bottom of the world: a void column. */
        VOID,
        /** This generator family has no usable heightmap (a ceiling family, or a foreign generator). */
        UNKNOWN
    }

    /**
     * The terrain family of a generator.
     *
     * @param generatorType   0 = surface, 1 = caves, 2 = floating, anything else = unknown
     * @param minY            the dimension's bottom
     * @param seaLevel        the generator's sea level
     * @param terrainSurface  whether the generator's heightmap answers the real terrain surface
     */
    public static Family familyOf(int generatorType, int minY, int seaLevel, boolean terrainSurface) {
        if (!terrainSurface) {
            return Family.OTHER;
        }
        if (generatorType == 2) {
            return Family.FLOATING;
        }
        if (generatorType == 1) {
            return Family.CAVES;
        }
        // 20w14's "end" dimensions not created by this port's generator type, and any generator
        // whose world starts at/above zero: the whole build height is above the void.
        if (minY >= 0 || seaLevel <= minY) {
            return Family.FLOATING;
        }
        return Family.SURFACE;
    }

    /**
     * Whether a heightmap estimate is worth a real scan.
     *
     * <p>{@code WORLD_SURFACE_WG} counts fluids as "not air", so a sea column's estimate is the
     * water/lava surface + 1 and {@link SpawnFinder}'s normal scan would reject it at the fluid. The
     * wide search uses this prefilter first, exactly to avoid generating chunks for columns that
     * cannot hold a landing.
     *
     * <p>A {@code CAVES} dimension is {@link Dryness#UNKNOWN} on purpose: its roof is above the
     * heightmap, so the estimate is not a reliable "is there ground here" signal (the analysis
     * therefore never runs the wide search for ceiling dimensions at all).
     */
    public static Dryness looksDry(Family family, int estimate, int minY, int seaLevel,
                                   boolean solidLiquid) {
        if (estimate <= minY) {
            return Dryness.VOID;
        }
        if (family == Family.CAVES || family == Family.OTHER) {
            return Dryness.UNKNOWN;
        }
        if (family == Family.FLOATING) {
            return estimate > minY + FLOATING_DRY_MARGIN ? Dryness.DRY : Dryness.WET;
        }
        if (solidLiquid) {
            // 1/5 of the 1.16 dimensions draw a solid block as their "liquid": the "sea surface"
            // itself is walkable ground, so it must not be prefiltred away.
            return estimate > minY + 2 ? Dryness.DRY : Dryness.WET;
        }
        return estimate > seaLevel + SURFACE_DRY_MARGIN ? Dryness.DRY : Dryness.WET;
    }

    // ---------------------------------------------------------------------------------------
    // Ring enumeration
    // ---------------------------------------------------------------------------------------

    /** One chunk offset of a ring, in chunk coordinates. */
    public record ChunkOffset(int cx, int cz) {}

    /**
     * The chunks at Chebyshev distance {@code radius} from chunk {@code (0,0)}.
     *
     * <p>Deterministic order (north edge, south edge, west edge, east edge; each left-to-right):
     * the wide search relies on it for a reproducible arrival (the {@code DimensionManager}
     * {@code spawnById} cache is session state only, a restart must find the same point). Returns
     * {@code 8 * radius} entries, {@code []} for {@code radius <= 0}.
     */
    public static List<ChunkOffset> ring(int radius) {
        if (radius <= 0) {
            return List.of();
        }
        List<ChunkOffset> offsets = new ArrayList<>(8 * radius);
        for (int cx = -radius; cx <= radius; cx++) {
            offsets.add(new ChunkOffset(cx, -radius));
        }
        for (int cx = -radius; cx <= radius; cx++) {
            offsets.add(new ChunkOffset(cx, radius));
        }
        for (int cz = -radius + 1; cz <= radius - 1; cz++) {
            offsets.add(new ChunkOffset(-radius, cz));
        }
        for (int cz = -radius + 1; cz <= radius - 1; cz++) {
            offsets.add(new ChunkOffset(radius, cz));
        }
        return offsets;
    }

    /** Squared horizontal distance to the origin; the tie-breaker after the height deviation. */
    public static int distanceSq(int x, int z) {
        return x * x + z * z;
    }

    /** {@code |y - estimate|}; an unknown estimate (foreign generator) never wins the tie-break. */
    public static int deviation(Pick pick) {
        Integer estimate = pick.estimate();
        if (estimate == null) {
            return Integer.MAX_VALUE / 4;
        }
        return Math.abs(pick.y() - estimate);
    }

    /**
     * Best-first ranking of two candidates: tier, then {@code |y - estimate|}, then distance to
     * {@code (0,0)}, then the higher position (a deeper top of the same tier must not win).
     */
    public static int compare(Pick a, Pick b) {
        int tier = Integer.compare(a.tier().level(), b.tier().level());
        if (tier != 0) {
            return tier;
        }
        int deviation = Integer.compare(deviation(a), deviation(b));
        if (deviation != 0) {
            return deviation;
        }
        int distance = Integer.compare(distanceSq(a.x(), a.z()), distanceSq(b.x(), b.z()));
        if (distance != 0) {
            return distance;
        }
        return Integer.compare(b.y(), a.y());
    }

    /** The best candidate, or {@code null} for an empty list. */
    public static @Nullable Pick best(List<Pick> picks) {
        Pick best = null;
        for (Pick pick : picks) {
            if (best == null || compare(pick, best) < 0) {
                best = pick;
            }
        }
        return best;
    }

    /** A best-first copy of {@code picks} (the input is not modified). */
    public static List<Pick> sorted(List<Pick> picks) {
        List<Pick> copy = new ArrayList<>(picks);
        copy.sort(SpawnSearchMath::compare);
        return copy;
    }

    // ---------------------------------------------------------------------------------------
    // Last-resort platform height
    // ---------------------------------------------------------------------------------------

    /**
     * The y of the last-resort platform blocks (the returned spawn is one above it).
     *
     * <p>Replaces the old unconditional {@code generator.getSeaLevel() + 1}:
     *
     * <ul>
     *   <li>{@code FLOATING}: the best dry column's heightmap when the wide search found one and it
     *       is above {@code minY + }{@value #MIN_ABOVE_BOTTOM}; otherwise half the build height above
     *       the bottom — {@code seaLevel} is the preset's {@code -64}/{@code 0} there and the old
     *       formula put the platform at the world floor next to the void;</li>
     *   <li>{@code CAVES}: a fixed band above the lava sea ({@code lavaTop + 16}), clamped below
     *       the roof, so the platform is never on the lava surface;</li>
     *   <li>{@code SURFACE}: the best dry column's heightmap when the wide search found one; for a
     *       pure fluid sea, {@code max(fluidTop + 2, 64)} so the platform is above the fluid
     *       (the caller then raises it further while any of {@code y..y+2} is still a fluid);</li>
     *   <li>{@code OTHER}: the best dry column's heightmap when there is one, else the old
     *       {@code seaLevel + 1} for foreign generators.</li>
     * </ul>
     *
     * <p>The result is finally clamped into the writable band <b>and</b> pushed at least
     * {@value #MIN_ABOVE_BOTTOM} blocks above {@code minY}, whatever the family rule produced.
     *
     * @param caveCeiling  top of a nether-like dimension, {@code null} when not a caves family
     * @param lavaTopY     top of a caves dimension's lava sea ({@code InfinityChunkGenerator.CAVES_LAVA_Y})
     * @param wideEstimate the heightmap of the best wide-search column, or {@code null}
     * @param fluidTop     the highest fluid block of the platform column, or {@code null}
     */
    public static int platformY(Family family, int minY, int maxY, int logicalHeight, int seaLevel,
                                @Nullable Integer caveCeiling, int lavaTopY,
                                @Nullable Integer wideEstimate, @Nullable Integer fluidTop) {
        int base;
        switch (family) {
            case FLOATING -> base = wideEstimate != null && wideEstimate > minY + MIN_ABOVE_BOTTOM
                    ? wideEstimate
                    : minY + Math.max(1, logicalHeight / 2);
            case CAVES -> {
                int belowRoof = caveCeiling == null ? maxY - 2 : caveCeiling - 4;
                base = Math.min(belowRoof, lavaTopY + 16);
            }
            case SURFACE, OTHER -> {
                if (wideEstimate != null && fluidTop == null) {
                    base = wideEstimate;
                } else if (fluidTop != null) {
                    base = Math.max(fluidTop + 2, 64);
                } else {
                    base = seaLevel + 1;
                }
            }
            default -> base = seaLevel + 1;
        }
        return Math.max(minY + MIN_ABOVE_BOTTOM, clampY(base, minY, maxY));
    }

    /** Clamps a platform/scan y into the writable band {@code [minY + 1, maxY - 2]}. */
    public static int clampY(int y, int minY, int maxY) {
        return Math.max(minY + 1, Math.min(maxY - 2, y));
    }

    // ---------------------------------------------------------------------------------------
    // Fluid-safe landing / platform arithmetic (M40 item 1)
    // ---------------------------------------------------------------------------------------

    /**
     * Radius of the dry neighbourhood that is checked around a landing: the 3×3 pad plus its
     * one-block ring, i.e. 5×5 columns.
     *
     * <p>Why the ring counts: a fluid at feet or head height in a column one block outside the
     * landing is flowed into it on the next tick (that is exactly how the M40 playtest got a 3×3
     * platform placed <i>inside</i> a lava sea, see {@code docs/research/97-m40-arrival-lava.md}).
     * The conservative rule is therefore "any fluid in the 5×5 at the feet/head rows means
     * unsafe".
     */
    public static final int FLUID_NEIGHBOURHOOD_RADIUS = 2;

    /**
     * A last-resort 3×3 platform must stand this many blocks above the highest fluid of its
     * neighbourhood: the platform block row itself and the two air rows above it stay clear of the
     * fluid surface.
     */
    public static final int PLATFORM_FLUID_CLEARANCE = 2;

    /** Sentinel of {@link #highestFluidY(int...)}: no fluid was found in the sampled columns. */
    public static final int NO_FLUID = Integer.MIN_VALUE;

    /**
     * The highest of the per-column fluid tops; {@link #NO_FLUID} when every column is dry.
     *
     * <p>Callers normally pass the {@code (2*FLUID_NEIGHBOURHOOD_RADIUS+1)^2} tops of the landing
     * neighbourhood, or a single top for the plain "the platform column" case. The rule is the same
     * regardless of the count: the highest fluid anywhere around the landing decides.
     */
    public static int highestFluidY(int... columnFluidTops) {
        int highest = NO_FLUID;
        for (int top : columnFluidTops) {
            if (top > highest) {
                highest = top;
            }
        }
        return highest;
    }

    /**
     * Whether a landing's feet are fluid-safe: the highest fluid of the neighbourhood must be
     * <b>strictly below</b> the feet.
     *
     * <p>The feet and head occupy {@code feetY}/{@code feetY + 1}; a fluid at either row can be
     * flowed into the landing on the next tick, so a fluid at {@code feetY} is already unsafe.
     */
    public static boolean landingDry(int feetY, int fluidTopY) {
        return fluidTopY == NO_FLUID || feetY > fluidTopY;
    }

    /**
     * Whether a 3×3 platform at {@code platformY} (the block row, not the feet row) is clear of the
     * highest neighbourhood fluid: it must sit {@value #PLATFORM_FLUID_CLEARANCE} blocks above it,
     * so the platform itself and the two air rows above it never touch the fluid surface.
     */
    public static boolean platformDry(int platformY, int fluidTopY) {
        return fluidTopY == NO_FLUID
                || (long) platformY - fluidTopY >= PLATFORM_FLUID_CLEARANCE;
    }

    /**
     * The feet y of a last-resort 3×3 platform after raising it above the neighbourhood fluid:
     * the platform blocks sit at {@code feetY - 1}, which is why the platform needs
     * {@value #PLATFORM_FLUID_CLEARANCE} extra blocks of clearance.
     *
     * <p>This is the single decision that {@code SpawnFinder#platform} and
     * {@code DimensionManager#voidArrival} share, so the "the platform is never inside a fluid"
     * contract cannot drift between the two call sites.
     *
     * @param preferredFeetY the feet y the family height rule produced
     * @param fluidTopY      the highest fluid block of the 5×5 neighbourhood, or {@link #NO_FLUID}
     * @return a feet y inside the writable box, or {@code null} when even the top of the box is
     *         not {@value #PLATFORM_FLUID_CLEARANCE} blocks above the fluid
     */
    public static @Nullable Integer platformFeetY(int preferredFeetY, int fluidTopY, int minY,
                                                  int maxY) {
        return dryFeetY(preferredFeetY, fluidTopY, PLATFORM_FLUID_CLEARANCE,
                minY + MIN_ABOVE_BOTTOM + 1, maxY);
    }

    /**
     * Shared raise-and-clamp rule of {@link #platformFeetY}.
     *
     * <p>The lowest placed block {@code feetY - 1} must be {@code belowClearance} blocks above the
     * fluid, i.e. {@code feetY >= fluidTopY + 1 + belowClearance}; the result is then clamped into
     * {@code [lowestFeetY, maxY - 2]} (two passable rows must still fit) and {@code null} when the
     * clamped value cannot honour the fluid clearance.
     */
    private static @Nullable Integer dryFeetY(int preferredFeetY, int fluidTopY, int belowClearance,
                                              int lowestFeetY, int maxY) {
        int required = requiredFeetY(fluidTopY, belowClearance);
        int wanted = Math.max(preferredFeetY, lowestFeetY);
        if (required != Integer.MIN_VALUE) {
            wanted = Math.max(wanted, required);
        }
        int feet = Math.min(maxY - 2, wanted);
        if (feet < lowestFeetY) {
            return null; // the box cannot even fit the two passable rows above the platform
        }
        if (required != Integer.MIN_VALUE && feet < required) {
            return null; // the fluid covers the whole writable box
        }
        return feet;
    }

    /**
     * The lowest feet y whose lowest placed block is {@code belowClearance} blocks above
     * {@code fluidTopY}; {@code Integer.MIN_VALUE} when the neighbourhood is dry.
     *
     * <p>{@code long} arithmetic on purpose: a caller with a sentinel or a bogus fluid top must
     * never overflow into "safe".
     */
    private static int requiredFeetY(int fluidTopY, int belowClearance) {
        if (fluidTopY == NO_FLUID) {
            return Integer.MIN_VALUE;
        }
        long needed = (long) fluidTopY + 1L + belowClearance;
        return needed >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) needed;
    }

    // ---------------------------------------------------------------------------------------
    // The "clear the two landing rows, then gate" contract (M40 review R1)
    // ---------------------------------------------------------------------------------------

    /**
     * Whether a cell of the landing space (feet/head rows of a 3×3 pad) must be cleared to air.
     *
     * <p>Only non-air, <b>non-fluid</b> blocks are replaced: an existing water/lava column keeps
     * its fluid (the port's long-standing "never dig a fluid column open" rule — the fluid itself
     * is handled by the raise/refuse decision, not by clearing). A random shape/feature block that
     * happens to occupy the pad's rows is what this clears, so the player is never generated inside
     * a solid block ({@code DimensionManager} review finding H1).
     */
    public static boolean needsLandingClear(boolean air, boolean fluid) {
        return !air && !fluid;
    }

    /**
     * The post-clear verdict of a 3×3 platform landing: after its feet/head rows are cleared to air
     * ({@link #needsLandingClear}), the landing is dry exactly when the platform row sits
     * {@value #PLATFORM_FLUID_CLEARANCE} blocks above the neighbourhood fluid and the feet row is
     * above it as well.
     *
     * <p>This mirrors what {@code SpawnFinder#isLandingSafe} answers for a cleared platform (the
     * feet/head rows are air by construction, the platform row is our stone), and it is the pure
     * decision the {@code DimensionManager#voidArrival} final gate relies on.
     */
    public static boolean platformLandingDryAfterClear(int platformY, int fluidTopY) {
        return platformDry(platformY, fluidTopY) && landingDry(platformY + 1, fluidTopY);
    }
}
