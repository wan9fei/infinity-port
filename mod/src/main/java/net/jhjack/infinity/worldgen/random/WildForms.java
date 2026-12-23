package net.jhjack.infinity.worldgen.random;

import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/** Per-generator plans. No world or chunk references are kept in the cache. */
final class WildForms {
    static final int SPAN = 112;
    private static final long SITE = 0x3214fe1a834c0067L;
    private static final long LOCAL = 0x9b7c5122def34158L;
    private final AtomicReferenceArray<Cell> cells = new AtomicReferenceArray<>(64);

    record Anchor(int x, int z, long salt) {}
    record Variety(WildKind kind, long seed, int radius, int length, long palette) {
        Growth.Model model() {
            return kind.build(seed, radius, length);
        }
    }
    record Site(int x, int y, int z, Variety spec, Growth.Model model) {}
    private record Cell(int u, int v, @Nullable Site site, BlockState[] materials) {}

    static Anchor anchor(long seed, int u, int v) {
        var rng = new SplittableRandom(Seeds.cell(seed ^ SITE, u, v));
        return new Anchor(
                u * SPAN + rng.nextInt(37, SPAN - 37), v * SPAN + rng.nextInt(37, SPAN - 37), rng.nextLong());
    }
    // A small local flora changes the balance by biome. Most sites still use the
    // entire catalogue, even when a random dimension contains just one biome.
    static @Nullable Variety pick(long seed, int biome, boolean local) {
        if (biome < 0 || biome == RandomBiomeRegistry.UNKNOWN_OLD_ID)
            return null;
        long family = Seeds.mix64((local ? LOCAL : SITE) ^ biome);
        var rng = new SplittableRandom(Seeds.mix64(seed ^ family));
        int density = (int) (family >>> 16) & 3;
        if (rng.nextInt(100) >= (local ? 10 + 9 * density : 42 + 14 * density))
            return null;
        var pool = local ? WildKind.PATCH : WildKind.SKY;
        var kind = rng.nextInt(4) == 0 ? pool[Math.floorMod(Seeds.mix64(family + rng.nextInt(3)), pool.length)]
                                       : pool[rng.nextInt(pool.length)];
        int r = local ? rng.nextInt(4, 8) : rng.nextInt(14, 37);
        if (kind == WildKind.ZIGZAG)
            r = rng.nextInt(4, 13);
        int height = local ? rng.nextInt(9, 22) : rng.nextInt(r + 1, 2 * r + 6);
        long colors = Seeds.mix64(family ^ kind.ordinal() * 0x27fd832fedL ^ rng.nextInt(4));
        return new Variety(kind, rng.nextLong(), r, height, colors);
    }

    static @Nullable Site plan(Anchor a, int biome, int low, int high, int sea, boolean caves) {
        var variety = pick(a.salt, biome, false);
        if (variety == null || high - low < variety.length + 5)
            return null;
        var form = variety.model();
        var rng = new SplittableRandom(Seeds.mix64(a.salt ^ LOCAL));
        int top = high - form.height() - 2;
        int y = caves ? rng.nextInt(low + 2, top + 1) : Math.clamp(sea + rng.nextInt(35, 129), low + 2, top);
        return new Site(a.x, y, a.z, variety, form);
    }

    void decorate(ChunkAccess chunk, ClimateBiomeSource source, long seed, int type, int min, int height, int sea) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int u = Math.floorDiv(x0, SPAN), v = Math.floorDiv(z0, SPAN);
        int key = (u & 7) + 8 * (v & 7);
        var cell = cells.get(key);
        if (cell == null || cell.u != u || cell.v != v) {
            var a = anchor(seed, u, v);
            int idx = source.biomeIndexAt(a.x >> 2, a.z >> 2);
            int biome = source.oldIdOf(source.holders().get(idx));
            int low = Math.max(min, chunk.getMinY()), high = Math.min(min + height - 1, chunk.getMaxY());
            Site site = biome < 0 || RandomFeatureFactory.drawCountFor(biome) == 0
                    ? null
                    : plan(a, biome, low, high, sea, type == DimensionSpec.GENERATOR_CAVES);
            cell = new Cell(u, v, site, site == null ? null : SkyForms.opaque(site.spec.palette));
            cells.set(key, cell);
        }
        if (cell.site == null)
            return;
        var site = cell.site;
        var palette = cell.materials;
        var pos = new BlockPos.MutableBlockPos();
        site.model.paint(site.x, site.y, site.z, x0, z0, (x, y, z, role) -> {
            pos.set(x, y, z);
            if (chunk.getBlockState(pos).isAir())
                chunk.setBlockState(pos, palette[role - 1]);
        });
    }

    static long patchSeed(long seed, int x0, int z0) {
        return Seeds.mix64(seed ^ LOCAL ^ ((long) x0 << 32) ^ Integer.toUnsignedLong(z0));
    }

    /** Make the lowest pixel in one of the model's actual feet rest on terrain.
     * This also works for hollow models and footprints with no central block. */
    static void patch(WorldGenLevel level, ChunkAccess chunk, long seed) {
        if (!RandomDimensions.isRandomDimension(level))
            return;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x0 + 8, z0 + 8);
        int sample = surface > level.getMaxY() || surface <= level.getMinY() ? level.getSeaLevel() : surface;
        var pos = new BlockPos.MutableBlockPos(x0 + 8, Math.clamp(sample, level.getMinY(), level.getMaxY()), z0 + 8);
        var owner = level.getBiome(pos).unwrapKey().orElse(null);
        int biome = RandomBiomeRegistry.oldIdOf(owner);
        var spec = pick(patchSeed(seed, x0, z0), biome, true);
        if (spec == null || RandomFeatureFactory.drawCountFor(biome) == 0)
            return;
        var model = spec.model();
        int r = model.radius(), h = model.height();
        var rng = new SplittableRandom(spec.seed);
        int cx = x0 + rng.nextInt(r, 16 - r), cz = z0 + rng.nextInt(r, 16 - r);
        byte[] pixels = new byte[h * 256];
        int[] foot = {h, 0, 0};
        model.paint(cx, 0, cz, x0, z0, (x, y, z, role) -> {
            pixels[(y << 8) + ((z - z0) << 4) + x - x0] = (byte) role;
            if (y < foot[0]
                    || y == foot[0]
                            && Math.abs(x - cx) + Math.abs(z - cz)
                                    < Math.abs(foot[1] - cx) + Math.abs(foot[2] - cz)) {
                foot[0] = y;
                foot[1] = x;
                foot[2] = z;
            }
        });
        if (foot[0] == h)
            return;
        int y = net.jhjack.infinity.worldgen.feature.MicroLandforms.base(level, pos, foot[1], foot[2], h, 0);
        if (y <= level.getMinY() || !level.getBiome(pos.set(foot[1], y, foot[2])).is(owner))
            return;
        var palette = SkyForms.opaque(spec.palette);
        for (int i = foot[0] << 8; i < pixels.length; i++) {
            if (pixels[i] == 0)
                continue;
            pos.set(x0 + (i & 15), y + (i >> 8) - foot[0], z0 + ((i >> 4) & 15));
            if (level.getBlockState(pos).isAir())
                level.setBlock(pos, palette[pixels[i] - 1], Block.UPDATE_CLIENTS);
        }
    }
}
