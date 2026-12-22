package com.treeminer.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.treeminer.TreeMinerConfig;
import com.treeminer.client.TreePreviewRenderer;
import com.treeminer.network.SaveConfigPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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

public class TreeMinerScreen extends Screen {

    private static final int DROPDOWN_ROW_HEIGHT = 11;
    private static final int MAX_DROPDOWN_ITEMS = 10;

    private Button damagePerBlockBtn;
    private Button preventToolBreakBtn;
    private Button breakLeavesBtn;
    private Button autoReplantBtn;
    private Button hugeMushroomsBtn;
    private Button separateTreesBtn;
    private Button mangroveRootsBtn;
    private Button chopModeBtn;
    private Button previewBtn;
    private Button depthPeekBtn;
    private Button activationBtn;
    private Button cutAboveBtn;
    private Button stripSilkBtn;
    private Button claimCompatBtn;
    private Button reserveBtn;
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
    private int autocompleteIndex = 0;
    private boolean isCycling = false;

    private int dropdownX;
    private int dropdownY;
    private int dropdownW;
    private int dropdownH;
    private int dropdownStartIndex;
    private int dropdownVisibleCount;

    private final String initialSnapshotJson;
    private boolean saved = false;

    public TreeMinerScreen() {
        super(Component.literal("TreeMiner Configuration"));
        TreeMinerConfig.get().normalize();
        this.initialSnapshotJson = TreeMinerConfig.get().toNetworkJson();
    }

    public static String friendlyName(String blockId) {
        return BlockRegistryCache.friendlyName(blockId);
    }

    private static String activationShortLabel(String mode) {
        if (TreeMinerConfig.ACTIVATION_SNEAK_DISABLE.equals(mode)) return "Act:NoSnk";
        if (TreeMinerConfig.ACTIVATION_ALWAYS.equals(mode)) return "Act:All";
        return "Act:Snk";
    }

    private static String nextActivationMode(String mode) {
        if (TreeMinerConfig.ACTIVATION_SNEAK_ENABLE.equals(mode)) return TreeMinerConfig.ACTIVATION_SNEAK_DISABLE;
        if (TreeMinerConfig.ACTIVATION_SNEAK_DISABLE.equals(mode)) return TreeMinerConfig.ACTIVATION_ALWAYS;
        return TreeMinerConfig.ACTIVATION_SNEAK_ENABLE;
    }

    private static String reserveShortLabel(TreeMinerConfig cfg) {
        if (cfg.durabilityReservePercent > 0) {
            return "Res:" + cfg.durabilityReservePercent + "%";
        }
        return "Res:" + cfg.durabilityReserve;
    }

    private static void cycleDurabilityReserve(TreeMinerConfig cfg) {
        if (cfg.durabilityReservePercent == 0 && cfg.durabilityReserve <= 1) {
            cfg.durabilityReserve = 5;
        } else if (cfg.durabilityReservePercent == 0 && cfg.durabilityReserve <= 5) {
            cfg.durabilityReserve = 10;
        } else if (cfg.durabilityReservePercent == 0) {
            cfg.durabilityReserve = 1;
            cfg.durabilityReservePercent = 5;
        } else if (cfg.durabilityReservePercent <= 5) {
            cfg.durabilityReservePercent = 10;
        } else {
            cfg.durabilityReserve = 1;
            cfg.durabilityReservePercent = 0;
        }
    }

    @Override
    protected void init() {
        super.init();
        TreeMinerConfig.get().normalize();
        BlockRegistryCache.refreshLanguage();
        TreeMinerConfig cfg = TreeMinerConfig.get();
        int cx = this.width / 2;

        // Compact 2-row header: 5 toggles per row (5 * 74 + 4 * 4 = 386px total, centered at cx - 193)
        int rowX = cx - 193;
        int btnW = 74;
        int gap = 4;

        this.damagePerBlockBtn = Button.builder(
                Component.literal("Dmg: " + (cfg.damagePerBlock ? "ON" : "OFF")),
                btn -> {
                    cfg.damagePerBlock = !cfg.damagePerBlock;
                    btn.setMessage(Component.literal("Dmg: " + (cfg.damagePerBlock ? "ON" : "OFF")));
                    if (this.blockList != null) this.blockList.refreshDamageButtons();
                }
        ).bounds(rowX, 8, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Damage Per Block:\nON = 1 durability per log (leaves free).\nOFF = 1 durability per whole tree.")))
                .build();
        this.addRenderableWidget(this.damagePerBlockBtn);

        this.preventToolBreakBtn = Button.builder(
                Component.literal("Safe: " + (cfg.preventToolBreak ? "ON" : "OFF")),
                btn -> {
                    cfg.preventToolBreak = !cfg.preventToolBreak;
                    btn.setMessage(Component.literal("Safe: " + (cfg.preventToolBreak ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap), 8, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Safety Net:\nStops felling when your axe reaches 1 durability.")))
                .build();
        this.addRenderableWidget(this.preventToolBreakBtn);

        this.breakLeavesBtn = Button.builder(
                Component.literal("Leaf: " + (cfg.breakLeaves ? "ON" : "OFF")),
                btn -> {
                    cfg.breakLeaves = !cfg.breakLeaves;
                    btn.setMessage(Component.literal("Leaf: " + (cfg.breakLeaves ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 2, 8, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Clear Owned Leaves:\nBreaks canopy leaves belonging to this tree at 0 axe durability.")))
                .build();
        this.addRenderableWidget(this.breakLeavesBtn);

        this.autoReplantBtn = Button.builder(
                Component.literal("Plnt: " + (cfg.autoReplant ? "ON" : "OFF")),
                btn -> {
                    cfg.autoReplant = !cfg.autoReplant;
                    btn.setMessage(Component.literal("Plnt: " + (cfg.autoReplant ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 3, 8, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Auto-Replant:\nReplants 1x1 & 2x2 saplings, fungi, Azalea, mushrooms, and waterlogged Mangrove propagules.")))
                .build();
        this.addRenderableWidget(this.autoReplantBtn);

        this.hugeMushroomsBtn = Button.builder(
                Component.literal("Mush: " + (cfg.harvestHugeMushrooms ? "ON" : "OFF")),
                btn -> {
                    cfg.harvestHugeMushrooms = !cfg.harvestHugeMushrooms;
                    btn.setMessage(Component.literal("Mush: " + (cfg.harvestHugeMushrooms ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 4, 8, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Huge Mushrooms:\nFells Giant Red & Brown Mushrooms (stem + cap) and replants matching mushrooms.")))
                .build();
        this.addRenderableWidget(this.hugeMushroomsBtn);

        this.separateTreesBtn = Button.builder(
                Component.literal("Split: " + (cfg.separateTouchingTrees ? "ON" : "OFF")),
                btn -> {
                    cfg.separateTouchingTrees = !cfg.separateTouchingTrees;
                    btn.setMessage(Component.literal("Split: " + (cfg.separateTouchingTrees ? "ON" : "OFF")));
                }
        ).bounds(rowX, 31, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Separate Touching Trees:\nWhen adjacent trees' branches touch, fells only the tree you chopped.")))
                .build();
        this.addRenderableWidget(this.separateTreesBtn);

        this.mangroveRootsBtn = Button.builder(
                Component.literal("Root: " + (cfg.clearMangroveRoots ? "ON" : "OFF")),
                btn -> {
                    cfg.clearMangroveRoots = !cfg.clearMangroveRoots;
                    btn.setMessage(Component.literal("Root: " + (cfg.clearMangroveRoots ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap), 31, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Mangrove Roots:\nAlso clears connected Mangrove prop roots beneath the trunk (0 durability, preserves water).")))
                .build();
        this.addRenderableWidget(this.mangroveRootsBtn);

        this.chopModeBtn = Button.builder(
                Component.literal(cfg.isTopDownMode() ? "Mode: Top" : "Mode: Inst"),
                btn -> {
                    cfg.chopMode = cfg.isTopDownMode() ? TreeMinerConfig.CHOP_MODE_INSTANT : TreeMinerConfig.CHOP_MODE_TOP_DOWN;
                    btn.setMessage(Component.literal(cfg.isTopDownMode() ? "Mode: Top" : "Mode: Inst"));
                }
        ).bounds(rowX + (btnW + gap) * 2, 31, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Chop Mode:\nInst = Fell the entire tree in one chop.\nTop = Pop the highest log per chop (Shift-Down style), clearing leaves & replanting on the final log.")))
                .build();
        this.addRenderableWidget(this.chopModeBtn);

        this.previewBtn = Button.builder(
                Component.literal("View: " + (cfg.showPreview ? "ON" : "OFF")),
                btn -> {
                    cfg.showPreview = !cfg.showPreview;
                    btn.setMessage(Component.literal("View: " + (cfg.showPreview ? "ON" : "OFF")));
                    if (this.depthPeekBtn != null) this.depthPeekBtn.active = cfg.showPreview;
                }
        ).bounds(rowX + (btnW + gap) * 3, 31, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Live Trunk Outline:\nHighlights the exact tree trunk (or next Top-Down log) while sneaking with an axe. Ignores houses.")))
                .build();
        this.addRenderableWidget(this.previewBtn);

        this.depthPeekBtn = Button.builder(
                Component.literal("Peek: " + (cfg.showPreviewThroughBlocks ? "ON" : "OFF")),
                btn -> {
                    cfg.showPreviewThroughBlocks = !cfg.showPreviewThroughBlocks;
                    btn.setMessage(Component.literal("Peek: " + (cfg.showPreviewThroughBlocks ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 4, 31, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Depth Peek:\nShows hidden branches inside leaves with a soft translucent outline.")))
                .build();
        this.depthPeekBtn.active = cfg.showPreview;
        this.addRenderableWidget(this.depthPeekBtn);

        this.activationBtn = Button.builder(
                Component.literal(activationShortLabel(cfg.activationMode)),
                btn -> {
                    cfg.activationMode = nextActivationMode(cfg.activationMode);
                    btn.setMessage(Component.literal(activationShortLabel(cfg.activationMode)));
                }
        ).bounds(rowX, 54, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Activation Mode:\nSnk = Hold Sneak to fell (default).\nNoSnk = Fell normally; hold Sneak for 1 log.\nAll = Always fell trees (optional keybind also works).")))
                .build();
        this.addRenderableWidget(this.activationBtn);

        this.cutAboveBtn = Button.builder(
                Component.literal("Stmp: " + (cfg.cutAboveOnly ? "ON" : "OFF")),
                btn -> {
                    cfg.cutAboveOnly = !cfg.cutAboveOnly;
                    btn.setMessage(Component.literal("Stmp: " + (cfg.cutAboveOnly ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap), 54, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Stump-Preserving (Above Cut):\nON = Only fells logs at or above the cut block, preserving stumps & treehouse bases.")))
                .build();
        this.addRenderableWidget(this.cutAboveBtn);

        this.stripSilkBtn = Button.builder(
                Component.literal("NoSlk: " + (cfg.stripSilkTouchOnLeaves ? "ON" : "OFF")),
                btn -> {
                    cfg.stripSilkTouchOnLeaves = !cfg.stripSilkTouchOnLeaves;
                    btn.setMessage(Component.literal("NoSlk: " + (cfg.stripSilkTouchOnLeaves ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 2, 54, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Strip Silk Touch on Leaves:\nON = Silk Touch axes still drop saplings & apples from leaves so auto-replant stays supplied.")))
                .build();
        this.addRenderableWidget(this.stripSilkBtn);

        this.claimCompatBtn = Button.builder(
                Component.literal("Clm: " + (cfg.fireBreakEventsPerBlock ? "ON" : "OFF")),
                btn -> {
                    cfg.fireBreakEventsPerBlock = !cfg.fireBreakEventsPerBlock;
                    btn.setMessage(Component.literal("Clm: " + (cfg.fireBreakEventsPerBlock ? "ON" : "OFF")));
                }
        ).bounds(rowX + (btnW + gap) * 3, 54, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Claim Protection Events:\nON = Fires per-block break checks for claim mods (FTB Chunks / OpenPAC / Flan).\nOFF = Fastest direct chunk felling.")))
                .build();
        this.addRenderableWidget(this.claimCompatBtn);

        this.reserveBtn = Button.builder(
                Component.literal(reserveShortLabel(cfg)),
                btn -> {
                    cycleDurabilityReserve(cfg);
                    btn.setMessage(Component.literal(reserveShortLabel(cfg)));
                }
        ).bounds(rowX + (btnW + gap) * 4, 54, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("Safety Net Reserve:\nMinimum axe durability kept before stopping.\nCycles: 1, 5, 10, 5%, 10%.")))
                .build();
        this.addRenderableWidget(this.reserveBtn);

        this.searchBox = new EditBox(this.font, cx - 150, 78, 300, 18, Component.literal("Search Blocks"));
        this.searchBox.setHint(Component.literal("Search blocks..."));
        this.searchBox.setResponder(text -> this.blockList.filter(text));
        this.addRenderableWidget(this.searchBox);

        this.blockList = new BlockList(this.minecraft, this.width, Math.max(40, this.height - 196), 100, 30);
        this.addRenderableWidget(this.blockList);
        this.blockList.filter("");

        this.addBlockBox = new EditBox(this.font, cx - 150, this.height - 90, 200, 20, Component.literal("Block ID"));
        this.addBlockBox.setMaxLength(128);
        this.addBlockBox.setHint(Component.literal("Add block ID (Tab to autocomplete)..."));
        this.addBlockBox.setResponder(this::updateAutocomplete);
        this.addRenderableWidget(this.addBlockBox);

        this.addBlockBtn = Button.builder(Component.literal("Add"), btn -> {
            addBlockFromBox();
        }).bounds(cx + 60, this.height - 90, 90, 20).build();
        this.addRenderableWidget(this.addBlockBtn);

        this.globalLimitBox = new EditBox(this.font, cx - 105, this.height - 65, 40, 20, Component.literal("Limit"));
        this.globalLimitBox.setValue(String.valueOf(cfg.maxTreeSize));
        this.globalLimitBox.setResponder(val -> {
            if (this.setDefaultBtn != null) {
                this.setDefaultBtn.setMessage(Component.literal("Set Default"));
            }
        });
        this.addRenderableWidget(this.globalLimitBox);

        this.setDefaultBtn = Button.builder(Component.literal("Set Default"), btn -> {
            try {
                int clamped = TreeMinerConfig.clampLimit(Integer.parseInt(this.globalLimitBox.getValue().trim()));
                TreeMinerConfig.get().maxTreeSize = clamped;
                this.globalLimitBox.setValue(String.valueOf(clamped));
                btn.setMessage(Component.literal("Saved!"));
            } catch (Exception ignored) {}
        }).bounds(cx - 60, this.height - 65, 80, 20).build();
        this.addRenderableWidget(this.setDefaultBtn);

        this.applyAllBtn = Button.builder(Component.literal("Apply to All"), btn -> {
            try {
                int limit = TreeMinerConfig.clampLimit(Integer.parseInt(this.globalLimitBox.getValue().trim()));
                this.globalLimitBox.setValue(String.valueOf(limit));
                for (String blockId : TreeMinerConfig.get().blockLimits.keySet()) {
                    TreeMinerConfig.get().blockLimits.put(blockId, limit);
                }
                this.blockList.filter(this.searchBox.getValue());
            } catch (Exception ignored) {}
        }).bounds(cx + 25, this.height - 65, 80, 20).build();
        this.addRenderableWidget(this.applyAllBtn);

        this.saveAndCloseBtn = Button.builder(Component.literal("Save & Close"), btn -> {
            this.saved = true;
            TreeMinerConfig.get().normalize();
            TreePreviewRenderer.invalidate();
            if (this.minecraft != null && this.minecraft.getConnection() != null) {
                ClientPlayNetworking.send(new SaveConfigPayload(TreeMinerConfig.get().toNetworkJson()));
            }
            if (this.minecraft != null) {
                this.minecraft.setScreenAndShow(null);
            }
        }).bounds(cx - 150, this.height - 35, 300, 20).build();
        this.addRenderableWidget(this.saveAndCloseBtn);
    }

    private void updateAutocomplete(String rawFilter) {
        if (this.isCycling) return;

        this.autocompleteMatches.clear();
        this.autocompleteIndex = 0;
        this.currentSuggestion = "";
        this.addBlockBox.setSuggestion("");

        String filter = rawFilter.trim().toLowerCase(Locale.ROOT);
        if (filter.isEmpty()) return;

        String[] allIds = BlockRegistryCache.getSortedNonAirBlockIds();
        String mcPrefix = "minecraft:" + filter;
        List<String> containsMatches = new ArrayList<>();

        for (int i = 0; i < allIds.length; i++) {
            String fullId = allIds[i];
            if (fullId.startsWith(filter) || fullId.startsWith(mcPrefix)) {
                this.autocompleteMatches.add(fullId);
            } else if (fullId.contains(filter)) {
                containsMatches.add(fullId);
            }
        }
        this.autocompleteMatches.addAll(containsMatches);

        if (!this.autocompleteMatches.isEmpty()) {
            String match = this.autocompleteMatches.get(0);
            String rawLower = rawFilter.toLowerCase(Locale.ROOT);
            if (match.startsWith(rawLower)) {
                this.currentSuggestion = match.substring(rawLower.length());
                this.addBlockBox.setSuggestion(this.currentSuggestion);
            } else if (match.startsWith("minecraft:" + rawLower)) {
                this.currentSuggestion = match.substring(("minecraft:" + rawLower).length());
                this.addBlockBox.setSuggestion(this.currentSuggestion);
            } else {
                this.currentSuggestion = "";
                this.addBlockBox.setSuggestion(" -> " + match);
            }
        }
    }

    private String resolveInputToBlockId(String raw) {
        String exactNormalized = TreeMinerConfig.normalizeBlockId(raw);
        Identifier exactLoc = Identifier.tryParse(exactNormalized);
        if (exactLoc != null && BuiltInRegistries.BLOCK.containsKey(exactLoc)) {
            return exactLoc.toString();
        }

        if (this.currentSuggestion != null && !this.currentSuggestion.isEmpty()) {
            String suggested = TreeMinerConfig.normalizeBlockId(raw + this.currentSuggestion);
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

        String blockId = resolveInputToBlockId(raw);
        if (blockId != null && !BlockRegistryCache.isAirBlockId(blockId)) {
            TreeMinerConfig.get().blockLimits.put(blockId, TreeMinerConfig.clampLimit(TreeMinerConfig.get().maxTreeSize));
            TreeMinerConfig.get().disabledBlocks.remove(blockId);
            this.isCycling = true;
            this.addBlockBox.setValue("");
            this.addBlockBox.setSuggestion("");
            this.isCycling = false;
            this.currentSuggestion = "";
            this.autocompleteMatches.clear();
            this.autocompleteIndex = 0;
            this.blockList.filter(this.searchBox.getValue());
        }
    }

    private boolean isAutocompleteDropdownVisible() {
        return this.addBlockBox != null && this.addBlockBox.isFocused() && !this.autocompleteMatches.isEmpty();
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
        if (this.addBlockBox.isFocused()) {
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                addBlockFromBox();
                return true;
            }
            if (keyCode == InputConstants.KEY_TAB) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.isCycling = true;
                    String match = this.autocompleteMatches.get(this.autocompleteIndex);
                    if (this.addBlockBox.getValue().equals(match)) {
                        this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                        match = this.autocompleteMatches.get(this.autocompleteIndex);
                    }
                    this.addBlockBox.setValue(match);
                    this.currentSuggestion = "";
                    this.addBlockBox.setSuggestion("");
                    this.isCycling = false;
                }
                return true;
            }
            if (keyCode == InputConstants.KEY_DOWN) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                    this.isCycling = true;
                    this.addBlockBox.setValue(this.autocompleteMatches.get(this.autocompleteIndex));
                    this.currentSuggestion = "";
                    this.addBlockBox.setSuggestion("");
                    this.isCycling = false;
                    return true;
                }
            }
            if (keyCode == InputConstants.KEY_UP) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.autocompleteIndex = (this.autocompleteIndex - 1 + this.autocompleteMatches.size()) % this.autocompleteMatches.size();
                    this.isCycling = true;
                    this.addBlockBox.setValue(this.autocompleteMatches.get(this.autocompleteIndex));
                    this.currentSuggestion = "";
                    this.addBlockBox.setSuggestion("");
                    this.isCycling = false;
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
                        this.isCycling = true;
                        this.addBlockBox.setValue(picked);
                        this.addBlockBox.setSuggestion("");
                        this.isCycling = false;
                        this.currentSuggestion = "";
                        this.autocompleteMatches.clear();
                        this.autocompleteIndex = 0;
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
    public void onClose() {
        rollbackIfUnsaved();
        super.onClose();
    }

    @Override
    public void removed() {
        rollbackIfUnsaved();
        super.removed();
    }

    private void rollbackIfUnsaved() {
        if (!this.saved) {
            this.saved = true;
            TreeMinerConfig.get().applyFromServerJson(this.initialSnapshotJson);
            TreePreviewRenderer.invalidate();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        super.extractRenderState(extractor);

        int mouseX = extractor.mouseX();
        int mouseY = extractor.mouseY();

        if (isAutocompleteDropdownVisible()) {
            computeDropdownBounds();
            extractor.nextStratum();
            extractor.fill(this.dropdownX, this.dropdownY, this.dropdownX + this.dropdownW, this.dropdownY + this.dropdownH, 0xE6101010);
            extractor.outline(this.dropdownX, this.dropdownY, this.dropdownW, this.dropdownH, 0xFF888888);

            for (int i = 0; i < this.dropdownVisibleCount; i++) {
                int index = this.dropdownStartIndex + i;
                if (index >= this.autocompleteMatches.size()) break;

                String match = this.autocompleteMatches.get(index);
                int rowY = this.dropdownY + 2 + i * DROPDOWN_ROW_HEIGHT;
                boolean rowHovered = mouseX >= this.dropdownX && mouseX < this.dropdownX + this.dropdownW
                        && mouseY >= rowY && mouseY < rowY + DROPDOWN_ROW_HEIGHT;

                if (rowHovered) {
                    extractor.fill(this.dropdownX + 1, rowY, this.dropdownX + this.dropdownW - 1, rowY + DROPDOWN_ROW_HEIGHT, 0x55FFFFFF);
                } else if (index == this.autocompleteIndex) {
                    extractor.fill(this.dropdownX + 1, rowY, this.dropdownX + this.dropdownW - 1, rowY + DROPDOWN_ROW_HEIGHT, 0x33FFFF00);
                }

                int color = (index == this.autocompleteIndex || rowHovered) ? 0xFFFFFF55 : 0xFFCCCCCC;
                String clipped = this.font.plainSubstrByWidth(match, this.dropdownW - 8);
                extractor.text(this.font, clipped, this.dropdownX + 4, rowY + 1, color);
            }
        }

        int cx = this.width / 2;
        extractor.text(this.font, "Limit:", cx - 145, this.height - 59, 0xFFFFFFFF);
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
            TreeMinerConfig cfg = TreeMinerConfig.get();
            for (Map.Entry<String, Integer> entry : cfg.blockLimits.entrySet()) {
                String id = entry.getKey();
                if (q.isEmpty() || id.toLowerCase(Locale.ROOT).contains(q)
                        || BlockRegistryCache.friendlyName(id).toLowerCase(Locale.ROOT).contains(q)) {
                    boolean isDisabled = cfg.disabledBlocks.contains(id);
                    this.addEntry(new BlockEntry(id, entry.getValue(), isDisabled));
                }
            }
            for (String disabled : cfg.disabledBlocks) {
                if (!cfg.blockLimits.containsKey(disabled)) {
                    if (q.isEmpty() || disabled.toLowerCase(Locale.ROOT).contains(q)
                            || BlockRegistryCache.friendlyName(disabled).toLowerCase(Locale.ROOT).contains(q)) {
                        this.addEntry(new BlockEntry(disabled, cfg.maxTreeSize, true));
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
        private final List<GuiEventListener> children = new ArrayList<>();
        private final List<NarratableEntry> narratables = new ArrayList<>();

        public BlockEntry(String blockId, int limit, boolean disabled) {
            this.blockId = blockId;
            this.disabled = disabled;
            this.displayName = BlockRegistryCache.friendlyName(blockId);
            this.iconStack = BlockRegistryCache.iconFor(blockId);

            this.limitBox = new EditBox(TreeMinerScreen.this.font, 0, 0, 34, 20, Component.literal("Limit"));
            this.limitBox.setValue(disabled ? "-" : String.valueOf(TreeMinerConfig.clampLimit(limit)));
            if (disabled) this.limitBox.setEditable(false);
            this.limitBox.setResponder(val -> {
                if (!this.disabled) {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        if (parsed >= TreeMinerConfig.MIN_LIMIT && parsed <= TreeMinerConfig.MAX_LIMIT) {
                            TreeMinerConfig.get().blockLimits.put(this.blockId, parsed);
                        }
                    } catch (Exception ignored) {}
                }
            });

            this.dmgBtn = Button.builder(Component.empty(), btn -> {
                Boolean current = TreeMinerConfig.get().getBlockDamagePerBlockOverride(this.blockId);
                boolean global = TreeMinerConfig.get().damagePerBlock;
                Boolean next;
                if (current == null) {
                    next = !global;
                } else if (current != global) {
                    next = global;
                } else {
                    next = null;
                }
                TreeMinerConfig.get().setBlockDamagePerBlockOverride(this.blockId, next);
                updateDamageButton();
            }).bounds(0, 0, 54, 20).build();
            updateDamageButton();

            this.removeBtn = Button.builder(Component.literal("Remove"), btn -> {
                TreeMinerConfig.get().blockLimits.remove(this.blockId);
                TreeMinerConfig.get().disabledBlocks.remove(this.blockId);
                TreeMinerConfig.get().setBlockDamagePerBlockOverride(this.blockId, null);
                TreeMinerScreen.this.blockList.filter(TreeMinerScreen.this.searchBox.getValue());
            }).bounds(0, 0, 44, 20).build();

            this.disableBtn = Button.builder(Component.literal(this.disabled ? "Enable" : "Disable"), btn -> {
                if (this.disabled) {
                    TreeMinerConfig.get().disabledBlocks.remove(this.blockId);
                    TreeMinerConfig.get().blockLimits.putIfAbsent(this.blockId, TreeMinerConfig.clampLimit(TreeMinerConfig.get().maxTreeSize));
                } else {
                    TreeMinerConfig.get().disabledBlocks.add(this.blockId);
                }
                TreeMinerScreen.this.blockList.filter(TreeMinerScreen.this.searchBox.getValue());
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
            Boolean override = TreeMinerConfig.get().getBlockDamagePerBlockOverride(this.blockId);
            boolean global = TreeMinerConfig.get().damagePerBlock;
            if (override == null) {
                this.dmgBtn.setMessage(Component.literal("Dmg:Def").withStyle(ChatFormatting.GRAY));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: Default (Global: " + (global ? "ON" : "OFF") + ")\nClick to override for this block.")));
            } else if (override) {
                this.dmgBtn.setMessage(Component.literal("Dmg:ON").withStyle(ChatFormatting.GREEN));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: ON (Override)\nCosts 1 durability per log/block (leaves free), ignoring global.\nClick to change.")));
            } else {
                this.dmgBtn.setMessage(Component.literal("Dmg:OFF").withStyle(ChatFormatting.GOLD));
                this.dmgBtn.setTooltip(Tooltip.create(Component.literal(
                        "Dmg Per Block: OFF (Override)\nCosts 1 durability per tree/vein, ignoring global.\nClick to change.")));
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

            String trimmedName = TreeMinerScreen.this.font.plainSubstrByWidth(this.displayName, maxTextWidth);
            String trimmedId = TreeMinerScreen.this.font.plainSubstrByWidth(this.blockId, maxTextWidth);
            extractor.text(TreeMinerScreen.this.font, trimmedName, textX, y + 3, this.disabled ? 0xFFFF5555 : 0xFFFFFFFF);
            extractor.text(TreeMinerScreen.this.font, trimmedId, textX, y + 14, this.disabled ? 0xFFAA4444 : 0xFF999999);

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
