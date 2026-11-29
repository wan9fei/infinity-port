package net.jhjack.infinity.worldgen.random;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.random.palette.EndGroup;
import net.jhjack.infinity.worldgen.random.palette.MiscGroup;
import net.jhjack.infinity.worldgen.random.palette.TerrainGroupA;
import net.jhjack.infinity.worldgen.random.palette.TerrainGroupB;
import net.jhjack.infinity.worldgen.random.palette.TreesGroup;
import net.minecraft.world.level.levelgen.feature.NoOpFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * The 75-entry feature palette of 20w14's {@code Registry.FEATURE}, mapped onto 26.3.
 *
 * <h2>Index space</h2>
 * <pre>
 *  0..16  17 structure features      -> NoOp: 26.3 structures are StructureSets, see GeneratedStructureRegistry
 *  17     no_op                      -> NoOp
 *  18..26 trees (9)                  -> TreesGroup
 *  27..35 piles/springs/ores/fossil  -> TerrainGroupA
 *  36..47 ice/rocks/disks/lakes/ore  -> TerrainGroupB
 *  48..50 end spike/island/gateway   -> EndGroup
 *  51..62 aquatic + nether + bamboo  -> MiscGroup
 *  63     fill_layer                 -> EndGroup (platforms)
 *  64     bonus_chest               -> EndGroup
 *  65     basalt_pillar             -> EndGroup
 *  66..72 ore variant + selectors    -> MiscGroup
 *  73     shape                     -> MiscGroup
 *  74     char                      -> MiscGroup
 * </pre>
 *
 * <p>Why 0–16 are a no-op: in 20w14 those entries go through {@code StructureFeature#place}, which
 * only post-processes a structure start that already exists in the chunk; it never creates one. The
 * real structure generation happens in the per-biome {@code StructureSet}s the port registers
 * separately, so replaying them as features would duplicate them. This matches the original
 * behaviour of "23% of draws are visually empty".
 */
public final class FeaturePalette {

    /**
     * The groups, in dispatch order. Each returns {@code null} for indices it does not own, so a
     * group can be added without touching the others.
     */
    private static final List<PaletteGroup> GROUPS = List.of(
            new TreesGroup(),
            new TerrainGroupA(),
            new TerrainGroupB(),
            new EndGroup(),
            new MiscGroup());

    /** Indices already reported as "no 26.3 implementation"; logged once each. */
    private static final Set<Integer> REPORTED = ConcurrentHashMap.newKeySet();

    private FeaturePalette() {}

    /** Builds the placed feature of one drawn index. */
    public static PlacedFeature create(int index, DrawContext ctx) {
        if (index <= 16) {
            return noOp(ctx);
        }
        for (PaletteGroup group : GROUPS) {
            PlacedFeature feature = group.create(index, ctx);
            if (feature != null) {
                return feature;
            }
        }
        if (REPORTED.add(index)) {
            InfinityMod.LOGGER.warn("[feature] palette index {} has no 26.3 implementation; "
                    + "drawing a no-op instead (this is logged once per index)", index);
        }
        return noOp(ctx);
    }

    /** The "nothing to place" feature, used for the structure indices and as a fallback. */
    public static PlacedFeature noOp(DrawContext ctx) {
        return ctx.of(new NoOpFeature());
    }
}
