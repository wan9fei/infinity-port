package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.recipe.DynamicRecipeSet;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.block.WeatheringCopper;

/** Index live server recipes after tags are bound. Never run a recipe or consume level RNG. */
public final class RecipeRoutes {
    private final Routes book = new Routes();
    private final Iterator<RecipeHolder<?>> recipes;
    private final ContextMap context;
    private final DynamicRecipeSet dynamic;
    private int skipped, brewing;
    private boolean done;

    public RecipeRoutes(MinecraftServer server) {
        context = SlotDisplayContext.fromLevel(server.overworld());
        dynamic = DynamicRecipes.activeSet();
        recipes = List.copyOf(server.getRecipeManager().getRecipes()).iterator();
    }

    public boolean current() { return dynamic == DynamicRecipes.activeSet(); }
    public Routes book() { return book; }

    /** Chunk the initial indexing work over ticks. The next card can update dynamic routes alone. */
    public boolean step(long budgetNanos) {
        if (done) return true;
        long start = System.nanoTime();
        int n = 0;
        while (recipes.hasNext()) {
            var holder = recipes.next();
            try {
                index(holder);
            } catch (RuntimeException bad) {
                if (++skipped <= 3) GameplayMod.LOGGER.warn("[speedrun] 跳过无法解析的配方 {}", holder.id(), bad);
            }
            if ((++n & 15) == 0 && System.nanoTime() - start >= budgetNanos) return false;
        }
        addInteractions(book);
        ProgressRoutes.install(book);
        if (dynamic != null) {
            dynamic(book, SILK_BOOK, dynamic.bookMaterials());
            dynamic(book, "experience_bottle", dynamic.bottleMaterials());
        }
        done = true;
        GameplayMod.LOGGER.info("[speedrun] 可用路线 {} 条，含酿造 {} 条，另有 {} 项进度提示，动态卡种子 {}，异常跳过 {} 条",
                book.size(), brewing, book.activityCount(), dynamic == null ? "-" : dynamic.seed(), skipped);
        return true;
    }

    private static void dynamic(Routes book, String result, List<Item> materials) {
        var slots = materials.stream().map(item -> List.of(RunItems.id(item))).toList();
        book.recipe(result, 1, Action.CRAFT, slots.size() > 4 ? "crafting_table" : "", slots);
    }

    private void index(RecipeHolder<?> holder) {
        var recipe = holder.value();
        Identifier id = holder.id().identifier();
        if (dynamic != null && id.getNamespace().equals("infinity_gameplay")
                && id.getPath().startsWith("dynamic/")) return;
        if (recipe instanceof BrewingRecipe brew) {
            List<String> input = potions(brew.getInput()), reagent = potions(brew.getReagent());
            if (input.isEmpty() || reagent.isEmpty()) return;
            var output = brew.getOutput().create();
            book.add(RunItems.key(output), output.getCount(), Action.BREW, "brewing_stand", 5,
                    new Input(input, 1, false), new Input(reagent, 1, false), tool("blaze_powder"));
            brewing++;
            return;
        }
        Action action;
        String station;
        if (recipe instanceof ShapelessRecipe || recipe instanceof ShapedRecipe) {
            action = Action.CRAFT;
            boolean large = recipe instanceof ShapedRecipe s ? s.getWidth() > 2 || s.getHeight() > 2
                    : recipe.placementInfo().ingredients().size() > 4;
            station = large ? "crafting_table" : "";
        } else if (recipe instanceof AbstractCookingRecipe) {
            action = Action.COOK;
            station = recipe instanceof BlastingRecipe ? "blast_furnace" : recipe instanceof SmokingRecipe ? "smoker"
                    : recipe instanceof CampfireCookingRecipe ? "campfire" : "furnace";
        } else if (recipe instanceof StonecutterRecipe) {
            action = Action.CUT;
            station = "stonecutter";
        } else if (recipe instanceof SmithingTransformRecipe) {
            action = Action.SMITH;
            station = "smithing_table";
        } else {
            SpecialCrafts.index(book, recipe, context);
            return;
        }
        var displays = recipe.display();
        if (displays.isEmpty() || recipe.placementInfo().isImpossibleToPlace()) return;
        var output = displays.getFirst().result().resolveForFirstStack(context);
        if (output.isEmpty()) return;
        List<List<String>> slots = new ArrayList<>();
        for (var ingredient : recipe.placementInfo().ingredients()) {
            var options = ingredient.items().map(i -> RunItems.id(i.value())).distinct().toList();
            if (options.isEmpty()) return;
            slots.add(options);
        }
        if (!slots.isEmpty()) book.recipe(RunItems.key(output), output.getCount(), action, station, slots,
                recipe instanceof AbstractCookingRecipe cooking ? cooking.cookingTime() : 0);
    }

    private static List<String> potions(PotionIngredient input) {
        List<String> keys = input.ingredient().items().map(item -> RunItems.id(item.value())).toList();
        var potions = input.potions().flatMap(p -> p.potions());
        if (potions.isEmpty()) return keys;
        List<String> out = new ArrayList<>();
        for (var potion : potions.get()) potion.unwrapKey().ifPresent(k -> {
            for (String key : keys) out.add(key + "#" + RunItems.key(k.identifier()));
        });
        return out;
    }

    static void addInteractions(Routes b) {
        HoneycombItem.WAXABLES.get().forEach((raw, waxed) -> {
            String before = RunItems.block(raw), after = RunItems.block(waxed);
            b.add(after, 1, Action.WAX, "", 1, one(before), one("honeycomb"));
            b.add(before, 1, Action.SCRAPE, "", 2, one(after), tool("$axe"));
        });
        WeatheringCopper.NEXT_BY_BLOCK.get().forEach((raw, aged) ->
                b.add(RunItems.block(raw), 1, Action.SCRAPE, "", 2, one(RunItems.block(aged)), tool("$axe")));
        for (var id : BuiltInRegistries.BLOCK.keySet()) {
            if (!id.getNamespace().equals("minecraft") || !id.getPath().startsWith("stripped_")) continue;
            String wood = id.getPath().substring("stripped_".length());
            if (BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(wood)))
                b.add(id.getPath(), 1, Action.STRIP, "", 0, one(wood), tool("$axe"));
        }
        b.add("moss_carpet", 1, Action.GROW, "", 2, one("moss_block"), one("bone_meal"));
        b.add("pale_moss_carpet", 1, Action.GROW, "", 2, one("pale_moss_block"), one("bone_meal"));
        for (String flower : TALL_FLOWERS)
            b.add(flower, 1, Action.GROW, "", 3, tool(flower), one("bone_meal"));
        b.add("carved_pumpkin", 1, Action.SHEAR, "", 0, one("pumpkin"), tool("shears"));
        b.add("pumpkin_seeds", 4, Action.SHEAR, "", 2, one("pumpkin"), tool("shears"));
        b.add("honeycomb", 3, Action.SHEAR, "", 8, tool("bee_nest#full"), tool("shears"));
        b.add("honey_bottle", 1, Action.FILL, "", 8, tool("bee_nest#full"), one("glass_bottle"));
        b.add("potion#water", 1, Action.FILL, "", 1, tool("water"), one("glass_bottle"));
        b.add("water_bucket", 1, Action.FILL, "", 1, tool("water"), one("bucket"));
        b.add("lava_bucket", 1, Action.FILL, "", 1, tool("lava"), one("bucket"));
        b.add("mud", 1, Action.USE, "", 2, one("dirt"), one("potion#water"));
        b.add("mud", 1, Action.USE, "", 2, one("coarse_dirt"), one("potion#water"));
        b.add("dirt", 1, Action.USE, "", 2, one("coarse_dirt"), tool("$hoe"));
        b.add("flint", 1, Action.USE, "", 20, one("gravel"));
        for (String mob : List.of("!cow", "!mooshroom", "!goat"))
            b.add("milk_bucket", 1, Action.FILL, "", 1, tool(mob), one("bucket"));
        b.add("mushroom_stew", 1, Action.FILL, "", 1, tool("!mooshroom"), one("bowl"));
    }
}
