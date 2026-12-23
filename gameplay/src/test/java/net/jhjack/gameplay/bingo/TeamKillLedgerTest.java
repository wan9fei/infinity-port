package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TeamKillLedgerTest {
    private static final String ZOMBIE = "minecraft:zombie";

    @Test void handoffKeepsPartialKillsAndCreditsTheActualRunnerForEachThreshold() {
        var ledger = new TeamKillLedger();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        ledger.record("red", ZOMBIE, 1, first, "first");
        assertEquals(1, ledger.count("red", ZOMBIE));
        assertNull(ledger.earner("red", ZOMBIE, 2));
        // First leaves the team. The replacement earns the second kill before a score check.
        ledger.record("red", ZOMBIE, 1, second, "second");
        ledger.record("red", ZOMBIE, 1, second, "second");
        assertEquals(3, ledger.count("red", ZOMBIE));
        assertEquals(new TeamKillLedger.Earner(first, "first"), ledger.earner("red", ZOMBIE, 1));
        assertEquals(new TeamKillLedger.Earner(second, "second"), ledger.earner("red", ZOMBIE, 2));
        assertEquals(new TeamKillLedger.Earner(second, "second"), ledger.earner("red", ZOMBIE, 3));
        assertEquals(0, ledger.count("blue", ZOMBIE));
        ledger.record("blue", ZOMBIE, 1, first, "first");
        assertEquals(1, ledger.count("blue", ZOMBIE));
        assertEquals(0, ledger.count("red", "minecraft:husk"));
        ledger.clear();
        assertEquals(0, ledger.count("red", ZOMBIE));
        assertEquals(0, ledger.count("blue", ZOMBIE));
        assertNull(ledger.earner("red", ZOMBIE, 1));
    }

    @Test void handlesBulkAwardsAndNeverRewritesPreviousCredits() {
        var ledger = new TeamKillLedger();
        var runner = UUID.randomUUID();
        ledger.record("red", ZOMBIE, -1, runner, "runner");
        ledger.record("red", ZOMBIE, 0, runner, "runner");
        assertEquals(0, ledger.count("red", ZOMBIE));
        ledger.record("red", ZOMBIE, Integer.MAX_VALUE, runner, "runner");
        ledger.record("red", ZOMBIE, 1, UUID.randomUUID(), "later");
        assertEquals(3, ledger.count("red", ZOMBIE));
        for (int i = 1; i <= 3; i++) {
            assertEquals(runner, ledger.earner("red", ZOMBIE, i).player());
        }
        assertNull(ledger.earner("red", ZOMBIE, 0));
        assertNull(ledger.earner("red", ZOMBIE, 4));
    }

    @Test void everyLegacyEntryIsRelativeAndWithinTheSupportedThresholds() throws IOException {
        var ids = new HashSet<String>();
        int random = 0;
        var table = data("tierlists/infinity_extra_goals.tierlist.json");
        for (var raw : table.getAsJsonArray("C")) {
            String id = raw.getAsString();
            assertTrue(ids.add(id), id);
            var entry = data("objectives/" + id.substring(id.indexOf(':') + 1) + ".json");
            assertEquals("stats", entry.get("type").getAsString());
            int min = 1, max = 1;
            if (entry.get("min").isJsonObject()) {
                var range = entry.getAsJsonObject("min");
                assertEquals("random", range.get("type").getAsString());
                min = range.get("min").getAsInt();
                max = range.get("max").getAsInt();
                assertEquals(1, min);
                assertEquals(3, max);
                random++;
            } else {
                assertEquals(1, entry.get("min").getAsInt());
            }
            for (int target = min; target <= max; target++) {
                assertTrue(TeamKillProgress.matches(id, entry.get("statType").getAsString(),
                        entry.get("statName").getAsString(), entry.get("relative").getAsBoolean(), target), id);
            }
        }
        assertEquals(84, ids.size());
        assertEquals(44, random);
    }

    @Test void otherStatsAndCustomCountersKeepTheirOriginalManager() {
        String id = "infinity_bingo:kill_zombie";
        String stat = "minecraft:killed";
        assertFalse(TeamKillProgress.matches("infinity_bingo:kill_any_10", stat, null, false, 10));
        assertFalse(TeamKillProgress.matches("infinity_bingo:kill_warden", stat, "minecraft:warden", true, 1));
        assertFalse(TeamKillProgress.matches("custom:kill_zombie", stat, ZOMBIE, true, 1));
        assertFalse(TeamKillProgress.matches(id, "minecraft:killed_by", ZOMBIE, true, 1));
        assertFalse(TeamKillProgress.matches(id, stat, "minecraft:husk", true, 1));
        assertFalse(TeamKillProgress.matches(id, stat, ZOMBIE, false, 1));
        assertFalse(TeamKillProgress.matches(id, stat, ZOMBIE, true, 4));
    }

    private static JsonObject data(String file) throws IOException {
        String path = "/data/infinity_bingo/yet-another-minecraft-bingo/" + file;
        try (var in = TeamKillLedgerTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
