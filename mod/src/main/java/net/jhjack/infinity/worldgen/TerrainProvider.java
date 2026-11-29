package net.jhjack.infinity.worldgen;

/**
 * Implemented by a {@code ChunkGenerator} wrapper that delegates terrain to an
 * {@link InfinityChunkGenerator}.
 *
 * <p>G-series dimensions (G35/G37/G38/G39 …) need to add their own decoration pass after the normal
 * terrain, and {@link InfinityChunkGenerator} is {@code final} with no decoration hook. Their
 * generators therefore compose one and delegate; this interface lets diagnostics
 * ({@code /infinity info}, {@code /infinity sample}) still reach the underlying terrain generator
 * instead of reporting "not an InfinityChunkGenerator".
 */
public interface TerrainProvider {

    /** The wrapped terrain generator; never {@code null}. */
    InfinityChunkGenerator terrainGenerator();
}
