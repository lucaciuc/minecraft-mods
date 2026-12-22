package com.tradepredictor.client.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.tradepredictor.client.gui.TradePredictorScreen;

/**
 * Optional Mod Menu integration. Fabric Loader only classloads this entrypoint if Mod Menu is installed.
 */
public final class TradePredictorModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return TradePredictorScreen::new;
    }
}
