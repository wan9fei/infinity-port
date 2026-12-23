package net.jhjack.infinity.worldgen.random;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/** Palette and terrain-stage writer for the large structures. Worldgen workers only touch their own chunk. */
public final class Megastructures {
    private final MountainField field;
    private final MegastructureMaterials materials;
    private final MegastructureBiomes biomes;
    private final MegaLandforms landforms;

    Megastructures(long seed, NoiseGeneratorSettings settings, boolean randomized, ClimateBiomeSource climate) {
        var box = settings.noiseSettings();
        field = new MountainField(seed, box.minY(), box.height(), settings.seaLevel(), randomized);
        landforms = new MegaLandforms(field);
        biomes = new MegastructureBiomes(climate);
        materials = new MegastructureMaterials(seed);
    }

    private void districtBlocks(ChunkAccess chunk, CityDistrict district, int x0, int z0, BiomeManager manager) {
        var window = biomes.window(x0, z0, manager,
                index -> materials.palette(district.seed(), index, district.turned()));
        var fixtures = new MegastructureFixtures(chunk, window);
        var pos = new BlockPos.MutableBlockPos();
        var column = new CityColumn(district);
        int base = field.sea() + CityDistrict.DECK;
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            column.build(x, z);
            if (column.start() > column.end()) continue;
            var uniform = window.uniformColumn(x, z);
            for (int h = column.start(); h <= column.end(); h++) {
                int slot = column.material(h);
                if (slot == CityColumn.EMPTY) continue;
                int y = base + h;
                fixtures.place(pos.set(x, y, z), uniform, slot);
            }
        }
        fixtures.finish();
    }

    private void placeFormation(ChunkAccess chunk, int x0, int z0, BiomeManager manager,
                                MegaLandforms.Sector sector) {
        if (!sector.intersects(x0, z0)) return;
        var window = biomes.window(x0, z0, manager, index -> materials.palette(sector.seed(), index, false));
        var pos = new BlockPos.MutableBlockPos();
        boolean airborne = sector.kind() != MegaLandforms.Kind.PILLARS;
        sector.draw(field, x0, z0, (x, y, z, slot) -> {
            pos.set(x, y, z);
            if (airborne && !chunk.getBlockState(pos).isAir()) return;
            chunk.setBlockState(pos, window.at(window.uniformColumn(x, z), x, y, z, slot));
        });
    }

    ChunkAccess place(ChunkAccess chunk, BiomeManager manager) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        if (field.height() == CityDistrict.HEIGHT) {
            var district = CityDistrict.at(field.seed(), x0, z0, field.randomized());
            if (district.includes(x0, z0, 16)) {
                districtBlocks(chunk, district, x0, z0, manager);
                return chunk;
            }
            var cell = landforms.cell(x0, z0);
            placeFormation(chunk, x0, z0, manager, cell.primary());
            placeFormation(chunk, x0, z0, manager, cell.sky());
        }
        var site = MegastructureLayout.at(field, x0, z0);
        if (field.height() == CityDistrict.HEIGHT && site != null
                && !CityDistrict.allowsMonument(field.seed(), site, field.randomized())) return chunk;
        if (site == null || x0 + 15 < site.x() - site.radius() || x0 > site.x() + site.radius()
                || z0 + 15 < site.z() - site.radius() || z0 > site.z() + site.radius()) return chunk;
        var window = biomes.window(x0, z0, manager,
                index -> materials.palette(site.seed(), index, site.rotated()));
        var fixtures = new MegastructureFixtures(chunk, window);
        var pos = new BlockPos.MutableBlockPos();
        int low = chunk.getMinY() + 1;
        int high = Math.min(chunk.getMaxY(), site.base() + site.rise());
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            var column = site.column(x, z);
            if (column == null) continue;
            var uniform = window.uniformColumn(x, z);
            int ground = Math.max(low, field.groundAt(x, z) - 2);
            if (column.supported()) {
                for (int y = ground; y < site.base() && y <= high; y++) {
                    chunk.setBlockState(pos.set(x, y, z),
                            window.at(uniform, x, y, z, MegastructureLayout.RIB));
                }
            }
            for (int y = Math.max(ground, site.base()); y <= high; y++) {
                int slot = column.block(y - site.base());
                if (slot != MegastructureLayout.EMPTY) fixtures.place(pos.set(x, y, z), uniform, slot);
            }
        }
        fixtures.finish();
        return chunk;
    }
}
