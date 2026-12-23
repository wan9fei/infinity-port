package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Small, independent silhouettes. No feature draws, cross-chunk writes or per-world caches. */
public final class MicroLandforms {
    private MicroLandforms() {}

    enum Kind {
        RAINBOW(false),
        BAR(true),
        BOOMERANG(true),
        PINWHEEL(false),
        GLIDER(true),
        NOTE(true),
        BLOOM(false),
        PARASOL(false);

        final boolean floating;
        Kind(boolean floating) {
            this.floating = floating;
        }
    }

    private static final Kind[] KINDS = Kind.values();
    private static final int SALT = 0x4D494352;
    private static final int[] SPECTRUM = {14, 1, 4, 5, 9, 11, 10};
    private static final int[] DX = {1, 0, -1, 0}, DZ = {0, 1, 0, -1};

    static Kind kind(int biome) {
        if (biome == RandomBiomeRegistry.UNKNOWN_OLD_ID)
            return null;
        int i = Math.floorMod(Seeds.of(biome, SALT), KINDS.length * 3);
        return i < KINDS.length ? KINDS[i] : null;
    }

    /** Sparse, regular and dense fields occupy roughly 20%, 60% and 100% of eligible chunks. */
    static int attempts(int biome, int roll) {
        return switch ((int) Seeds.of(biome, SALT + 1) & 3) {
            case 0 -> roll == 0 ? 1 : 0;
            case 3 -> 2;
            default -> roll < 3 ? 1 : 0;
        };
    }

    public static void place(WorldGenLevel level, ChunkAccess chunk, long seed) {
        if (!RandomDimensions.isRandomDimension(level))
            return;
        decorate(level, chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ(), seed);
    }

    static void decorate(WorldGenLevel level, int x0, int z0, long seed) {
        var cursor = new BlockPos.MutableBlockPos();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x0 + 8, z0 + 8);
        int sample = top > level.getMaxY() || top <= level.getMinY() ? level.getSeaLevel() : top;
        cursor.set(x0 + 8, Math.clamp(sample, level.getMinY(), level.getMaxY()), z0 + 8);
        var owner = level.getBiome(cursor).unwrapKey().orElse(null);
        int biome = RandomBiomeRegistry.oldIdOf(owner);
        Kind kind = kind(biome);
        if (kind == null)
            return;

        long field = Seeds.of(biome, SALT + 2);
        long location = ((long) x0 << 32) | Integer.toUnsignedLong(z0);
        var random = new SplittableRandom(Seeds.mix64(seed ^ field ^ location));
        int count = attempts(biome, random.nextInt(5));
        if (count == 0)
            return;
        List<BlockState> palette = palette(kind, field);
        // Dense pairs occupy opposite quadrants. All templates fit in [-3,3] on both axes.
        int dx = 3 + random.nextInt(count == 2 ? 2 : 10);
        int dz = 3 + random.nextInt(count == 2 ? 2 : 10);
        if (random.nextBoolean())
            dz = 15 - dz;
        for (int slot = 0; slot < count; slot++) {
            int x = x0 + (slot == 0 ? dx : 15 - dx);
            int z = z0 + (slot == 0 ? dz : 15 - dz);
            Model model = MODELS[kind.ordinal()][random.nextInt(VARIANTS)];
            int turn = random.nextInt(4);
            int y = base(level, cursor, x, z, model.height, kind.floating ? 8 + random.nextInt(17) : 0);
            if (y <= level.getMinY() || !level.getBiome(cursor.set(x, y, z)).is(owner))
                continue;
            if (!stamp(level, cursor, x, y, z, model, turn, palette, false))
                continue;
            stamp(level, cursor, x, y, z, model, turn, palette, true);
        }
    }

    /** The heightmap can point above a Nether roof. Search one bounded column for a usable
     * gap instead of clamping a model to the ceiling or cutting into an existing feature. */
    public static int base(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, int height, int lift) {
        int floor = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
        int min = level.getMinY(), max = level.getMaxY();
        int clearance = max + 1 - floor;
        int required = height + (lift > 0 ? 5 : 0);
        if (floor <= min) {
            if (lift == 0)
                return min;
            floor = Math.max(min + 1, level.getSeaLevel());
            clearance = max + 1 - floor;
        }
        if (clearance >= required) {
            if (lift == 0 && !solid(level.getBlockState(pos.set(x, floor - 1, z))))
                return min;
            return floor + Math.min(lift, clearance - height);
        }
        int air = 0;
        for (int y = max; y >= Math.max(min, max - 127); y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            if (state.isAir()) {
                air++;
            } else {
                if (air >= required && (lift > 0 || solid(state)))
                    return y + 1 + Math.min(lift, air - height);
                air = 0;
            }
        }
        return min;
    }

    private static boolean solid(BlockState state) {
        return state.canOcclude() && !state.hasBlockEntity() && state.getFluidState().isEmpty();
    }

    private static List<BlockState> palette(Kind kind, long field) {
        if (kind != Kind.RAINBOW && kind != Kind.PINWHEEL) {
            // canOcclude alone admits carpets in 26.3. Keep the other two roles stable
            // when one accent would break under a neighbour update.
            var plain = BasaltCoralPalettes.plainPool(field, 3);
            var result = new ArrayList<BlockState>(plain.size());
            for (var state : plain)
                result.add(stableMaterial(state));
            return result;
        }
        var colors = switch (Math.floorMod(field, 3)) {
            case 0 -> ColoredBlocks.WOOLS;
            case 1 -> ColoredBlocks.TERRACOTTA;
            default -> ColoredBlocks.CONCRETE;
        };
        var result = new ArrayList<BlockState>(SPECTRUM.length);
        for (int id : SPECTRUM)
            result.add(colors.get(id).defaultBlockState());
        return result;
    }

    static BlockState stableMaterial(BlockState state) {
        if (state.isSolidRender() && !state.isRandomlyTicking() && state.getLightEmission() == 0
                && BasaltCoralPalettes.isPlaceable(state))
            return state;
        return ColoredBlocks.WOOLS.get(8).defaultBlockState();
    }

    /** Check the full silhouette before emitting a single block. */
    private static boolean stamp(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int y, int z, Model model,
            int turn, List<BlockState> palette, boolean write) {
        int u = DX[turn], v = DZ[turn];
        for (Dot p : model.dots) {
            pos.set(x + u * p.x - v * p.z, y + p.y, z + v * p.x + u * p.z);
            if (!write) {
                if (!level.getBlockState(pos).isAir())
                    return false;
            } else {
                level.setBlock(pos, palette.get(p.role % palette.size()), Block.UPDATE_CLIENTS);
            }
        }
        return true;
    }

    private record Dot(int x, int y, int z, int role) {}
    private record Model(Dot[] dots, int height) {}
    private static final int VARIANTS = 16;
    private static final Model[][] MODELS = new Model[KINDS.length][VARIANTS];
    static {
        for (Kind kind : KINDS) {
            for (int i = 0; i < VARIANTS; i++)
                MODELS[kind.ordinal()][i] = build(kind, i);
        }
    }

    private static Model build(Kind kind, int option) {
        int variant = option & 1, heightBonus = (option >> 1) & 3;
        boolean mirror = (option & 8) != 0;
        var dots = new ArrayList<Dot>();
        switch (kind) {
            case RAINBOW -> {
                int band = 1 + variant;
                for (int y = 0; y < 7 * band; y++)
                    dots.add(new Dot(0, y, 0, Math.floorMod(heightBonus + (mirror ? -1 : 1) * (y / band), 7)));
            }
            case BAR -> {
                for (int x = -1; x <= variant; x++)
                    dots.add(new Dot(x, 0, 0, heightBonus % 3));
            }
            case BOOMERANG -> {
                dots.add(new Dot(0, 0, -2, 0));
                for (int sign : new int[] {-1, 1}) {
                    for (int d = 1; d <= 3; d++) {
                        int dy = d >= 2 && (heightBonus & (sign > 0 ? 1 : 2)) != 0 ? 1 : 0;
                        dots.add(new Dot(sign * d, dy, d - 3, 0));
                        dots.add(new Dot(sign * d, dy, d - 2, d == 3 ? 1 : 0));
                        if (d == 2 && dy == 1)
                            dots.add(new Dot(sign * d, 0, d - 3, 1));
                    }
                    int bank = (heightBonus & (sign > 0 ? 1 : 2)) != 0 ? 1 : 0;
                    dots.add(new Dot(sign * 3, bank, 2, mirror ? 2 : 1));
                    if (variant != 0)
                        dots.add(new Dot(sign * 3, bank, 3, 2));
                }
            }
            case PINWHEEL -> {
                int hub = 4 + heightBonus;
                for (int y = 0; y <= hub; y++)
                    dots.add(new Dot(0, y, 0, 6));
                dots.add(new Dot(0, hub, -1, 4));
                for (int d = 0; d < 4; d++) {
                    int u = DX[d], v = DZ[d], hand = variant == 0 ? -1 : 1;
                    for (int[] p : new int[][] {{1, 0}, {2, 0}, {2, 1}, {3, 1}, {3, 2}}) {
                        dots.add(new Dot(p[0] * u - hand * p[1] * v, hub + p[0] * v + hand * p[1] * u, -1,
                                mirror ? 6 - d * 2 : d * 2));
                    }
                }
            }
            case GLIDER -> {
                for (int z = -3; z <= 3; z++) {
                    dots.add(new Dot(0, 0, z, 1));
                    dots.add(new Dot(0, 1, z, z == -3 ? 2 : 0));
                    int width = Math.min(3, (z + 3 + (heightBonus % 3)) / 2);
                    for (int x = 1; x <= width; x++) {
                        if (z == 3 && x == 1 && !mirror)
                            continue;
                        int role = x == width ? 2 : 0;
                        dots.add(new Dot(x, 1, z, role));
                        dots.add(new Dot(-x, 1, z, role));
                        if (variant != 0 && (x == 3 || (heightBonus == 3 && x == width))) {
                            dots.add(new Dot(x, 2, z, 2));
                            dots.add(new Dot(-x, 2, z, 2));
                        }
                    }
                }
            }
            case NOTE -> {
                for (int y = 0; y < 2; y++)
                    for (int x = -1; x <= 1; x++)
                        dots.add(new Dot(x, y, 0, 0));
                for (int y = 2; y <= 6 + heightBonus; y++)
                    dots.add(new Dot(1, y, 0, 0));
                for (int i = 0; i <= variant; i++) {
                    dots.add(new Dot(2, 6 + heightBonus - 3 * i, 0, mirror ? 2 : 1));
                    dots.add(new Dot(2, 5 + heightBonus - 3 * i, 0, mirror ? 2 : 1));
                    dots.add(new Dot(3, 5 + heightBonus - 3 * i, 0, mirror ? 2 : 1));
                    dots.add(new Dot(3, 4 + heightBonus - 3 * i, 0, mirror ? 2 : 1));
                }
            }
            case BLOOM -> {
                for (int y = 0; y <= 4; y++)
                    dots.add(new Dot(0, y, 0, 0));
                dots.add(new Dot(0, 5, 0, 2));
                for (int d = 0; d < 4; d++) {
                    int u = DX[d], v = DZ[d];
                    dots.add(new Dot(u, 4, v, 1));
                    dots.add(new Dot(2 * u, 4, 2 * v, 1));
                    dots.add(new Dot(2 * u, 5, 2 * v, 1));
                    dots.add(new Dot(3 * u, 5, 3 * v, 2));
                    if (variant != 0)
                        dots.add(new Dot(3 * u, 6, 3 * v, 2));
                    if (d <= heightBonus && (mirror || d % 2 == 0))
                        dots.add(new Dot(2 * u - v, 5, 2 * v + u, 2));
                    if (d % 2 == 0)
                        dots.add(new Dot(u, 1 + d / 2, v, 0));
                }
            }
            case PARASOL -> {
                for (int y = 0; y <= 6; y++)
                    dots.add(new Dot(0, y, 0, 0));
                for (int x = -3; x <= 3; x++)
                    for (int z = -3; z <= 3; z++) {
                        int r = x * x + z * z;
                        if (r == 0 || r > 10 - heightBonus)
                            continue;
                        int role = (mirror ? ((x + z) & 1) == 0 : Math.abs(x) > Math.abs(z)) ? 1 : 2;
                        int y = r <= 2 ? 6 : r <= 5 ? 5 : 4;
                        dots.add(new Dot(x, y, z, role));
                        if (variant != 0 && r == 9)
                            dots.add(new Dot(x, y - 1, z, role));
                    }
            }
        }
        int height = dots.stream().mapToInt(Dot::y).max().orElseThrow() + 1;
        return new Model(dots.toArray(Dot[] ::new), height);
    }
}
