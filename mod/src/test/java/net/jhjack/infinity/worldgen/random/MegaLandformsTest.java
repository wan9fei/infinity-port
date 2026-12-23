package net.jhjack.infinity.worldgen.random;

import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static net.jhjack.infinity.worldgen.random.MegaLandforms.*;

class MegaLandformsTest {
    private static final MountainField FIELD = new MountainField(-80513799L, -64, 1024, 128, true);

    @Test
    void sectorsRebuildDeterministicallyAndKeepPiecesInsideTheirOwningCell() {
        for (boolean randomized : new boolean[] {false, true}) {
            var field = new MountainField(FIELD.seed(), -64, 1024, 128, randomized);
            var atlas = new MegaLandforms(field);
            var kinds = EnumSet.noneOf(Kind.class);
            int narrow = 0, wide = 0;
            for (int u = -7; u <= 7; u++)
                for (int v = -7; v <= 7; v++) {
                    var cell = atlas.cell(u * SIZE, v * SIZE);
                    assertSame(cell, atlas.cell((u + 1) * SIZE - 1, (v + 1) * SIZE - 1));
                    atlas.cell((u + 4) * SIZE, v * SIZE); // trigger a direct-mapped cache eviction
                    assertEquals(cell, atlas.cell(u * SIZE, v * SIZE));
                    for (var tile : new Sector[] {cell.primary(), cell.sky()}) {
                        if (tile.pieces().isEmpty())
                            continue;
                        kinds.add(tile.kind());
                        for (Piece p : tile.pieces()) {
                            int r = p.extent();
                            assertTrue(p.x() - r >= u * SIZE && p.x() + r < (u + 1) * SIZE);
                            assertTrue(p.z() - r >= v * SIZE && p.z() + r < (v + 1) * SIZE);
                            if (p instanceof Pillar pillar) {
                                if (pillar.radius() <= 14)
                                    narrow++;
                                if (pillar.radius() >= 17)
                                    wide++;
                            }
                        }
                    }
                }
            assertTrue(narrow > 0 && wide > 0);
            assertEquals(EnumSet.allOf(Kind.class), kinds);
        }
        assertTrue(MegaLandforms.plan(new MountainField(31, -64, 384, 43), 8, 7).pieces().isEmpty());
    }

    @Test
    void giantGeometryAvoidsDistrictsAndMonumentsRegardlessOfChunkOrder() {
        var atlas = new MegaLandforms(FIELD);
        var tested = EnumSet.noneOf(Kind.class);
        // Prefer the original 9x9 sample first. Check a wider area for rarer types.
        for (int range : new int[] {4, 10})
            for (int u = -range; u <= range; u++)
                for (int v = -range; v <= range; v++) {
                    var cell = atlas.cell(u * SIZE, v * SIZE);
                    for (var tile : new Sector[] {cell.primary(), cell.sky()}) {
                        if (tile.pieces().isEmpty() || !tested.add(tile.kind()))
                            continue;
                        var actual = render(tile, false);
                        assertEquals(actual, render(tile, true));
                        System.out.println("GIANT " + tile.kind() + " " + actual);
                        assertTrue(actual.blocks > 10_000 && actual.chunks > 10, tile.kind() + " " + actual);
                        switch (tile.kind()) {
                            case PILLARS -> assertTrue(actual.grounded && actual.height > 160);
                            case CRYSTALS -> assertTrue(!actual.grounded && actual.height >= 120);
                            case RIBBON -> assertTrue(!actual.grounded && actual.span > 170);
                            case DNA -> assertTrue(!actual.grounded && actual.height >= 202 && actual.span >= 48);
                            case CHAIN ->
                                assertTrue(!actual.grounded && actual.height > 150 && tile.pieces().size() >= 2);
                            case METEOR -> assertTrue(!actual.grounded && actual.span >= 90);
                            case NEBULA -> assertTrue(!actual.grounded && actual.span >= 90);
                            default -> assertTrue(!actual.grounded && Math.max(actual.span, actual.height) >= 150);
                        }
                    }
                }
        assertEquals(EnumSet.allOf(Kind.class), tested);
    }

    @Test
    void newSkyLayerContainsDistinctLinkedGeometryAndBothAirspaceScales() {
        var atlas = new MegaLandforms(FIELD);
        boolean wideMeteor = false, wideNebula = false, narrowMeteor = false, narrowNebula = false;
        int total = 0;
        for (int u = -10; u <= 10; u++)
            for (int v = -10; v <= 10; v++) {
                var sky = atlas.cell(SIZE * u, SIZE * v).sky();
                if (sky.pieces().isEmpty())
                    continue;
                total++;
                var first = sky.pieces().getFirst();
                switch (sky.kind()) {
                    case DNA -> {
                        var helix = (MegaSky.Helix) first;
                        assertTrue(helix.height() > helix.pitch());
                        // Exactly two distant backbone centres are present away from a base pair.
                        int h = 6;
                        double angle = helix.phase() + h * Math.TAU / helix.pitch();
                        for (int sign : new int[] {-1, 1}) {
                            int x = helix.x() + (int) Math.round(sign * helix.radius() * Math.cos(angle));
                            int z = helix.z() + (int) Math.round(sign * helix.radius() * Math.sin(angle));
                            assertEquals(sign > 0 ? CityColumn.WALL : CityColumn.FRAME, at(sky, x, helix.y() + h, z));
                        }
                        assertEquals(CityColumn.EMPTY, at(sky, helix.x(), helix.y() + h, helix.z()));
                        assertEquals(CityColumn.BACKING_LIGHT, at(sky, helix.x(), helix.y() + 12, helix.z()));
                    }
                    case CHAIN -> {
                        var last = (MegaSky.Link) first;
                        assertEquals(FIELD.bottom() + FIELD.height() - 3, last.y() + last.straight() + last.extent());
                        for (int i = 1; i < sky.pieces().size(); i++) {
                            var next = (MegaSky.Link) sky.pieces().get(i);
                            assertNotEquals(last.turned(), next.turned());
                            assertTrue(last.y() > next.y()
                                    && last.y() - next.y() < 2 * (last.straight() + last.radius()));
                            last = next;
                        }
                    }
                    case METEOR -> {
                        var head = (MegaSky.Orb) first;
                        assertEquals(CityColumn.DARK, head.material());
                        int span = span(sky);
                        wideMeteor |= span > 170;
                        narrowMeteor |= span < 145;
                    }
                    case NEBULA -> {
                        var core = (MegaSky.Orb) first;
                        assertTrue(sky.pieces().size() > 350);
                        wideNebula |= core.extent() == 14;
                        narrowNebula |= core.extent() == 10;
                    }
                    default -> assertInstanceOf(MegaSky.Giant.class, first);
                }
            }
        assertTrue(total > 200 && wideMeteor && wideNebula && narrowMeteor && narrowNebula);
    }

    @Test
    void brokenPillarsContainAnOpenFaultAndSuspendedDebris() {
        int intact = 0, broken = 0, checked = 0;
        for (int u = -10; u <= 10; u++)
            for (int v = -10; v <= 10; v++) {
                var primary = MegaLandforms.plan(FIELD, u, v);
                for (Piece p : primary.pieces()) {
                    if (!(p instanceof Pillar col))
                        continue;
                    var fault = col.fault();
                    if (fault == null) {
                        intact++;
                        continue;
                    }
                    broken++;
                    if (checked >= 15)
                        continue;
                    int x = col.x() + col.radius(), z = col.z(), cy = fault.surface(col.radius(), 0);
                    int[] debris = {0}, open = {0}, above = {0}, below = {0};
                    for (int sx = col.x() - col.extent() & ~15; sx <= col.x() + col.extent(); sx += 16)
                        for (int sz = col.z() - col.extent() & ~15; sz <= col.z() + col.extent(); sz += 16)
                            col.draw(FIELD, sx, sz, (wx, wy, wz, slot) -> {
                                int split = fault.surface(wx - col.x(), wz - col.z());
                                if (Math.abs(wy - split) < fault.gap() - 1)
                                    debris[0]++;
                                if (wx == x && wz == z) {
                                    if (Math.abs(wy - cy) == fault.gap() - 1)
                                        open[0]++;
                                    if (wy > cy + fault.gap())
                                        above[0]++;
                                    if (wy < cy - fault.gap())
                                        below[0]++;
                                }
                            });
                    assertTrue(debris[0] > 0 && above[0] > 0 && below[0] > 0 && open[0] == 0);
                    checked++;
                }
            }
        assertTrue(intact > 50 && broken > 50 && checked == 15);
        System.out.println("PILLARS " + broken + " broken, " + intact + " intact");
    }

    private static int span(Sector sector) {
        var lead = sector.pieces().getFirst();
        double longest = 0;
        for (Piece p : sector.pieces())
            longest = Math.max(longest, Math.hypot(p.x() - lead.x(), p.z() - lead.z()));
        return (int) longest;
    }

    private static int at(Sector sector, int x, int y, int z) {
        int[] result = {CityColumn.EMPTY};
        sector.draw(FIELD, x & ~15, z & ~15, (wx, wy, wz, slot) -> {
            if (x == wx && y == wy && z == wz && result[0] == CityColumn.EMPTY)
                result[0] = slot;
        });
        return result[0];
    }

    private record Shape(long fingerprint, int blocks, int chunks, int height, int span, boolean grounded) {}

    private static Shape render(Sector tile, boolean reverse) {
        int side = SIZE / 16;
        int chunks = 0;
        var check = new Check();
        for (int i = 0; i < side * side; i++) {
            int index = reverse ? side * side - 1 - i : i;
            check.x0 = tile.u() * SIZE + (index % side) * 16;
            check.z0 = tile.v() * SIZE + (index / side) * 16;
            if (!tile.intersects(check.x0, check.z0))
                continue;
            var site = MegastructureLayout.at(FIELD, check.x0, check.z0);
            check.neighbour = site != null && CityDistrict.allowsMonument(FIELD.seed(), site, true) ? site : null;
            int before = check.blocks;
            tile.draw(FIELD, check.x0, check.z0, check);
            if (check.blocks != before) {
                chunks++;
                assertFalse(CityDistrict.at(FIELD.seed(), check.x0, check.z0, true).includes(check.x0, check.z0, 16));
            }
        }
        return new Shape(check.hash, check.blocks, chunks, check.maxY - check.minY,
                Math.max(check.maxX - check.minX, check.maxZ - check.minZ), check.grounded);
    }

    private static final class Check implements Writer {
        int x0, z0, blocks;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        long hash;
        boolean grounded;
        MegastructureLayout.Site neighbour;

        @Override
        public void set(int x, int y, int z, int slot) {
            if (x < x0 || x >= x0 + 16 || z < z0 || z >= z0 + 16)
                fail("off-chunk write");
            if (y <= FIELD.bottom() || y >= FIELD.bottom() + FIELD.height() || slot == 0)
                fail("invalid voxel");
            if (neighbour != null && y <= neighbour.base() + neighbour.rise()
                    && Math.abs(x - neighbour.x()) <= neighbour.radius()
                    && Math.abs(z - neighbour.z()) <= neighbour.radius())
                fail("monument overlap");
            if (y < minY && y <= FIELD.groundAt(x, z))
                grounded = true;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            blocks++;
            hash += Seeds.mix64(((long) x << 44) ^ ((long) z << 20) ^ ((long) y << 6) ^ slot);
        }
    }
}
