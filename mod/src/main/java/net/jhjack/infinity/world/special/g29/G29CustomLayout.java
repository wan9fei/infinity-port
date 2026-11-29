package net.jhjack.infinity.world.special.g29;

import net.minecraft.core.BlockPos;

/**
 * The pure constants and formulas of 20w14inf's {@code G29} ({@code /warp custom}, id
 * {@code 484336196}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G29.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void fillFromNoise(LevelAccessor level, ChunkAccess chunk) {
 *         ChunkPos chunkPos = chunk.getPos();
 *         BlockState black = Blocks.BLACK_CONCRETE...;
 *         BlockState yellow = Blocks.YELLOW_CONCRETE...;
 *         for (int i = 0; i &lt; 16; i++)          // local x
 *             for (int j = 0; j &lt; 16; j++)      // local y
 *                 for (int k = 0; k &lt; 16; k++)  // local z
 *                     chunk.setBlockState(pos.set(i, j, k),
 *                             (i + j + k &amp; 2) == 0 ? black : yellow, false);
 *         if (chunkPos.x == 0 &amp;&amp; chunkPos.z == 0) { two oak signs at (0,17,0) and (0,18,0) }
 *     }
 * }
 * </pre>
 *
 * <p>So <b>every</b> chunk is a 16×16×16 cube of black/yellow concrete at {@code y = 0..15}: a 3D
 * hazard-stripe pattern with period 4, where a block is black iff {@code (x + y + z) & 2 == 0}. Because
 * the original uses the <i>local</i> chunk coordinates, the pattern is identical in every chunk
 * (it resets at chunk borders instead of continuing); the port reproduces that exactly.
 *
 * <p>The two "UNDER CONSTRUCTION" signs are floating: the terrain stops at {@code y = 15} and the signs
 * are at {@code y = 17} and {@code y = 18} with air below. They only survive because worldgen writes
 * them without block updates, which is what the original does and what the port reproduces.
 *
 * <p>Dimension-level constants from {@code G29 extends SpecialDimensionBase}: ambient light
 * {@code 1.0F}, {@code getTimeOfDay = 0.5F}, {@code isNaturalDimension() = true} (the only one of
 * these three that overrides the base class), the biome is {@code minecraft:the_void} and
 * {@code getSpawnHeight()} is 30.
 *
 * <p>Pure data and arithmetic: unit testable without a Minecraft bootstrap.
 */
public final class G29CustomLayout {

    /** Half-size of the terrain cube: one chunk, {@code y = 0..15}. */
    public static final int STRIPE_HEIGHT = 16;

    /** Lowest y of the stripe terrain. */
    public static final int STRIPE_MIN_Y = 0;
    /** Highest y of the stripe terrain (inclusive): {@code 15}. */
    public static final int STRIPE_MAX_Y = STRIPE_MIN_Y + STRIPE_HEIGHT - 1;

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = 256;
    /** {@code logicalHeight}. */
    public static final int LOGICAL_HEIGHT = HEIGHT;
    /** {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;
    /** {@code getTimeOfDay = 0.5F} (the original's fixed-ish time of day). */
    public static final float TIME_OF_DAY = 0.5F;

    /** {@code sign.setMessage(1, ...)} of the lower sign. */
    public static final String SIGN_IOU_LINE_1 = "IOU";
    /** {@code sign.setMessage(2, ...)} of the lower sign. */
    public static final String SIGN_IOU_LINE_2 = "1x Custom Worlds";
    /** y of the "IOU 1x Custom Worlds" sign. */
    public static final int SIGN_IOU_Y = 17;

    /** {@code sign.setMessage(1, ...)} of the upper sign. */
    public static final String SIGN_UNDER_LINE_1 = "UNDER";
    /** {@code sign.setMessage(2, ...)} of the upper sign. */
    public static final String SIGN_UNDER_LINE_2 = "CONSTRUCTION";
    /** y of the "UNDER CONSTRUCTION" sign. */
    public static final int SIGN_UNDER_Y = 18;

    /** The signs sit in the origin chunk only. */
    public static final int SIGN_CHUNK_X = 0;
    /** The signs sit in the origin chunk only. */
    public static final int SIGN_CHUNK_Z = 0;

    /**
     * Feet y of the arrival point: standing on the concrete surface ({@code y = 15}).
     *
     * <p>The original spawn height is 30, i.e. 14 blocks above the terrain; dropping a player there
     * would deal fall damage, so the port arrives on the surface instead, next to the signs.
     */
    public static final int SPAWN_Y = STRIPE_MAX_Y + 1;
    /** x of the arrival point: off the sign axis so the player does not arrive inside a sign. */
    public static final int SPAWN_X = 8;
    /** z of the arrival point. */
    public static final int SPAWN_Z = 8;

    private G29CustomLayout() {}

    /**
     * {@code (i + j + k & 2) == 0}: true when the block at the given <b>local</b> chunk coordinates is
     * black concrete, false when it is yellow.
     *
     * <p>Java's precedence makes the original {@code i + j + k & 2} mean {@code (i + j + k) & 2}; the
     * pattern therefore has period 4 along every axis and two black layers out of four in y.
     */
    public static boolean isBlack(int localX, int localY, int localZ) {
        return ((localX + localY + localZ) & 2) == 0;
    }

    /** True when {@code y} is part of the 16-block stripe cube of every chunk. */
    public static boolean isStripeY(int y) {
        return y >= STRIPE_MIN_Y && y <= STRIPE_MAX_Y;
    }

    /** True for the one chunk that also carries the two signs. */
    public static boolean isSignChunk(int chunkX, int chunkZ) {
        return chunkX == SIGN_CHUNK_X && chunkZ == SIGN_CHUNK_Z;
    }

    /** The {@code IOU} sign position: {@code (0, 17, 0)}. */
    public static BlockPos iouSignPos() {
        return new BlockPos(0, SIGN_IOU_Y, 0);
    }

    /** The {@code UNDER CONSTRUCTION} sign position: {@code (0, 18, 0)}. */
    public static BlockPos underSignPos() {
        return new BlockPos(0, SIGN_UNDER_Y, 0);
    }

    /** The arrival point: on the concrete, 8 blocks away from the signs. */
    public static BlockPos spawn() {
        return new BlockPos(SPAWN_X, SPAWN_Y, SPAWN_Z);
    }
}
