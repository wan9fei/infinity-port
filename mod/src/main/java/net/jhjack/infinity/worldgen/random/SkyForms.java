package net.jhjack.infinity.worldgen.random;

import java.util.SplittableRandom;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.jspecify.annotations.Nullable;

/**
 * Chunk-clipped sky sculptures. A site stays entirely inside its 12 x 12 chunk region.
 * Every chunk derives the same centre, orientation and palette from the same biome column.
 * No neighbor reads, placement tickets, per-voxel noise, or mutable shared RNG.
 */
final class SkyForms {
    enum Kind {
        CRYSTAL,
        DISC,
        SPIRAL,
        LINKS,
        CUBE_FRAME,
        BOX_FRAME,
        DODECAHEDRON,
        DODECA_FRAME,
        TETRAKIS,
        CYLINDER,
        TETRAHEDRON,
        OCTA_FRAME,
        ICOSA_FRAME,
        MOBIUS,
        GYROSCOPE,
        HOURGLASS,
        GEAR,
        HORN,
        CRESCENT,
        BLOOM,
        LANTERN,
        SNOWFLAKE,
        HONEYCOMB,
        SAILBOAT
    }
    static final Kind[] KINDS = Kind.values();
    static final int SPAN = 192;
    private static final int MARGIN = 52;
    private static final double TAU = Math.PI * 2;

    record Anchor(int x, int z, long seed) {}
    record Site(int x, int y, int z, int radius, long palette, Kind kind, double cosA, double sinA, double cosB,
            double sinB, double cosC, double sinC, SkyVariation variation) {
        /** Return 0 outside the silhouette, 1..4 for the four material roles. */
        int at(double u, double v, double w) {
            return switch (kind) {
                case CRYSTAL -> crystal(u, v, w);
                case DISC -> variation.disc(u / radius, v / radius, w / radius);
                case SPIRAL -> spiral(u, v, w);
                case LINKS -> variation.links(u / radius, v / radius, w / radius);
                default -> SkyGeometry.at(kind, u / radius, v / radius, w / radius, variation);
            };
        }

        // Interlocking doubly terminated hexagonal prisms. Thin pale bevels catch the light.
        private int crystal(double u, double v, double w) {
            int main = prism(u, v, w, radius * .225 * variation.width(), radius * .96);
            if (main != 0)
                return main;
            if (Math.abs(v) > radius * .72)
                return 0;
            double s = u < 0 ? -1 : 1;
            v *= variation.chirality();
            int side = prism((s * u - radius * .27) * .866 - v * .5, v * .866 + (s * u - radius * .27) * .5,
                    w - s * radius * .064, radius * .135, radius * (s > 0 ? .64 : .47) * variation.aspect());
            if (side != 0)
                return side;
            return prism(u + radius * .062, v * .8 - (w + radius * .25) * .6, (w + radius * .25) * .8 + v * .6,
                    radius * .128, radius * .49);
        }

        private static int prism(double u, double v, double w, double width, double length) {
            double end = Math.abs(v) / length;
            if (end >= 1)
                return 0;
            double taper = Math.min(1, (1 - end) * 2.85);
            double a = Math.abs(w), b = .8660254 * Math.abs(u) + a * .5;
            double edge = Math.max(a, b);
            if (edge > width * taper + .26)
                return 0;
            if (end > .94 || (Math.abs(a - b) < .65 && edge > width * taper - .9))
                return 4;
            if (end > .65)
                return u * w < 0 ? 3 : 2;
            return a > b ? 2 : u < 0 ? 1 : 3;
        }

        // A widening, open spiral shell. Test the two adjacent windings across the atan2 seam.
        private int spiral(double u, double v, double w) {
            if (Math.abs(v) > radius * .172 + 1)
                return 0;
            double r = Math.sqrt(u * u + w * w) / radius;
            double a = (Math.atan2(w * variation.chirality(), u) + Math.PI) / TAU;
            for (int i = 0; i <= 3; i++) {
                double turn = a + i;
                if (turn > variation.turns())
                    break;
                turn *= 2.36 / variation.turns();
                double mid = .09 + turn * .32;
                double dr = r - mid;
                double width = (.044 + turn * .048) * variation.width();
                double h = v / radius;
                double d2 = dr * dr + h * h * .88;
                if (d2 > width * width)
                    continue;
                if (turn > 2 && d2 < width * width * .41)
                    continue;
                if (turn > 2.30)
                    return 4;
                return (int) (turn * 16) % 4 == 0 ? 3 : (dr > 0 ? 1 : 2);
            }
            return 0;
        }

        void raster(int x0, int z0, Voxel sink) {
            int r2 = radius * radius;
            for (int x = Math.max(x0, x() - radius); x <= Math.min(x0 + 15, x() + radius); x++) {
                for (int z = Math.max(z0, z() - radius); z <= Math.min(z0 + 15, z() + radius); z++) {
                    int dx = x - x(), dz = z - z();
                    int reach = r2 - dx * dx - dz * dz;
                    if (reach < 0)
                        continue;
                    int dy = (int) Math.sqrt(reach);
                    double a = dx * cosA + dz * sinA, b = dz * cosA - dx * sinA;
                    for (int h = -dy; h <= dy; h++) {
                        double across = h * sinB + b * cosB;
                        int role = at(a * cosC - across * sinC, h * cosB - b * sinB, a * sinC + across * cosC);
                        if (role != 0)
                            sink.write(x, y + h, z, role);
                    }
                }
            }
        }
    }

    @FunctionalInterface
    interface Voxel {
        void write(int x, int y, int z, int role);
    }

    static @Nullable Anchor anchor(long seed, int x0, int z0) {
        int cx = Math.floorDiv(x0, SPAN), cz = Math.floorDiv(z0, SPAN);
        long k = Seeds.mix64(seed ^ cx * 0x893ace319a6304d9L ^ cz * 0xd14462c659bcab41L);
        if (Math.floorMod(k, 5) >= 3)
            return null;
        var rng = new SplittableRandom(k);
        return new Anchor(cx * SPAN + rng.nextInt(MARGIN, SPAN - MARGIN),
                cz * SPAN + rng.nextInt(MARGIN, SPAN - MARGIN), rng.nextLong());
    }

    static @Nullable Site site(Anchor centre, int biome, int min, int max, int sea, boolean caves) {
        if (max - min < 56 || biome == RandomBiomeRegistry.UNKNOWN_OLD_ID)
            return null;
        long local = Seeds.mix64(centre.seed() ^ biome);
        var rng = new SplittableRandom(local);
        int r = Math.min((max - min - 8) / 2, rng.nextInt(25, 51));
        int lo = min + r + 3, hi = max - r - 3;
        int y = caves ? rng.nextInt(lo, hi + 1) : Math.clamp(sea + r + rng.nextInt(54, 125), lo, hi);
        // Give each biome a recognizable family, but allow neighboring sites to differ.
        long signature = Seeds.mix64(biome ^ 0x645e47da84f98251L);
        Kind kind = KINDS[Math.floorMod(rng.nextInt(3) == 0 ? signature : local, KINDS.length)];
        // Keep the placement, size and kind from existing saves. Key new details and
        // orientation by the absolute centre so mirrored cells do not copy each other.
        long detail = Seeds.cell(local, centre.x(), centre.z());
        rng = new SplittableRandom(detail);
        double az = rng.nextDouble(TAU);
        double tilt = switch (kind) {
            case HOURGLASS, LANTERN, SAILBOAT, HORN -> rng.nextDouble(-.28, .28);
            case CRYSTAL, CRESCENT -> rng.nextDouble(-.76, .76);
            default -> Math.acos(2 * rng.nextDouble() - 1);
        };
        double roll = rng.nextDouble(TAU);
        return new Site(centre.x(), y, centre.z(), r, signature, kind, Math.cos(az), Math.sin(az), Math.cos(tilt),
                Math.sin(tilt), Math.cos(roll), Math.sin(roll), SkyVariation.of(detail));
    }

    static BlockState[] materials(Site site) {
        if (site.kind == Kind.CRYSTAL) {
            // Opaque facets avoid a large stack of translucent faces.
            return switch (Math.floorMod(site.palette >>> 4, 3)) {
                case 0 ->
                    colors(Blocks.DARK_PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.EMERALD_BLOCK, Blocks.PACKED_ICE);
                case 1 -> colors(Blocks.BLUE_ICE, Blocks.PACKED_ICE, Blocks.PRISMARINE, Blocks.CALCITE);
                default ->
                    colors(Blocks.DARK_PRISMARINE, Blocks.WARPED_WART_BLOCK, Blocks.PRISMARINE, Blocks.PACKED_ICE);
            };
        }
        return opaque(site.palette);
    }

    static BlockState[] opaque(long seed) {
        var rng = new SplittableRandom(seed);
        var pool = GeneratorSpec.groundPool();
        var result = colors(Blocks.DEEPSLATE_TILES, Blocks.CUT_SANDSTONE, Blocks.WARPED_PLANKS, Blocks.CALCITE);
        for (int role = 0; role < result.length && !pool.isEmpty(); role++) {
            for (int attempt = 0; attempt < 24; attempt++) {
                var state = BlockMapper.resolve(pool.get(rng.nextInt(pool.size())));
                if (state.hasBlockEntity() || state.isAir() || state.isRandomlyTicking()
                        || state.getBlock() instanceof FallingBlock || !state.getFluidState().isEmpty()
                        || !state.isSolidRender() || state.getLightEmission() != 0)
                    continue;
                result[role] = state;
                break;
            }
        }
        return result;
    }

    private static BlockState[] colors(Block a, Block b, Block c, Block d) {
        return new BlockState[] {
                a.defaultBlockState(), b.defaultBlockState(), c.defaultBlockState(), d.defaultBlockState()};
    }

    static ChunkAccess decorate(
            ChunkAccess chunk, ClimateBiomeSource source, long seed, int type, int min, int height, int sea) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        Anchor point = anchor(seed, x0, z0);
        if (point == null || Math.abs(x0 + 8 - point.x) > 58 || Math.abs(z0 + 8 - point.z) > 58)
            return chunk;
        int idx = source.biomeIndexAt(point.x >> 2, point.z >> 2);
        int oldId = source.oldIdOf(source.holders().get(idx));
        if (oldId < 0 || RandomFeatureFactory.drawCountFor(oldId) == 0)
            return chunk;
        int bottom = Math.max(chunk.getMinY(), min);
        int top = Math.min(chunk.getMaxY(), min + height - 1);
        Site form = site(point, oldId, bottom, top, sea, type == DimensionSpec.GENERATOR_CAVES);
        if (form == null || Math.abs(x0 + 8 - form.x) > form.radius + 8
                || Math.abs(z0 + 8 - form.z) > form.radius + 8)
            return chunk;
        var palette = materials(form);
        var pos = new BlockPos.MutableBlockPos();
        form.raster(x0, z0, (x, y, z, role) -> {
            pos.set(x, y, z);
            if (chunk.getBlockState(pos).isAir())
                chunk.setBlockState(pos, palette[role - 1]);
        });
        return chunk;
    }

    private SkyForms() {}
}
