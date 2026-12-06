package net.jhjack.gameplay.bingo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Client-side paginator for composite Bingo card tooltips (#4).
 *
 * <p>When hovering a composite tile containing more than {@value #PAGE_SIZE} sub-items, mouse wheel
 * scrolling adjusts the visible window while suppressing horizontal multi-card carousel scrolling.
 */
public final class CompositeTooltipPaginator {

    /** Maximum number of sub-item rows shown at once inside a composite tooltip. */
    public static final int PAGE_SIZE = 8;

    private static final long HOVER_TIMEOUT_MS = 250L;

    private static final Map<String, Integer> SCROLL_OFFSETS = new HashMap<>();

    private static volatile String activeHoverKey;
    private static volatile int activeTotalItems;
    private static volatile long lastHoverAtMs;

    private CompositeTooltipPaginator() {}

    /**
     * Pure windowing function over generic line entries (separates header/items tagged with
     * {@link CompositeCardLore#MARKER} from surrounding tooltip lines).
     */
    public static <T> List<T> paginate(
            List<T> lines,
            int scrollOffset,
            Function<T, String> textExtractor,
            Function<MutableComponent, T> componentWrapper) {
        if (lines == null || lines.isEmpty()) {
            return lines;
        }
        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            String s = textExtractor.apply(lines.get(i));
            if (s != null && s.contains(CompositeCardLore.HEADER_PREFIX)) {
                headerIdx = i;
                break;
            }
        }
        if (headerIdx < 0) {
            return lines;
        }
        int endIdx = headerIdx + 1;
        while (endIdx < lines.size()) {
            String s = textExtractor.apply(lines.get(endIdx));
            if (s == null || !s.contains(CompositeCardLore.MARKER)) {
                break;
            }
            endIdx++;
        }
        int itemCount = endIdx - (headerIdx + 1);
        if (itemCount <= 0) {
            return lines;
        }

        List<T> out = new ArrayList<>(lines.size());
        for (int i = 0; i < headerIdx; i++) {
            out.add(lines.get(i));
        }

        if (itemCount <= PAGE_SIZE) {
            out.add(componentWrapper.apply(Component.literal("包含目标（共 " + itemCount + " 项）：")
                    .withStyle(ChatFormatting.DARK_AQUA)));
            for (int i = headerIdx + 1; i < endIdx; i++) {
                out.add(lines.get(i));
            }
        } else {
            int maxStart = itemCount - PAGE_SIZE;
            int start = Math.max(0, Math.min(scrollOffset, maxStart));
            int end = Math.min(itemCount, start + PAGE_SIZE);
            out.add(componentWrapper.apply(Component.literal(
                    "包含目标（第 " + (start + 1) + "-" + end + " / 共 " + itemCount + " 项，滚轮翻页）：")
                    .withStyle(ChatFormatting.DARK_AQUA)));
            if (start > 0) {
                out.add(componentWrapper.apply(Component.literal("  ▲ 滚轮向上 (" + start + " 项)")
                        .withStyle(ChatFormatting.DARK_GRAY)));
            }
            for (int i = headerIdx + 1 + start; i < headerIdx + 1 + end; i++) {
                out.add(lines.get(i));
            }
            if (end < itemCount) {
                out.add(componentWrapper.apply(Component.literal(
                        "  ▼ 滚轮向下 (" + (itemCount - end) + " 项)")
                        .withStyle(ChatFormatting.DARK_GRAY)));
            }
        }

        for (int i = endIdx; i < lines.size(); i++) {
            out.add(lines.get(i));
        }
        return out;
    }

    /** Counts how many marked sub-items exist in a tooltip list (0 if not composite). */
    public static <T> int countCompositeItems(List<T> lines, Function<T, String> textExtractor) {
        if (lines == null) {
            return 0;
        }
        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            String s = textExtractor.apply(lines.get(i));
            if (s != null && s.contains(CompositeCardLore.HEADER_PREFIX)) {
                headerIdx = i;
                break;
            }
        }
        if (headerIdx < 0) {
            return 0;
        }
        int count = 0;
        for (int i = headerIdx + 1; i < lines.size(); i++) {
            String s = textExtractor.apply(lines.get(i));
            if (s == null || !s.contains(CompositeCardLore.MARKER)) {
                break;
            }
            count++;
        }
        return count;
    }

    /** Called by the card tooltip mixin while rendering a hovered tile tooltip. */
    public static <T> List<T> prepareTooltipForRender(
            String hoverKey,
            List<T> lines,
            Function<T, String> textExtractor,
            Function<MutableComponent, T> componentWrapper) {
        int itemCount = countCompositeItems(lines, textExtractor);
        if (itemCount <= 0) {
            clearHover();
            return lines;
        }
        activeHoverKey = hoverKey;
        activeTotalItems = itemCount;
        lastHoverAtMs = System.currentTimeMillis();
        int offset = clampOffset(SCROLL_OFFSETS.getOrDefault(hoverKey, 0), itemCount);
        SCROLL_OFFSETS.put(hoverKey, offset);
        return paginate(lines, offset, textExtractor, componentWrapper);
    }

    /** Called when mouse wheel scrolls while hovering the card widget. */
    public static boolean consumeScroll(double scrollDelta) {
        String key = activeHoverKey;
        int total = activeTotalItems;
        if (key == null || total <= PAGE_SIZE
                || System.currentTimeMillis() - lastHoverAtMs > HOVER_TIMEOUT_MS) {
            return false;
        }
        int step = scrollDelta < 0 ? 1 : (scrollDelta > 0 ? -1 : 0);
        if (step == 0) {
            return true;
        }
        int current = SCROLL_OFFSETS.getOrDefault(key, 0);
        int next = clampOffset(current + step, total);
        SCROLL_OFFSETS.put(key, next);
        return true;
    }

    public static void clearHover() {
        activeHoverKey = null;
        activeTotalItems = 0;
    }

    static int clampOffset(int offset, int totalItems) {
        int maxStart = Math.max(0, totalItems - PAGE_SIZE);
        return Math.max(0, Math.min(offset, maxStart));
    }

    static void resetForTest() {
        SCROLL_OFFSETS.clear();
        activeHoverKey = null;
        activeTotalItems = 0;
        lastHoverAtMs = 0L;
    }
}
