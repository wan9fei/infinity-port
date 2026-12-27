package net.jhjack.gameplay.speedrun;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

/** Positional facts for farming. Never plant, roll loot, or ask the world for a chunk. */
final class FarmSites {
    static final String PLANT = "$farm/plant", PLACE = "$farm/place";
    private static final String SUPPORT = PLACE + "/";
    static String till(String block) { return "$farm/till/" + block; }
    static String grow(String crop) { return "$farm/grow/" + crop; }
    static String harvest(String crop) { return "$farm/harvest/" + crop; }
    static String blocked(String block) { return "$farm/blocked/" + block; }
    static String support(Map<String, BlockPos> blocks) {
        var place = blocks.get(PLACE);
        if (place != null) for (var entry : blocks.entrySet())
            if (entry.getKey().startsWith(SUPPORT) && place.equals(entry.getValue()))
                return entry.getKey().substring(SUPPORT.length());
        return "";
    }

    // Keep initialization independent of the game registries. The pure planner
    // also reads these keys before a server exists.
    private static final String DIRT = till("dirt"), GRASS = till("grass_block"), PATH = till("dirt_path"),
            COARSE = till("coarse_dirt"), ROOTED = till("rooted_dirt");
    private static final String MOSS = grow("moss_block"), PALE = grow("pale_moss_block");
    private static final String MOSS_BLOCKED = blocked("moss_block"), PALE_BLOCKED = blocked("pale_moss_block");
    private static final String POTATO = grow("potatoes"), CARROT = grow("carrots"),
            WHEAT = grow("wheat"), BEET = grow("beetroots");
    private final BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
    private record Site(BlockPos pos, BlockState state) {}
    private final Map<String, Site> found = new HashMap<>();
    private boolean hasSupport;

    static @Nullable String soil(BlockState state) {
        if (state.is(Blocks.FARMLAND)) return PLANT;
        if (state.is(Blocks.DIRT)) return DIRT;
        if (state.is(Blocks.GRASS_BLOCK)) return GRASS;
        if (state.is(Blocks.DIRT_PATH)) return PATH;
        if (state.is(Blocks.COARSE_DIRT)) return COARSE;
        if (state.is(Blocks.ROOTED_DIRT)) return ROOTED;
        return null;
    }

    private static @Nullable String cropKey(BlockState state) {
        if (state.is(Blocks.POTATOES)) return POTATO;
        if (state.is(Blocks.CARROTS)) return CARROT;
        if (state.is(Blocks.WHEAT)) return WHEAT;
        if (state.is(Blocks.BEETROOTS)) return BEET;
        return null;
    }

    static boolean crop(BlockState state) {
        return state.getBlock() instanceof CropBlock && cropKey(state) != null;
    }

    static boolean mature(BlockState state) {
        return crop(state) && ((CropBlock) state.getBlock()).isMaxAge(state);
    }

    static boolean collect(BlockState state, boolean placed, String id, Map<String, BlockPos> sites) {
        if (!crop(state)) return !placed || Routes.TALL_FLOWERS.contains(id);
        return mature(state) || !placed && !sites.containsKey(harvest(id));
    }

    // The two vanilla root vegetables have a guaranteed base pool AND
    // a second mature pool. Count only pools present in the actual loot
    // index. Wheat and beetroot seed pools are alternatives, not additive.
    static int minimum(BlockState state, HarvestIndex.Drop drop, List<HarvestIndex.Drop> drops) {
        int count = drop.minimum(state);
        if (mature(state) && (state.is(Blocks.POTATOES) && drop.item().equals("potato")
                || state.is(Blocks.CARROTS) && drop.item().equals("carrot"))) {
            for (var other : drops)
                if (other.item().equals(drop.item()) && other.tool().equals(drop.tool()) && other.applies(state)
                        && other.properties().isEmpty() != drop.properties().isEmpty())
                    return count + other.minimum(state);
        }
        return count;
    }

    static boolean lit(int brightness) {
        // CropBlock.hasSufficientLight in 26.3: 8 for survival. The higher
        // threshold of 9 applies to natural random ticks, not bonemeal.
        return brightness >= 8;
    }

    static boolean supportBlock(BlockState state) {
        // A random dimension can have a transparent glass floor. Check the
        // cached collision shape, not opacity. Shape queries cannot load chunks.
        return !state.hasBlockEntity() && !state.canBeReplaced()
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                && !state.is(Blocks.CRAFTING_TABLE) && !state.is(Blocks.LOOM)
                && !state.is(Blocks.SMITHING_TABLE) && !state.is(Blocks.CARTOGRAPHY_TABLE)
                && !state.is(Blocks.NOTE_BLOCK) && !state.is(Blocks.RESPAWN_ANCHOR)
                && !state.is(Blocks.TNT) && !state.is(Blocks.BARRIER);
    }

    // The scan visits nearest positions first. Check each *site* before
    // deduplicating block states: identical farmland can have different light.
    void observe(ServerLevel level, LevelChunk chunk, BlockPos pos, BlockState state) {
        String kind = soil(state);
        if (kind == null) {
            if (state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PALE_MOSS_BLOCK)) {
                boolean pale = state.is(Blocks.PALE_MOSS_BLOCK);
                kind = pale ? PALE : MOSS;
                if (found.containsKey(kind)) return;
                if (!clearAbove(level, chunk, pos, 1)) kind = pale ? PALE_BLOCKED : MOSS_BLOCKED;
            } else if (state.getBlock() instanceof CropBlock crop) {
                kind = cropKey(state);
                if (kind == null || crop.isMaxAge(state)) return;
            } else {
                if (hasSupport || !supportBlock(state)) return;
                kind = PLACE;
            }
        }
        if (!found.containsKey(kind) && usable(level, chunk, pos, kind)) {
            found.put(kind, new Site(pos.immutable(), state));
            if (kind.equals(PLACE)) hasSupport = true;
        }
    }

    private boolean clearAbove(ServerLevel level, LevelChunk chunk, BlockPos pos, int n) {
        side.set(pos.getX(), pos.getY() + n, pos.getZ());
        return !level.isOutsideBuildHeight(side) && chunk.getBlockState(side).isAir();
    }

    private boolean usable(ServerLevel level, LevelChunk chunk, BlockPos pos, String kind) {
        if (!level.getWorldBorder().isWithinBounds(pos)) return false;
        if (kind.equals(MOSS) || kind.equals(PALE)) return clearAbove(level, chunk, pos, 1);
        if (kind.equals(MOSS_BLOCKED) || kind.equals(PALE_BLOCKED))
            return !clearAbove(level, chunk, pos, 1) && SceneScan.exposed(level, pos, side);
        if (kind.startsWith("$farm/grow/")) {
            side.set(pos.getX(), pos.getY() - 1, pos.getZ());
            return chunk.getBlockState(side).is(BlockTags.SUPPORTS_CROPS)
                    && lit(level.getRawBrightness(pos, 0)) && SceneScan.exposed(level, pos, side);
        }
        if (!clearAbove(level, chunk, pos, 1)) return false;
        if (!kind.equals(PLACE)) return lit(level.getRawBrightness(side, 0));
        // Two air blocks above the support: one for the dirt, one for
        // the crop. Avoid placing inside the runner or another entity.
        if (!clearAbove(level, chunk, pos, 2) || !lit(level.getRawBrightness(side, 0))) return false;
        side.set(pos.getX(), pos.getY() + 1, pos.getZ());
        return level.isUnobstructed(Blocks.DIRT.defaultBlockState(), side, CollisionContext.empty());
    }

    void finish(ServerLevel level, Map<String, BlockPos> blocks) {
        // The player can dig, plant, take a crop or remove a lamp between slices.
        found.forEach((kind, site) -> {
            var pos = site.pos();
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null || chunk.getBlockState(pos) != site.state() || !usable(level, chunk, pos, kind)) return;
            blocks.put(kind, pos);
            if (kind.equals(PLACE)) blocks.put(SUPPORT + RunItems.block(site.state().getBlock()), pos);
        });
        if (blocks.containsKey(MOSS)) blocks.remove(MOSS_BLOCKED);
        if (blocks.containsKey(PALE)) blocks.remove(PALE_BLOCKED);
    }
}
