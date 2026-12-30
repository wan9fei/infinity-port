package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Cache paths and icon models on the hovered slot. Vanilla still owns tooltip placement and style. */
public final class StorageTooltip {
    private @Nullable Slot hovered;
    private @Nullable StorageTargets targets;
    private ItemStack sample = ItemStack.EMPTY;
    private Map<String, List<Reason>> reasons = Map.of();
    private @Nullable Language language;
    private int width, height, available, page;
    private String shortcut = "";
    private List<Route> paths = List.of();
    private List<Page> pages = List.of();

    // Tag just this call to setTooltipForNextFrame. Other mods can still add lines
    // to the vanilla list; no pending state can leak onto a second tooltip.
    private static final class Lines extends ArrayList<Component> {
        final StorageTooltip owner;
        Lines(List<Component> vanilla, StorageTooltip owner) {
            super(vanilla);
            this.owner = owner;
        }
    }

    public List<Component> append(AbstractContainerScreen<?> screen, @Nullable Slot slot, List<Component> vanilla) {
        var frame = SpeedClient.frame();
        if (slot == null || frame.restricted() || frame.reasons().isEmpty() || !Minecraft.getInstance().hasShiftDown()) {
            hovered = null;
            return vanilla;
        }
        var active = StorageHighlight.targets(screen.getMenu(), slot);
        boolean owned = slot.container instanceof Inventory;
        var stack = slot.getItem();
        if (active == null || !active.highlights(stack, owned)) {
            hovered = null;
            return vanilla;
        }
        boolean changed = hovered != slot || !ItemStack.isSameItemSameComponents(sample, stack);
        if (changed || targets != active || reasons != frame.reasons() || language != Language.getInstance()
                || width != screen.width || height != screen.height) {
            hovered = slot;
            sample = stack.copy();
            targets = active;
            reasons = frame.reasons();
            language = Language.getInstance();
            width = screen.width;
            height = screen.height;
            paths = routes(active.materials(stack, owned), reasons, SpeedText::name);
            if (changed) page = 0;
            pages = List.of();
            available = -1;
        }
        return paths.isEmpty() ? vanilla : new Lines(vanilla, this);
    }

    public static List<ClientTooltipComponent> combine(Font font, List<Component> lines, List<ClientTooltipComponent> parts) {
        if (!(lines instanceof Lines marked)) return parts;
        var tooltip = marked.owner;
        int room = tooltip.height - 16;
        for (var part : parts) room -= part.getHeight(font);
        String key = SpeedClient.detailsKey();
        if (room != tooltip.available || !key.equals(tooltip.shortcut)) {
            tooltip.available = room;
            tooltip.shortcut = key;
            int maxWidth = Math.clamp(tooltip.width / 2 - 18, 126, 248);
            tooltip.pages = layout(tooltip.paths, font::width, maxWidth, room, key);
            tooltip.page = Math.clamp(tooltip.page, 0, Math.max(0, tooltip.pages.size() - 1));
        }
        if (tooltip.pages.isEmpty()) return parts;
        var result = new ArrayList<>(parts);
        result.add(tooltip.pages.get(tooltip.page));
        return result;
    }

    /** Leave the mouse wheel to vanilla bundle selection. */
    public boolean turn(@Nullable Slot slot, int key) {
        if (slot == null || slot != hovered || pages.size() < 2 || !Minecraft.getInstance().hasShiftDown()) return false;
        if (key != InputConstants.KEY_PAGEUP && key != InputConstants.KEY_PAGEDOWN) return false;
        page = Math.clamp(page + (key == InputConstants.KEY_PAGEUP ? -1 : 1), 0, pages.size() - 1);
        return true;
    }

    record Step(String key, String label, int count) {
        ItemStack stack() {
            return SpeedText.stack(switch (key) {
                case "$log" -> "oak_log";
                case "$planks" -> "oak_planks";
                case "$silk", "$silk0", "$silk1", "$silk2", "$silk3" -> "enchanted_book";
                case "$plain", "$plain0", "$plain1", "$plain2", "$plain3", "$fresh" -> "iron_pickaxe";
                case "$xp" -> "experience_bottle";
                case "$shear_or_silk" -> "shears";
                case "water" -> "water_bucket";
                case "lava" -> "lava_bucket";
                default -> key;
            });
        }
        String number() { return count > 0 ? Integer.toString(count) : ""; }
    }
    record Route(int slot, String title, List<Step> path) {}

    static List<Route> routes(Map<String, String> materials, Map<String, List<Reason>> reasons,
                              Function<String, String> name) {
        var found = new LinkedHashSet<Route>();
        materials.forEach((key, item) -> {
            for (var reason : reasons.getOrDefault(key, List.of())) {
                String title = reason.title().isBlank() ? name.apply(reason.icon())
                        : Language.getInstance().getOrDefault(reason.title());
                var steps = new ArrayList<Step>();
                steps.add(new Step(item, name.apply(item), reason.count()));
                for (int i = 1; i < reason.path().size(); i++) {
                    String next = reason.path().get(i);
                    int count = i < reason.counts().size() ? reason.counts().get(i) : 0;
                    if (next.startsWith("^")) steps.add(new Step(reason.icon(), advancement(next, title), count));
                    else steps.add(new Step(next, name.apply(next), count));
                }
                if (title.isBlank()) title = steps.getLast().label();
                found.add(new Route(reason.slot(), title, List.copyOf(steps)));
            }
        });
        return found.stream().sorted(Comparator.comparingInt(r -> r.slot == 0 ? Integer.MAX_VALUE : r.slot)).toList();
    }

    private static String advancement(String key, String fallback) {
        var id = Identifier.tryParse(key.substring(1));
        return id == null ? fallback : Language.getInstance().getOrDefault(
                "advancements." + id.getPath().replace('/', '.') + ".title", fallback);
    }

    private static final int HEADER = 17, ROW = 22, FOOTER = 14, ARROW = 13;
    record Row(String badge, String title, List<Step> steps, int width, boolean continuation, boolean direct) {
        int height() { return (title.isEmpty() ? 0 : HEADER) + ROW; }
    }

    /** Each card starts on a new page if otherwise split. Exceptionally long
     * paths continue over several rows, repeating their header after a page turn. */
    static List<Page> layout(List<Route> routes, ToIntFunction<String> measure, int width, int height, String key) {
        if (routes.isEmpty() || height < HEADER + ROW) return List.of();
        var groups = new ArrayList<List<Row>>();
        int total = 0;
        for (var route : routes) {
            String badge = route.slot > 0 ? "Bingo #" + route.slot + "  " : "";
            var rows = new ArrayList<Row>();
            int used = 0, start = 0;
            for (int i = 0; i < route.path.size(); i++) {
                int icon = iconWidth(route.path.get(i), measure);
                if (used != 0 && used + ARROW + icon > width) {
                    rows.add(new Row(badge, route.title, route.path.subList(start, i), used, start > 0, false));
                    start = i;
                    used = 0;
                }
                used += (i > 0 ? ARROW : 0) + icon;
            }
            boolean direct = route.path.size() == 1;
            if (direct) used += 8 + measure.applyAsInt("直接收集");
            rows.add(new Row(badge, route.title, route.path.subList(start, route.path.size()), used, start > 0, direct));
            groups.add(rows);
            total += HEADER + ROW * rows.size();
        }
        String binding = key.isBlank() ? "" : "[" + key + "] 查看合成树";
        boolean numbered = total > height;
        if (height < HEADER + ROW + FOOTER) binding = "";
        int capacity = height - (numbered || !binding.isEmpty() && total + FOOTER <= height ? FOOTER : 0);
        if (capacity == height) binding = "";
        if (capacity < HEADER + ROW) return List.of();
        var sections = new ArrayList<List<Row>>();
        var current = new ArrayList<Row>();
        int room = capacity;
        for (var group : groups) {
            if (!current.isEmpty() && room < HEADER + group.size() * ROW) {
                sections.add(current);
                current = new ArrayList<>();
                room = capacity;
            }
            for (Row row : group) {
                if (room < ROW) {
                    sections.add(current);
                    current = new ArrayList<>();
                    room = capacity;
                }
                if (row.continuation && !current.isEmpty())
                    row = new Row("", "", row.steps, row.width, true, false);
                room -= row.height();
                current.add(row);
            }
        }
        if (!current.isEmpty()) sections.add(current);
        var result = new ArrayList<Page>();
        for (var section : sections) {
            String turn = numbered ? "PgUp/PgDn  " + (result.size() + 1) + "/" + sections.size() : "";
            int footer = binding.isEmpty() && turn.isEmpty() ? 0 : FOOTER;
            int span = Math.max(88, measure.applyAsInt(binding) + measure.applyAsInt(turn) + 8);
            for (var row : section) span = Math.max(span, Math.max(row.width,
                    measure.applyAsInt(row.badge) + measure.applyAsInt(row.title)));
            int h = section.stream().mapToInt(Row::height).sum() + footer;
            result.add(new Page(List.copyOf(section), Math.min(span, width), h, binding, turn));
        }
        return result;
    }

    private static int iconWidth(Step s, ToIntFunction<String> measure) {
        return Math.max(20, measure.applyAsInt(s.number()) + 4);
    }

    static final class Page implements ClientTooltipComponent {
        final List<Row> rows;
        final int width, height;
        final String binding, turn;
        private @Nullable List<ItemStack> icons;

        Page(List<Row> rows, int width, int height, String binding, String turn) {
            this.rows = rows;
            this.width = width;
            this.height = height;
            this.binding = binding;
            this.turn = turn;
        }

        @Override public String toString() { return rows + " " + binding + " " + turn; }
        @Override public int getHeight(Font font) { return height; }
        @Override public int getWidth(Font font) { return width; }

        @Override public void extractImage(Font font, int x, int y, int w, int h, GuiGraphicsExtractor g) {
            if (icons == null) icons = rows.stream().flatMap(row -> row.steps.stream()).map(Step::stack).toList();
            int index = 0;
            for (var row : rows) {
                if (!row.title.isEmpty()) {
                    g.fill(x, y + 2, x + w, y + 3, 0x60486080);
                    g.text(font, row.badge, x, y + 6, 0xFFFFCD61, true);
                    int label = font.width(row.badge);
                    g.text(font, trim(font, row.title, w - label), x + label, y + 6, 0xFFF3F5FF, true);
                    y += HEADER;
                }
                int left = x;
                for (var step : row.steps) {
                    if (left > x || row.continuation) {
                        arrow(g, left, y + 10);
                        left += ARROW;
                    }
                    int size = iconWidth(step, font::width);
                    int icon = left + size - 18;
                    g.fill(left, y, left + size, y + 20, 0xC52C3047);
                    var stack = icons.get(index++);
                    if (!stack.isEmpty()) {
                        g.fakeItem(stack, icon, y + 2);
                        if (step.count > 0) g.itemDecorations(font, stack, icon, y + 2, step.number());
                    } else {
                        g.text(font, font.plainSubstrByWidth(step.label, size), left, y + 1, 0xFFF3F5FF, true);
                        g.text(font, step.number(), left + size - 1 - font.width(step.number()), y + 11, 0xFFFFFFFF, true);
                    }
                    left += size;
                }
                if (row.direct) g.text(font, "直接收集", left + 8, y + 6, 0xFF9BDACA, false);
                y += ROW;
            }
            int end = x + w - font.width(turn);
            if (!turn.isEmpty()) g.text(font, turn, end, y + 4, 0xFFB3BED8, false);
            if (!binding.isEmpty()) g.text(font, trim(font, binding, end - x - (turn.isEmpty() ? 0 : 6)),
                    x, y + 4, 0xFF88E1D1, false);
        }

        private static String trim(Font font, String value, int limit) {
            if (font.width(value) <= limit) return value;
            return font.plainSubstrByWidth(value, Math.max(0, limit - font.width("…"))) + "…";
        }

        private static void arrow(GuiGraphicsExtractor g, int x, int y) {
            int color = 0xFF89CECA;
            g.fill(x + 2, y - 1, x + 10, y + 1, color);
            for (int i = 0; i < 3; i++) {
                g.fill(x + 6 + i, y - 4 + i, x + 8 + i, y - 3 + i, color);
                g.fill(x + 6 + i, y + 3 - i, x + 8 + i, y + 4 - i, color);
            }
        }
    }
}
