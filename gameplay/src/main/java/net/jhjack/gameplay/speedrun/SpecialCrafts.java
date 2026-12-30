package net.jhjack.gameplay.speedrun;

import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/** Only index crafts that can produce a new item key. Components copied onto
 * an existing book, banner, tool, shield, armour piece or star don't qualify. */
final class SpecialCrafts {
    private SpecialCrafts() {}

    static void index(Routes book, Recipe<?> recipe, ContextMap context) {
        switch (recipe) {
            case TransmuteRecipe tint -> transmute(book, tint);
            case ImbueRecipe imbue -> imbue(book, imbue, context);
            case DecoratedPotRecipe pot -> custom(book, pot, context, "crafting_table", "back", "left", "right", "front");
            case FireworkStarRecipe star -> custom(book, star, context, "", "fuel", "dye");
            case FireworkRocketRecipe rocket -> custom(book, rocket, context, "", "fuel", "shell");
            default -> {}
        }
    }

    private static void transmute(Routes book, TransmuteRecipe recipe) {
        var displays = recipe.display();
        var slots = recipe.placementInfo().ingredients();
        // Map cloning keeps the source item and has a variable output size.
        if (displays.size() != 1 || slots.size() != 2
                || !(displays.getFirst().result() instanceof SlotDisplay.ItemStackSlotDisplay result)) return;
        var output = result.stack();
        String key = RunItems.id(output.item().value());
        var base = options(slots.getFirst(), key);
        var material = options(slots.getLast(), key);
        if (!base.isEmpty() && !material.isEmpty())
            book.recipe(key, output.count(), Routes.Action.CRAFT, "", List.of(base, material));
    }

    private static void imbue(Routes book, ImbueRecipe recipe, ContextMap context) {
        // The centre potion determines the effect. Never treat the first
        // displayed potion as the output of every combination. Keep exact
        // potion inputs so drops and brewing routes use the same keys.
        if (!(recipe.display().getFirst() instanceof ShapedCraftingRecipeDisplay grid)
                || !(grid.result() instanceof SlotDisplay.WithAnyPotion any)
                || !(any.display() instanceof SlotDisplay.ItemStackSlotDisplay result)) return;
        String key = RunItems.id(result.stack().item().value());
        var slots = new ArrayList<List<String>>();
        for (var slot : grid.ingredients()) {
            var choices = slot.resolveForStacks(context).stream().map(RunItems::key)
                    .filter(item -> !item.isEmpty() && !item.equals(key)).distinct().toList();
            if (choices.isEmpty()) return;
            slots.add(choices);
        }
        book.recipe(key, result.stack().count(), Routes.Action.CRAFT, "crafting_table", slots);
    }

    // These recipes expose no display. Read the bound recipe through its
    // vanilla codec once at load, retaining tag choices and the actual yield.
    // Firework shape, duration and effects are optional for an item goal.
    private static void custom(Routes book, Recipe<?> recipe, ContextMap context, String station, String... fields) {
        var ops = context.getOrThrow(SlotDisplayContext.REGISTRIES).createSerializationContext(JsonOps.INSTANCE);
        var json = Recipe.DIRECT_CODEC.encodeStart(ops, recipe).getOrThrow().getAsJsonObject();
        var output = ItemStackTemplate.CODEC.parse(ops, json.get("result")).getOrThrow();
        String key = RunItems.key(output.create());
        var slots = new ArrayList<List<String>>();
        for (String field : fields) {
            var choices = options(Ingredient.CODEC.parse(ops, json.get(field)).getOrThrow(), key);
            if (choices.isEmpty()) return;
            slots.add(choices);
        }
        book.recipe(key, output.count(), Routes.Action.CRAFT, station, slots);
    }

    private static List<String> options(Ingredient ingredient, String product) {
        return ingredient.items().map(entry -> RunItems.id(entry.value()))
                .filter(key -> !key.equals(product)).distinct().toList();
    }
}
