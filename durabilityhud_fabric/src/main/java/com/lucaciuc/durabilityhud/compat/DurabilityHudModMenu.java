package com.lucaciuc.durabilityhud.compat;

import com.lucaciuc.durabilityhud.gui.DurabilityHudEditorScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class DurabilityHudModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return DurabilityHudEditorScreen::new;
    }
}
