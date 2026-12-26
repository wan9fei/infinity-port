package net.jhjack.gameplay.speedrun.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractMountInventoryMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Yellow underlay drawn before the normal icon, selection outline and count. */
public final class StorageHighlight {
    private static @Nullable StorageTargets active;
    private StorageHighlight() {}

    public interface Hover {
        @Nullable Slot gameplay$hoveredStorageSlot();
    }

    public static void clear() { active = null; }

    public static void tick(Minecraft mc) {
        var frame = SpeedClient.frame();
        if (frame.current() == null || frame.restricted() || frame.useful() == null || frame.useful().isEmpty()
                || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()) {
            clear();
            return;
        }
        var bag = mc.player.getInventory();
        var carried = mc.player.containerMenu.getCarried();
        if (active == null || !active.current(bag, carried, frame.useful()))
            active = new StorageTargets(bag, carried, frame.useful());
    }

    public static void slot(GuiGraphicsExtractor graphics, AbstractContainerMenu menu, Slot slot) {
        if (active == null || slot.isFake()) return;
        boolean owned = slot.container instanceof Inventory;
        // Skip recipe displays, creative item catalogs, trade offers and output ghosts.
        if (owned || menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu
                || menu instanceof HopperMenu || menu instanceof DispenserMenu || menu instanceof AbstractMountInventoryMenu)
            draw(graphics, slot.getItem(), slot.x, slot.y, owned);
    }

    public static void preview(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        if (active == null || !(Minecraft.getInstance().gui.screen() instanceof Hover screen)) return;
        var slot = screen.gameplay$hoveredStorageSlot();
        if (slot == null) return;
        var outer = slot.getItem();
        if (!outer.has(DataComponents.BUNDLE_CONTENTS) && !outer.has(DataComponents.CONTAINER)) return;
        draw(graphics, stack, x, y, slot.container instanceof Inventory, outer);
    }

    public static void draw(GuiGraphicsExtractor graphics, ItemStack item, int x, int y, boolean owned) {
        draw(graphics, item, x, y, owned, item);
    }

    private static void draw(GuiGraphicsExtractor graphics, ItemStack item, int x, int y, boolean owned, ItemStack outer) {
        if (active == null || SpeedClient.frame().current() == null || SpeedClient.frame().restricted()) return;
        if (active.highlights(item, owned, outer)) graphics.fill(x, y, x + 16, y + 16, 0xBBFFDB36);
    }
}
