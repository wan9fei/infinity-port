package net.jhjack.infinity.client;

import java.util.Locale;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Per-frame enchanting-table book budget and its diagnostics (client only).
 *
 * <h2>Where the numbers come from</h2>
 *
 * <p>26.3 has one seam through which every block entity render state of a frame is built:
 *
 * <pre>
 * LevelExtractor#extract
 *   -&gt; BlockEntityRenderDispatcher#prepare(cameraPos)            // once per frame, first
 *   -&gt; LevelExtractor#extractVisibleBlockEntities                // every renderable block entity
 *        -&gt; BlockEntityRenderDispatcher#tryExtractRenderState     // getRenderer + shouldRender + extract
 *   -&gt; ... later LevelRenderer#submitBlockEntities               // per extracted state: renderer#submit
 * </pre>
 *
 * <p>{@code BlockEntityRenderDispatcher#prepare} is called exactly once per frame, immediately
 * before the extraction pass, so it is the natural frame boundary: this class resets its counters
 * there ({@link #beginFrame}) and also caches the frame's camera position (the same value the
 * renderer's {@code shouldRender} test and the {@code submit} hook measure against, so the radius
 * decision is identical in both phases; a third-person camera is a few blocks behind the player,
 * and mixing the camera with the player's eyes would put a thin band of visible books outside the
 * animation cull).
 *
 * <p>The extraction hook ({@link #skipExtraction}) runs <b>before</b> {@code createRenderState} and
 * {@code extractRenderState}, so a skipped table allocates no {@code EnchantTableRenderState} and
 * does not run the per-state light lookup
 * ({@code BlockEntityRenderState#extractBase} -&gt; {@code LightCoordsUtil.getLightCoords} -&gt;
 * two light-engine queries). The submit hook ({@link #skipSubmit}) is the second, cheap belt-and-
 * braces distance check on the renderer itself; it never counts, so the frame budget is consumed
 * exactly once per book.
 *
 * <h2>Diagnostics</h2>
 *
 * <p>With {@code -Dinfinity.debug.clientperf=true} (or {@code debugClientPerf=true} in
 * {@code config/infinity-client.properties}) one line is logged every
 * {@value InfinityClientPerfConfig#DEBUG_LOG_INTERVAL_FRAMES} frames:
 *
 * <pre>
 * [clientperf] frame #1234: books admitted=64 skipped(radius=5012, budget=3) nearestBook=1.71
 *              blocks (radius=8, maxPerFrame=64)
 * </pre>
 *
 * <p>"nearestBook" is the closest enchanting table seen by the extraction pass in that frame (not
 * only the ones near enough to be rendered), which is exactly the number needed to explain a
 * skipped count: {@code radius=8} on a 32³ fill gives a nearest book at ~0.7 blocks and thousands
 * of tables inside the radius. Without the property the hot path is one static boolean check plus
 * a few {@code int} increments.
 */
@Environment(EnvType.CLIENT)
public final class EnchantTableBookBudget {

    private static final InfinityClientPerfConfig.Settings SETTINGS = InfinityClientPerfConfig.settings();

    /** Effective radius in blocks; {@code 0} = no radius stage. */
    private static final int RADIUS = SETTINGS.enchantTableBookRadius();

    /** Effective per-frame book cap; {@code 0} = no cap. */
    private static final int MAX_PER_FRAME = SETTINGS.enchantTableBookMaxPerFrame();

    /** Verbose diagnostics switch. */
    private static final boolean DEBUG = SETTINGS.debugClientPerf();

    private static final long LOG_INTERVAL = InfinityClientPerfConfig.DEBUG_LOG_INTERVAL_FRAMES;

    /** Frames started since client launch; also the write-once "settings logged" marker. */
    private static long frame;

    /** Books admitted for rendering this frame (incremented in {@link #skipExtraction}). */
    private static int admitted;

    /** Books skipped this frame because they were outside the radius. */
    private static int skippedByRadius;

    /** Books skipped this frame because the per-frame budget was exhausted. */
    private static int skippedByBudget;

    /** Nearest table seen this frame, squared; {@link Double#MAX_VALUE} when none was seen. */
    private static double nearestBookSqr = Double.MAX_VALUE;

    /** Camera position of the current/last frame; {@code false} until the first frame. */
    private static boolean hasCamera;

    private static double cameraX;
    private static double cameraY;
    private static double cameraZ;

    private EnchantTableBookBudget() {}

    /**
     * Starts a new frame: logs the previous frame's statistics (debug only) and resets the budget.
     *
     * @param cameraPos the frame's render camera position, the same one the extraction pass uses
     */
    public static void beginFrame(Vec3 cameraPos) {
        if (cameraPos != null) {
            cameraX = cameraPos.x;
            cameraY = cameraPos.y;
            cameraZ = cameraPos.z;
            hasCamera = true;
        }
        // The counters still describe the extraction pass of the frame that just finished; log it
        // before advancing the frame counter and resetting them (frame #N is the Nth frame whose
        // statistics are reported).
        if (DEBUG && frame > 0L && frame % LOG_INTERVAL == 0L) {
            String nearest = nearestBookSqr == Double.MAX_VALUE
                    ? "none"
                    : String.format(Locale.ROOT, "%.2f", Math.sqrt(nearestBookSqr));
            InfinityMod.LOGGER.info(
                    "[clientperf] frame #{}: books admitted={} skipped(radius={}, budget={}) "
                            + "nearestBook={} blocks (radius={}, maxPerFrame={})",
                    frame, admitted, skippedByRadius, skippedByBudget, nearest, RADIUS, MAX_PER_FRAME);
        }
        frame++;
        admitted = 0;
        skippedByRadius = 0;
        skippedByBudget = 0;
        nearestBookSqr = Double.MAX_VALUE;
    }

    /**
     * Extraction-phase decision for one enchanting table.
     *
     * <p>Called from {@code BlockEntityRenderDispatcher#tryExtractRenderState} HEAD for
     * {@code EnchantingTableBlockEntity} only. Returning true makes the dispatcher return
     * {@code null}, i.e. the render state is never created and the table never reaches
     * {@code submit}.
     *
     * @param pos    the table's block position
     * @param camera the frame's camera position (the dispatcher's {@code cameraPos} field)
     * @return true when this table's book must not be rendered this frame
     */
    public static boolean skipExtraction(BlockPos pos, Vec3 camera) {
        if (!EnchantTableBookCulling.isEnabled(RADIUS, MAX_PER_FRAME)) {
            return false;
        }
        if (pos == null || camera == null) {
            // Defensive: the dispatcher only calls this after prepare(cameraPos), but a missing
            // camera must never turn a cull decision into an NPE.
            return false;
        }
        double distanceSqr = EnchantTableBookCulling.distanceSqrToCenter(
                pos.getX(), pos.getY(), pos.getZ(), camera.x, camera.y, camera.z);
        if (distanceSqr < nearestBookSqr) {
            nearestBookSqr = distanceSqr;
        }
        if (EnchantTableBookCulling.isOutsideRadius(distanceSqr, RADIUS)) {
            skippedByRadius++;
            return true;
        }
        if (!EnchantTableBookCulling.budgetAllows(admitted, MAX_PER_FRAME)) {
            skippedByBudget++;
            return true;
        }
        admitted++;
        return false;
    }

    /**
     * Submit-phase (belt and braces) distance check for one book.
     *
     * <p>Called from {@code EnchantTableRenderer#submit} HEAD. The extraction hook already removed
     * every table outside the radius, so this mainly protects the invariant if another path ever
     * feeds the renderer a distant state. It is a pure distance comparison and never consumes the
     * frame budget.
     *
     * @param pos    the render state's block position
     * @param camera the {@code CameraRenderState#pos} of the frame
     * @return true when the book must not be submitted
     */
    public static boolean skipSubmit(BlockPos pos, Vec3 camera) {
        if (RADIUS <= 0) {
            return false;
        }
        if (pos == null || camera == null) {
            return false;
        }
        double distanceSqr = EnchantTableBookCulling.distanceSqrToCenter(
                pos.getX(), pos.getY(), pos.getZ(), camera.x, camera.y, camera.z);
        return EnchantTableBookCulling.isOutsideRadius(distanceSqr, RADIUS);
    }

    /**
     * Client tick decision for one table's book animation.
     *
     * <p>Cancels {@code EnchantingTableBlockEntity#bookAnimationTick} when the table is outside the
     * render radius: 26.3 runs that ticker only on the client
     * ({@code EnchantingTableBlock#getTicker} returns null when {@code !level.isClientSide()}), and
     * each invocation calls {@code Level#getNearestPlayer} (an {@code EntityGetter} default method
     * that iterates every player and computes a bounding-box distance). Skipping it for tables whose
     * book is not rendered removes that per-table-per-tick cost and is the "distance &gt; radius:
     * no page-flip animation" half of the user request.
     *
     * <p>The camera position of the most recent frame is used (not the player's eyes) so the
     * animation cull matches the render cull exactly, including a third-person camera. Before the
     * first frame there is no camera yet and the tick is left alone.
     *
     * @param pos the table's block position
     * @return true when the animation tick must be skipped
     */
    public static boolean skipAnimationTick(BlockPos pos) {
        if (RADIUS <= 0 || !hasCamera) {
            return false;
        }
        double distanceSqr = EnchantTableBookCulling.distanceSqrToCenter(
                pos.getX(), pos.getY(), pos.getZ(), cameraX, cameraY, cameraZ);
        return EnchantTableBookCulling.isOutsideRadius(distanceSqr, RADIUS);
    }

    /** The effective book radius in blocks ({@code 0} = disabled); exposed for the report/commands. */
    public static int radius() {
        return RADIUS;
    }

    /** The effective per-frame book cap ({@code 0} = disabled); exposed for the report/commands. */
    public static int maxPerFrame() {
        return MAX_PER_FRAME;
    }

    /** Whether the verbose diagnostics are on. */
    public static boolean debug() {
        return DEBUG;
    }
}
