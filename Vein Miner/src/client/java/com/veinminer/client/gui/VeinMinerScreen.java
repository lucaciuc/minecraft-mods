package com.veinminer.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.veinminer.MiningShape;
import com.veinminer.VeinMinerConfig;
import com.veinminer.client.VeinPreviewRenderer;
import com.veinminer.network.SaveConfigPayload;
import com.veinminer.network.SelectShapePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class VeinMinerScreen extends Screen {

    private static final int DROPDOWN_ROW_HEIGHT = 11;
    private static final int MAX_DROPDOWN_ITEMS = 10;

    private String initialConfigSnapshot;
    private boolean saved = false;
    private String searchQuery = "";

    private Button damagePerBlockBtn;
    private Button preventToolBreakBtn;

    // 2.0.0 Quick Feature Controls
    private Button activationModeBtn;
    private Button massRightClickBtn;
    private Button gapBridgeBtn;
    private Button dyedGroupsBtn;
    private Button claimCompatBtn;

    // Shape & Preview Controls
    private Button miningShapeBtn;
    private Button previewOutlineBtn;

    // Autominer Controls
    private Button autoMineTargetsBtn;
    private AbstractSliderButton radiusSlider;
    private AbstractSliderButton veinSizeSlider;
    private Button autoMineYBtn;
    private EditBox autoMineLimitBox;
    private Button autoMineLimitAllBtn;
    private Button exactSizeToggle;
    private Button oneByOneToggle;

    // Ore Awareness Controls
    private Button oreAwarenessToggle;
    private AbstractSliderButton oreAwarenessRadiusSlider;

    private EditBox searchBox;
    private BlockList blockList;
    private EditBox addBlockBox;
    private Button addBlockBtn;
    private EditBox globalLimitBox;
    private Button setDefaultBtn;
    private Button applyAllBtn;
    private Button saveAndCloseBtn;

    private String currentSuggestion = "";
    private final List<String> autocompleteMatches = new ArrayList<>();
    private final List<String> cachedDropdownLabels = new ArrayList<>();
    private int cachedDropdownLabelWidth = -1;
    private int autocompleteIndex = 0;
    private boolean isCycling = false;

    // Cached dropdown bounds for matching render and mouse hit-testing
    private int dropdownX;
    private int dropdownY;
    private int dropdownW;
    private int dropdownH;
    private int dropdownStartIndex;
    private int dropdownVisibleCount;

    public VeinMinerScreen() {
        super(Component.literal("VeinMiner Configuration"));
        this.initialConfigSnapshot = VeinMinerConfig.get().toNetworkJson();
    }

    /** Called by {@link AutoMineTargetsScreen} when it saves & returns, keeping Esc rollback aligned. */
    void refreshSavedSnapshot() {
        this.initialConfigSnapshot = VeinMinerConfig.get().toNetworkJson();
    }

    @Override
    protected void init() {
        super.init();
        int cx = this.width / 2;

        VeinMinerConfig.get().normalize();
        BlockRegistryCache.refreshLanguage();

        this.damagePerBlockBtn = Button.builder(
                Component.literal("Dmg Per Block: " + (VeinMinerConfig.get().damagePerBlock ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().damagePerBlock = !VeinMinerConfig.get().damagePerBlock;
                    btn.setMessage(Component.literal("Dmg Per Block: " + (VeinMinerConfig.get().damagePerBlock ? "ON" : "OFF")));
                    if (this.blockList != null) {
                        this.blockList.refreshDamageButtons();
                    }
                }
        ).bounds(cx - 150, 6, 145, 20).build();
        this.addRenderableWidget(this.damagePerBlockBtn);

        this.preventToolBreakBtn = Button.builder(
                Component.literal("Safety Net: " + (VeinMinerConfig.get().preventToolBreak ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().preventToolBreak = !VeinMinerConfig.get().preventToolBreak;
                    btn.setMessage(Component.literal("Safety Net: " + (VeinMinerConfig.get().preventToolBreak ? "ON" : "OFF")));
                }
        ).bounds(cx + 5, 6, 145, 20).build();
        this.addRenderableWidget(this.preventToolBreakBtn);

        // Mining Shape & Visual 3D Pattern Designer + Live Wireframe Preview toggle
        this.miningShapeBtn = Button.builder(
                formatMiningShapeButton(),
                btn -> this.minecraft.setScreenAndShow(new MiningPatternScreen(this))
        ).bounds(cx - 150, 28, 195, 20)
                .tooltip(Tooltip.create(Component.literal(
                        "Open the Visual Pattern Selector & 3D Pattern Designer.\nChoose Ore Vein, 3x3, Tunnels, Stairs, Cube, or draw custom 7x7x8 patterns.\nShortcut: press G to cycle shapes, or Shift+G to open directly.")))
                .build();
        this.addRenderableWidget(this.miningShapeBtn);

        this.previewOutlineBtn = Button.builder(
                Component.literal("Outline: " + (VeinMinerConfig.get().showPreviewOutline ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().showPreviewOutline = !VeinMinerConfig.get().showPreviewOutline;
                    btn.setMessage(Component.literal("Outline: " + (VeinMinerConfig.get().showPreviewOutline ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(cx + 50, 28, 100, 20)
                .tooltip(Tooltip.create(Component.literal(
                        "Show a merged wireframe outline around blocks about to be vein-mined or shape-mined.")))
                .build();
        this.addRenderableWidget(this.previewOutlineBtn);

        // 2.0.0 Compact QoL & Mechanics Strip (y = 50, 5 neat buttons across 300px)
        VeinMinerConfig qolCfg = VeinMinerConfig.get();
        this.activationModeBtn = Button.builder(
                Component.literal(formatActivationLabel(qolCfg.activationMode)),
                btn -> {
                    VeinMinerConfig.ActivationMode cur = VeinMinerConfig.get().activationMode;
                    VeinMinerConfig.ActivationMode next = switch (cur != null ? cur : VeinMinerConfig.ActivationMode.SNEAK_ENABLE) {
                        case SNEAK_ENABLE -> VeinMinerConfig.ActivationMode.SNEAK_DISABLE;
                        case SNEAK_DISABLE -> VeinMinerConfig.ActivationMode.ALWAYS;
                        case ALWAYS -> VeinMinerConfig.ActivationMode.SNEAK_ENABLE;
                    };
                    VeinMinerConfig.get().activationMode = next;
                    btn.setMessage(Component.literal(formatActivationLabel(next)));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(cx - 150, 50, 62, 18)
                .tooltip(Tooltip.create(Component.literal("Activation Mode (when no custom keybind is set):\nSnk+ = Hold Sneak\nSnk- = Always unless Sneaking\nAlwy = Always Active")))
                .build();
        this.addRenderableWidget(this.activationModeBtn);

        this.massRightClickBtn = Button.builder(
                Component.literal("RClk:" + (qolCfg.enableMassRightClick ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().enableMassRightClick = !VeinMinerConfig.get().enableMassRightClick;
                    btn.setMessage(Component.literal("RClk:" + (VeinMinerConfig.get().enableMassRightClick ? "ON" : "OFF")));
                }
        ).bounds(cx - 86, 50, 58, 18)
                .tooltip(Tooltip.create(Component.literal("Mass Right-Click Actions: Hoe till, Axe strip/scrape/unwax, Shovel path flatten.")))
                .build();
        this.addRenderableWidget(this.massRightClickBtn);

        this.gapBridgeBtn = Button.builder(
                Component.literal("Gap:" + (qolCfg.bridgeOneBlockGap ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().bridgeOneBlockGap = !VeinMinerConfig.get().bridgeOneBlockGap;
                    btn.setMessage(Component.literal("Gap:" + (VeinMinerConfig.get().bridgeOneBlockGap ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(cx - 26, 50, 54, 18)
                .tooltip(Tooltip.create(Component.literal("Bridge 1-Block Gaps: connect scattered ore pockets separated by 1 block.")))
                .build();
        this.addRenderableWidget(this.gapBridgeBtn);

        this.dyedGroupsBtn = Button.builder(
                Component.literal("Dye:" + (qolCfg.groupDyedBlocks ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().groupDyedBlocks = !VeinMinerConfig.get().groupDyedBlocks;
                    btn.setMessage(Component.literal("Dye:" + (VeinMinerConfig.get().groupDyedBlocks ? "ON" : "OFF")));
                    VeinPreviewRenderer.invalidate();
                }
        ).bounds(cx + 30, 50, 56, 18)
                .tooltip(Tooltip.create(Component.literal("Auto-group 16-color dyed block families (wool, concrete, terracotta, stained glass).")))
                .build();
        this.addRenderableWidget(this.dyedGroupsBtn);

        this.claimCompatBtn = Button.builder(
                Component.literal("Clm:" + (qolCfg.fireBreakEventsPerBlock ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().fireBreakEventsPerBlock = !VeinMinerConfig.get().fireBreakEventsPerBlock;
                    btn.setMessage(Component.literal("Clm:" + (VeinMinerConfig.get().fireBreakEventsPerBlock ? "ON" : "OFF")));
                }
        ).bounds(cx + 88, 50, 62, 18)
                .tooltip(Tooltip.create(Component.literal("Claim Mod Compat: fire Fabric block-break events for every secondary block.")))
                .build();
        this.addRenderableWidget(this.claimCompatBtn);

        // Autominer: Target Selection Sub-screen
        this.autoMineTargetsBtn = Button.builder(
                formatAutoMineTargetsButton(),
                btn -> this.minecraft.setScreenAndShow(new AutoMineTargetsScreen(this))
        ).bounds(cx - 150, 70, 300, 20).build();
        this.addRenderableWidget(this.autoMineTargetsBtn);

        // Autominer: Radius Slider (1..64 chunks, showing blocks in parentheses)
        int chunkSpan = VeinMinerConfig.MAX_AUTOMINE_CHUNKS - VeinMinerConfig.MIN_AUTOMINE_CHUNKS;
        double initialRadiusVal = Math.clamp((VeinMinerConfig.get().getAutoMineRadiusChunks() - VeinMinerConfig.MIN_AUTOMINE_CHUNKS) / (double) chunkSpan, 0.0, 1.0);
        this.radiusSlider = new AbstractSliderButton(cx - 150, 92, 195, 20, formatRadiusLabel(), initialRadiusVal) {
            @Override
            protected void updateMessage() {
                this.setMessage(formatRadiusLabel());
            }

            @Override
            protected void applyValue() {
                int chunks = VeinMinerConfig.clamp(
                        VeinMinerConfig.MIN_AUTOMINE_CHUNKS + (int) Math.round(this.value * chunkSpan),
                        VeinMinerConfig.MIN_AUTOMINE_CHUNKS,
                        VeinMinerConfig.MAX_AUTOMINE_CHUNKS
                );
                VeinMinerConfig.get().setAutoMineRadiusChunks(chunks);
            }
        };
        this.radiusSlider.setTooltip(Tooltip.create(Component.literal(
                "Automine horizontal scan radius in chunks (and blocks).\nOnly scans currently loaded chunks within this radius.")));
        this.addRenderableWidget(this.radiusSlider);

        // Autominer: Vein Size Slider (1..16)
        double initialVeinVal = Math.clamp((VeinMinerConfig.get().autoMineVeinSize - 1) / 15.0, 0.0, 1.0);
        this.veinSizeSlider = new AbstractSliderButton(cx + 50, 92, 100, 20, Component.literal("Vein Size: " + VeinMinerConfig.get().autoMineVeinSize), initialVeinVal) {
            @Override
            protected void updateMessage() {
                this.setMessage(Component.literal("Vein Size: " + VeinMinerConfig.get().autoMineVeinSize));
            }

            @Override
            protected void applyValue() {
                VeinMinerConfig.get().autoMineVeinSize = VeinMinerConfig.clamp(
                        1 + (int) Math.round(this.value * 15.0),
                        1, 16
                );
            }
        };
        this.addRenderableWidget(this.veinSizeSlider);

        // Autominer: Y-Level Filter Sub-screen (left column) & Max Mine Limit (right column)
        this.autoMineYBtn = Button.builder(
                formatAutoMineYButton(),
                btn -> this.minecraft.setScreenAndShow(new AutoMineYFilterScreen(this))
        ).bounds(cx - 150, 114, 145, 20)
                .tooltip(Tooltip.create(Component.literal(
                        "Filter Automine by Y coordinate:\nAll Y, a single Y, a Y interval, or multiple specific Ys.")))
                .build();
        this.addRenderableWidget(this.autoMineYBtn);

        this.autoMineLimitBox = new EditBox(this.font, cx + 33, 114, 77, 20, Component.literal("Automine Max Blocks"));
        this.autoMineLimitBox.setMaxLength(4);
        this.autoMineLimitBox.setHint(Component.literal("All"));
        this.autoMineLimitBox.setValue(VeinMinerConfig.get().autoMineMaxBlocks > 0
                ? String.valueOf(VeinMinerConfig.get().autoMineMaxBlocks)
                : "");
        this.autoMineLimitBox.setTooltip(Tooltip.create(Component.literal(
                "Max blocks Automine breaks per trigger (e.g. 3 out of a 5-block vein).\nLeave blank or click All for default (mine whole vein).\nPer-block overrides can also be set inside Automine Targets.")));
        this.autoMineLimitBox.setResponder(val -> {
            String trimmed = val.trim();
            if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("all")) {
                VeinMinerConfig.get().autoMineMaxBlocks = 0;
                return;
            }
            try {
                int parsed = Integer.parseInt(trimmed);
                if (parsed <= 0) {
                    VeinMinerConfig.get().autoMineMaxBlocks = 0;
                } else {
                    VeinMinerConfig.get().autoMineMaxBlocks = VeinMinerConfig.clamp(
                            parsed,
                            VeinMinerConfig.MIN_VEIN_LIMIT,
                            VeinMinerConfig.MAX_VEIN_LIMIT
                    );
                }
            } catch (NumberFormatException ignored) {}
        });
        this.addRenderableWidget(this.autoMineLimitBox);

        this.autoMineLimitAllBtn = Button.builder(
                Component.literal("All"),
                btn -> {
                    VeinMinerConfig.get().autoMineMaxBlocks = 0;
                    this.autoMineLimitBox.setValue("");
                }
        ).bounds(cx + 114, 114, 36, 20)
                .tooltip(Tooltip.create(Component.literal("Reset Automine max blocks to default (All).")))
                .build();
        this.addRenderableWidget(this.autoMineLimitAllBtn);

        // Autominer: Exact Size Match
        this.exactSizeToggle = Button.builder(
                Component.literal("Exact Size: " + (VeinMinerConfig.get().autoMineExactSize ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().autoMineExactSize = !VeinMinerConfig.get().autoMineExactSize;
                    btn.setMessage(Component.literal("Exact Size: " + (VeinMinerConfig.get().autoMineExactSize ? "ON" : "OFF")));
                }
        ).bounds(cx - 150, 136, 145, 20).build();
        this.addRenderableWidget(this.exactSizeToggle);

        // Autominer: 1-by-1 Mining Mode
        this.oneByOneToggle = Button.builder(
                Component.literal("1-by-1 Mining: " + (VeinMinerConfig.get().autoMineOneByOne ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().autoMineOneByOne = !VeinMinerConfig.get().autoMineOneByOne;
                    btn.setMessage(Component.literal("1-by-1 Mining: " + (VeinMinerConfig.get().autoMineOneByOne ? "ON" : "OFF")));
                }
        ).bounds(cx + 5, 136, 145, 20).build();
        this.addRenderableWidget(this.oneByOneToggle);

        // Ore Awareness: Toggle
        this.oreAwarenessToggle = Button.builder(
                Component.literal("Ore Aimbot: " + (VeinMinerConfig.get().oreAwareness ? "ON" : "OFF")),
                btn -> {
                    VeinMinerConfig.get().oreAwareness = !VeinMinerConfig.get().oreAwareness;
                    btn.setMessage(Component.literal("Ore Aimbot: " + (VeinMinerConfig.get().oreAwareness ? "ON" : "OFF")));
                }
        ).bounds(cx - 150, 158, 145, 20).build();
        this.addRenderableWidget(this.oreAwarenessToggle);

        // Ore Awareness: Radius Slider (1..16)
        double initialAimbotVal = Math.clamp((VeinMinerConfig.get().oreAwarenessRadius - 1) / 15.0, 0.0, 1.0);
        this.oreAwarenessRadiusSlider = new AbstractSliderButton(cx + 5, 158, 145, 20, Component.literal("Aimbot Radius: " + VeinMinerConfig.get().oreAwarenessRadius), initialAimbotVal) {
            @Override
            protected void updateMessage() {
                this.setMessage(Component.literal("Aimbot Radius: " + VeinMinerConfig.get().oreAwarenessRadius));
            }

            @Override
            protected void applyValue() {
                VeinMinerConfig.get().oreAwarenessRadius = VeinMinerConfig.clamp(
                        1 + (int) Math.round(this.value * 15.0),
                        VeinMinerConfig.MIN_ORE_AWARENESS_RADIUS,
                        VeinMinerConfig.MAX_ORE_AWARENESS_RADIUS
                );
            }
        };
        this.addRenderableWidget(this.oreAwarenessRadiusSlider);

        // Base Mod: Search Box
        this.searchBox = new EditBox(this.font, cx - 150, 180, 300, 20, Component.literal("Search Blocks"));
        this.searchBox.setHint(Component.literal("Search configured blocks..."));
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setResponder(text -> {
            this.searchQuery = text;
            this.blockList.filter(text);
        });
        this.addRenderableWidget(this.searchBox);

        // Base Mod: Block List (clamped height so small windows don't pass negative height)
        int listHeight = Math.max(36, this.height - 296);
        this.blockList = new BlockList(this.minecraft, this.width, listHeight, 204, 30);
        this.addRenderableWidget(this.blockList);
        this.blockList.filter(this.searchQuery);

        this.addBlockBox = new EditBox(this.font, cx - 150, this.height - 90, 200, 20, Component.literal("Block ID"));
        this.addBlockBox.setMaxLength(128);
        this.addBlockBox.setHint(Component.literal("Add block ID..."));
        this.addBlockBox.setResponder(val -> this.updateAutocompleteBox(val, this.addBlockBox));
        this.addRenderableWidget(this.addBlockBox);

        this.addBlockBtn = Button.builder(Component.literal("Add"), btn -> addBlockFromBox())
                .bounds(cx + 60, this.height - 90, 90, 20).build();
        this.addRenderableWidget(this.addBlockBtn);

        this.globalLimitBox = new EditBox(this.font, cx - 105, this.height - 65, 40, 20, Component.literal("Limit"));
        this.globalLimitBox.setValue(String.valueOf(VeinMinerConfig.get().maxVeinSize));
        this.globalLimitBox.setResponder(val -> {
            if (this.setDefaultBtn != null) {
                this.setDefaultBtn.setMessage(Component.literal("Set Default"));
            }
        });
        this.addRenderableWidget(this.globalLimitBox);

        this.setDefaultBtn = Button.builder(Component.literal("Set Default"), btn -> {
            try {
                int parsed = Integer.parseInt(this.globalLimitBox.getValue().trim());
                int clamped = VeinMinerConfig.clamp(parsed, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT);
                VeinMinerConfig.get().maxVeinSize = clamped;
                this.globalLimitBox.setValue(String.valueOf(clamped));
                btn.setMessage(Component.literal("Saved!"));
            } catch (Exception ignored) {}
        }).bounds(cx - 60, this.height - 65, 80, 20).build();
        this.addRenderableWidget(this.setDefaultBtn);

        this.applyAllBtn = Button.builder(Component.literal("Apply to All"), btn -> {
            try {
                int parsed = Integer.parseInt(this.globalLimitBox.getValue().trim());
                int clamped = VeinMinerConfig.clamp(parsed, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT);
                this.globalLimitBox.setValue(String.valueOf(clamped));
                for (String blockId : VeinMinerConfig.get().blockLimits.keySet()) {
                    VeinMinerConfig.get().blockLimits.put(blockId, clamped);
                }
                this.blockList.filter(this.searchBox.getValue());
            } catch (Exception ignored) {}
        }).bounds(cx + 25, this.height - 65, 80, 20).build();
        this.addRenderableWidget(this.applyAllBtn);

        this.saveAndCloseBtn = Button.builder(Component.literal("Save & Close"), btn -> {
            this.saved = true;
            VeinMinerConfig cfg = VeinMinerConfig.get();
            if (this.minecraft != null && this.minecraft.getConnection() != null) {
                ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
                ClientPlayNetworking.send(new SaveConfigPayload(cfg.toNetworkJson()));
            }
            VeinPreviewRenderer.invalidate();
            if (this.minecraft != null) {
                this.minecraft.setScreenAndShow(null);
            }
        }).bounds(cx - 150, this.height - 35, 300, 20).build();
        this.addRenderableWidget(this.saveAndCloseBtn);
    }

    @Override
    public void onClose() {
        if (!this.saved && this.initialConfigSnapshot != null) {
            VeinMinerConfig.get().loadFromJson(this.initialConfigSnapshot, false);
        }
        VeinPreviewRenderer.invalidate();
        super.onClose();
    }

    private static String formatActivationLabel(VeinMinerConfig.ActivationMode mode) {
        if (mode == null) return "Act:Snk+";
        return switch (mode) {
            case SNEAK_ENABLE -> "Act:Snk+";
            case SNEAK_DISABLE -> "Act:Snk-";
            case ALWAYS -> "Act:Alwy";
        };
    }

    private Component formatMiningShapeButton() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        String full = "Shape: " + MiningShape.getDisplayName(cfg, cfg.activeMiningShape);
        if (this.font.width(full) > 184) {
            full = this.font.plainSubstrByWidth(full, 174) + "...";
        }
        return Component.literal(full);
    }

    private Component formatRadiusLabel() {
        return Component.literal("Radius: " + VeinMinerConfig.get().formatAutoMineRadius());
    }

    private Component formatAutoMineYButton() {
        String full = "Y: " + VeinMinerConfig.get().formatAutoMineYSummary();
        if (this.font.width(full) > 134) {
            full = this.font.plainSubstrByWidth(full, 124) + "...";
        }
        return Component.literal(full);
    }

    private Component formatAutoMineTargetsButton() {
        List<String> targets = VeinMinerConfig.get().autoMineTargets;
        if (targets == null || targets.isEmpty()) {
            return Component.literal("Automine Targets: None (Click to select)");
        }
        if (targets.size() == 1) {
            String full = "Automine Targets: " + AutoMineTargetsScreen.friendlyName(targets.get(0));
            return Component.literal(this.font.plainSubstrByWidth(full, 286));
        }
        String prefix = "Automine Targets (" + targets.size() + "): ";
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < targets.size(); i++) {
            if (i > 0) names.append(", ");
            names.append(AutoMineTargetsScreen.friendlyName(targets.get(i)));
            if (this.font.width(prefix + names) > 286) {
                break;
            }
        }
        String combined = prefix + names;
        if (this.font.width(combined) > 286) {
            combined = this.font.plainSubstrByWidth(combined, 276) + "...";
        }
        return Component.literal(combined);
    }

    private void clearAutocomplete() {
        this.autocompleteMatches.clear();
        this.cachedDropdownLabels.clear();
        this.cachedDropdownLabelWidth = -1;
        this.autocompleteIndex = 0;
        this.currentSuggestion = "";
    }

    private void updateAutocompleteBox(String rawInput, EditBox box) {
        if (this.isCycling) return;

        clearAutocomplete();
        box.setSuggestion("");

        String filter = rawInput.trim().toLowerCase(Locale.ROOT);
        if (filter.isEmpty()) return;

        String[] allIds = BlockRegistryCache.getSortedNonAirBlockIds();
        String mcPrefixed = "minecraft:" + filter;
        List<String> containsMatches = new ArrayList<>();

        for (int i = 0; i < allIds.length; i++) {
            String fullId = allIds[i];
            if (fullId.startsWith(filter) || fullId.startsWith(mcPrefixed)) {
                this.autocompleteMatches.add(fullId);
            } else if (fullId.contains(filter)) {
                containsMatches.add(fullId);
            }
        }
        this.autocompleteMatches.addAll(containsMatches);

        if (!this.autocompleteMatches.isEmpty()) {
            String match = this.autocompleteMatches.get(0);
            String rawLower = rawInput.toLowerCase(Locale.ROOT);
            if (match.startsWith(rawLower)) {
                this.currentSuggestion = match.substring(rawLower.length());
                box.setSuggestion(this.currentSuggestion);
            } else if (match.startsWith("minecraft:" + rawLower)) {
                this.currentSuggestion = match.substring(("minecraft:" + rawLower).length());
                box.setSuggestion(this.currentSuggestion);
            } else {
                this.currentSuggestion = "";
                box.setSuggestion(" -> " + match);
            }
        }
    }

    private String resolveInputToBlockId(String raw) {
        String exactNormalized = VeinMinerConfig.normalizeBlockId(raw);
        Identifier exactLoc = Identifier.tryParse(exactNormalized);
        if (exactLoc != null && BuiltInRegistries.BLOCK.containsKey(exactLoc)) {
            return exactLoc.toString();
        }

        if (this.currentSuggestion != null && !this.currentSuggestion.isEmpty()) {
            String suggested = VeinMinerConfig.normalizeBlockId(raw + this.currentSuggestion);
            Identifier sugLoc = Identifier.tryParse(suggested);
            if (sugLoc != null && BuiltInRegistries.BLOCK.containsKey(sugLoc)) {
                return sugLoc.toString();
            }
        }

        if (!this.autocompleteMatches.isEmpty() && this.autocompleteIndex >= 0 && this.autocompleteIndex < this.autocompleteMatches.size()) {
            String match = this.autocompleteMatches.get(this.autocompleteIndex);
            Identifier matchLoc = Identifier.tryParse(match);
            if (matchLoc != null && BuiltInRegistries.BLOCK.containsKey(matchLoc)) {
                return matchLoc.toString();
            }
        }
        return null;
    }

    private void addBlockFromBox() {
        String raw = this.addBlockBox.getValue().trim();
        if (raw.isEmpty()) return;

        String resolved = resolveInputToBlockId(raw);
        if (resolved == null || BlockRegistryCache.isAirBlockId(resolved)) return;

        int defaultLimit = VeinMinerConfig.clamp(
                VeinMinerConfig.get().maxVeinSize,
                VeinMinerConfig.MIN_VEIN_LIMIT,
                VeinMinerConfig.MAX_VEIN_LIMIT
        );
        VeinMinerConfig.get().blockLimits.put(resolved, defaultLimit);
        VeinMinerConfig.get().disabledBlocks.remove(resolved);

        this.isCycling = true;
        this.addBlockBox.setValue("");
        this.addBlockBox.setSuggestion("");
        this.isCycling = false;
        clearAutocomplete();
        this.blockList.filter(this.searchBox.getValue());
    }

    private void applyAutocompleteSelection(String match) {
        this.isCycling = true;
        this.addBlockBox.setValue(match);
        this.currentSuggestion = "";
        this.addBlockBox.setSuggestion("");
        this.isCycling = false;
    }

    private boolean isAutocompleteDropdownVisible() {
        return this.addBlockBox != null
                && this.addBlockBox.isFocused()
                && !this.autocompleteMatches.isEmpty();
    }

    private void computeDropdownBounds() {
        int maxItems = Math.min(MAX_DROPDOWN_ITEMS, this.autocompleteMatches.size());
        int startIndex = Math.max(0, this.autocompleteIndex - maxItems + 1);
        if (startIndex + maxItems > this.autocompleteMatches.size()) {
            startIndex = this.autocompleteMatches.size() - maxItems;
        }
        if (startIndex < 0) startIndex = 0;

        this.dropdownVisibleCount = maxItems;
        this.dropdownStartIndex = startIndex;
        this.dropdownW = Math.max(this.addBlockBox.getWidth(), 240);
        this.dropdownH = maxItems * DROPDOWN_ROW_HEIGHT + 4;
        this.dropdownX = this.addBlockBox.getX();
        this.dropdownY = Math.max(4, this.addBlockBox.getY() - 4 - this.dropdownH);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        EditBox activeBox = (this.addBlockBox != null && this.addBlockBox.isFocused()) ? this.addBlockBox : null;

        if (activeBox != null) {
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                addBlockFromBox();
                return true;
            }
            if (keyCode == InputConstants.KEY_TAB) {
                if (!this.autocompleteMatches.isEmpty()) {
                    String match = this.autocompleteMatches.get(this.autocompleteIndex);
                    if (activeBox.getValue().equals(match)) {
                        this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                        match = this.autocompleteMatches.get(this.autocompleteIndex);
                    }
                    applyAutocompleteSelection(match);
                }
                return true;
            }
            if (keyCode == InputConstants.KEY_DOWN) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                    applyAutocompleteSelection(this.autocompleteMatches.get(this.autocompleteIndex));
                    return true;
                }
            }
            if (keyCode == InputConstants.KEY_UP) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.autocompleteIndex = (this.autocompleteIndex - 1 + this.autocompleteMatches.size()) % this.autocompleteMatches.size();
                    applyAutocompleteSelection(this.autocompleteMatches.get(this.autocompleteIndex));
                    return true;
                }
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isAutocompleteDropdownVisible()) {
            computeDropdownBounds();
            double mx = event.x();
            double my = event.y();
            if (event.button() == 0
                    && mx >= this.dropdownX && mx < this.dropdownX + this.dropdownW
                    && my >= this.dropdownY && my < this.dropdownY + this.dropdownH) {
                int row = (int) ((my - (this.dropdownY + 2)) / DROPDOWN_ROW_HEIGHT);
                if (row >= 0 && row < this.dropdownVisibleCount) {
                    int idx = this.dropdownStartIndex + row;
                    if (idx >= 0 && idx < this.autocompleteMatches.size()) {
                        String picked = this.autocompleteMatches.get(idx);
                        this.autocompleteIndex = idx;
                        applyAutocompleteSelection(picked);
                        clearAutocomplete();
                        this.setFocused(this.addBlockBox);
                        this.addBlockBox.setFocused(true);
                        if (doubleClick) {
                            addBlockFromBox();
                        }
                    }
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        super.extractRenderState(extractor);

        int mouseX = extractor.mouseX();
        int mouseY = extractor.mouseY();
        int cx = this.width / 2;
        extractor.text(this.font, "Max:", cx + 5, 120, 0xFFFFFFFF);
        extractor.text(this.font, "Limit:", cx - 145, this.height - 59, 0xFFFFFFFF);

        if (isAutocompleteDropdownVisible()) {
            computeDropdownBounds();
            extractor.nextStratum();
            extractor.fill(this.dropdownX, this.dropdownY, this.dropdownX + this.dropdownW, this.dropdownY + this.dropdownH, 0xE6101010);
            extractor.outline(this.dropdownX, this.dropdownY, this.dropdownW, this.dropdownH, 0xFF888888);

            int labelWidth = this.dropdownW - 8;
            if (this.cachedDropdownLabelWidth != labelWidth || this.cachedDropdownLabels.size() != this.autocompleteMatches.size()) {
                this.cachedDropdownLabels.clear();
                for (int k = 0; k < this.autocompleteMatches.size(); k++) {
                    this.cachedDropdownLabels.add(this.font.plainSubstrByWidth(this.autocompleteMatches.get(k), labelWidth));
                }
                this.cachedDropdownLabelWidth = labelWidth;
            }

            for (int i = 0; i < this.dropdownVisibleCount; i++) {
                int index = this.dropdownStartIndex + i;
                if (index >= this.autocompleteMatches.size()) break;

                int rowY = this.dropdownY + 2 + i * DROPDOWN_ROW_HEIGHT;
                boolean rowHovered = mouseX >= this.dropdownX && mouseX < this.dropdownX + this.dropdownW
                        && mouseY >= rowY && mouseY < rowY + DROPDOWN_ROW_HEIGHT;

                if (rowHovered) {
                    extractor.fill(this.dropdownX + 1, rowY, this.dropdownX + this.dropdownW - 1, rowY + DROPDOWN_ROW_HEIGHT, 0x55FFFFFF);
                } else if (index == this.autocompleteIndex) {
                    extractor.fill(this.dropdownX + 1, rowY, this.dropdownX + this.dropdownW - 1, rowY + DROPDOWN_ROW_HEIGHT, 0x33FFFF00);
                }

                int color = (index == this.autocompleteIndex || rowHovered) ? 0xFFFFFF55 : 0xFFCCCCCC;
                extractor.text(this.font, this.cachedDropdownLabels.get(index), this.dropdownX + 4, rowY + 1, color);
            }
        }
    }

    class BlockList extends ContainerObjectSelectionList<BlockEntry> {
        public BlockList(Minecraft client, int width, int height, int y, int itemHeight) {
            super(client, width, height, y, itemHeight);
        }

        public void refreshDamageButtons() {
            for (BlockEntry entry : this.children()) {
                entry.updateDamageButton();
            }
        }

        public void filter(String filter) {
            double prevScroll = this.scrollAmount();
            this.clearEntries();
            String q = filter.trim().toLowerCase(Locale.ROOT);
            for (Map.Entry<String, Integer> entry : VeinMinerConfig.get().blockLimits.entrySet()) {
                String id = entry.getKey();
                if (q.isEmpty() || id.toLowerCase(Locale.ROOT).contains(q)
                        || AutoMineTargetsScreen.friendlyName(id).toLowerCase(Locale.ROOT).contains(q)) {
                    boolean isDisabled = VeinMinerConfig.get().disabledBlocks.contains(id);
                    this.addEntry(new BlockEntry(id, entry.getValue(), isDisabled));
                }
            }
            for (String disabled : VeinMinerConfig.get().disabledBlocks) {
                if (!VeinMinerConfig.get().blockLimits.containsKey(disabled)) {
                    if (q.isEmpty() || disabled.toLowerCase(Locale.ROOT).contains(q)
                            || AutoMineTargetsScreen.friendlyName(disabled).toLowerCase(Locale.ROOT).contains(q)) {
                        this.addEntry(new BlockEntry(disabled, 0, true));
                    }
                }
            }
            this.setScrollAmount(prevScroll);
            this.refreshScrollAmount();
        }

        @Override
        public int getRowWidth() {
            return Math.min(390, this.width - 28);
        }

        @Override
        protected int scrollBarX() {
            return this.width / 2 + this.getRowWidth() / 2 + 4;
        }
    }

    class BlockEntry extends ContainerObjectSelectionList.Entry<BlockEntry> {
        private final String blockId;
        private final String displayName;
        private final ItemStack iconStack;
        private final EditBox limitBox;
        private final Button dmgBtn;
        private final Button removeBtn;
        private final Button disableBtn;
        private final boolean disabled;
        private int cachedTextWidth = -1;
        private String cachedTrimmedName = "";
        private String cachedTrimmedId = "";
        private final List<GuiEventListener> children = new ArrayList<>();
        private final List<NarratableEntry> narratables = new ArrayList<>();

        public BlockEntry(String blockId, int limit, boolean disabled) {
            this.blockId = blockId;
            this.disabled = disabled;
            this.displayName = BlockRegistryCache.friendlyName(blockId);
            this.iconStack = BlockRegistryCache.iconFor(blockId);

            this.limitBox = new EditBox(VeinMinerScreen.this.font, 0, 0, 34, 20, Component.literal("Limit"));
            this.limitBox.setValue(disabled ? "-" : String.valueOf(limit));
            if (disabled) this.limitBox.setEditable(false);
            this.limitBox.setResponder(val -> {
                if (!this.disabled) {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        if (parsed >= VeinMinerConfig.MIN_VEIN_LIMIT) {
                            VeinMinerConfig.get().blockLimits.put(
                                    this.blockId,
                                    VeinMinerConfig.clamp(parsed, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT)
                            );
                        }
                    } catch (Exception ignored) {}
                }
            });

            this.dmgBtn = Button.builder(Component.empty(), btn -> {
                Boolean current = VeinMinerConfig.get().getBlockDamagePerBlockOverride(this.blockId);
                boolean global = VeinMinerConfig.get().damagePerBlock;
                Boolean next;
                if (current == null) {
                    next = !global;
                } else if (current != global) {
                    next = global;
                } else {
                    next = null;
                }
                VeinMinerConfig.get().setBlockDamagePerBlockOverride(this.blockId, next);
                updateDamageButton();
            }).bounds(0, 0, 54, 20).build();
            updateDamageButton();

            this.removeBtn = Button.builder(Component.literal("Remove"), btn -> {
                VeinMinerConfig.get().blockLimits.remove(this.blockId);
                VeinMinerConfig.get().disabledBlocks.remove(this.blockId);
                VeinMinerConfig.get().setBlockDamagePerBlockOverride(this.blockId, null);
                VeinMinerScreen.this.blockList.filter(VeinMinerScreen.this.searchBox.getValue());
            }).bounds(0, 0, 44, 20).build();

            this.disableBtn = Button.builder(Component.literal(this.disabled ? "Enable" : "Disable"), btn -> {
                if (this.disabled) {
                    VeinMinerConfig.get().disabledBlocks.remove(this.blockId);
                    VeinMinerConfig.get().blockLimits.putIfAbsent(
                            this.blockId,
                            VeinMinerConfig.clamp(VeinMinerConfig.get().maxVeinSize, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT)
                    );
                } else {
                    if (!VeinMinerConfig.get().disabledBlocks.contains(this.blockId)) {
                        VeinMinerConfig.get().disabledBlocks.add(this.blockId);
                    }
                }
                VeinMinerScreen.this.blockList.filter(VeinMinerScreen.this.searchBox.getValue());
            }).bounds(0, 0, 48, 20).build();

            this.children.add(this.limitBox);
            this.children.add(this.dmgBtn);
            this.children.add(this.removeBtn);
            this.children.add(this.disableBtn);

            this.narratables.add(this.limitBox);
            this.narratables.add(this.dmgBtn);
            this.narratables.add(this.removeBtn);
            this.narratables.add(this.disableBtn);
        }

        void updateDamageButton() {
            Boolean override = VeinMinerConfig.get().getBlockDamagePerBlockOverride(this.blockId);
            boolean global = VeinMinerConfig.get().damagePerBlock;
            if (override == null) {
                this.dmgBtn.setMessage(Component.literal("Dmg:Def").withStyle(ChatFormatting.GRAY));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: Default (Global: " + (global ? "ON" : "OFF") + ")\nClick to override for this block.")));
            } else if (override) {
                this.dmgBtn.setMessage(Component.literal("Dmg:ON").withStyle(ChatFormatting.GREEN));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: ON (Override)\nCosts 1 durability per block, ignoring global.\nClick to change.")));
            } else {
                this.dmgBtn.setMessage(Component.literal("Dmg:OFF").withStyle(ChatFormatting.GOLD));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: OFF (Override)\nCosts 1 durability per vein, ignoring global.\nClick to change.")));
            }
        }

        @Override
        public void extractContent(GuiGraphicsExtractor extractor, boolean hovered) {
            int x = this.getX();
            int y = this.getY();
            int entryWidth = this.getWidth();

            if (!this.iconStack.isEmpty()) {
                extractor.item(this.iconStack, x + 2, y + 5);
            }

            int rightControlsX = x + entryWidth - 189;
            int textX = x + 22;
            int maxTextWidth = Math.max(40, rightControlsX - textX - 4);

            if (maxTextWidth != this.cachedTextWidth) {
                this.cachedTextWidth = maxTextWidth;
                this.cachedTrimmedName = VeinMinerScreen.this.font.plainSubstrByWidth(this.displayName, maxTextWidth);
                this.cachedTrimmedId = VeinMinerScreen.this.font.plainSubstrByWidth(this.blockId, maxTextWidth);
            }
            extractor.text(VeinMinerScreen.this.font, this.cachedTrimmedName, textX, y + 3, this.disabled ? 0xFFFF5555 : 0xFFFFFFFF);
            extractor.text(VeinMinerScreen.this.font, this.cachedTrimmedId, textX, y + 14, this.disabled ? 0xFFAA4444 : 0xFF999999);

            this.limitBox.setX(rightControlsX);
            this.limitBox.setY(y + 3);
            this.dmgBtn.setX(x + entryWidth - 152);
            this.dmgBtn.setY(y + 3);
            this.removeBtn.setX(x + entryWidth - 95);
            this.removeBtn.setY(y + 3);
            this.disableBtn.setX(x + entryWidth - 48);
            this.disableBtn.setY(y + 3);

            this.limitBox.extractRenderState(extractor);
            this.dmgBtn.extractRenderState(extractor);
            this.removeBtn.extractRenderState(extractor);
            this.disableBtn.extractRenderState(extractor);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return this.children;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return this.narratables;
        }
    }
}
