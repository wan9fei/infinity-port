package net.jhjack.infinity.server;

import net.minecraft.server.level.ServerLevel;

/**
 * The thread-local "we are inside {@code LevelChunk#postProcessGeneration} for this level" scope.
 *
 * <h2>Why a thread-local and not a {@code @Redirect}</h2>
 *
 * <p>M27's first implementation redirected the {@code FluidState#tick} invocation inside
 * {@code postProcessGeneration}. In the dev server that worked, but in a real client C2ME redirects
 * the same invocation to {@code ServerLevel#scheduleTick(pos, fluid, 1)}; Mixin then finds zero
 * targets for the second redirect and aborts the {@code LevelChunk} transform at bootstrap (the
 * 2026-11-16 crash). A thread-local scope is owned by us and is compatible with any other redirect:
 * the vanilla path is caught by {@code FluidStateMixin#tick}, the C2ME path by the schedule filter in
 * {@code FluidTickDebugMixin}, and a future third path by whatever calls {@code getFluidTicks()}
 * inside the scope.
 *
 * <p>The value is a {@link ServerLevel}, not a boolean, so a nested/foreign post-processing call on
 * another level on the same thread cannot accidentally inherit the scope. Chunk promotion runs on
 * the server thread; the scope is opened at {@code HEAD} and closed at {@code RETURN}.
 */
public final class PostProcessGuard {

    private static final ThreadLocal<ServerLevel> ACTIVE = new ThreadLocal<>();

    private PostProcessGuard() {}

    /** Opens the scope for {@code level}; only the server thread's chunk promotion calls this. */
    public static void enter(ServerLevel level) {
        ACTIVE.set(level);
    }

    /** Closes the scope if it still belongs to {@code level}. */
    public static void exit(ServerLevel level) {
        if (ACTIVE.get() == level) {
            ACTIVE.remove();
        }
    }

    /** Whether the current thread is inside post-processing for exactly {@code level}. */
    public static boolean active(ServerLevel level) {
        return ACTIVE.get() == level;
    }

    /** The level whose post-processing is running on this thread, or {@code null}. */
    public static ServerLevel level() {
        return ACTIVE.get();
    }
}
