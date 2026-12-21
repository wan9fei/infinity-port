package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.impl.recipe.sync.ClientboundRecipeSyncPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.recipe.mixin.RecipeSyncInvoker;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JEI on Fabric consumes vanilla crafting holders from Fabric's negotiated recipe snapshot.
 * Login and datapack reload already send the 19 static recipes and both datapack recipes.
 * An in-place change only updates the vanilla book, so publish the same ordered pair of
 * packets to JEI users. A two-recipe Fabric packet would erase all other recipes on the client.
 */
public final class JeiRecipeSync {
    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static final String JEI = "jei";

    private JeiRecipeSync() {}

    public static void changed(MinecraftServer server) {
        if (!FabricLoader.getInstance().isModLoaded(JEI) || server.getPlayerList().getPlayers().isEmpty()) return;
        int sent = 0;
        var recipes = server.getRecipeManager();
        for (var player : server.getPlayerList().getPlayers()) {
            try {
                if (!ServerPlayNetworking.getSendable(player).stream().anyMatch(id -> JEI.equals(id.getNamespace()))
                        || !ServerPlayNetworking.canSend(player, ClientboundRecipeSyncPayload.TYPE)) continue;
                RecipeSyncInvoker.infinityGameplay$sendRecipes(player, false);
                player.connection.send(new ClientboundUpdateRecipesPacket(
                        recipes.getSynchronizedItemProperties(), recipes.getSynchronizedStonecutterRecipes()));
                sent++;
            } catch (RuntimeException | LinkageError failure) {
                // A viewer failure must never turn a successful recipe patch into another reload.
                LOG.warn("[gameplay] JEI 配方同步失败，玩家 {}", player.getGameProfile().name(), failure);
            }
        }
        if (sent != 0) LOG.info("[gameplay] 已为 {} 名 JEI 玩家刷新配方", sent);
    }

    /**
     * Fabric indexes RecipeMap by serializer, bypassing RecipeManager.getRecipes(). In
     * runtime-only mode send ordinary shapeless displays with stable keys. Never expose
     * the seed-derived special IDs or change the real crafting or unlock policy.
     */
    public static List<RecipeHolder<?>> withFallback(RecipeSerializer<?> serializer, List<RecipeHolder<?>> original) {
        if (DynamicRecipeDatapack.isActive() || !FabricLoader.getInstance().isModLoaded(JEI)) return original;
        var extra = DynamicRecipes.extraRecipes();
        if (extra.size() != 2 || extra.getFirst().value().getSerializer() != serializer) return original;
        var book = display(DynamicRecipeDatapack.BOOK_RECIPE_ID, extra.getFirst().value());
        var bottle = display(DynamicRecipeDatapack.BOTTLE_RECIPE_ID, extra.getLast().value());
        return replacePair(original, book, bottle, RecipeHolder::id);
    }

    private static RecipeHolder<?> display(String path, Recipe<?> recipe) {
        var id = Identifier.fromNamespaceAndPath(DynamicRecipeSet.RECIPE_NAMESPACE, path);
        return new RecipeHolder<>(ResourceKey.create(Registries.RECIPE, id), recipe);
    }

    static <T, K> List<T> replacePair(List<T> original, T first, T second, Function<T, K> key) {
        K a = key.apply(first), b = key.apply(second);
        List<T> result = new ArrayList<>(original.size() + 2);
        for (var entry : original) {
            K id = key.apply(entry);
            if (!a.equals(id) && !b.equals(id)) result.add(entry);
        }
        result.add(first);
        result.add(second);
        return List.copyOf(result);
    }
}
