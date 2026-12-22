package com.lucaciuc.hudinfo.compat;

import com.lucaciuc.hudinfo.gui.HudInfoEditorScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class HudInfoModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return HudInfoEditorScreen::new;
    }
}
