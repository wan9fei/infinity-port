package net.jhjack.infinity.worldgen.random;

import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * Small airborne colonies, independent of both the legacy feature stream and the
 * large 7x7-chunk sites. A biome chooses a dominant shape and a companion. Only
 * the placement stream depends on the particular dimension and signed chunk.
 */
final class FloatingFields {
    private static final int SALT = 0x464c4f54;
    static final int VARIANTS = 256;
    private static final int MAX_PIECE = 320;
    static final int BUDGET = 1024;
    // Miniatures are immutable sparse masks. No worlds, chunks or registries in this table.
    private static final AtomicReferenceArray<FloatingModel> MODELS =
            new AtomicReferenceArray<>(FloatingModel.COUNT * VARIANTS);

    record Theme(long seed, int density, int main, int companion, boolean miniatures) {
        int attempts(SplittableRandom rng) {
            return switch (density) {
                case 0 -> rng.nextInt(4, 8);
                case 1 -> rng.nextInt(9, 15);
                default -> rng.nextInt(17, 25);
            };
        }

        int choose(SplittableRandom rng) {
            int roll = rng.nextInt(8);
            return roll < 5 ? main : roll < 7 ? companion : draw(rng, miniatures);
        }
    }

    private static int draw(SplittableRandom rng, boolean miniatures) {
        return miniatures && rng.nextInt(3) == 0
                ? FloatingModel.WILD_COUNT + rng.nextInt(FloatingModel.MEGA_COUNT)
                : rng.nextInt(FloatingModel.WILD_COUNT);
    }

    static @Nullable Theme theme(int biome, int percent, boolean miniatures) {
        if (biome < 0 || percent <= 0) return null;
        long signature = Seeds.of(biome, SALT);
        var rng = new SplittableRandom(signature);
        if (rng.nextInt(100) >= percent) return null;
        int density = Math.min(2, rng.nextInt(4));
        int main = draw(rng, miniatures);
        int companion = draw(rng, miniatures);
        if (companion == main) companion = (main + 1) % FloatingModel.WILD_COUNT;
        return new Theme(signature, density, main, companion, miniatures);
    }

    static FloatingModel model(int kind, int variant) {
        int key = kind * VARIANTS + variant;
        var result = MODELS.get(key);
        if (result != null) return result;
        long seed = Seeds.mix64(0x568c23fe962bb04dL ^ key);
        var rng = new SplittableRandom(seed);
        int radius = rng.nextInt(kind < FloatingModel.WILD_COUNT ? 3 : 4, 7);
        int height = rng.nextInt(8, 17);
        result = FloatingModel.make(kind, seed, radius, height);
        // Give bulky kinds the same chance to appear without chopping their silhouette.
        while (result.size() > MAX_PIECE && radius > 3) {
            radius--;
            result = FloatingModel.make(kind, seed, radius, height);
        }
        MODELS.compareAndSet(key, null, result);
        return result;
    }

    record Piece(int kind, FloatingModel model, int x, int y, int z, int turn) {
        int wx(int i) {
            int dx = (turn & 1) == 0 ? model.dx(i) : model.dz(i);
            return x + ((turn & 2) == 0 ? dx : -dx);
        }
        int wz(int i) {
            int dz = (turn & 1) == 0 ? model.dz(i) : model.dx(i);
            return z + ((turn & 4) == 0 ? dz : -dz);
        }
        int wy(int i) {
            return y + model.dy(i);
        }
    }

    @FunctionalInterface
    interface Sink {
        boolean place(Piece piece);
    }

    // An 8x8 neighbourhood has 64 chunk coordinates and 32 slots each. The low
    // coordinate bits partition the masks, the other three permute orientations.
    // Within one biome no kind repeats the same (mask, turn) in that area.
    static int variant(int cx, int cz, int index) {
        return ((cx & 3) << 6) | ((cz & 1) << 5) | (index & 31);
    }

    static int orientation(long field, int cx, int cz, int variant) {
        int group = ((cx >> 2) & 1) | (cz & 6);
        return group ^ ((int) Seeds.mix64(field ^ variant) & 7);
    }

    static int scatter(Theme theme, long seed, int x0, int z0, int low, int high, int sea, int surface, Sink sink) {
        return scatter(theme, seed, x0, z0, low, high, sea, surface, false, BUDGET, sink);
    }

    static int scatter(Theme theme, long seed, int x0, int z0, int low, int high, int sea, int surface,
            boolean aboveRoof, int budget, Sink sink) {
        if (high - low < 10 || budget < 4) return 0;
        var rng = new SplittableRandom(Seeds.cell(seed ^ theme.seed, x0 >> 4, z0 >> 4));
        int count = theme.attempts(rng);
        int first = rng.nextInt(32), step = rng.nextInt(32) | 1;
        int cx = x0 >> 4, cz = z0 >> 4;
        int retries = surface >= high ? 10 : 5;
        int start = 0;
        if (aboveRoof) {
            // A few independent silhouettes in the upper sky, without taking any
            // of the cave's 24 slots. Retain the same permutation across the roof.
            start = 24;
            count = (count + 3) / 4;
            rng = rng.split();
        }
        int total = 0;
        for (int slot = start; slot < start + count && total < budget; slot++) {
            int kind = theme.choose(rng);
            // An odd stride visits distinct variants within a chunk, even in a monoculture.
            int variant = variant(cx, cz, first + step * slot);
            var mask = model(kind, variant);
            int size = mask.size(), r = mask.radius();
            int bottom = low + 2, top = high - mask.height() - 1;
            if (top < bottom || size < 4 || size > MAX_PIECE || size > budget - total) continue;
            int turn = orientation(theme.seed, cx, cz, variant);
            for (int attempt = 0; attempt < retries; attempt++) {
                int x = x0 + rng.nextInt(r, 16 - r);
                int z = z0 + rng.nextInt(r, 16 - r);
                // Use a near-ground band, a sea-level band and the entire usable column.
                // The latter two also find gaps under roofs and below floating islands.
                int base = switch (rng.nextInt(4)) {
                    case 0 -> surface;
                    case 1, 2 -> sea;
                    default -> top;
                };
                int from = Math.max(bottom, base + 6);
                int to = Math.min(top, base + 102);
                int y = to - from >= 16 ? rng.nextInt(from, to + 1) : rng.nextInt(bottom, top + 1);
                if (sink.place(new Piece(kind, mask, x, y, z, turn))) {
                    total += size;
                    break;
                }
            }
        }
        return total;
    }

    static void place(WorldGenLevel level, ChunkAccess chunk, long seed, int fieldTop) {
        int percent = PlanTuning.floatingFieldPercent();
        if (percent == 0 || !RandomDimensions.isRandomDimension(level)) return;
        int low = Math.max(level.getMinY(), chunk.getMinY());
        int high = Math.min(level.getMaxY(), chunk.getMaxY());
        int spent = layer(level, chunk, seed, low, Math.min(fieldTop, high), percent, false, BUDGET);
        // The stored quart map is two-dimensional, but biome zoom can shift a
        // boundary at a different Y. Check the upper sky separately. The nether
        // density slide can extend eight blocks beyond the nominal roof.
        if (fieldTop < high - 18 && spent < BUDGET) {
            layer(level, chunk, seed, fieldTop + 9, high, percent, true, BUDGET - spent);
        }
    }

    private static int layer(WorldGenLevel level, ChunkAccess chunk, long seed, int low, int high,
            int percent, boolean aboveRoof, int budget) {
        if (high - low < 10 || budget < 4) return 0;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int sea = aboveRoof ? low : level.getSeaLevel();
        int sample = aboveRoof ? low + 16 : sea;
        var pos = new BlockPos.MutableBlockPos(x0 + 8, Math.clamp(sample, low, high), z0 + 8);
        int biome = RandomBiomeRegistry.oldIdOf(level.getBiome(pos).unwrapKey().orElse(null));
        var style = theme(biome, percent, PlanTuning.megaNature());
        if (style == null || RandomFeatureFactory.drawCountFor(biome) == 0) return 0;
        // Do not let an earlier floating object become the next one's floor.
        int surface = aboveRoof ? low : level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x0 + 8, z0 + 8);
        var palette = SkyForms.opaque(style.seed);
        for (int i = 0; i < palette.length; i++) {
            if (PoiTypes.hasPoi(palette[i])) palette[i] = Blocks.CALCITE.defaultBlockState();
        }
        var writer = new Writer(level, chunk, biome, palette, pos);
        return aboveRoof
                ? scatter(style, seed, x0, z0, low, high, sea, surface, true, budget, writer)
                : scatter(style, seed, x0, z0, low, high, sea, surface, writer);
    }

    private record Writer(WorldGenLevel level, ChunkAccess chunk, int biome, BlockState[] palette,
            BlockPos.MutableBlockPos pos) implements Sink {
        @Override
        public boolean place(Piece p) {
            var mask = p.model;
            int middle = p.y + mask.height() / 2;
            if (!chunk.getBlockState(pos.set(p.x, middle, p.z)).isAir()
                    || RandomBiomeRegistry.oldIdOf(level.getBiome(pos).unwrapKey().orElse(null)) != biome) return false;
            // Validate the entire silhouette and a vertical air gap before touching the world.
            for (int i = 0; i < mask.size(); i++) {
                int x = p.wx(i), y = p.wy(i), z = p.wz(i);
                if (!chunk.getBlockState(pos.set(x, y, z)).isAir()
                        || !chunk.getBlockState(pos.set(x, y - 1, z)).isAir()
                        || !chunk.getBlockState(pos.set(x, y + 1, z)).isAir()) return false;
            }
            for (int i = 0; i < mask.size(); i++) {
                level.setBlock(pos.set(p.wx(i), p.wy(i), p.wz(i)), palette[mask.role(i) - 1], Block.UPDATE_CLIENTS);
            }
            return true;
        }
    }

    private FloatingFields() {}
}
