package net.jhjack.gameplay.speedrun.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/** Offer the same screen on standalone Gameplay and the containing Infinity bundle. */
public final class SpeedModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SpeedSettingsScreen::new;
    }

    @Override public Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
        return FabricLoader.getInstance().isModLoaded("infinity-all")
                ? Map.of("infinity-all", getModConfigScreenFactory()) : Map.of();
    }
}
