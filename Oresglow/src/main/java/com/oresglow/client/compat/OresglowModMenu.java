package com.oresglow.client.compat;

import com.oresglow.client.gui.OresglowConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class OresglowModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return OresglowConfigScreen::new;
    }
}
