package net.jhjack.infinity.world.special.g33;

import java.util.concurrent.atomic.AtomicInteger;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * The post-decoration pass of 20w14inf's {@code G33} — {@code /warp busy} (id 1028465021).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * {@code G33.BusyBiome} is a full biome ("Biome For Player With No Time For Nonsense", parent
 * {@code snowy_taiga}) that registers twelve {@code UNDERGROUND_ORES} features on top of the ordinary
 * overworld generator: the finished blocks ({@code coal_block} … {@code lapis_block}) and the redstone
 * components ({@code piston}, {@code dispenser}, …) instead of ores, all with
 * {@code COUNT_RANGE(20, 0, 0, 128)}. There is no post-decoration gimmick: the twist lives entirely in
 * the biome's feature list, which {@code ChunkGenerator#applyBiomeDecoration} runs.
 *
 * <h2>26.3 mapping</h2>
 * <p>The port keeps 20w14's feature list by hand: {@link G33OreVeins} reproduces {@code OreFeature}
 * and the {@code COUNT_RANGE} decorator, and this pass appends it at the tail of the vanilla
 * decoration — the same place the biome's {@code UNDERGROUND_ORES} step occupies in 1.16. It is not a
 * separate "after super" trick like G25's wall; it is the port's stand-in for a per-biome feature list
 * that 26.3 only has in data packs. See the dimension class for the biome approximation
 * ({@code minecraft:snowy_taiga} instead of a registered {@code busy} biome).
 *
 * <p><b>Threading.</b> Stateless apart from a bounded diagnostics counter.
 */
public final class G33BusyPass {

    /** Bounded INFO diagnostics for the vein pass. */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private G33BusyPass() {}

    /**
     * Runs the twelve ore kinds of the busy biome over one chunk.
     *
     * @param salt the level seed, mixed into the per-chunk RNG so two worlds do not share their veins
     *             ({@code 0} = the original's chunk-coordinates-only stream)
     * @return the number of blocks replaced
     */
    public static int apply(WorldGenLevel level, ChunkAccess chunk, long salt) {
        int placed = G33OreVeins.placeChunk(level, chunk, salt);
        ChunkPos chunkPos = chunk.getPos();
        int logged = LOGGED.incrementAndGet();
        if (logged <= 12) {
            InfinityMod.LOGGER.info("[g33] busy chunk {}: {} block(s), {} vein attempts", chunkPos,
                    placed, G33OreVeins.attemptsPerChunk());
        } else {
            InfinityMod.LOGGER.debug("[g33] busy chunk {}: {} block(s)", chunkPos, placed);
        }
        return placed;
    }
}
