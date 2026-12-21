package net.jhjack.gameplay.mixin;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ReiBrewingMixinPluginTest {
    @Test
    void onlyVerifiedReleasesNeedTheServerWorkaround() {
        assertTrue(ReiBrewingMixinPlugin.affected("26.3.824"));
        assertTrue(ReiBrewingMixinPlugin.affected("26.3.825"));
        assertFalse(ReiBrewingMixinPlugin.affected("26.3.826"));
        assertFalse(ReiBrewingMixinPlugin.affected("26.3.824-patched"));
        assertFalse(ReiBrewingMixinPlugin.affected(null));
    }

    @Test
    void clientsRetainTooltipsAndCommonRecipeHooksDoNotRequireRei() throws Exception {
        try (var stream = getClass().getResourceAsStream("/infinity-gameplay.recipe.mixins.json")) {
            assertNotNull(stream);
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var plugin = new ReiBrewingMixinPlugin();
            assertEquals(plugin.getClass().getName(), json.get("plugin").getAsString());
            String adapter = "ReiBrewingDisplayMixin";
            assertTrue(json.getAsJsonArray("server").asList().stream().anyMatch(m -> adapter.equals(m.getAsString())));
            for (var common : json.getAsJsonArray("mixins")) {
                assertNotEquals(adapter, common.getAsString());
                String name = json.get("package").getAsString() + "." + common.getAsString();
                assertTrue(plugin.shouldApplyMixin("net.minecraft.world.item.crafting.RecipeManager", name));
            }
            if (json.has("client")) {
                for (var client : json.getAsJsonArray("client")) assertNotEquals(adapter, client.getAsString());
            }
        }
    }
}
