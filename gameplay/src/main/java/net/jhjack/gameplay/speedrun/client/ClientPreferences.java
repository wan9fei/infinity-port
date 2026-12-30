package net.jhjack.gameplay.speedrun.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.speedrun.SpeedWire;
import net.minecraft.client.Minecraft;

/** Local to this Minecraft installation. Only route preferences cross the network. */
final class ClientPreferences {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Values DEFAULTS = new Values(false, false);
    private static Values values = DEFAULTS;
    private static boolean pendingUpgrade = true, pendingCollect = true, pendingFullCraft = true;

    record Values(boolean sounds, boolean upgrades, boolean collectFirst, boolean fullCraft,
                  int nearbyLimit, int arrowSize, int dotSize, int outlineWidth) {
        Values {
            nearbyLimit = Math.clamp(nearbyLimit, 0, 3);
            arrowSize = Math.clamp(arrowSize, 50, 200);
            dotSize = Math.clamp(dotSize, 50, 200);
            outlineWidth = Math.clamp(outlineWidth, 50, 200);
        }
        Values(boolean sounds, boolean upgrades) { this(sounds, upgrades, true); }
        Values(boolean sounds, boolean upgrades, boolean collectFirst) { this(sounds, upgrades, collectFirst, true); }
        Values(boolean sounds, boolean upgrades, boolean collectFirst, boolean fullCraft) {
            this(sounds, upgrades, collectFirst, fullCraft, 3, 100, 100, 100);
        }
        Values tasks(boolean sounds, boolean upgrades, boolean collectFirst, boolean fullCraft) {
            return new Values(sounds, upgrades, collectFirst, fullCraft, nearbyLimit, arrowSize, dotSize, outlineWidth);
        }
        Values highlights(int nearby, int arrow, int dot, int outline) {
            return new Values(sounds, upgrades, collectFirst, fullCraft, nearby, arrow, dot, outline);
        }
    }
    private ClientPreferences() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("infinity-speedrun-client.json");
    }

    static Values read(Path file) throws IOException {
        if (Files.notExists(file)) return DEFAULTS;
        var json = JSON.fromJson(Files.readString(file), JsonObject.class);
        if (json == null) return DEFAULTS;
        // Gson supplies zero/false for missing fields. An explicit zero disables
        // nearby highlights, but older clients have no such setting at all.
        JSON.toJsonTree(DEFAULTS).getAsJsonObject().entrySet().forEach(entry -> {
            var old = json.get(entry.getKey());
            if (old == null || old.isJsonNull()) json.add(entry.getKey(), entry.getValue());
        });
        return JSON.fromJson(json, Values.class);
    }

    static void write(Path file, Values values) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "infinity-speedrun-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(values) + "\n");
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void load() {
        try {
            values = read(file());
            if (Files.notExists(file())) write(file(), values);
        } catch (IOException | JsonParseException ex) {
            GameplayMod.LOGGER.warn("[speedrun] 读取客户端偏好失败，使用默认值", ex);
            values = DEFAULTS;
        }
        resetConnection();
    }

    private static boolean save(Values next) {
        if (next.equals(values)) return true;
        try {
            write(file(), next);
        } catch (IOException ex) {
            GameplayMod.LOGGER.warn("[speedrun] 保存客户端偏好失败", ex);
            return false;
        }
        if (next.upgrades() != values.upgrades()) pendingUpgrade = true;
        if (next.collectFirst() != values.collectFirst()) pendingCollect = true;
        if (next.fullCraft() != values.fullCraft()) pendingFullCraft = true;
        values = next;
        return true;
    }

    static boolean sounds() { return values.sounds(); }
    static boolean upgrades() { return values.upgrades(); }
    static boolean collectFirst() { return values.collectFirst(); }
    static boolean fullCraft() { return values.fullCraft(); }
    static int nearbyLimit() { return values.nearbyLimit(); }
    static int arrowSize() { return values.arrowSize(); }
    static int dotSize() { return values.dotSize(); }
    static int outlineWidth() { return values.outlineWidth(); }
    static boolean setSounds(boolean on) { return save(values.tasks(on, upgrades(), collectFirst(), fullCraft())); }
    static boolean setUpgrades(boolean on) { return save(values.tasks(sounds(), on, collectFirst(), fullCraft())); }
    static boolean setCollectFirst(boolean on) { return save(values.tasks(sounds(), upgrades(), on, fullCraft())); }
    static boolean setFullCraft(boolean on) { return save(values.tasks(sounds(), upgrades(), collectFirst(), on)); }
    static boolean setNearbyLimit(int n) { return save(values.highlights(n, arrowSize(), dotSize(), outlineWidth())); }
    static boolean setArrowSize(int n) { return save(values.highlights(nearbyLimit(), n, dotSize(), outlineWidth())); }
    static boolean setDotSize(int n) { return save(values.highlights(nearbyLimit(), arrowSize(), n, outlineWidth())); }
    static boolean setOutlineWidth(int n) { return save(values.highlights(nearbyLimit(), arrowSize(), dotSize(), n)); }
    static boolean resetHighlights() { return save(DEFAULTS.tasks(sounds(), upgrades(), collectFirst(), fullCraft())); }

    static boolean connected() {
        var mc = Minecraft.getInstance();
        return mc.getConnection() != null && mc.player != null;
    }

    static boolean serverSupportsUpgrades() {
        return connected() && ClientPlayNetworking.canSend(SpeedWire.UpgradePreference.TYPE);
    }

    static boolean serverSupportsCollectFirst() {
        return connected() && ClientPlayNetworking.canSend(SpeedWire.CollectPreference.TYPE);
    }

    static boolean serverSupportsFullCraft() {
        return connected() && ClientPlayNetworking.canSend(SpeedWire.FullCraftPreference.TYPE);
    }

    static void resetConnection() { pendingUpgrade = pendingCollect = pendingFullCraft = true; }

    static void sync() {
        // Wait for Fabric's channel advertisement. Old servers never receive unknown packets.
        if (pendingUpgrade && serverSupportsUpgrades()) {
            ClientPlayNetworking.send(new SpeedWire.UpgradePreference(upgrades()));
            pendingUpgrade = false;
        }
        if (pendingCollect && serverSupportsCollectFirst()) {
            ClientPlayNetworking.send(new SpeedWire.CollectPreference(collectFirst()));
            pendingCollect = false;
        }
        if (pendingFullCraft && serverSupportsFullCraft()) {
            ClientPlayNetworking.send(new SpeedWire.FullCraftPreference(fullCraft()));
            pendingFullCraft = false;
        }
    }
}
