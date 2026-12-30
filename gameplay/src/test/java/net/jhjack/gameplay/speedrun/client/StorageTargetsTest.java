package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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
        VanillaTestItems.bootstrap();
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

    private static ItemStack bundle(ItemStack item) {
        var bag = new ItemStack(Items.BUNDLE);
        bag.set(DataComponents.BUNDLE_CONTENTS,
                new BundleContents(List.of(ItemStackTemplate.fromNonEmptyStack(item))));
        return bag;
    }

    @Test void externalRequestDoesNotMakeAnUnusedOwnedStackBlink() {
        var gravel = new ItemStack(Items.GRAVEL, 2);
        var bag = new SimpleContainer(gravel);
        var loot = gravel.copy();
        var inventoryOnly = Map.of("dirt", 4);
        var first = new StorageTargets(bag, ItemStack.EMPTY, inventoryOnly, "gravel");
        assertFalse(first.highlights(gravel, true));
        assertTrue(first.highlights(loot, false));
        var after = new StorageTargets(bag, ItemStack.EMPTY, inventoryOnly, "");
        assertFalse(after.highlights(gravel, true));
        assertFalse(after.highlights(loot, false));
    }

    @Test void gravelAlreadyOwnedStaysYellowWhileExternalSourcesStopAtQuota() {
        var gravel = new ItemStack(Items.GRAVEL, 2);
        var loot = new ItemStack(Items.GRAVEL);
        var bag = new SimpleContainer(new ItemStack(Items.BUNDLE), gravel, new ItemStack(Items.WOOL.black()));
        var soil = Map.of("dirt", 4, "gravel", 4);
        var targets = new StorageTargets(bag, ItemStack.EMPTY, soil);
        assertTrue(targets.highlights(gravel, true));
        assertTrue(targets.highlights(loot, false));
        assertFalse(targets.highlights(bag.getItem(2), true));
        var box = box(gravel.copy());
        bag.setItem(0, box);
        targets = new StorageTargets(bag, ItemStack.EMPTY, soil);
        assertTrue(targets.highlights(gravel, true));
        assertTrue(targets.highlights(box, true));
        assertFalse(targets.highlights(loot, false));
        targets = new StorageTargets(bag, ItemStack.EMPTY, Map.of("dirt", 8));
        assertFalse(targets.highlights(gravel, true));
        assertFalse(targets.highlights(box, true));
    }

    @Test void countsNestedMaterialsBeforeSuggestingLoot() {
        var wool = new ItemStack(Items.WOOL.white(), 2);
        var shulker = box(bundle(3));
        var inventory = new SimpleContainer(wool, shulker, bundle(1));
        var needs = Map.of("white_wool", 6, "diamond", 1);
        var targets = new StorageTargets(inventory, ItemStack.EMPTY, needs);
        assertTrue(targets.highlights(shulker, true));
        assertTrue(targets.highlights(bundle(1), true));
        assertTrue(targets.highlights(wool, true));
        assertFalse(targets.highlights(new ItemStack(Items.DIRT), true));
        assertFalse(targets.highlights(wool.copy(), false));
        assertFalse(targets.highlights(box(bundle(1)), false));
        assertTrue(targets.highlights(box(bundle(1), new ItemStack(Items.DIAMOND)), false));
        assertTrue(targets.current(inventory, ItemStack.EMPTY, needs));
        inventory.getItem(0).shrink(1);
        assertFalse(targets.current(inventory, ItemStack.EMPTY, needs));
        assertTrue(new StorageTargets(inventory, ItemStack.EMPTY, needs).highlights(box(bundle(1)), false));
    }

    @Test void cursorCountsAsCarriedAndInvalidatesEvenWhenOnlyTheChestChanges() {
        var inventory = new SimpleContainer(new ItemStack(Items.WOOL.white(), 2));
        var needs = Map.of("white_wool", 5);
        var loot = bundle(1);
        var half = new ItemStack(Items.WOOL.white(), 3);
        var split = new StorageTargets(inventory, half, needs);
        assertFalse(split.highlights(loot, false));
        assertTrue(split.current(inventory, half, needs));
        half.shrink(1);
        assertFalse(split.current(inventory, half, needs));
        assertTrue(new StorageTargets(inventory, half, needs).highlights(loot, false));
        var carriedBox = box(bundle(3));
        var withBox = new StorageTargets(inventory, carriedBox, needs);
        assertFalse(withBox.highlights(loot, false));
        assertFalse(withBox.current(inventory, ItemStack.EMPTY, needs));
        carriedBox.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertFalse(withBox.current(inventory, carriedBox, needs));
    }

    @Test void replacedContentsAndDifferentNeedsInvalidateMarkers() {
        var item = box(new ItemStack(Items.DIAMOND));
        var inventory = new SimpleContainer(item);
        var targets = new StorageTargets(inventory, ItemStack.EMPTY, Map.of("diamond", 1));
        assertTrue(targets.highlights(item, true));
        assertFalse(targets.current(inventory, ItemStack.EMPTY, Map.of("diamond", 2)));
        inventory.getItem(0).set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertFalse(targets.current(inventory, ItemStack.EMPTY, Map.of("diamond", 1)));
        assertFalse(targets.highlights(inventory.getItem(0), true));
    }

    @Test void oldFuelGroupNeverMarksOrdinaryCombustibles() {
        var bag = new SimpleContainer(new ItemStack(Items.SPRUCE_BUTTON), new ItemStack(Items.OAK_PLANKS, 32),
                new ItemStack(Items.WOOL.white(), 6), new ItemStack(Items.COAL, 8), new ItemStack(Items.CHARCOAL));
        var targets = new StorageTargets(bag, ItemStack.EMPTY, Map.of("$fuel", 1));
        for (int slot = 0; slot < bag.getContainerSize(); slot++)
            assertEquals(slot == 3, targets.highlights(bag.getItem(slot), true));
        assertFalse(targets.highlights(new ItemStack(Items.COAL), false));
        var noFuel = new StorageTargets(new SimpleContainer(1), bag.getItem(0), Map.of("$fuel", 1));
        assertFalse(noFuel.highlights(bag.getItem(0), false));
        assertTrue(noFuel.highlights(new ItemStack(Items.COAL), false));
        var buttonGoal = new StorageTargets(bag, ItemStack.EMPTY, Map.of("$fuel", 1, "spruce_button", 1));
        assertTrue(buttonGoal.highlights(bag.getItem(0), true));
    }

    @Test void choosesOneTypeAcrossStacksAndReservesSpecificNeeds() {
        var bag = new SimpleContainer(new ItemStack(Items.CHARCOAL, 3), new ItemStack(Items.COAL, 2),
                new ItemStack(Items.COAL, 2));
        var targets = new StorageTargets(bag, ItemStack.EMPTY, Map.of("$fuel", 4));
        assertFalse(targets.highlights(bag.getItem(0), true));
        assertTrue(targets.highlights(bag.getItem(1), true));
        assertTrue(targets.highlights(bag.getItem(2), true));
        var reserved = new StorageTargets(bag, ItemStack.EMPTY, Map.of("$fuel", 4, "coal", 4));
        assertTrue(reserved.highlights(bag.getItem(0), true));
        assertTrue(reserved.highlights(new ItemStack(Items.CHARCOAL), false));
        var haveEnough = new StorageTargets(bag, new ItemStack(Items.CHARCOAL), Map.of("$fuel", 4, "coal", 4));
        assertFalse(haveEnough.highlights(new ItemStack(Items.CHARCOAL), false));
    }

    @Test void identicalToolsUseOneSlotAndOneContainerPreview() {
        var shears = new ItemStack(Items.SHEARS);
        var bag = new SimpleContainer(shears, shears.copy(), box(shears));
        var need = Map.of("$shear_or_silk", 1);
        var targets = new StorageTargets(bag, ItemStack.EMPTY, need);
        assertTrue(targets.highlights(bag.getItem(0), true));
        assertFalse(targets.highlights(bag.getItem(1), true));
        assertFalse(targets.highlights(bag.getItem(2), true));
        assertFalse(targets.highlights(shears.copy(), true, bag.getItem(2)));
        assertFalse(targets.highlights(shears.copy(), false));
        bag.setItem(0, shears.copy());
        assertFalse(targets.current(bag, ItemStack.EMPTY, need));
        var boxes = new SimpleContainer(box(shears), box(shears));
        var packed = new StorageTargets(boxes, ItemStack.EMPTY, need);
        assertTrue(packed.highlights(boxes.getItem(0), true));
        assertTrue(packed.highlights(shears.copy(), true, boxes.getItem(0)));
        assertFalse(packed.highlights(shears.copy(), true, boxes.getItem(1)));
        var carried = new StorageTargets(boxes, shears, need);
        assertFalse(carried.highlights(boxes.getItem(0), true));
        assertFalse(carried.highlights(shears.copy(), false));
    }

    @Test void onlyTheBundleOnTheChosenToolsPathLightsUpInTheBoxPreview() {
        var shears = new ItemStack(Items.SHEARS);
        var first = bundle(shears);
        var spare = first.copy();
        spare.set(DataComponents.CUSTOM_NAME, Component.literal("Spare"));
        var bag = new SimpleContainer(box(first, spare), box(first));
        var need = Map.of("$shear_or_silk", 1);
        var targets = new StorageTargets(bag, ItemStack.EMPTY, need);
        var chosen = bag.getItem(0);
        assertTrue(targets.highlights(chosen, true));
        assertTrue(targets.highlights(first.copy(), true, chosen));
        assertTrue(targets.highlights(shears.copy(), true, chosen));
        assertFalse(targets.highlights(spare.copy(), true, chosen));
        assertFalse(targets.highlights(first.copy(), true, bag.getItem(1)));
        assertFalse(targets.highlights(first.copy(), false, chosen));
        var loose = new StorageTargets(bag, shears, need);
        assertFalse(loose.highlights(chosen, true));
        assertFalse(loose.highlights(first.copy(), true, chosen));
    }

    @Test void selectedMaterialMarksEveryIntermediateBundleOnTheCursor() {
        var coal = new ItemStack(Items.COAL, 2);
        var inner = bundle(coal);
        var outer = bundle(inner);
        var cursor = box(outer);
        var targets = new StorageTargets(new SimpleContainer(1), cursor, Map.of("$fuel", 2));
        assertTrue(targets.highlights(cursor, true));
        assertTrue(targets.highlights(outer.copy(), true, cursor));
        assertTrue(targets.highlights(inner.copy(), true, cursor));
        assertTrue(targets.highlights(coal.copy(), true, cursor));
        assertFalse(targets.highlights(coal.copy(), false));
    }

    @Test void tooltipOnlyListsTheKeysThatExplainThisSlot() {
        var shears = new ItemStack(Items.SHEARS);
        var inside = box(bundle(shears), bundle(1), bundle(2));
        var spare = box(bundle(shears), new ItemStack(Items.DIAMOND));
        var bag = new SimpleContainer(inside, spare);
        var needs = Map.of("$shear_or_silk", 1, "white_wool", 3, "diamond", 2);
        var targets = new StorageTargets(bag, ItemStack.EMPTY, needs);
        assertEquals(Map.of("$shear_or_silk", "shears", "white_wool", "white_wool"),
                targets.materials(inside, true));
        assertEquals(Map.of("diamond", "diamond"), targets.materials(spare, true));
        assertTrue(targets.materials(inside.copy(), false).isEmpty());
        assertEquals(Map.of("diamond", "diamond"), targets.materials(spare.copy(), false));
    }

    @Test void reservedCoalDoesNotInheritAnotherStacksFuelRoute() {
        var coal = new ItemStack(Items.COAL, 4);
        var fuel = new ItemStack(Items.CHARCOAL, 2);
        var targets = new StorageTargets(new SimpleContainer(coal, fuel), ItemStack.EMPTY,
                Map.of("coal", 4, "$fuel", 2));
        assertEquals(Map.of("coal", "coal"), targets.materials(coal, true));
        assertEquals(Map.of("$fuel", "charcoal"), targets.materials(fuel, true));
        assertTrue(targets.materials(coal.copy(), false).isEmpty());
    }
}
