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

    @Test void fullCraftDefaultsOnAndPersistsIndependentlyOfCollectionPriority(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("client.json");
        assertTrue(ClientPreferences.read(file).fullCraft());
        Files.writeString(file, "{\"sounds\":true,\"upgrades\":true,\"collectFirst\":false}");
        assertEquals(new Values(true, true, false, true), ClientPreferences.read(file));
        Files.writeString(file, "{\"fullCraft\":null}");
        assertTrue(ClientPreferences.read(file).fullCraft());
        for (boolean first : new boolean[]{true, false}) {
            for (boolean full : new boolean[]{true, false}) {
                var expected = new Values(true, false, first, full);
                ClientPreferences.write(file, expected);
                assertEquals(expected, ClientPreferences.read(file));
            }
        }
    }

    @Test void highlightsMigrateWithoutLosingTaskPreferences(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("client.json");
        Files.writeString(file, "{\"sounds\":true,\"upgrades\":true,\"collectFirst\":false,\"fullCraft\":false,\"nearbyLimit\":null}");
        var previous = ClientPreferences.read(file);
        assertEquals(new Values(true, true, false, false, 3, 100, 100, 100), previous);
        var edited = previous.highlights(0, 200, 75, 150);
        ClientPreferences.write(file, edited);
        assertEquals(edited, ClientPreferences.read(file));
        var withTasks = edited.tasks(false, true, true, true);
        ClientPreferences.write(file, withTasks);
        assertEquals(new Values(false, true, true, true, 0, 200, 75, 150), ClientPreferences.read(file));
    }

    @Test void clampEditedHighlightSettingsAndKeepExplicitZero(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("client.json");
        Files.writeString(file, "{\"nearbyLimit\":99,\"arrowSize\":0,\"dotSize\":900,\"outlineWidth\":-5}");
        assertEquals(new Values(false, false, true, true, 3, 50, 200, 50), ClientPreferences.read(file));
        Files.writeString(file, "{\"nearbyLimit\":0,\"arrowSize\":125}");
        assertEquals(new Values(false, false, true, true, 0, 125, 100, 100), ClientPreferences.read(file));
    }

    @Test void fourSettingRowsFitAboveTheFooterAtSmallGuiSizes() {
        for (int height : new int[]{180, 200, 240, 241, 270, 360, 1080}) {
            var layout = SpeedSettingsScreen.Layout.fit(height, 4);
            assertTrue(layout.top() >= 5);
            assertTrue(layout.bottom() + 4 <= height);
            int edge = layout.top() + 20;
            for (int i = 0; i < 4; ++i) {
                assertTrue(layout.rowY(i) >= edge + 4);
                edge = layout.rowY(i) + layout.rowHeight();
                assertTrue(layout.switchY(i) >= layout.rowY(i));
                assertTrue(layout.switchY(i) + 20 <= edge);
            }
            assertTrue(edge < layout.bottom() - 40);
        }
    }
}
