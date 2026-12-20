package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.jhjack.gameplay.recipe.mixin.PlacementCacheAccess;
import net.jhjack.gameplay.recipe.mixin.RecipeDisplayAccess;
import net.jhjack.gameplay.recipe.mixin.ShapelessIngredientsAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeManager.ServerDisplayInfo;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;

/**
 * The two pack recipes keep their keys, outputs, groups, holder identities and display IDs.
 * Only their shapeless ingredients change. Keep the registered instances so the recipe registry,
 * RecipeMap, learnable recipes and cached references all see the same update.
 */
final class DynamicRecipePatch {
    private DynamicRecipePatch() {}

    /** Stage replacements in a private copy. Both lookup directions must agree by identity. */
    record Index<K, V>(List<V> all, Map<K, List<V>> byKey) {
        Index<K, V> copy() {
            return new Index<>(new ArrayList<>(all), new HashMap<>(byKey));
        }

        void replace(K key, int slot, V original, V replacement) {
            List<V> entries = byKey.get(key);
            require(entries != null && entries.size() == 1 && entries.getFirst() == original
                    && slot >= 0 && slot < all.size() && all.get(slot) == original, "配方显示索引不一致");
            all.set(slot, replacement);
            byKey.put(key, List.of(replacement));
        }
    }

    private record Change(RecipeHolder<?> holder, ShapelessRecipe recipe, List<Ingredient> previous,
                          PlacementInfo previousPlacement, DynamicCraftingRecipe expected, CraftingInput input) {
        void install(List<Ingredient> ingredients, PlacementInfo placement) {
            ((ShapelessIngredientsAccess) recipe).gameplay$setIngredients(ingredients);
            ((PlacementCacheAccess) recipe).gameplay$setPlacement(placement);
        }

        void restore() {
            install(previous, previousPlacement);
        }

        void stage(MinecraftServer server, Index<ResourceKey<Recipe<?>>, ServerDisplayInfo> index) {
            PlacementInfo placement = expected.placementInfo();
            install(placement.ingredients(), placement);
            var displays = recipe.display();
            require(displays.size() == 1 && displays.getFirst().isEnabled(server.getWorldData().enabledFeatures()),
                    "动态配方显示不可用");
            ServerDisplayInfo prior = index.byKey.get(holder.id()).getFirst();
            require(prior.parent() == holder, "配方显示指向了其它配方");
            RecipeDisplayEntry old = prior.display();
            var updated = new RecipeDisplayEntry(old.id(), displays.getFirst(), old.group(), old.category(),
                    Optional.of(placement.ingredients()));
            index.replace(holder.id(), old.id().index(), prior, new ServerDisplayInfo(updated, holder));
        }
    }

    private static Change prepare(MinecraftServer server, String path, DynamicCraftingRecipe expected,
                                  CraftingInput input) {
        var file = Identifier.fromNamespaceAndPath(DynamicRecipeSet.RECIPE_NAMESPACE, "recipe/" + path + ".json");
        var resource = server.getResourceManager().getResource(file).orElseThrow();
        require(DynamicRecipeDatapack.PACK_ID.equals(resource.sourcePackId()), "配方来源不是本模组数据包");
        var key = ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath(DynamicRecipeSet.RECIPE_NAMESPACE, path));
        var holder = server.getRecipeManager().byKey(key).orElseThrow();
        require(holder.value().getClass() == ShapelessRecipe.class, "动态配方类型改变");
        ShapelessRecipe recipe = (ShapelessRecipe) holder.value();
        require(ItemStack.matches(recipe.assemble(input), expected.assemble(input)), "动态配方产物不同");
        return new Change(holder, recipe, ((ShapelessIngredientsAccess) recipe).gameplay$ingredients(),
                recipe.placementInfo(), expected, input);
    }

    /** Called only after writing both JSON files. Throwing asks the caller for a vanilla reload. */
    static void apply(MinecraftServer server, DynamicRecipeSet set) {
        require(server.isSameThread(), "配方只能在服务器线程更新");
        var manager = server.getRecipeManager();
        var access = (RecipeDisplayAccess) manager;
        var original = new Index<>(access.gameplay$displays(), access.gameplay$byRecipe());
        var next = original.copy();
        var changes = List.of(
                prepare(server, DynamicRecipeDatapack.BOOK_RECIPE_ID, set.bookRecipe(), set.bookInput()),
                prepare(server, DynamicRecipeDatapack.BOTTLE_RECIPE_ID, set.bottleRecipe(), set.bottleInput()));
        boolean verified = false;
        try {
            for (Change change : changes) change.stage(server, next);
            access.gameplay$setDisplays(next.all);
            access.gameplay$setByRecipe(next.byKey);
            for (Change change : changes) {
                verify(server, change.holder, change.expected, change.input);
            }
            verified = true;
        } finally {
            if (!verified) {
                access.gameplay$setDisplays(original.all);
                access.gameplay$setByRecipe(original.byKey);
                for (Change change : changes) change.restore();
            }
        }

        // awardRecipesByKey skips already known keys. Refresh just those entries before
        // the normal unlock pass sends the remaining ones to players who lack them.
        for (var player : server.getPlayerList().getPlayers()) {
            var entries = new ArrayList<ClientboundRecipeBookAddPacket.Entry>(2);
            for (Change change : changes) {
                if (player.getRecipeBook().contains(change.holder.id())) {
                    manager.listDisplaysForRecipe(change.holder.id(), display ->
                            entries.add(new ClientboundRecipeBookAddPacket.Entry(display, false, false)));
                }
            }
            if (!entries.isEmpty()) player.connection.send(new ClientboundRecipeBookAddPacket(entries, false));
        }
    }

    /** Exercise the same paths as hand crafting, client display and server recipe-book placement. */
    static void verify(MinecraftServer server, RecipeHolder<?> holder, DynamicCraftingRecipe expected,
                       CraftingInput input) {
        RecipeManager manager = server.getRecipeManager();
        var hit = manager.getRecipeFor(RecipeType.CRAFTING, input, server.overworld()).orElseThrow();
        require(hit == holder && !hit.value().isSpecial(), "新材料未命中预期配方");
        require(ItemStack.matches(hit.value().assemble(input), expected.assemble(input)), "合成产物不一致");
        var ingredients = expected.placementInfo().ingredients();
        require(hit.value().placementInfo().ingredients().equals(ingredients), "配方书自动摆放材料不一致");
        var displays = new ArrayList<RecipeDisplayEntry>(1);
        manager.listDisplaysForRecipe(holder.id(), displays::add);
        require(displays.size() == 1, "配方书显示条目数量异常");
        var display = displays.getFirst();
        var info = manager.getRecipeFromDisplay(display.id());
        require(info != null && info.parent() == holder && info.display() == display
                && display.display().equals(expected.display().getFirst())
                && display.craftingRequirements().orElseThrow().equals(ingredients), "配方书材料或产物显示不一致");
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new IllegalStateException(reason);
    }
}
