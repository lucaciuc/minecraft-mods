package com.spawners.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.spawners.client.gui.SpawnersScreen;
import com.spawners.data.SpawnersManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class SpawnersClient implements ClientModInitializer {
    private static final String LEGACY_DEFAULT_KEY = "key.keyboard.h";
    private static KeyMapping openMenuKey;
    private static boolean keybindMigrationChecked = false;

    private static void migrateLegacyKeybindOnce(Minecraft client) {
        if (keybindMigrationChecked || openMenuKey == null || client == null || client.options == null) {
            return;
        }
        keybindMigrationChecked = true;
        Path marker = FabricLoader.getInstance().getConfigDir()
                .resolve("spawners")
                .resolve(".keybind_migrated_m");
        if (Files.exists(marker)) {
            return;
        }
        if (LEGACY_DEFAULT_KEY.equals(openMenuKey.saveString())) {
            openMenuKey.setKey(openMenuKey.getDefaultKey());
            KeyMapping.resetMapping();
            client.options.save();
        }
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "migrated_h_to_m\n");
        } catch (IOException ignored) {
        }
    }

    private static String stripPort(String ip) {
        if (ip == null) return "";
        String trimmed = ip.trim();
        if (trimmed.startsWith("[")) {
            int closeBracket = trimmed.indexOf(']');
            return closeBracket > 0 ? trimmed.substring(0, closeBracket + 1) : trimmed;
        }
        int lastColon = trimmed.lastIndexOf(':');
        return lastColon > 0 ? trimmed.substring(0, lastColon) : trimmed;
    }

    @Override
    public void onInitializeClient() {
        openMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.spawners.open_menu",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_M,
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("spawners", "spawners"))
        ));

        ClientLifecycleEvents.CLIENT_STARTED.register(SpawnersClient::migrateLegacyKeybindOnce);

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            // Check singleplayer FIRST so an integrated server world always uses its own save directory.
            if (client.hasSingleplayerServer() && client.getSingleplayerServer() != null) {
                Path worldRoot = client.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
                SpawnersManager.loadSingleplayerWorld(worldRoot);
            } else if (client.getCurrentServer() != null) {
                ServerData server = client.getCurrentServer();
                if (server.isRealm()) {
                    String realmName = server.name != null ? server.name.trim() : "realm";
                    String key = SpawnersManager.buildServerKey("realm", realmName.toLowerCase(Locale.ROOT));
                    SpawnersManager.loadServerWorld(key, null);
                } else if (server.isLan()) {
                    String host = stripPort(server.ip);
                    String name = server.name != null ? server.name.trim() : "";
                    String key = SpawnersManager.buildServerKey("lan", (host + "|" + name).toLowerCase(Locale.ROOT));
                    SpawnersManager.loadServerWorld(key, null);
                } else {
                    String normalizedIp = server.ip != null ? server.ip.trim().toLowerCase(Locale.ROOT) : "unknown";
                    String key = SpawnersManager.buildServerKey("server", normalizedIp);
                    String legacyBase = server.ip != null ? server.ip.replaceAll("[^a-zA-Z0-9.-]", "_") : null;
                    SpawnersManager.loadServerWorld(key, legacyBase);
                }
            } else {
                SpawnersManager.loadServerWorld("local", "local");
            }

            // Initialize trackers after this world's data is loaded.
            SafeBreadcrumbTracker.clear();
            DeathTracker.onWorldJoined();
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            SafeBreadcrumbTracker.clear();
            DeathTracker.onWorldDisconnected();
            SpawnersManager.clearSession();
        });

        DeathTracker.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            migrateLegacyKeybindOnce(client);
            SafeBreadcrumbTracker.onClientTick(client);
            while (openMenuKey.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) {
                    client.setScreenAndShow(new SpawnersScreen());
                }
            }
        });
    }
}
