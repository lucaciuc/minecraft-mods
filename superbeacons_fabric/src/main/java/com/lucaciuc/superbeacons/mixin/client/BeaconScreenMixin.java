package com.lucaciuc.superbeacons.mixin.client;

import com.lucaciuc.superbeacons.SuperBeaconLogic;
import com.lucaciuc.superbeacons.SuperBeaconsPayloads;
import com.lucaciuc.superbeacons.client.EffectToggleButton;
import com.lucaciuc.superbeacons.client.SuperBeaconsClientMod;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.BeaconScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(BeaconScreen.class)
public abstract class BeaconScreenMixin extends AbstractContainerScreen<BeaconMenu> {
    @Unique
    private int sbSelectedMask = 0;
    @Unique
    private int sbChosenLevel = 1;
    @Unique
    private long sbEffectOverrides = 0L;
    @Unique
    private long sbAppliedSyncVersion = -1L;
    @Unique
    private final List<Button> sbEffectButtons = new ArrayList<>();
    @Unique
    private Button sbLevelButton;
    @Unique
    private Button sbApplyButton;

    protected BeaconScreenMixin(BeaconMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
    }

    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private void superbeacons$initCustomPanel(CallbackInfo ci) {
        super.init();
        this.sbEffectButtons.clear();
        this.sbSelectedMask = SuperBeaconsClientMod.syncedActiveMask;
        int maxLvl = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
        this.sbChosenLevel = Math.clamp(SuperBeaconsClientMod.syncedChosenLevel, 1, maxLvl);
        this.sbEffectOverrides = SuperBeaconLogic.sanitizeOverrides(SuperBeaconsClientMod.syncedEffectOverrides, this.sbSelectedMask, maxLvl);
        this.sbAppliedSyncVersion = SuperBeaconsClientMod.syncVersion;

        // Global level cycle button in header
        this.sbLevelButton = Button.builder(Component.literal("All: " + SuperBeaconLogic.toRoman(this.sbChosenLevel)), btn -> {
            int max = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
            this.sbChosenLevel = (this.sbChosenLevel % max) + 1;
            refreshButtonStates();
        }).bounds(this.leftPos + 164, this.topPos + 7, 56, 14).build();
        this.addRenderableWidget(this.sbLevelButton);

        // 11 Effect buttons in a 4x3 grid (Left-click: toggle ON/OFF, Right-click or Shift+click: override level)
        int startX = this.leftPos + 10;
        int startY = this.topPos + 25;
        int btnW = 51;
        int btnH = 19;
        int gapX = 2;
        int gapY = 3;

        for (SuperBeaconLogic.EffectOption opt : SuperBeaconLogic.EFFECTS) {
            int col = opt.index() % 4;
            int row = opt.index() / 4;
            int bx = startX + col * (btnW + gapX);
            int by = startY + row * (btnH + gapY);

            EffectToggleButton btn = new EffectToggleButton(
                    bx, by, btnW, btnH,
                    Component.literal(opt.shortName()),
                    () -> {
                        int bit = 1 << opt.index();
                        this.sbSelectedMask ^= bit;
                        if ((this.sbSelectedMask & bit) == 0) {
                            this.sbEffectOverrides = SuperBeaconLogic.setEffectOverride(this.sbEffectOverrides, opt.index(), 0);
                        }
                        refreshButtonStates();
                    },
                    () -> {
                        if (!opt.scalable()) {
                            return;
                        }
                        int max = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
                        if (max <= 1) {
                            return;
                        }
                        int bit = 1 << opt.index();
                        if ((this.sbSelectedMask & bit) == 0) {
                            // Right-clicking an OFF scalable effect turns it ON and starts at Level I override
                            this.sbSelectedMask |= bit;
                            this.sbEffectOverrides = SuperBeaconLogic.setEffectOverride(this.sbEffectOverrides, opt.index(), 1);
                        } else {
                            this.sbEffectOverrides = SuperBeaconLogic.cycleEffectOverride(this.sbEffectOverrides, opt.index(), max);
                        }
                        refreshButtonStates();
                    }
            );
            this.sbEffectButtons.add(btn);
            this.addRenderableWidget(btn);
        }

        // 12th cell: Clear button (deselects all; click Apply to cancel all for free)
        Button clearBtn = Button.builder(Component.literal("Clear").withStyle(ChatFormatting.YELLOW), b -> {
            this.sbSelectedMask = 0;
            this.sbEffectOverrides = 0L;
            refreshButtonStates();
        }).bounds(startX + 3 * (btnW + gapX), startY + 2 * (btnH + gapY), btnW, btnH).build();
        clearBtn.setTooltip(Tooltip.create(Component.literal("Deselect all effects (click Apply to cancel for free).")));
        this.addRenderableWidget(clearBtn);

        // Apply button right next to the payment slot (slot is at 136, 110)
        this.sbApplyButton = Button.builder(Component.literal("Apply"), b -> {
            if (ClientPlayNetworking.canSend(SuperBeaconsPayloads.ApplySuperBeaconPayload.TYPE)) {
                int max = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
                long cleanOverrides = SuperBeaconLogic.sanitizeOverrides(this.sbEffectOverrides, this.sbSelectedMask, max);
                ClientPlayNetworking.send(new SuperBeaconsPayloads.ApplySuperBeaconPayload(
                        this.menu.containerId,
                        this.sbSelectedMask,
                        this.sbChosenLevel,
                        cleanOverrides
                ));
            }
        }).bounds(this.leftPos + 160, this.topPos + 108, 60, 20).build();
        this.addRenderableWidget(this.sbApplyButton);

        refreshButtonStates();
        ci.cancel();
    }

    @Inject(method = "containerTick", at = @At("HEAD"), cancellable = true)
    private void superbeacons$tickSync(CallbackInfo ci) {
        super.containerTick();
        if (this.sbAppliedSyncVersion != SuperBeaconsClientMod.syncVersion) {
            this.sbAppliedSyncVersion = SuperBeaconsClientMod.syncVersion;
            int maxLvl = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
            this.sbSelectedMask = SuperBeaconsClientMod.syncedActiveMask;
            this.sbChosenLevel = Math.clamp(SuperBeaconsClientMod.syncedChosenLevel, 1, maxLvl);
            this.sbEffectOverrides = SuperBeaconLogic.sanitizeOverrides(SuperBeaconsClientMod.syncedEffectOverrides, this.sbSelectedMask, maxLvl);
        }
        refreshButtonStates();
        ci.cancel();
    }

    @Unique
    private boolean superbeacons$hasPendingChanges(int maxLvl) {
        int activeMask = SuperBeaconsClientMod.syncedActiveMask;
        int activeLevel = Math.clamp(SuperBeaconsClientMod.syncedChosenLevel, 1, maxLvl);
        long activeOv = SuperBeaconLogic.sanitizeOverrides(SuperBeaconsClientMod.syncedEffectOverrides, activeMask, maxLvl);
        long draftOv = SuperBeaconLogic.sanitizeOverrides(this.sbEffectOverrides, this.sbSelectedMask, maxLvl);
        return this.sbSelectedMask != activeMask
                || (this.sbSelectedMask != 0 && this.sbChosenLevel != activeLevel)
                || draftOv != activeOv;
    }

    @Unique
    private void refreshButtonStates() {
        int levels = Math.max(this.menu.getLevels(), SuperBeaconsClientMod.syncedLevels);
        int maxLvl = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);
        this.sbChosenLevel = Math.clamp(this.sbChosenLevel, 1, maxLvl);
        String globalRoman = SuperBeaconLogic.toRoman(this.sbChosenLevel);

        if (this.sbLevelButton != null) {
            this.sbLevelButton.setMessage(Component.literal("All: " + globalRoman));
            this.sbLevelButton.active = levels > 0 && maxLvl > 1;
            this.sbLevelButton.setTooltip(Tooltip.create(Component.literal(
                    "Global Level: " + globalRoman
                            + "\nApplies to all active effects without a custom level."
                            + "\nRight-click (or Shift+click) any effect to override its level."
            )));
        }

        for (int i = 0; i < this.sbEffectButtons.size() && i < SuperBeaconLogic.EFFECTS.size(); i++) {
            SuperBeaconLogic.EffectOption opt = SuperBeaconLogic.EFFECTS.get(i);
            boolean selected = (this.sbSelectedMask & (1 << opt.index())) != 0;
            boolean alreadyActive = (SuperBeaconsClientMod.syncedActiveMask & (1 << opt.index())) != 0;
            int override = opt.scalable() ? SuperBeaconLogic.getEffectOverride(this.sbEffectOverrides, opt.index()) : 0;
            if (override > maxLvl) {
                override = maxLvl;
            }

            Button btn = this.sbEffectButtons.get(i);
            btn.active = levels > 0;

            if (!selected) {
                btn.setMessage(Component.literal(opt.shortName()).withStyle(ChatFormatting.GRAY));
                String tip = opt.fullName() + " (OFF)"
                        + (alreadyActive ? "\nClick Apply to cancel (Free)" : "\nLeft-click: Turn ON")
                        + (opt.scalable() && maxLvl > 1 ? "\nRight-click: Turn ON with custom level" : "");
                btn.setTooltip(Tooltip.create(Component.literal(tip)));
            } else if (override > 0) {
                String ovRoman = SuperBeaconLogic.toRoman(override);
                MutableComponent label = Component.literal(opt.compactName() + " ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(ovRoman).withStyle(ChatFormatting.GOLD));
                btn.setMessage(label);
                btn.setTooltip(Tooltip.create(Component.literal(
                        opt.fullName() + " " + ovRoman + " (Custom — overrides Global " + globalRoman + ")"
                                + "\nLeft-click: Toggle OFF"
                                + "\nRight-click / Shift+click: Cycle level (I–" + SuperBeaconLogic.toRoman(maxLvl) + " / Global)"
                )));
            } else {
                btn.setMessage(Component.literal("*" + opt.shortName()).withStyle(ChatFormatting.GREEN));
                String lvlText = opt.scalable() ? " " + globalRoman + " (Global)" : " (Fixed)";
                String tip = opt.fullName() + lvlText
                        + "\nLeft-click: Toggle OFF"
                        + (opt.scalable() && maxLvl > 1
                        ? "\nRight-click / Shift+click: Set custom level"
                        : "");
                btn.setTooltip(Tooltip.create(Component.literal(tip)));
            }
        }

        if (this.sbApplyButton != null) {
            ItemStack payment = this.menu.getSlot(0).getItem();
            int addedMask = this.sbSelectedMask & ~SuperBeaconsClientMod.syncedActiveMask;
            int addedCount = SuperBeaconLogic.countEffects(addedMask);
            int offeredSlots = SuperBeaconLogic.getTotalOfferedSlots(payment);
            boolean hasChanges = superbeacons$hasPendingChanges(maxLvl);
            boolean canApply = levels > 0 && hasChanges && (addedCount == 0 || offeredSlots >= addedCount);
            this.sbApplyButton.active = canApply;
        }
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void superbeacons$drawPanelOverlay(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        int px = this.leftPos + 6;
        int py = this.topPos + 4;
        extractor.fill(px, py, px + 218, py + 94, 0xFF20222A);
        extractor.outline(px, py, 218, 94, 0xFF4F566B);

        int bx = this.leftPos + 8;
        int by = this.topPos + 102;
        extractor.fill(bx, by, bx + 123, by + 29, 0xFF20222A);
        extractor.outline(bx, by, 123, 29, 0xFF4F566B);
    }

    @Inject(method = "extractLabels", at = @At("HEAD"), cancellable = true)
    private void superbeacons$drawLabels(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        int levels = Math.max(this.menu.getLevels(), SuperBeaconsClientMod.syncedLevels);
        int range = SuperBeaconsClientMod.syncedRange > 0 ? SuperBeaconsClientMod.syncedRange : levels * 64;
        int maxLvl = Math.max(1, SuperBeaconsClientMod.syncedMaxLevel);

        String header = levels > 0
                ? "Tier " + levels + " | " + range + "m | Max " + SuperBeaconLogic.toRoman(maxLvl)
                : "No Pyramid Detected";
        extractor.text(this.font, header, 12, 10, levels > 0 ? 0xFF80F0FF : 0xFFFF7070, true);

        ItemStack payment = this.menu.getSlot(0).getItem();
        int selectedCount = SuperBeaconLogic.countEffects(this.sbSelectedMask);
        int addedCount = SuperBeaconLogic.countEffects(this.sbSelectedMask & ~SuperBeaconsClientMod.syncedActiveMask);
        int offeredSlots = SuperBeaconLogic.getTotalOfferedSlots(payment);
        boolean hasChanges = superbeacons$hasPendingChanges(maxLvl);

        String line1;
        int line1Color;
        String line2;
        int line2Color;

        if (!hasChanges) {
            line1 = "Active: " + selectedCount + (selectedCount == 1 ? " effect" : " effects");
            line1Color = 0xFFA0E8FF;
            line2 = maxLvl > 1 ? "R-click effect for lvl" : "Click effects to edit";
            line2Color = 0xFFAAAAAA;
        } else if (addedCount == 0) {
            line1 = selectedCount == 0 ? "Clear all effects" : "Effects: " + selectedCount + " (Free)";
            line1Color = 0xFF80FF80;
            line2 = "Click Apply (No cost)";
            line2Color = 0xFF80FF80;
        } else {
            line1 = "New: +" + addedCount + " / " + offeredSlots + " max";
            line1Color = (offeredSlots >= addedCount) ? 0xFF80FF80 : 0xFFFF6060;
            if (payment.isEmpty()) {
                line2 = "Offer Ingot / Gem";
                line2Color = 0xFFFFD060;
            } else {
                int req = SuperBeaconLogic.getRequiredItemCount(payment, addedCount);
                if (payment.getCount() >= req) {
                    line2 = "Cost: " + req + " " + payment.getHoverName().getString();
                    line2Color = 0xFFA0E8FF;
                } else {
                    line2 = "Need " + req + "x (" + payment.getCount() + " in slot)";
                    line2Color = 0xFFFF8080;
                }
            }
        }

        extractor.text(this.font, line1, 12, 106, line1Color, true);
        extractor.text(this.font, line2, 12, 118, line2Color, false);
        ci.cancel();
    }
}
