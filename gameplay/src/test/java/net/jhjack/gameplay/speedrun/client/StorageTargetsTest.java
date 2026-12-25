package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageTargetsTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack bundle(int wool) {
        var bag = new ItemStack(Items.BUNDLE);
        bag.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                new ItemStackTemplate(Items.WOOL.white(), wool), new ItemStackTemplate(Items.DIRT))));
        return bag;
    }

    private static ItemStack box(ItemStack... items) {
        var box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    @Test void countsNestedMaterialsBeforeSuggestingLoot() {
        var wool = new ItemStack(Items.WOOL.white(), 2);
        var shulker = box(bundle(3));
        var inventory = new SimpleContainer(wool, shulker, bundle(1));
        var needs = Map.of("white_wool", 6, "diamond", 1);
        var targets = new StorageTargets(inventory, needs);
        assertTrue(targets.highlights(shulker, true));
        assertTrue(targets.highlights(bundle(1), true));
        assertTrue(targets.highlights(wool, true));
        assertFalse(targets.highlights(new ItemStack(Items.DIRT), true));
        assertFalse(targets.highlights(wool.copy(), false));
        assertFalse(targets.highlights(box(bundle(1)), false));
        assertTrue(targets.highlights(box(bundle(1), new ItemStack(Items.DIAMOND)), false));
        assertTrue(targets.current(inventory, needs));
        inventory.getItem(0).shrink(1);
        assertFalse(targets.current(inventory, needs));
        assertTrue(new StorageTargets(inventory, needs).highlights(box(bundle(1)), false));
    }

    @Test void replacedContentsAndDifferentNeedsInvalidateMarkers() {
        var item = box(new ItemStack(Items.DIAMOND));
        var inventory = new SimpleContainer(item);
        var targets = new StorageTargets(inventory, Map.of("diamond", 1));
        assertTrue(targets.highlights(item, true));
        assertFalse(targets.current(inventory, Map.of("diamond", 2)));
        inventory.getItem(0).set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertFalse(targets.current(inventory, Map.of("diamond", 1)));
        assertFalse(targets.highlights(inventory.getItem(0), true));
    }
}
