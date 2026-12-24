package net.jhjack.gameplay.speedrun;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A slower, per-runner survey of this dimension supplements the frequent close scan.
 * A palette is only a reason to look. It is never itself proof that a material is accessible.
 * Keep coordinates only for confirmed exposed, breakable blocks in already loaded sections.
 */
final class DimensionSurvey {
    static final int RADIUS = 40, HEIGHT = 20;
    private static final int MAX_STATES = 512;
    private record Section(int x, int y, int z, int distance) {}
    private final ServerLevel level;
    private final List<Section> sections = new ArrayList<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
    private final Map<BlockState, BlockPos> found = new IdentityHashMap<>();
    private Map<BlockState, BlockPos> previous = Map.of();
    private BlockPos origin;
    private int section, cell;

    private Map<String, List<RunPlanner.Material>> candidates;

    private final PlacedBlocks builds;

    DimensionSurvey(ServerLevel level) {
        this.level = level;
        builds = PlacedBlocks.in(level);
    }

    Map<String, List<RunPlanner.Material>> terrain(HarvestIndex loot) {
        if (candidates != null) return candidates;
        candidates = new HashMap<>();
        if (level.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator generator) {
            for (var state : generator.terrainMaterials()) {
                String source = RunItems.block(state.getBlock());
                for (var drop : loot.drops(state.getBlock())) {
                    if (!drop.applies(state)) continue;
                    var material = new RunPlanner.Material(source, drop.tool());
                    candidates.computeIfAbsent(drop.item(), key -> new ArrayList<>()).add(material);
                    if (state.is(BlockTags.LOGS)) candidates.computeIfAbsent("$log", key -> new ArrayList<>()).add(material);
                    if (state.is(BlockTags.PLANKS)) candidates.computeIfAbsent("$planks", key -> new ArrayList<>()).add(material);
                }
            }
        }
        return candidates;
    }

    private static int gap(int origin, int start) {
        return Math.max(0, Math.max(start - origin, origin - (start + 15)));
    }

    private void start(BlockPos center) {
        section = cell = 0;
        previous = origin != null && center.distSqr(origin) < RADIUS * RADIUS ? new IdentityHashMap<>(found) : Map.of();
        found.clear();
        sections.clear();
        origin = center;
        int low = Math.max(level.getMinSectionY(), (center.getY() - HEIGHT) >> 4);
        int high = Math.min(level.getMaxSectionY(), (center.getY() + HEIGHT) >> 4);
        for (int cx = (center.getX() - RADIUS) >> 4; cx <= (center.getX() + RADIUS) >> 4; cx++) {
            int x = gap(center.getX(), cx << 4);
            for (int cz = (center.getZ() - RADIUS) >> 4; cz <= (center.getZ() + RADIUS) >> 4; cz++) {
                int z = gap(center.getZ(), cz << 4);
                for (int sy = low; sy <= high; sy++) {
                    int y = gap(center.getY(), sy << 4);
                    int distance = x * x + y * y + z * z;
                    if (distance <= RADIUS * RADIUS) sections.add(new Section(cx, sy, cz, distance));
                }
            }
        }
        sections.sort(Comparator.comparingInt(Section::distance));
    }

    void step(BlockPos center, long deadline) {
        if (section >= sections.size() || center.distSqr(origin) > 20 * 20) start(center);
        int budget = 8192;
        while (section < sections.size() && budget > 0 && System.nanoTime() < deadline) {
            var box = sections.get(section);
            var chunk = level.getChunkSource().getChunkNow(box.x, box.z);
            if (chunk == null) { section++; cell = 0; continue; }
            var cells = chunk.getSection(level.getSectionIndexFromSectionY(box.y));
            if (cells.hasOnlyAir() || cell == 0 && !cells.maybeHas(s -> {
                if (s.isAir()) return false;
                var hit = found.get(s);
                return hit == null || origin.distSqr(hit) > box.distance;
            })) { section++; cell = 0; continue; }
            int end = Math.min(4096, cell + budget);
            budget -= end - cell;
            for (; cell < end; cell++) {
                if ((cell & 127) == 0 && System.nanoTime() >= deadline) return;
                int x = cell & 15, z = cell >> 4 & 15, y = cell >> 8;
                var state = cells.getBlockState(x, y, z);
                if (state.isAir()) continue;
                cursor.set((box.x << 4) + x, (box.y << 4) + y, (box.z << 4) + z);
                if (Math.abs(cursor.getY() - origin.getY()) > HEIGHT) continue;
                double distance = origin.distSqr(cursor);
                if (distance > RADIUS * RADIUS) continue;
                var old = found.get(state);
                if (old == null ? found.size() >= MAX_STATES : origin.distSqr(old) <= distance) continue;
                if (builds.contains(cursor, state.getBlock()) || state.getDestroySpeed(level, cursor) < 0 || !level.getWorldBorder().isWithinBounds(cursor)
                        || !SceneScan.exposed(level, cursor, side)) continue;
                found.put(state, cursor.immutable());
            }
            if (cell == 4096) { section++; cell = 0; }
        }
    }

    void merge(BlockPos center, Map<BlockState, BlockPos> local) {
        merge(center, found, local);
        merge(center, previous, local);
    }

    private void merge(BlockPos center, Map<BlockState, BlockPos> candidates, Map<BlockState, BlockPos> local) {
        for (var e : candidates.entrySet()) {
            var pos = e.getValue();
            var nearer = local.get(e.getKey());
            double distance = center.distSqr(pos);
            if (distance > RADIUS * RADIUS || Math.abs(center.getY() - pos.getY()) > HEIGHT
                    || nearer != null && center.distSqr(nearer) <= distance) continue;
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (!builds.contains(pos, e.getKey().getBlock()) && chunk != null
                    && chunk.getBlockState(pos) == e.getKey() && SceneScan.exposed(level, pos, side))
                local.put(e.getKey(), pos);
        }
    }
}
