package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static net.minecraft.world.item.Items.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.junit.jupiter.api.Test;

final class SpecialCraftsTest {
    static { VanillaTestItems.bootstrap(); }

    private final Routes book = new Routes();
    private final ContextMap context = ContextMap.builder().set(SlotDisplayContext.REGISTRIES,
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).build();
    private final Recipe.CommonInfo info = new Recipe.CommonInfo(true);
    private final CraftingRecipe.CraftingBookInfo category =
            new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.MISC, "");

    private void index(Recipe<?> recipe) { SpecialCrafts.index(book, recipe, context); }

    private Hint best(String product, int count, Map<String, Integer> bag) {
        var view = new View(bag, Map.of(), Map.of(), BlockPos.ZERO);
        return new RunPlanner(book, view).plan(
                new Goal(1, "", product, List.of(new Target(product, count)), 1)).best();
    }

    @Test void dyeAcceptsOtherColoursAndExcludesTheTargetAndClonedMaps() {
        index(new TransmuteRecipe(info, category, Ingredient.of(BUNDLE, DYED_BUNDLE.blue(), DYED_BUNDLE.red()),
                Ingredient.of(DYE.red()), TransmuteRecipe.DEFAULT_MATERIAL_COUNT, new TransmuteResult(DYED_BUNDLE.red()), false));
        index(new TransmuteRecipe(info, category, Ingredient.of(FILLED_MAP), Ingredient.of(MAP),
                TransmuteRecipe.FULL_RANGE_MATERIAL_COUNT, TransmuteResult.KEEP_INPUT_ITEM, true));
        assertEquals(1, book.size());
        var base = book.forItem("red_bundle").getFirst().inputs().getFirst();
        assertEquals(List.of("bundle", "blue_bundle"), base.options());
        var hint = best("red_bundle", 1, Map.of("blue_bundle", 1, "red_dye", 1));
        assertEquals(CRAFT, hint.action());
        assertEquals("blue_bundle", hint.subject());
        assertTrue(hint.station().isEmpty());
    }

    @Test void fireworkRecipesRetainServerYieldAndDoNotSpendOptionalExtras() {
        index(new FireworkRocketRecipe(Ingredient.of(PAPER), Ingredient.of(GUNPOWDER),
                Ingredient.of(FIREWORK_STAR), new ItemStackTemplate(FIREWORK_ROCKET, 3)));
        book.add("firework_rocket", 3, CRAFT, "", 0, one("gunpowder"), one("paper"));
        assertEquals(1, book.size());
        assertEquals(6, best("firework_rocket", 5, Map.of("paper", 2, "gunpowder", 2)).count());
        index(new FireworkStarRecipe(Map.of(FireworkExplosion.Shape.BURST, Ingredient.of(FEATHER)),
                Ingredient.of(DIAMOND), Ingredient.of(GLOWSTONE_DUST), Ingredient.of(GUNPOWDER),
                Ingredient.of(DYE.red(), DYE.blue()), new ItemStackTemplate(FIREWORK_STAR, 2)));
        index(new FireworkStarFadeRecipe(Ingredient.of(FIREWORK_STAR), Ingredient.of(DYE.red()),
                new ItemStackTemplate(FIREWORK_STAR)));
        assertEquals(1, book.forItem("firework_star").size());
        assertEquals(2, best("firework_star", 2, Map.of("blue_dye", 1, "gunpowder", 1)).count());
    }

    @Test void potUsesFourMixedPiecesAndRequiresTheTable() {
        index(new DecoratedPotRecipe(Ingredient.of(BRICK, ANGLER_POTTERY_SHERD, BLADE_POTTERY_SHERD),
                new ItemStackTemplate(DECORATED_POT)));
        var rule = book.forItem("decorated_pot").getFirst();
        assertEquals(4, rule.inputs().getFirst().count());
        var hint = best("decorated_pot", 1, Map.of("brick", 2, "angler_pottery_sherd", 1,
                "blade_pottery_sherd", 1, "crafting_table", 1));
        assertEquals(CRAFT, hint.action());
        assertEquals("crafting_table", hint.station());
    }

    @Test void aHealingPotionCanMakeGenericArrowsButCannotMakePoisonArrows() {
        index(new ImbueRecipe(info, category, Ingredient.of(LINGERING_POTION), Ingredient.of(ARROW),
                new ItemStackTemplate(TIPPED_ARROW, 8)));
        assertEquals(1, book.size());
        var rule = book.forItem("tipped_arrow").getFirst();
        assertEquals(of("arrow", 8), rule.inputs().getFirst());
        assertTrue(rule.inputs().getLast().options().contains("lingering_potion#healing"));
        assertFalse(rule.inputs().getLast().options().contains("lingering_potion"));
        ProgressRoutes.poisonDart(book);
        var stock = Map.of("arrow", 8, "lingering_potion#healing", 1, "lingering_potion", 1, "crafting_table", 1);
        var hint = best("tipped_arrow", 8, stock);
        assertEquals(CRAFT, hint.action());
        assertEquals(8, hint.count());
        assertEquals("crafting_table", hint.station());
        assertNotEquals(CRAFT, best(ProgressRoutes.POISON_ARROW, 8, stock).action());
    }
}
