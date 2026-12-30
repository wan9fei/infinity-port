package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.SpeedWire;
import net.jhjack.gameplay.speedrun.SpeedWire.Need;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;

/** Modal overlay, deliberately leaving the original menu and cursor stack connected. */
public final class ItemDetails {
    private record Card(Screen owner, int slot, String title, List<Need> items) {}
    record Page(String name, String icon, String key, int count, int index, @Nullable Reason reason) {
        static Page item(String key, int count) {
            return new Page(SpeedText.name(key), key, key, Math.clamp(count, 1, 65536), -1, null);
        }

        SpeedWire.Inspect request(int serial, int choice) {
            return new SpeedWire.Inspect(serial, key, count, index, reason == null ? 0 : reason.hashCode(), choice);
        }
    }
    private static KeyMapping binding;
    private static @Nullable Card pending, hovered;
    private static @Nullable RecipePanel panel;
    private static boolean pressed, mousePressed;
    private static int serial;

    private ItemDetails() {}

    public static boolean open() { return panel != null; }
    static void reset() {
        panel = null;
        pending = hovered = null;
        pressed = mousePressed = false;
    }

    /** YAMB draws the compact HUD before the container. Commit that hover at the end of the same frame. */
    public static void hoverCard(int slot, String title, List<Need> items) {
        Screen owner = Minecraft.getInstance().gui.screen();
        if (owner == null || open() || slot < 1 || slot > 25 || items.isEmpty() || binding == null
                || binding.isUnbound() || SpeedClient.frame().restricted()) return;
        pending = new Card(owner, slot, title, List.copyOf(items));
    }

    static void register(KeyMapping mapping) {
        binding = mapping;
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            ScreenEvents.remove(screen).register(s -> reset());
            ScreenEvents.afterExtract(screen).register((s, g, x, y, delta) -> {
                hovered = pending != null && pending.owner == s ? pending : null;
                pending = null;
                if (panel == null) return;
                if (s != panel.owner || SpeedClient.frame().restricted() || mc.player == null || !mc.player.isAlive()) {
                    reset();
                    return;
                }
                panel.draw(g, x, y);
            });
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
                boolean shortcut = !mapping.isUnbound() && mapping.matches(event);
                if (shortcut && pressed) return false;
                if (panel != null) {
                    if (shortcut || event.key() == InputConstants.KEY_ESCAPE || mc.options.keyInventory.matches(event)) {
                        panel = null;
                        pressed = shortcut;
                    } else panel.key(event.key());
                    return false;
                }
                if (shortcut && show(s)) {
                    pressed = true;
                    return false;
                }
                return true;
            });
            ScreenKeyboardEvents.allowKeyRelease(screen).register((s, event) -> {
                if (mapping.matches(event) && pressed) { pressed = false; return false; }
                return !open();
            });
            ScreenKeyboardEvents.allowCharType(screen).register((s, event) -> !open() && !pressed);
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
                boolean shortcut = !mapping.isUnbound() && mapping.matchesMouse(event);
                if (panel != null) {
                    mousePressed = true;
                    if (shortcut) panel = null;
                    else panel.click((int) event.x(), (int) event.y(), event.button());
                    return false;
                }
                if (shortcut && show(s)) {
                    mousePressed = true;
                    return false;
                }
                return true;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((s, x, y, dx, dy) -> {
                if (panel == null) return true;
                panel.scroll((int) x, dy);
                return false;
            });
            ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) -> !open());
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> {
                if (mousePressed) { mousePressed = false; return false; }
                return !open();
            });
        });
    }

    private static boolean show(Screen screen) {
        var frame = SpeedClient.frame();
        if (frame.restricted() || !frame.enhanced()) return false;
        var pages = new ArrayList<Page>();
        String title;
        Slot slot = screen instanceof StorageHighlight.Hover h ? h.gameplay$hoveredStorageSlot() : null;
        if (slot != null && slot.hasItem() && screen instanceof AbstractContainerScreen<?> container) {
            var stack = slot.getItem();
            String key = RunItems.key(stack);
            title = stack.getHoverName().getString();
            pages.add(new Page(title, key, key, 1, -1, null));
            var active = StorageHighlight.targets(container.getMenu(), slot);
            boolean owned = slot.container instanceof Inventory;
            if (active != null && active.highlights(stack, owned)) {
                var sources = active.materials(stack, owned);
                for (String material : sources.keySet()) {
                    var reasons = frame.reasons().getOrDefault(material, List.of());
                    for (int index = 0; index < reasons.size(); ++index) {
                        var r = reasons.get(index);
                        if (r.path().isEmpty()) continue;
                        String target = r.path().getLast();
                        String icon = target.startsWith("^") || target.startsWith("!") ? r.icon() : target;
                        String label = r.title().isBlank() || !target.startsWith("^") && !target.startsWith("!")
                                ? SpeedText.name(target) : r.title();
                        pages.add(new Page(label, icon, material, Math.max(1, r.counts().getLast()), index, r));
                    }
                }
                pages.subList(1, pages.size()).sort(Comparator.comparingInt(p -> p.reason.slot() == 0 ? 26 : p.reason.slot()));
            }
        } else if (hovered != null && hovered.owner == screen) {
            title = "Bingo #" + hovered.slot + "  " + hovered.title;
            for (var need : hovered.items) {
                if (need.key().isBlank()) continue;
                if (need.key().startsWith("^"))
                    pages.add(new Page(hovered.title, "", need.key(), 1, -1, null));
                else pages.add(Page.item(need.key(), need.wanted()));
            }
        } else return false;
        if (pages.isEmpty()) return false;
        panel = new RecipePanel(screen, title, pages);
        panel.select(0, 0);
        return true;
    }

    static void close() { panel = null; }

    static void query(Page page, int choice) {
        if (panel == null) return;
        panel.serial = ++serial;
        if (!ClientPlayNetworking.canSend(SpeedWire.Inspect.TYPE) || page.key().length() > 256) {
            panel.message = "服务端尚未支持物品详情";
            return;
        }
        ClientPlayNetworking.send(page.request(serial, choice));
    }

    static void receive(SpeedWire.TreeReply packet) {
        if (panel == null || packet.serial() != panel.serial || SpeedClient.frame().restricted()) return;
        try {
            if (!packet.json().isEmpty() && panel.accept(packet.tree())) return;
        } catch (RuntimeException invalid) {
            GameplayMod.LOGGER.debug("[speedrun] 合成树数据不可用", invalid);
        }
        panel.message = "当前路线已变化或暂不可用，请重新查看";
    }
}
