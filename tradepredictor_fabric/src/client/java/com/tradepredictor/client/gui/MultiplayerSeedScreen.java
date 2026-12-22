package com.tradepredictor.client.gui;

import com.tradepredictor.client.TradePredictorClientState;
import com.tradepredictor.client.VanillaClientPredictor;
import com.tradepredictor.config.TradePredictorConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Configures an optional world seed and views calibration status when playing on an unmodded remote server.
 */
public class MultiplayerSeedScreen extends Screen {

    private final Screen parent;
    private EditBox seedBox;

    public MultiplayerSeedScreen(Screen parent) {
        super(Component.literal("Multiplayer Seed & Calibration"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        int cx = this.width / 2;
        int w = Math.min(300, this.width - 24);
        int left = cx - w / 2;

        this.seedBox = new EditBox(this.font, left, 72, w, 20, Component.literal("World Seed"));
        this.seedBox.setMaxLength(64);
        this.seedBox.setHint(Component.literal("Numeric seed or text seed (optional on SP)..."));
        this.seedBox.setValue(TradePredictorConfig.get().multiplayerSeed);
        this.addRenderableWidget(this.seedBox);

        this.addRenderableWidget(Button.builder(Component.literal("Save Seed"), b -> {
            TradePredictorConfig.get().multiplayerSeed = this.seedBox.getValue().trim();
            TradePredictorConfig.get().save();
            TradePredictorClientState.getFallback().clearObservationsKeepSeed();
            TradePredictorClientState.setFallbackPrediction(null);
        }).bounds(left, 100, (w - 6) / 2, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Reset Calibration"), b -> {
            TradePredictorClientState.getFallback().clearObservationsKeepSeed();
            TradePredictorClientState.setFallbackPrediction(null);
        }).bounds(left + (w - 6) / 2 + 6, 100, w - (w - 6) / 2 - 6, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(cx - 80, this.height - 28, 160, 20).build());
    }

    @Override
    public void onClose() {
        TradePredictorConfig.get().multiplayerSeed = this.seedBox != null ? this.seedBox.getValue().trim() : "";
        TradePredictorConfig.get().save();
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        int cx = this.width / 2;
        g.centeredText(this.font, this.title, cx, 14, 0xFFFFD166);

        if (TradePredictorClientState.isServerSynced()) {
            g.centeredText(this.font, "Live Server Sync is ACTIVE (Singleplayer / Server has Trade Predictor).", cx, 34, 0xFF55FF88);
            g.centeredText(this.font, "No manual seed or calibration is needed here!", cx, 46, 0xFFAAAAAA);
        } else {
            g.centeredText(this.font, "On unmodded servers, enter the world seed below,", cx, 34, 0xFFE6ECF5);
            g.centeredText(this.font, "then break & open a Novice Librarian 2-3 times to sync.", cx, 46, 0xFFAAAAAA);
        }

        VanillaClientPredictor fb = TradePredictorClientState.getFallback();
        String calText;
        int calColor;
        if (fb.isCalibrated()) {
            calText = "Calibrated! Next lectern roll index: #" + fb.getNextRollOffset();
            calColor = 0xFF55FF88;
        } else {
            calText = "Recorded novice rolls: " + fb.getObservations().size() + " (matches: " + fb.getLastMatchedCount() + ")";
            calColor = 0xFFFFCC55;
        }
        g.centeredText(this.font, calText, cx, 134, calColor);

        List<VanillaClientPredictor.ObservedRoll> obs = fb.getObservations();
        int y = 152;
        for (int i = 0; i < obs.size(); i++) {
            g.centeredText(this.font, "Obs " + (i + 1) + ": " + obs.get(i).shortDisplay(this.minecraft), cx, y, 0xFFB8C0CC);
            y += 12;
        }
    }
}
