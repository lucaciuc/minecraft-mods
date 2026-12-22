package com.oresglow.client.gui;

import com.oresglow.OresglowClient;
import com.oresglow.OresglowState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class OresglowConfigScreen extends Screen {
    private final Screen parent;
    private Button levelLabelBtn;

    public OresglowConfigScreen(Screen parent) {
        super(Component.literal("Oresglow RTX Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        int cx = this.width / 2;
        int top = Math.max(16, (this.height - 252) / 2);

        // Row 1: Master | Style (RTX Pixel vs Full Cube) | Light (Radiant vs Self-Lit)
        this.addRenderableWidget(Button.builder(masterLabel(), btn -> {
            OresglowState.enabled = !OresglowState.enabled;
            btn.setMessage(masterLabel());
            saveAndApply();
        }).bounds(cx - 154, top + 16, 98, 19).build());

        this.addRenderableWidget(Button.builder(styleLabel(), btn -> {
            OresglowState.rtxPixelMode = !OresglowState.rtxPixelMode;
            btn.setMessage(styleLabel());
            saveAndApply();
        }).bounds(cx - 52, top + 16, 104, 19).build());

        this.addRenderableWidget(Button.builder(modeLabel(), btn -> {
            OresglowState.radiantMode = !OresglowState.radiantMode;
            btn.setMessage(modeLabel());
            saveAndApply();
        }).bounds(cx + 56, top + 16, 98, 19).build());

        // Row 2: Light Profile (RTX Mood vs Uniform) | Sparkles | Ambient Shimmer
        this.addRenderableWidget(Button.builder(profileLabel(), btn -> {
            OresglowState.realisticProfile = !OresglowState.realisticProfile;
            btn.setMessage(profileLabel());
            saveAndApply();
        }).bounds(cx - 154, top + 38, 104, 19).build());

        this.addRenderableWidget(Button.builder(sparkleLabel(), btn -> {
            OresglowState.sparkles = !OresglowState.sparkles;
            btn.setMessage(sparkleLabel());
            OresglowState.save();
        }).bounds(cx - 46, top + 38, 98, 19).build());

        this.addRenderableWidget(Button.builder(ambientLabel(), btn -> {
            OresglowState.ambientPulse = !OresglowState.ambientPulse;
            btn.setMessage(ambientLabel());
            OresglowState.save();
        }).bounds(cx + 56, top + 38, 98, 19).build());

        // Row 3: Glow Intensity stepper (4..15)
        this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
            OresglowState.setGlowLevel(OresglowState.glowLevel - 1);
            this.levelLabelBtn.setMessage(levelLabel());
            saveAndApply();
        }).bounds(cx - 154, top + 61, 24, 19).build());

        this.levelLabelBtn = Button.builder(levelLabel(), btn -> {
            OresglowState.setGlowLevel(OresglowState.glowLevel == 15 ? 11 : 15);
            btn.setMessage(levelLabel());
            saveAndApply();
        }).bounds(cx - 126, top + 61, 252, 19).build();
        this.addRenderableWidget(this.levelLabelBtn);

        this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
            OresglowState.setGlowLevel(OresglowState.glowLevel + 1);
            this.levelLabelBtn.setMessage(levelLabel());
            saveAndApply();
        }).bounds(cx + 130, top + 61, 24, 19).build());

        // 12 Ore category toggles (2 columns x 6 rows)
        OresglowState.OreCategory[] cats = OresglowState.OreCategory.values();
        int gridTop = top + 88;
        for (int i = 0; i < cats.length; i++) {
            OresglowState.OreCategory cat = cats[i];
            int col = i % 2;
            int row = i / 2;
            int bx = col == 0 ? (cx - 154) : (cx + 4);
            int by = gridTop + row * 21;

            this.addRenderableWidget(Button.builder(categoryLabel(cat), btn -> {
                OresglowState.setCategoryEnabled(cat, !OresglowState.isCategoryEnabled(cat));
                btn.setMessage(categoryLabel(cat));
                saveAndApply();
            }).bounds(bx, by, 150, 18).build());
        }

        this.addRenderableWidget(Button.builder(Component.literal("Done"), btn -> this.onClose())
                .bounds(cx - 75, gridTop + 6 * 21 + 6, 150, 20).build());
    }

    private static Component masterLabel() {
        return Component.literal("Glow: ")
                .append(Component.literal(OresglowState.enabled ? "ON" : "OFF")
                        .withStyle(OresglowState.enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    private static Component styleLabel() {
        return Component.literal("Style: ")
                .append(Component.literal(OresglowState.rtxPixelMode ? "RTX" : "Cube")
                        .withStyle(OresglowState.rtxPixelMode ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.YELLOW));
    }

    private static Component modeLabel() {
        return Component.literal("Light: ")
                .append(Component.literal(OresglowState.radiantMode ? "Radiant" : "Self")
                        .withStyle(OresglowState.radiantMode ? ChatFormatting.GOLD : ChatFormatting.AQUA));
    }

    private static Component profileLabel() {
        return Component.literal("Mood: ")
                .append(Component.literal(OresglowState.realisticProfile ? "RTX" : "Max")
                        .withStyle(OresglowState.realisticProfile ? ChatFormatting.AQUA : ChatFormatting.YELLOW));
    }

    private static Component sparkleLabel() {
        return Component.literal("Sparkles: ")
                .append(Component.literal(OresglowState.sparkles ? "ON" : "OFF")
                        .withStyle(OresglowState.sparkles ? ChatFormatting.GREEN : ChatFormatting.GRAY));
    }

    private static Component ambientLabel() {
        return Component.literal("Pulse: ")
                .append(Component.literal(OresglowState.ambientPulse ? "ON" : "OFF")
                        .withStyle(OresglowState.ambientPulse ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY));
    }

    private static Component levelLabel() {
        return Component.literal("Max Glow Level: " + OresglowState.glowLevel + " / 15")
                .withStyle(ChatFormatting.YELLOW);
    }

    private static Component categoryLabel(OresglowState.OreCategory cat) {
        boolean on = OresglowState.isCategoryEnabled(cat);
        return Component.literal(cat.displayName + ": ")
                .append(Component.literal(on ? "ON" : "OFF")
                        .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
    }

    private static void saveAndApply() {
        OresglowState.save();
        OresglowClient.applyAndRebuildChunks();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        int cx = this.width / 2;
        int top = Math.max(16, (this.height - 252) / 2);
        extractor.fill(cx - 164, top - 4, cx + 164, top + 248, 0xCC12141B);
        extractor.outline(cx - 164, top - 4, 328, 252, 0xFF4C5775);
        extractor.centeredText(this.font, this.title, cx, top + 3, 0xFF88E8FF);
        super.extractRenderState(extractor);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }
}
