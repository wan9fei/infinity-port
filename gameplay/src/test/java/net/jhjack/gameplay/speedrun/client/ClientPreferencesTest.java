package net.jhjack.gameplay.speedrun.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import net.jhjack.gameplay.speedrun.client.ClientPreferences.Values;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientPreferencesTest {
    @Test void persistIndependentlyForEachClient(@TempDir Path dir) throws Exception {
        Path a = dir.resolve("a/config/infinity-speedrun-client.json");
        Path b = dir.resolve("b/config/infinity-speedrun-client.json");
        assertEquals(new Values(false, false), ClientPreferences.read(a));
        ClientPreferences.write(a, new Values(true, false));
        ClientPreferences.write(b, new Values(false, true));
        assertEquals(new Values(true, false), ClientPreferences.read(a));
        assertEquals(new Values(false, true), ClientPreferences.read(b));
        ClientPreferences.write(a, new Values(true, true));
        assertEquals(new Values(true, true), ClientPreferences.read(a));
        assertEquals(new Values(false, true), ClientPreferences.read(b));
    }

    @Test void oldClientsCollectFirstAndCanOptOut(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("client.json");
        Files.writeString(file, "{\"sounds\":true,\"upgrades\":false}");
        assertEquals(new Values(true, false, true), ClientPreferences.read(file));
        ClientPreferences.write(file, new Values(true, false, false));
        assertEquals(new Values(true, false, false), ClientPreferences.read(file));
    }

    @Test void missingAudioAndUpgradeSettingsDefaultToOff(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("client.json");
        Files.writeString(file, "{\"sounds\":true}");
        assertEquals(new Values(true, false), ClientPreferences.read(file));
        Files.writeString(file, "{\"upgrades\":true}");
        assertEquals(new Values(false, true), ClientPreferences.read(file));
    }
}
