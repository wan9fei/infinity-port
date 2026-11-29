package net.jhjack.infinity.client;

/**
 * Pure decision logic for the 26.3 enchanting-table book budget (client renderer).
 *
 * <h2>Why the books need a budget</h2>
 *
 * <p>26.3 renders an enchanting table's floating book from a block entity renderer:
 * {@code net.minecraft.client.renderer.blockentity.EnchantTableRenderer#submit} submits the shared
 * {@code BookModel} through {@code SubmitNodeCollector#submitModel} for every table that passed the
 * renderer's inherited {@code BlockEntityRenderer#shouldRender} test, i.e. every table within
 * {@code getViewDistance()} = <b>64 blocks</b> of the camera (26.3 source:
 * {@code client/renderer/blockentity/BlockEntityRenderer.java} lines 31-37, the class does not
 * override either default). The book is not a cached mesh: every frame and every table re-runs
 * {@code Model#setupAnim} (8 {@code ModelPart}s reset) and {@code ModelPart#render} emits
 * <b>7 cubes × 6 faces × 4 vertices = 168 vertices</b> into the entity {@code VertexFormat}
 * ({@code 36} bytes/vertex). A random {@code infinity:dim_<id>} dimension whose shapes draw
 * {@code enchanting_table} can therefore hold thousands of tables inside the 64-block sphere, and a
 * manual {@code fill} of 32768 tables (a 32³ cube, max distance ≈ 28 blocks) puts <b>every one</b>
 * of them inside it: 32768 × 168 ≈ 5.5 million vertices, ≈ 189 MiB of vertex data, <b>every
 * frame</b> — which is why the client drops to 0 FPS.
 *
 * <p>The cull has two independent, configurable stages:
 *
 * <ol>
 *   <li><b>radius</b> ({@code enchantTableBookRadius}, default {@value #DEFAULT_RADIUS} blocks):
 *       a book whose table centre is farther than the radius from the render camera is not
 *       rendered at all, and its client-side tick animation is skipped too (the animation runs
 *       through {@code EnchantingTableBlockEntity#bookAnimationTick}, which is registered only on
 *       the client and calls {@code Level#getNearestPlayer} once per table per tick).</li>
 *   <li><b>per-frame cap</b> ({@code enchantTableBookMaxPerFrame}, default
 *       {@value #DEFAULT_MAX_PER_FRAME}): in an extremely dense area even the tables inside the
 *       radius can be too many, so only the first N of them seen in the frame's block-entity
 *       extraction pass are admitted; the rest are skipped before their render state is even
 *       allocated (see {@code BlockEntityRenderDispatcherMixin}).</li>
 * </ol>
 *
 * <p>Both stages are disabled by {@code 0}; the radius is the deterministic part (independent of
 * iteration order), the cap is the hard safety bound. Boundary semantics: a book exactly on the
 * radius is kept ({@code distSqr > radius²} is culled), so {@code radius=8} keeps a 8-block
 * sphere inclusive of its surface.
 *
 * <p>No Minecraft type is touched, so {@code EnchantTableBookCullingTest} can cover all of this on
 * a plain JVM (the {@code BlockPos}/{@code Vec3} values are passed in as {@code int}/{@code double}).
 */
public final class EnchantTableBookCulling {

    /** Default book radius in blocks ({@code enchantTableBookRadius=8}). */
    public static final int DEFAULT_RADIUS = 8;

    /** Default per-frame book cap ({@code enchantTableBookMaxPerFrame=64}). */
    public static final int DEFAULT_MAX_PER_FRAME = 64;

    /**
     * 26.3's own view distance for a block entity renderer that does not override
     * {@code getViewDistance()} ({@code BlockEntityRenderer} line 32). Kept here as the documented
     * "vanilla" value the mod is shrinking; {@code 0} in the config restores it.
     */
    public static final int VANILLA_VIEW_DISTANCE = 64;

    /** Upper bound for the configured radius, so a typo cannot ask for a whole-level scan. */
    public static final int MAX_RADIUS = 1024;

    /** Upper bound for the configured per-frame cap. */
    public static final int MAX_BOOKS_PER_FRAME = 1_000_000;

    private EnchantTableBookCulling() {}

    /**
     * Squared distance from the centre of a block to the render camera.
     *
     * <p>26.3's own {@code BlockEntityRenderer#shouldRender} uses
     * {@code Vec3.atCenterOf(blockEntity.getBlockPos()).closerThan(cameraPosition, viewDistance)},
     * i.e. it measures to the block <b>centre</b> ({@code +0.5} on every axis), not to the block
     * corner. Doing the same here keeps the mod's cull identical to the vanilla test it replaces.
     *
     * @param blockX  block x
     * @param blockY  block y
     * @param blockZ  block z
     * @param cameraX camera x
     * @param cameraY camera y
     * @param cameraZ camera z
     * @return squared Euclidean distance (no square root, so it is cheap enough for a hot path)
     */
    public static double distanceSqrToCenter(int blockX, int blockY, int blockZ,
                                             double cameraX, double cameraY, double cameraZ) {
        double dx = blockX + 0.5 - cameraX;
        double dy = blockY + 0.5 - cameraY;
        double dz = blockZ + 0.5 - cameraZ;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * True when a book at {@code distanceSqr} from the camera is outside the configured radius.
     *
     * @param distanceSqr squared distance to the block centre
     * @param radiusBlock radius in blocks; {@code 0} (or negative) disables the radius stage
     * @return true only for a positive radius and a squared distance strictly greater than
     *         {@code radius²}; a book exactly on the boundary stays visible
     */
    public static boolean isOutsideRadius(double distanceSqr, int radiusBlock) {
        if (radiusBlock <= 0) {
            return false;
        }
        return distanceSqr > (double) radiusBlock * radiusBlock;
    }

    /**
     * True when the per-frame book budget still has room for one more book.
     *
     * @param admittedThisFrame books already admitted in this frame
     * @param maxPerFrame       cap per frame; {@code 0} (or negative) disables the cap
     * @return true when the cap is disabled or fewer than {@code maxPerFrame} books were admitted
     */
    public static boolean budgetAllows(int admittedThisFrame, int maxPerFrame) {
        if (maxPerFrame <= 0) {
            return true;
        }
        return admittedThisFrame < maxPerFrame;
    }

    /**
     * The one decision the render path makes: skip this book now?
     *
     * <p>Radius first, then the per-frame budget. The budget is only consulted for books inside the
     * radius, so the two settings compose: a large radius with a small cap is still safe, and a
     * small radius with a large cap still bounds the dense centre.
     *
     * @param distanceSqr      squared distance from the block centre to the camera
     * @param radiusBlock      configured radius; {@code 0} disables
     * @param admittedThisFrame books already admitted this frame
     * @param maxPerFrame      configured per-frame cap; {@code 0} disables
     * @return true when the book must not be rendered this frame
     */
    public static boolean shouldSkip(double distanceSqr, int radiusBlock,
                                     int admittedThisFrame, int maxPerFrame) {
        return isOutsideRadius(distanceSqr, radiusBlock)
                || !budgetAllows(admittedThisFrame, maxPerFrame);
    }

    /**
     * How many books of {@code candidateCount} can be drawn under the per-frame cap.
     *
     * <p>This is the documented "budget" arithmetic, used by the report and by
     * {@link #skippedBookCount}; the render path consumes the budget one book at a time through
     * {@link #budgetAllows}.
     *
     * @param candidateCount books that are inside the radius and want to be drawn
     * @param maxPerFrame    cap; {@code 0} disables
     * @return {@code min(candidateCount, maxPerFrame)} (or every candidate when the cap is off)
     */
    public static int visibleBookCount(int candidateCount, int maxPerFrame) {
        int candidates = Math.max(0, candidateCount);
        if (maxPerFrame <= 0) {
            return candidates;
        }
        return Math.min(candidates, maxPerFrame);
    }

    /** How many books of {@code candidateCount} the per-frame cap drops. */
    public static int skippedBookCount(int candidateCount, int maxPerFrame) {
        return Math.max(0, candidateCount) - visibleBookCount(candidateCount, maxPerFrame);
    }

    /** True when either stage is configured, i.e. when the hooks are not a no-op. */
    public static boolean isEnabled(int radiusBlock, int maxPerFrame) {
        return radiusBlock > 0 || maxPerFrame > 0;
    }
}
