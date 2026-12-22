package com.fullbright.client.compat;

import com.fullbright.client.gui.FullbrightConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration. Fabric Loader only classloads this entrypoint if Mod Menu is installed.
 */
public final class FullbrightModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return FullbrightConfigScreen::new;
    }
}
