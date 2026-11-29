package net.jhjack.infinity.client.batchc;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * One-line evidence for the batch-C <b>block</b> tint hooks.
 *
 * <p>The entity path ({@code BatchCEntityTintMixin}) visibly works, so the positional state itself is
 * fine; when blocks stay untinted the question is always <i>which</i> of the two block hooks runs and
 * what it sees. This class answers that from the log without spamming it: the first quad of each site
 * is logged at {@code INFO} (that line is the acceptance evidence kept in the report) and every
 * {@code 0x40000}-th quad after that gives a running count, which is what tells "the hook never runs"
 * apart from "the hook runs but is overwritten later".
 *
 * <p>Both hook flavours are provided twice: once taking the live Minecraft types and once taking
 * pre-built strings. The mixins use the type-based overloads because those only build the description
 * when a line is actually logged, i.e. the per-quad cost in the meshing hot path stays the atomic
 * increment (the same order as the {@code volatile} read in
 * {@link BatchCState#tintAt(int, int, int)} that every block already pays) and <b>no</b> per-quad
 * allocation.
 *
 * <p>Chunk meshing is multi-threaded, so every counter is an {@link AtomicInteger}.
 */
public final class BatchCTintDiagnostics {

    /** Log every this many quads after the first one ({@code 1 << 18}). */
    private static final int REPORT_EVERY = 1 << 18;

    private static final AtomicInteger VANILLA = new AtomicInteger();
    private static final AtomicInteger INDIGO = new AtomicInteger();
    private static final AtomicInteger INDIGO_TESSELATE = new AtomicInteger();
    private static final AtomicInteger ENTITY = new AtomicInteger();
    private static final AtomicInteger SODIUM = new AtomicInteger();

    private BatchCTintDiagnostics() {}

    /**
     * Records one quad seen by {@code ModelBlockRenderer#putQuadWithTint} (the vanilla hook).
     *
     * @param pos    the quad's block position, {@code null} when the hook had no position
     * @param state  the block state being meshed, may be {@code null}
     * @param tint   the multiplier {@link BatchCState#tintAt(int, int, int)} returned
     * @param before the shared {@code QuadInstance} colour before multiplying
     * @param after  the colour after multiplying ({@code before} when no tint was applied)
     */
    public static void vanillaQuad(BlockPos pos, BlockState state, int tint, int before, int after) {
        int n = VANILLA.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            logVanilla(n, posText(pos), stateText(state), tint, before, after);
        }
    }

    /**
     * Records one quad seen by {@code ModelBlockRenderer#putQuadWithTint} (the vanilla hook).
     *
     * @param pos    the quad's block position, {@code null} when the hook had no position
     * @param state  a short description of the block state
     * @param tint   the multiplier {@link BatchCState#tintAt(int, int, int)} returned
     * @param before the shared {@code QuadInstance} colour before multiplying
     * @param after  the colour after multiplying ({@code before} when no tint was applied)
     */
    public static void vanillaQuad(String pos, String state, int tint, int before, int after) {
        int n = VANILLA.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            logVanilla(n, pos, state, tint, before, after);
        }
    }

    private static void logVanilla(int n, String pos, String state, int tint, int before, int after) {
        InfinityMod.LOGGER.info(
                "[batch-c] block tint via ModelBlockRenderer.putQuadWithTint: quad #{} pos={} state={}"
                        + " dimension={} tint={} color {} -> {}",
                n, pos, state, BatchCState.describe(), hex(tint), hex(before), hex(after));
    }

    /**
     * Records one quad seen by Indigo's {@code AltModelBlockRendererImpl#transform}.
     *
     * @param pos       the shadowed {@code pos} field (the block being meshed), {@code null} if unset
     * @param state     the shadowed {@code blockState} field, may be {@code null}
     * @param tintIndex the quad's tint index ({@code -1} = vanilla applies no tint)
     * @param layer     the quad's chunk layer
     * @param tint      the multiplier {@link BatchCState#tintAt(int, int, int)} returned
     * @param before    the quad's vertex-0 colour before multiplying
     * @param after     the vertex-0 colour after multiplying ({@code before} when no tint was applied)
     */
    public static void indigoQuad(BlockPos pos, BlockState state, int tintIndex, ChunkSectionLayer layer,
                                  int tint, int before, int after) {
        int n = INDIGO.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            logIndigo(n, posText(pos), stateText(state), tintIndex, String.valueOf(layer), tint, before,
                    after);
        }
    }

    /**
     * Records one quad seen by Indigo's {@code AltModelBlockRendererImpl#transform}.
     *
     * @param pos       the shadowed {@code pos} field (the block being meshed), {@code null} if unset
     * @param state     a short description of the block state
     * @param tintIndex the quad's tint index ({@code -1} = vanilla applies no tint)
     * @param layer     the quad's chunk layer
     * @param tint      the multiplier {@link BatchCState#tintAt(int, int, int)} returned
     * @param before    the quad's vertex-0 colour before multiplying
     * @param after     the vertex-0 colour after multiplying ({@code before} when no tint was applied)
     */
    public static void indigoQuad(String pos, String state, int tintIndex, String layer, int tint,
                                  int before, int after) {
        int n = INDIGO.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            logIndigo(n, pos, state, tintIndex, layer, tint, before, after);
        }
    }

    private static void logIndigo(int n, String pos, String state, int tintIndex, String layer, int tint,
                                  int before, int after) {
        InfinityMod.LOGGER.info(
                "[batch-c] block tint via Indigo AltModelBlockRendererImpl.transform: quad #{} pos={}"
                        + " state={} layer={} tintIndex={} dimension={} tint={} color {} -> {}",
                n, pos, state, layer, tintIndex, BatchCState.describe(), hex(tint), hex(before),
                hex(after));
    }

    /**
     * Records one block handed to Indigo's {@code AltModelBlockRendererImpl#tesselateBlock}.
     *
     * <p>This is the "is the Indigo block path alive at all" probe: it fires before any quad
     * transform, so a session with this line but no {@code transform} line means the emitter's
     * transform stack is not reached, while a session with neither means chunk meshing does not go
     * through Indigo (the vanilla {@code putQuadWithTint} probe then answers instead).
     *
     * @param pos   the block position being meshed, may be {@code null}
     * @param state the block state being meshed, may be {@code null}
     */
    public static void indigoTesselate(BlockPos pos, BlockState state) {
        int n = INDIGO_TESSELATE.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            InfinityMod.LOGGER.info("[batch-c] block tint probe: Indigo tesselateBlock #{} pos={}"
                    + " state={} dimension={}", n, posText(pos), stateText(state),
                    BatchCState.describe());
        }
    }

    /**
     * Records one quad seen by Sodium's {@code BlockRenderer#bufferQuad} (the Sodium hook).
     *
     * <p>Both multipliers are logged because the Sodium hook is the only place where the two 20w14
     * tint routes meet: the random dimensions' per-block-state table and the hard-coded dimensions'
     * per-position rule. A session that shows {@code tableTint=none positionalTint=none} for G08/G09/
     * G11 means the positional rule did not reach the worker; one that shows a positional tint but no
     * visible change means something downstream overwrote the vertex colour.
     *
     * @param x              block x of the quad
     * @param y              block y of the quad
     * @param z              block z of the quad
     * @param state          the block state being meshed, may be {@code null}
     * @param tableTint      the per-dimension table multiplier, or {@code -1}
     * @param positionalTint the batch-C position multiplier, or {@code -1}
     * @param before         the quad's vertex-0 colour before multiplying
     * @param after          the quad's vertex-0 colour after multiplying
     */
    public static void sodiumQuad(int x, int y, int z, BlockState state, int tableTint,
                                  int positionalTint, int before, int after) {
        int n = SODIUM.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            InfinityMod.LOGGER.info("[batch-c] block tint via Sodium bufferQuad: quad #{} pos={},{},{}"
                            + " state={} dimension={} tableTint={} positionalTint={} color {} -> {}",
                    n, x, y, z, stateText(state), BatchCState.describe(), hex(tableTint),
                    hex(positionalTint), hex(before), hex(after));
        }
    }

    /** Records one entity submission, so a report can quote the working path next to the block one. */
    public static void entitySubmission(int tint) {
        int n = ENTITY.incrementAndGet();
        if (n == 1 || (n & (REPORT_EVERY - 1)) == 0) {
            InfinityMod.LOGGER.info("[batch-c] entity tint via LivingEntityRenderer.submit: entity #{}"
                    + " dimension={} tint={}", n, BatchCState.describe(), hex(tint));
        }
    }

    /** {@code "#ff81b900"}, or {@code "none"} for {@link BatchCState#NO_TINT}. */
    public static String hex(int argb) {
        return argb == BatchCState.NO_TINT ? "none"
                : String.format(java.util.Locale.ROOT, "#%08x", argb);
    }

    /** {@code "12,64,-3"}, or {@code "null"}. */
    private static String posText(BlockPos pos) {
        return pos == null ? "null" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    /** The block id of a state, or {@code "null"}. */
    private static String stateText(BlockState state) {
        return state == null ? "null" : String.valueOf(state.getBlock());
    }
}
