package com.fullbright;

import com.fullbright.client.compat.DynamicLightsCompat;
import com.fullbright.client.compat.IrisCompat;
import com.fullbright.client.gui.FullbrightConfigScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Locale;

public class FullbrightClient implements ClientModInitializer {
    /** Tracks what LambDynamicLights was last told so we only invoke it on transitions. */
    private static boolean appliedPaused = false;

    /**
     * Only unpause LambDynamicLights for actual Options/Video/Mod settings screens (never Inventory,
     * Chests, Chat, or Pause) so normal gameplay menus don't trigger chunk-mesh rebuild stutters,
     * while Video/LDL Settings always show the user's real mode and never save OFF to lambdynlights.toml.
     */
    private static boolean isSettingsOrModMenuScreen(Screen screen) {
        if (screen == null || screen instanceof FullbrightConfigScreen) {
            return false;
        }
        if (screen instanceof OptionsScreen || screen instanceof OptionsSubScreen) {
            return true;
        }
        String name = screen.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains("lambdynlights")
                || name.contains("sodium")
                || name.contains("modmenu")
                || name.contains("options")
                || name.contains("settings")
                || name.contains("config");
    }

    @Override
    public void onInitializeClient() {
        FullbrightState.load();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("fullbright", "general")
        );

        KeyMapping toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fullbright.toggle",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                category
        ));

        KeyMapping settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fullbright.settings",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                category
        ));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> FullbrightState.markDirty());

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            FullbrightState.markDirty();
            if (appliedPaused) {
                appliedPaused = false;
                DynamicLightsCompat.setPaused(false);
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (appliedPaused) {
                appliedPaused = false;
                DynamicLightsCompat.setPaused(false);
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (settingsKey.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.setScreenAndShow(new FullbrightConfigScreen());
                }
            }

            while (toggleKey.consumeClick()) {
                if (client.gui.screen() != null) continue;

                boolean altDown = InputConstants.isKeyDown(InputConstants.KEY_LALT)
                        || InputConstants.isKeyDown(InputConstants.KEY_RALT);
                if (altDown) {
                    client.setScreenAndShow(new FullbrightConfigScreen());
                } else {
                    FullbrightState.toggle();
                    if (FullbrightState.showToggleMessage && client.player != null) {
                        String msg = FullbrightState.enabled ? "§eFullbright: §aON" : "§eFullbright: §cOFF";
                        client.player.sendOverlayMessage(Component.literal(msg));
                    }
                }
            }

            boolean shouldPauseLdl = FullbrightState.enabled
                    && FullbrightState.pauseDynamicLights
                    && client.level != null
                    && !IrisCompat.isShaderPackInUse()
                    && !isSettingsOrModMenuScreen(client.gui.screen());

            if (appliedPaused != shouldPauseLdl) {
                appliedPaused = shouldPauseLdl;
                DynamicLightsCompat.setPaused(appliedPaused);
            }
        });
    }
}
