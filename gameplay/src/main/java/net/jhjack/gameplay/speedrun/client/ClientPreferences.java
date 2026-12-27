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

    record Values(boolean sounds, boolean upgrades, boolean collectFirst, boolean fullCraft) {
        Values(boolean sounds, boolean upgrades) { this(sounds, upgrades, true); }
        Values(boolean sounds, boolean upgrades, boolean collectFirst) { this(sounds, upgrades, collectFirst, true); }
    }
    private ClientPreferences() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("infinity-speedrun-client.json");
    }

    static Values read(Path file) throws IOException {
        if (Files.notExists(file)) return DEFAULTS;
        var json = JSON.fromJson(Files.readString(file), JsonObject.class);
        if (json == null) return DEFAULTS;
        // Missing booleans normally deserialize to false, but both route controls default to on.
        if (!json.has("collectFirst") || json.get("collectFirst").isJsonNull())
            json.addProperty("collectFirst", true);
        if (!json.has("fullCraft") || json.get("fullCraft").isJsonNull())
            json.addProperty("fullCraft", true);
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
    static boolean setSounds(boolean on) { return save(new Values(on, upgrades(), collectFirst(), fullCraft())); }
    static boolean setUpgrades(boolean on) { return save(new Values(sounds(), on, collectFirst(), fullCraft())); }
    static boolean setCollectFirst(boolean on) { return save(new Values(sounds(), upgrades(), on, fullCraft())); }
    static boolean setFullCraft(boolean on) { return save(new Values(sounds(), upgrades(), collectFirst(), on)); }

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
