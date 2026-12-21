package net.jhjack.gameplay.bingo;

/** Scroll only the currently hovered tile. A new card never inherits a previous card's offset. */
public final class CompositeTooltipPaginator {
    public static final int PAGE_SIZE = 8;
    private static final long HOVER_TIMEOUT_NS = 250_000_000L;
    private static String active;
    private static int offset;
    private static int maximum;
    private static long lastHover;

    private CompositeTooltipPaginator() {}

    public record Window(int start, int end) {}

    public static Window show(String key, int items, int capacity) {
        int count = Math.min(items, Math.clamp(capacity, 1, PAGE_SIZE));
        long now = System.nanoTime();
        if (!key.equals(active) || now - lastHover > HOVER_TIMEOUT_NS) offset = 0;
        lastHover = now;
        active = key;
        maximum = items - count;
        offset = Math.min(offset, maximum);
        return new Window(offset, offset + count);
    }

    public static boolean consumeScroll(double delta) {
        if (active == null || maximum <= 0 || delta == 0 || System.nanoTime() - lastHover > HOVER_TIMEOUT_NS) {
            return false;
        }
        offset = Math.clamp(offset + (delta < 0 ? 1 : -1), 0, maximum);
        return true;
    }

    public static void clearHover() {
        active = null;
        offset = maximum = 0;
    }
}
