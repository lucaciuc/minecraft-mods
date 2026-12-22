package com.lucaciuc.itemfinder.client.compat;

import com.lucaciuc.itemfinder.client.gui.ItemFinderConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration. Fabric Loader only classloads this entrypoint when Mod Menu is installed.
 */
public final class ItemFinderModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ItemFinderConfigScreen::new;
    }
}
