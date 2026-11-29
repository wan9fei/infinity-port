package net.jhjack.infinity.server;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;

/**
 * Recognises this port's random {@code infinity:dim_<id>} dimensions.
 *
 * <h2>Why this class exists</h2>
 *
 * <p>Every policy that has to distinguish "a random 20w14 dimension" from the overworld, the nether,
 * the end and the 43 hand-built G dimensions goes through the same three checks: the level key is in
 * the {@code infinity} namespace, the level is a {@link ServerLevel}, and its chunk generator is
 * {@link RandomNoiseChunkGenerator}. Keeping that in one place means a future policy (spawn rules,
 * worldgen silent writes, diagnostics) cannot accidentally use a different definition.
 *
 * <h2>What changed in M27</h2>
 *
 * <p>M16–M26 also used this class to decide when fluids may tick and when generated loot must be
 * suppressed. Both are gone: the replacement is {@code WorldGenRegionMixin}, which makes writes that
 * world generation performs into an already-live {@link net.minecraft.world.level.chunk.LevelChunk}
 * behave like writes into a {@code ProtoChunk} (no neighbour updates, no {@code onPlace}, no loot).
 * A fluid or a block that generation placed is therefore never the cause of a spread or an item
 * entity, while the same fluid or block behaves exactly like vanilla as soon as a player touches it.
 * This class is now purely an identity test.
 */
public final class RandomDimensions {

    private RandomDimensions() {}

    /** Whether {@code level} is one of this port's random worlds. */
    public static boolean isRandomDimension(ServerLevel level) {
        if (level == null) {
            return false;
        }
        if (!isInfinityNamespace(level.dimension().identifier().getNamespace())) {
            return false;
        }
        return level.getChunkSource() != null
                && level.getChunkSource().getGenerator() instanceof RandomNoiseChunkGenerator;
    }

    /**
     * The {@link LevelAccessor} flavour, used by loot-adjacent code that only has the accessor.
     *
     * <p><b>Must unwrap generation accessors.</b> A feature that runs during chunk generation only
     * holds a {@link WorldGenRegion} (a {@link net.minecraft.world.level.WorldGenLevel}, i.e. a
     * {@link ServerLevelAccessor} that is <em>not</em> a {@link ServerLevel}). An
     * {@code instanceof ServerLevel} test alone silently answers {@code false} there, which used to
     * disable every "random dimension only" policy for generated blocks - most visibly
     * {@code ShapeFeature}'s opaque-shell/fallback optimisation, so generated shapes were solid
     * volumes of flower pots, glass panes and stairs again (a measured ~5 000 entities per chunk and
     * a client at 0.3 fps). The accessor's {@link ServerLevelAccessor#getLevel() getLevel()} is the
     * real level, so the identity test survives generation.
     */
    public static boolean isRandomDimension(LevelAccessor level) {
        if (level == null) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            return isRandomDimension(serverLevel);
        }
        if (level instanceof ServerLevelAccessor accessor) {
            return isRandomDimension(accessor.getLevel());
        }
        return false;
    }

    /**
     * The {@link WorldGenRegion} flavour, for code that runs during chunk generation.
     *
     * <p>A {@code WorldGenRegion} does not implement {@link ServerLevel}; it wraps the real level.
     * This is the test {@code WorldGenRegionMixin} uses to scope silent generation writes.
     */
    public static boolean isRandomDimension(WorldGenRegion region) {
        return region != null && isRandomDimension(region.getLevel());
    }

    /** The namespace test alone, split out so it is unit-testable without a level. */
    public static boolean isInfinityNamespace(String namespace) {
        return InfinityMod.MOD_ID.equals(namespace);
    }
}
