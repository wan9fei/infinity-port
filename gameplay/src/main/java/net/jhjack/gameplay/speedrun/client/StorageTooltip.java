package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** One cached layout per container screen. Never walk nested inventory contents in the frame loop. */
public final class StorageTooltip {
    private @Nullable Slot hovered;
    private @Nullable StorageTargets targets;
    private ItemStack sample = ItemStack.EMPTY;
    private Map<String, List<Reason>> reasons = Map.of();
    private @Nullable Language language;
    private int width, height, vanillaRows, page;
    private List<List<Component>> pages = List.of();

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
                || width != screen.width || height != screen.height || vanillaRows != vanilla.size()) {
            hovered = slot;
            sample = stack.copy();
            targets = active;
            reasons = frame.reasons();
            language = Language.getInstance();
            width = screen.width;
            height = screen.height;
            vanillaRows = vanilla.size();
            var font = screen.getFont();
            int image = stack.getTooltipImage().map(ClientTooltipComponent::create)
                    .map(part -> part.getHeight(font)).orElse(0);
            int rows = (height - image - 16) / (font.lineHeight + 1) - vanillaRows;
            var routes = routes(active.materials(stack, owned), reasons, SpeedText::name);
            pages = layout(routes, font.getSplitter(), Math.clamp(width - 24, 80, 256), Math.max(3, rows));
            page = changed ? 0 : Math.min(page, Math.max(0, pages.size() - 1));
        }
        if (pages.isEmpty()) return vanilla;
        var result = new ArrayList<>(vanilla);
        result.addAll(pages.get(page));
        return result;
    }

    /** Leave the mouse wheel to vanilla bundle selection. */
    public boolean turn(@Nullable Slot slot, int key) {
        if (slot == null || slot != hovered || pages.size() < 2 || !Minecraft.getInstance().hasShiftDown()) return false;
        if (key != InputConstants.KEY_PAGEUP && key != InputConstants.KEY_PAGEDOWN) return false;
        page = Math.clamp(page + (key == InputConstants.KEY_PAGEUP ? -1 : 1), 0, pages.size() - 1);
        return true;
    }

    record Route(int slot, String title, int count, List<String> path) {}

    static List<Route> routes(Map<String, String> materials, Map<String, List<Reason>> reasons,
                              Function<String, String> name) {
        var found = new LinkedHashSet<Route>();
        materials.forEach((key, item) -> {
            for (var reason : reasons.getOrDefault(key, List.of())) {
                String title = reason.title().isBlank() ? name.apply(reason.icon())
                        : Language.getInstance().getOrDefault(reason.title());
                var steps = new ArrayList<String>();
                steps.add(name.apply(item));
                for (int i = 1; i < reason.path().size(); i++) {
                    String next = reason.path().get(i);
                    steps.add(next.startsWith("^") ? advancement(next, title) : name.apply(next));
                }
                if (title.isBlank()) title = steps.getLast();
                found.add(new Route(reason.slot(), title, reason.count(), steps));
            }
        });
        return found.stream().sorted(Comparator.comparingInt(r -> r.slot == 0 ? Integer.MAX_VALUE : r.slot)).toList();
    }

    private static String advancement(String key, String fallback) {
        var id = Identifier.tryParse(key.substring(1));
        return id == null ? fallback : Language.getInstance().getOrDefault(
                "advancements." + id.getPath().replace('/', '.') + ".title", fallback);
    }

    static List<List<Component>> layout(List<Route> routes, StringSplitter splitter, int width, int rows) {
        var blocks = new ArrayList<List<Component>>();
        int total = 0;
        for (var route : routes) {
            var block = new ArrayList<Component>();
            String header = route.slot > 0 ? "Bingo #" + route.slot + "  " + route.title : route.title;
            wrap(block, splitter, width, Component.literal(header).withStyle(ChatFormatting.GOLD));
            var line = Component.literal("所需 ×" + route.count + "  ").withStyle(ChatFormatting.AQUA)
                    .append(Component.literal(String.join(" → ", route.path)).withStyle(ChatFormatting.WHITE));
            if (route.path.size() == 1) line.append(Component.literal(" · 直接收集").withStyle(ChatFormatting.GRAY));
            wrap(block, splitter, width, line);
            blocks.add(block);
            total += block.size();
        }
        int capacity = total <= rows ? rows : rows - 1;
        var pages = new ArrayList<List<Component>>();
        var current = new ArrayList<Component>();
        for (var block : blocks) {
            // Move the whole card when possible, splitting only exceptionally long paths.
            if (!current.isEmpty() && current.size() + block.size() > capacity) {
                pages.add(current);
                current = new ArrayList<>();
            }
            for (var line : block) {
                if (current.size() == capacity) {
                    pages.add(current);
                    current = new ArrayList<>();
                }
                current.add(line);
            }
        }
        if (!current.isEmpty()) pages.add(current);
        if (pages.size() > 1) for (int i = 0; i < pages.size(); i++) {
            pages.get(i).add(Component.literal("PgUp / PgDn   " + (i + 1) + "/" + pages.size())
                    .withStyle(ChatFormatting.GRAY));
        }
        return pages;
    }

    private static void wrap(List<Component> lines, StringSplitter splitter, int width, Component text) {
        for (var part : splitter.splitLines(text, width, Style.EMPTY)) {
            var line = Component.empty();
            part.visit((style, value) -> {
                line.append(Component.literal(value).setStyle(style));
                return Optional.empty();
            }, Style.EMPTY);
            lines.add(line);
        }
    }
}
