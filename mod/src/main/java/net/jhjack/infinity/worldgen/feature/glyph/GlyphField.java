package net.jhjack.infinity.worldgen.feature.glyph;

import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** One biome owns the letter, orientation and density. Each 8×8 footprint stays inside its chunk. */
final class GlyphField {
    private GlyphField() {}

    /** Skip spaces, dots and other glyphs that look like a few stray blocks in a landscape. */
    static boolean legible(byte[] bitmap) {
        int rows = 0, columns = 0, ink = 0;
        for (byte bits : bitmap) {
            if (bits != 0) rows++;
            columns |= bits & 255;
            ink += Integer.bitCount(bits & 255);
        }
        return rows >= 4 && Integer.bitCount(columns) >= 3 && ink >= 8;
    }

    static int density(int biomeId, char glyph) {
        int roll = (int) Seeds.of(biomeId, glyph + 0x474c5950) & 3;
        return roll == 0 ? 1 : roll == 3 ? 3 : 2;
    }

    // Horizontal glyphs face the player looking up. Rotating rather than mirroring the four
    // flat variants keeps non-symmetric characters such as beta legible from below.
    private record Axes(int colX, int colZ, int rowX, int rowZ) {
        boolean upright() { return rowX == 0 && rowZ == 0; }
    }

    private static final Axes[] AXES = {
            new Axes(1, 0, 0, 0), new Axes(-1, 0, 0, 0),
            new Axes(0, 1, 0, 0), new Axes(0, -1, 0, 0),
            new Axes(1, 0, 0, -1), new Axes(-1, 0, 0, 1),
            new Axes(0, 1, 1, 0), new Axes(0, -1, -1, 0)
    };

    static boolean place(CharFeature field, WorldGenLevel level, RandomSource random, BlockPos origin) {
        int density = field.density();
        if (density == 1 && random.nextInt(5) != 0) return false;
        int side = density == 3 ? 8 : 16;
        int minX = origin.getX() & ~15, minZ = origin.getZ() & ~15;
        Axes axes = AXES[field.orientation()];
        byte[] bitmap = CharFeature.bitmap(field.glyph());
        var owner = RandomBiomeRegistry.keyFor(field.biomeId());
        var cursor = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int x = minX; x < minX + 16; x += side) {
            for (int z = minZ; z < minZ + 16; z += side) {
                int x0 = x + offset(axes.colX + axes.rowX, side, random);
                int z0 = z + offset(axes.colZ + axes.rowZ, side, random);
                int centreX = x0 + 3 * (axes.colX + axes.rowX);
                int centreZ = z0 + 3 * (axes.colZ + axes.rowZ);
                int y = axes.upright() ? uprightY(level, bitmap, axes, x0, z0)
                        : floatingY(level, centreX, centreZ, random);
                if (y > level.getMaxY()) {
                    y = belowRoof(level, cursor, centreX, centreZ, bitmap, axes.upright());
                }
                if (y <= level.getMinY()) continue;
                cursor.set(centreX, axes.upright() ? y - 3 : y, centreZ);
                if (!level.getBiome(cursor).is(owner)) continue;
                // Test the entire letter before painting. No carving through terrain, trees,
                // loot chests or neighboring structures to make space for a partial glyph.
                if (!stamp(level, cursor, axes, x0, y, z0, bitmap, field.material(), random, false)) continue;
                placed |= stamp(level, cursor, axes, x0, y, z0, bitmap, field.material(), random, true);
            }
        }
        return placed;
    }

    private static int offset(int direction, int side, RandomSource random) {
        if (direction == 0) return 1 + random.nextInt(side - 2);
        return (direction < 0 ? 7 : 0) + random.nextInt(side - 7);
    }

    /** Row zero is the anchor. Align the lowest ink in each column on the first free block
     * above terrain. Even letters with a blank last row stand directly on a flat floor. */
    private static int uprightY(WorldGenLevel level, byte[] bitmap, Axes axes, int x, int z) {
        int y = level.getMinY();
        for (int col = 0; col < 8; col++) {
            for (int row = 7; row >= 0; row--) {
                if ((bitmap[row] & (128 >> col)) == 0) continue;
                int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG,
                        x + col * axes.colX, z + col * axes.colZ);
                if (ground > level.getMinY()) y = Math.max(y, ground + row);
                break;
            }
        }
        return y;
    }

    private static int floatingY(WorldGenLevel level, int x, int z, RandomSource random) {
        int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
        if (ground <= level.getMinY()) ground = Math.max(ground, level.getSeaLevel());
        return ground + 10 + random.nextInt(15);
    }

    /** The ceiling of a Nether-like world is not a visible floor. Bound the fallback search
     * to the upper 128 blocks of this one column. Require solid support and eight free blocks. */
    private static int belowRoof(WorldGenLevel level, BlockPos.MutableBlockPos cursor,
                                 int x, int z, byte[] bitmap, boolean upright) {
        int bottom = Math.max(level.getMinY(), level.getMaxY() - 127);
        int clear = 0;
        for (int y = level.getMaxY(); y >= bottom; y--) {
            BlockState state = level.getBlockState(cursor.set(x, y, z));
            if (state.isAir()) {
                clear++;
            } else {
                if (clear >= 8) {
                    if (!upright) return y + Math.min(clear - 1, 16);
                    for (int row = 7; row >= 0; row--) if (bitmap[row] != 0) return y + 1 + row;
                }
                clear = 0;
            }
        }
        return level.getMinY();
    }

    private static boolean stamp(WorldGenLevel level, BlockPos.MutableBlockPos cursor, Axes axes,
                                 int x, int y, int z, byte[] bitmap, ShapeMaterial material,
                                 RandomSource random, boolean write) {
        for (int row = 0; row < 8; row++) {
            int py = axes.upright() ? y - row : y;
            if (bitmap[row] != 0 && py < level.getMinY()) return false;
            for (int col = 0; col < 8; col++) {
                if ((bitmap[row] & (128 >> col)) == 0) continue;
                cursor.set(x + axes.colX * col + axes.rowX * row, py, z + axes.colZ * col + axes.rowZ * row);
                if (!write) {
                    if (!level.getBlockState(cursor).isAir()) return false;
                    continue;
                }
                BlockState state = material.stateAt(random, cursor);
                // A random shape may intentionally carve air. A glyph must leave visible ink.
                state = state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()
                        || state.getBlock() instanceof FallingBlock
                        ? ShapeMaterial.stableSolid(state) : ShapeMaterial.terrainOrGlassFallback(state);
                level.setBlock(cursor, state, Block.UPDATE_CLIENTS);
            }
        }
        return true;
    }
}
