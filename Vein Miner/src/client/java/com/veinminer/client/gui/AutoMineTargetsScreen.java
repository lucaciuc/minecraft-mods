package com.veinminer.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.veinminer.VeinMinerConfig;
import com.veinminer.network.SaveConfigPayload;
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

public class AutoMineTargetsScreen extends Screen {

    private static final int ITEM_HEIGHT = 28;
    private static final int DROPDOWN_ROW_HEIGHT = 11;
    private static final int MAX_DROPDOWN_ITEMS = 10;

    private final Screen parent;

    private EditBox searchBox;
    private Button selectAllBtn;
    private Button clearAllBtn;
    private TargetList targetList;

    private Button addCustomToggleBtn;
    private EditBox customBlockBox;
    private Button confirmAddBtn;
    private Button cancelAddBtn;
    private Button doneBtn;

    private String searchQuery = "";
    private boolean addingCustomBlock = false;
    private String customBlockInput = "";
    private boolean pendingFocusCustomBox = false;

    private String statusMessage = "";
    private int statusColor = 0xFF55FF55;
    private long statusExpiresAtMs = 0L;

    private final List<String> autocompleteMatches = new ArrayList<>();
    private final List<String> cachedDropdownLabels = new ArrayList<>();
    private int cachedDropdownLabelWidth = -1;
    private int autocompleteIndex = 0;
    private String currentSuggestion = "";
    private boolean isCycling = false;
    private int cachedHeaderCount = -1;
    private Component cachedHeaderComponent = Component.empty();

    // Cached dropdown bounds for matching render and mouse hit-testing
    private int dropdownX;
    private int dropdownY;
    private int dropdownW;
    private int dropdownH;
    private int dropdownStartIndex;
    private int dropdownVisibleCount;

    private int panelWidth;

    public AutoMineTargetsScreen(Screen parent) {
        super(Component.literal("Automine Targets"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        VeinMinerConfig.get().normalize();
        BlockRegistryCache.refreshLanguage();

        int cx = this.width / 2;
        this.panelWidth = Math.min(340, this.width - 24);
        int left = cx - this.panelWidth / 2;

        int gap = 4;
        int selectAllW = 66;
        int clearAllW = 60;
        int searchW = Math.max(80, this.panelWidth - selectAllW - clearAllW - gap * 2);

        this.searchBox = new EditBox(this.font, left, 24, searchW, 20, Component.literal("Search Targets"));
        this.searchBox.setHint(Component.literal("Search ores or blocks..."));
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setResponder(text -> {
            this.searchQuery = text;
            this.rebuildList(false, null);
        });
        this.addRenderableWidget(this.searchBox);

        this.selectAllBtn = Button.builder(Component.literal("Select All"), btn -> {
            for (TargetEntry entry : this.targetList.children()) {
                VeinMinerConfig.get().setAutoMineTargetEnabled(entry.blockId, true);
                entry.refreshState();
            }
            setStatus("Selected all shown blocks", 0xFF55FF55);
        }).bounds(left + searchW + gap, 24, selectAllW, 20).build();
        this.addRenderableWidget(this.selectAllBtn);

        this.clearAllBtn = Button.builder(Component.literal("Clear All"), btn -> {
            if (this.searchQuery.trim().isEmpty()) {
                VeinMinerConfig.get().autoMineTargets.clear();
                VeinMinerConfig.get().autoMineTarget = "";
                for (TargetEntry entry : this.targetList.children()) {
                    entry.refreshState();
                }
                setStatus("Cleared all selected targets", 0xFFFFAA55);
            } else {
                for (TargetEntry entry : this.targetList.children()) {
                    VeinMinerConfig.get().setAutoMineTargetEnabled(entry.blockId, false);
                    entry.refreshState();
                }
                setStatus("Unselected all shown blocks", 0xFFFFAA55);
            }
        }).bounds(left + searchW + gap + selectAllW + gap, 24, clearAllW, 20).build();
        this.addRenderableWidget(this.clearAllBtn);

        int listTop = 50;
        int listHeight = Math.max(40, this.height - 118);
        this.targetList = new TargetList(this.minecraft, this.width, listHeight, listTop, ITEM_HEIGHT);
        this.addRenderableWidget(this.targetList);

        int addRowY = this.height - 52;
        this.addCustomToggleBtn = Button.builder(Component.literal("+ Add Custom Block"), btn -> {
            openAddCustomBar();
        }).bounds(left, addRowY, this.panelWidth, 20).build();
        this.addRenderableWidget(this.addCustomToggleBtn);

        int addBtnW = 50;
        int cancelBtnW = 54;
        int customBoxW = Math.max(80, this.panelWidth - addBtnW - cancelBtnW - gap * 2);

        this.customBlockBox = new EditBox(this.font, left, addRowY, customBoxW, 20, Component.literal("Custom Block ID"));
        this.customBlockBox.setMaxLength(128);
        this.customBlockBox.setHint(Component.literal("Block ID (e.g. obsidian)..."));
        this.customBlockBox.setValue(this.customBlockInput);
        this.customBlockBox.setResponder(this::updateAutocomplete);
        this.addRenderableWidget(this.customBlockBox);

        this.confirmAddBtn = Button.builder(Component.literal("Add"), btn -> {
            addCustomBlockFromBox();
        }).bounds(left + customBoxW + gap, addRowY, addBtnW, 20).build();
        this.addRenderableWidget(this.confirmAddBtn);

        this.cancelAddBtn = Button.builder(Component.literal("Cancel"), btn -> {
            closeAddCustomBar();
        }).bounds(left + customBoxW + gap + addBtnW + gap, addRowY, cancelBtnW, 20).build();
        this.addRenderableWidget(this.cancelAddBtn);

        this.doneBtn = Button.builder(Component.literal("Done"), btn -> {
            saveAndReturn();
        }).bounds(cx - 100, this.height - 26, 200, 20).build();
        this.addRenderableWidget(this.doneBtn);

        updateAddCustomVisibility();
        if (this.addingCustomBlock) {
            this.setFocused(this.customBlockBox);
            this.customBlockBox.setFocused(true);
            updateAutocomplete(this.customBlockBox.getValue());
        }

        rebuildList(false, null);
    }

    private void openAddCustomBar() {
        this.addingCustomBlock = true;
        this.pendingFocusCustomBox = true;
        this.searchBox.setFocused(false);
        updateAddCustomVisibility();
        this.setFocused(this.customBlockBox);
        this.customBlockBox.setFocused(true);
        updateAutocomplete(this.customBlockBox.getValue());
    }

    private void closeAddCustomBar() {
        this.addingCustomBlock = false;
        this.customBlockInput = "";
        this.isCycling = true;
        this.customBlockBox.setValue("");
        this.customBlockBox.setSuggestion("");
        this.isCycling = false;
        clearAutocomplete();
        this.customBlockBox.setFocused(false);
        updateAddCustomVisibility();
    }

    private void updateAddCustomVisibility() {
        this.addCustomToggleBtn.setVisible(!this.addingCustomBlock);
        this.addCustomToggleBtn.active = !this.addingCustomBlock;
        this.customBlockBox.setVisible(this.addingCustomBlock);
        this.customBlockBox.active = this.addingCustomBlock;
        this.confirmAddBtn.setVisible(this.addingCustomBlock);
        this.confirmAddBtn.active = this.addingCustomBlock;
        this.cancelAddBtn.setVisible(this.addingCustomBlock);
        this.cancelAddBtn.active = this.addingCustomBlock;
    }

    private void setStatus(String message, int color) {
        this.statusMessage = message;
        this.statusColor = color;
        this.statusExpiresAtMs = System.currentTimeMillis() + 3500L;
    }

    private void clearAutocomplete() {
        this.autocompleteMatches.clear();
        this.cachedDropdownLabels.clear();
        this.cachedDropdownLabelWidth = -1;
        this.autocompleteIndex = 0;
        this.currentSuggestion = "";
    }

    private void updateAutocomplete(String rawInput) {
        if (this.isCycling) return;

        this.customBlockInput = rawInput;
        clearAutocomplete();
        this.customBlockBox.setSuggestion("");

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
                this.customBlockBox.setSuggestion(this.currentSuggestion);
            } else if (match.startsWith("minecraft:" + rawLower)) {
                this.currentSuggestion = match.substring(("minecraft:" + rawLower).length());
                this.customBlockBox.setSuggestion(this.currentSuggestion);
            } else {
                this.currentSuggestion = "";
                this.customBlockBox.setSuggestion(" -> " + match);
            }
        }
    }

    private void addCustomBlockFromBox() {
        String raw = this.customBlockBox.getValue().trim();
        if (raw.isEmpty()) return;

        String resolvedId = resolveInputToBlockId(raw);
        if (resolvedId == null) {
            setStatus("Unknown block ID: " + raw, 0xFFFF5555);
            return;
        }
        if (BlockRegistryCache.isAirBlockId(resolvedId)) {
            setStatus("Cannot automine air blocks", 0xFFFF5555);
            return;
        }

        VeinMinerConfig config = VeinMinerConfig.get();
        boolean isDefault = VeinMinerConfig.isDefaultOre(resolvedId);
        boolean alreadyCustom = config.autoMineCustomBlocks.contains(resolvedId);

        if (isDefault) {
            config.setAutoMineTargetEnabled(resolvedId, true);
            setStatus("Enabled ore: " + friendlyName(resolvedId), 0xFF55FF55);
        } else if (alreadyCustom) {
            config.setAutoMineTargetEnabled(resolvedId, true);
            setStatus("Enabled custom block: " + friendlyName(resolvedId), 0xFF55FF55);
        } else {
            config.addCustomAutoMineBlock(resolvedId);
            setStatus("Added custom block: " + friendlyName(resolvedId), 0xFF55FF55);
        }

        this.isCycling = true;
        this.customBlockBox.setValue("");
        this.customBlockBox.setSuggestion("");
        this.customBlockInput = "";
        this.isCycling = false;
        clearAutocomplete();

        // Clear search filter if it would hide the newly added block
        if (!this.searchQuery.trim().isEmpty() && !matchesSearch(resolvedId, !isDefault, this.searchQuery)) {
            this.searchQuery = "";
            this.searchBox.setValue("");
        }

        rebuildList(false, resolvedId);
        this.pendingFocusCustomBox = true;
        this.setFocused(this.customBlockBox);
        this.customBlockBox.setFocused(true);
    }

    private String resolveInputToBlockId(String raw) {
        // 1. Exact block ID match (with or without minecraft: namespace)
        String exactNormalized = VeinMinerConfig.normalizeBlockId(raw);
        Identifier exactLoc = Identifier.tryParse(exactNormalized);
        if (exactLoc != null && BuiltInRegistries.BLOCK.containsKey(exactLoc)) {
            return exactLoc.toString();
        }

        // 2. Inline suffix completion
        if (this.currentSuggestion != null && !this.currentSuggestion.isEmpty()) {
            String suggested = VeinMinerConfig.normalizeBlockId(raw + this.currentSuggestion);
            Identifier sugLoc = Identifier.tryParse(suggested);
            if (sugLoc != null && BuiltInRegistries.BLOCK.containsKey(sugLoc)) {
                return sugLoc.toString();
            }
        }

        // 3. Currently highlighted autocomplete dropdown entry
        if (!this.autocompleteMatches.isEmpty() && this.autocompleteIndex >= 0 && this.autocompleteIndex < this.autocompleteMatches.size()) {
            String match = this.autocompleteMatches.get(this.autocompleteIndex);
            Identifier matchLoc = Identifier.tryParse(match);
            if (matchLoc != null && BuiltInRegistries.BLOCK.containsKey(matchLoc)) {
                return matchLoc.toString();
            }
        }

        return null;
    }

    private void rebuildList(boolean preserveScroll, String scrollToBlockId) {
        double prevScroll = this.targetList.scrollAmount();
        this.targetList.clearAll();

        VeinMinerConfig config = VeinMinerConfig.get();
        List<String> defaultOres = VeinMinerConfig.getDefaultOreIds();
        String query = this.searchQuery;

        int scrollIndex = -1;
        int currentIndex = 0;

        for (String oreId : defaultOres) {
            if (matchesSearch(oreId, false, query)) {
                this.targetList.addTargetEntry(new TargetEntry(oreId, false));
                if (oreId.equals(scrollToBlockId)) {
                    scrollIndex = currentIndex;
                }
                currentIndex++;
            }
        }

        for (String customId : config.autoMineCustomBlocks) {
            if (VeinMinerConfig.isDefaultOre(customId)) continue;
            if (matchesSearch(customId, true, query)) {
                this.targetList.addTargetEntry(new TargetEntry(customId, true));
                if (customId.equals(scrollToBlockId)) {
                    scrollIndex = currentIndex;
                }
                currentIndex++;
            }
        }

        if (scrollIndex >= 0) {
            double targetY = scrollIndex * (double) ITEM_HEIGHT;
            this.targetList.setScrollAmount(Math.max(0.0, targetY - ITEM_HEIGHT));
        } else if (preserveScroll) {
            this.targetList.setScrollAmount(prevScroll);
        } else {
            this.targetList.setScrollAmount(0.0);
        }
        this.targetList.refreshScrollAmount();
    }

    private static boolean matchesSearch(String blockId, boolean isCustom, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (blockId.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (friendlyName(blockId).toLowerCase(Locale.ROOT).contains(q)) return true;
        return isCustom && "custom".contains(q);
    }

    public static String friendlyName(String blockId) {
        return BlockRegistryCache.friendlyName(blockId);
    }

    private boolean isAutocompleteDropdownVisible() {
        return this.addingCustomBlock
                && this.customBlockBox != null
                && this.customBlockBox.isFocused()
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
        this.dropdownW = Math.max(this.customBlockBox.getWidth(), Math.min(this.panelWidth, 260));
        this.dropdownH = maxItems * DROPDOWN_ROW_HEIGHT + 4;
        this.dropdownX = this.customBlockBox.getX();
        this.dropdownY = Math.max(4, this.customBlockBox.getY() - 4 - this.dropdownH);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();

        if (keyCode == InputConstants.KEY_ESCAPE && this.addingCustomBlock) {
            closeAddCustomBar();
            return true;
        }

        if (this.addingCustomBlock && this.customBlockBox != null && this.customBlockBox.isFocused()) {
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                addCustomBlockFromBox();
                return true;
            }
            if (keyCode == InputConstants.KEY_TAB) {
                if (!this.autocompleteMatches.isEmpty()) {
                    this.isCycling = true;
                    String match = this.autocompleteMatches.get(this.autocompleteIndex);
                    if (this.customBlockBox.getValue().equals(match)) {
                        this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                        match = this.autocompleteMatches.get(this.autocompleteIndex);
                    }
                    this.customBlockBox.setValue(match);
                    this.customBlockInput = match;
                    this.currentSuggestion = "";
                    this.customBlockBox.setSuggestion("");
                    this.isCycling = false;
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

    private void applyAutocompleteSelection(String match) {
        this.isCycling = true;
        this.customBlockBox.setValue(match);
        this.customBlockInput = match;
        this.currentSuggestion = "";
        this.customBlockBox.setSuggestion("");
        this.isCycling = false;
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
                        this.setFocused(this.customBlockBox);
                        this.customBlockBox.setFocused(true);
                        if (doubleClick) {
                            addCustomBlockFromBox();
                        }
                    }
                }
                return true;
            }
        }

        this.pendingFocusCustomBox = false;
        boolean handled = super.mouseClicked(event, doubleClick);
        if (this.pendingFocusCustomBox && this.addingCustomBlock) {
            this.pendingFocusCustomBox = false;
            this.setFocused(this.customBlockBox);
            this.customBlockBox.setFocused(true);
        }
        return handled;
    }

    @Override
    public void onClose() {
        saveAndReturn();
    }

    private void saveAndReturn() {
        VeinMinerConfig.get().normalize();
        BlockRegistryCache.refreshLanguage();
        if (this.minecraft != null) {
            if (this.minecraft.getConnection() != null) {
                ClientPlayNetworking.send(new SaveConfigPayload(VeinMinerConfig.get().toNetworkJson()));
            }
            if (this.parent instanceof VeinMinerScreen veinScreen) {
                veinScreen.refreshSavedSnapshot();
            }
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        super.extractRenderState(extractor);

        int mouseX = extractor.mouseX();
        int mouseY = extractor.mouseY();
        int cx = this.width / 2;
        int selectedCount = VeinMinerConfig.get().autoMineTargets.size();
        if (selectedCount != this.cachedHeaderCount) {
            this.cachedHeaderCount = selectedCount;
            this.cachedHeaderComponent = Component.literal("Automine Targets ")
                    .append(Component.literal("(" + selectedCount + " selected)")
                            .withStyle(selectedCount > 0 ? ChatFormatting.GREEN : ChatFormatting.GOLD));
        }
        extractor.centeredText(this.font, this.cachedHeaderComponent, cx, 8, 0xFFFFFFFF);

        if (!this.statusMessage.isEmpty()) {
            if (System.currentTimeMillis() > this.statusExpiresAtMs) {
                this.statusMessage = "";
            } else {
                extractor.centeredText(this.font, this.statusMessage, cx, this.height - 64, this.statusColor);
            }
        }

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

    class TargetList extends ContainerObjectSelectionList<TargetEntry> {
        public TargetList(Minecraft client, int width, int height, int y, int itemHeight) {
            super(client, width, height, y, itemHeight);
        }

        public void clearAll() {
            this.clearEntries();
        }

        public void addTargetEntry(TargetEntry entry) {
            this.addEntry(entry);
        }

        @Override
        public int getRowWidth() {
            return AutoMineTargetsScreen.this.panelWidth;
        }

        @Override
        protected int scrollBarX() {
            return this.width / 2 + AutoMineTargetsScreen.this.panelWidth / 2 + 6;
        }
    }

    class TargetEntry extends ContainerObjectSelectionList.Entry<TargetEntry> {
        final String blockId;
        private final boolean custom;
        private final String displayName;
        private final ItemStack iconStack;
        private final EditBox limitBox;
        private final Button toggleBtn;
        private final Button removeBtn;
        private final List<GuiEventListener> children = new ArrayList<>();
        private final List<NarratableEntry> narratables = new ArrayList<>();
        private boolean selected;
        private int cachedTextWidth = -1;
        private String cachedTrimmedName = "";
        private int cachedTrimmedNameW = 0;
        private String cachedTrimmedId = "";

        public TargetEntry(String blockId, boolean custom) {
            this.blockId = blockId;
            this.custom = custom;
            this.selected = VeinMinerConfig.get().isAutoMineTarget(blockId);
            this.displayName = BlockRegistryCache.friendlyName(blockId);
            this.iconStack = BlockRegistryCache.iconFor(blockId);

            int globalCap = VeinMinerConfig.get().autoMineMaxBlocks;
            Integer targetCap = VeinMinerConfig.get().getAutoMineTargetLimit(blockId);
            this.limitBox = new EditBox(AutoMineTargetsScreen.this.font, 0, 0, 40, 20, Component.literal("Max"));
            this.limitBox.setMaxLength(4);
            this.limitBox.setHint(Component.literal(globalCap > 0 ? String.valueOf(globalCap) : "All"));
            this.limitBox.setValue(targetCap != null ? String.valueOf(targetCap) : "");
            this.limitBox.setTooltip(Tooltip.create(Component.literal(
                    "Max blocks Automine breaks for " + this.displayName
                            + ".\nLeave blank for default (" + (globalCap > 0 ? "Global: " + globalCap : "All") + ").")));
            this.limitBox.setResponder(val -> {
                String trimmed = val.trim();
                if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("all")) {
                    VeinMinerConfig.get().setAutoMineTargetLimit(this.blockId, null);
                    return;
                }
                try {
                    int parsed = Integer.parseInt(trimmed);
                    VeinMinerConfig.get().setAutoMineTargetLimit(this.blockId, parsed > 0 ? parsed : null);
                } catch (NumberFormatException ignored) {}
            });
            this.children.add(this.limitBox);
            this.narratables.add(this.limitBox);

            this.toggleBtn = Button.builder(toggleLabel(this.selected), btn -> toggle())
                    .bounds(0, 0, 46, 20)
                    .build();
            this.children.add(this.toggleBtn);
            this.narratables.add(this.toggleBtn);

            if (custom) {
                this.removeBtn = Button.builder(Component.literal("X").withStyle(ChatFormatting.RED), btn -> {
                    VeinMinerConfig.get().removeCustomAutoMineBlock(this.blockId);
                    AutoMineTargetsScreen.this.setStatus("Removed custom block: " + this.displayName, 0xFFFFAA55);
                    AutoMineTargetsScreen.this.rebuildList(true, null);
                }).bounds(0, 0, 20, 20).build();
                this.children.add(this.removeBtn);
                this.narratables.add(this.removeBtn);
            } else {
                this.removeBtn = null;
            }
        }

        private Component toggleLabel(boolean enabled) {
            return enabled
                    ? Component.literal("ON").withStyle(ChatFormatting.GREEN)
                    : Component.literal("OFF").withStyle(ChatFormatting.GRAY);
        }

        void refreshState() {
            this.selected = VeinMinerConfig.get().isAutoMineTarget(this.blockId);
            this.toggleBtn.setMessage(toggleLabel(this.selected));
        }

        private void toggle() {
            boolean next = !VeinMinerConfig.get().isAutoMineTarget(this.blockId);
            VeinMinerConfig.get().setAutoMineTargetEnabled(this.blockId, next);
            refreshState();
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (super.mouseClicked(event, doubleClick)) {
                return true;
            }
            if (event.button() == 0 && this.isMouseOver(event.x(), event.y())) {
                toggle();
                if (AutoMineTargetsScreen.this.minecraft != null) {
                    this.toggleBtn.playDownSound(AutoMineTargetsScreen.this.minecraft.getSoundManager());
                }
                return true;
            }
            return false;
        }

        @Override
        public void extractContent(GuiGraphicsExtractor extractor, boolean hovered) {
            int x = this.getX();
            int y = this.getY();
            int entryWidth = this.getWidth();
            int entryHeight = this.getHeight();

            if (this.selected) {
                extractor.fill(x, y, x + entryWidth, y + entryHeight - 2, hovered ? 0x4422BB44 : 0x2E1E8838);
                extractor.fill(x, y, x + 2, y + entryHeight - 2, 0xFF44DD55);
            } else if (hovered) {
                extractor.fill(x, y, x + entryWidth, y + entryHeight - 2, 0x22FFFFFF);
            }

            if (!this.iconStack.isEmpty()) {
                extractor.item(this.iconStack, x + 6, y + 5);
            }

            int rightReserved;
            if (this.removeBtn != null) {
                this.removeBtn.setX(x + entryWidth - 24);
                this.removeBtn.setY(y + 3);
                this.toggleBtn.setX(x + entryWidth - 74);
                this.toggleBtn.setY(y + 3);
                this.limitBox.setX(x + entryWidth - 118);
                this.limitBox.setY(y + 3);
                rightReserved = 122;
            } else {
                this.toggleBtn.setX(x + entryWidth - 50);
                this.toggleBtn.setY(y + 3);
                this.limitBox.setX(x + entryWidth - 94);
                this.limitBox.setY(y + 3);
                rightReserved = 98;
            }

            int textX = x + 26;
            int maxTextWidth = Math.max(40, entryWidth - 26 - rightReserved);

            if (maxTextWidth != this.cachedTextWidth) {
                this.cachedTextWidth = maxTextWidth;
                if (this.custom) {
                    int tagWidth = AutoMineTargetsScreen.this.font.width(" [Custom]");
                    this.cachedTrimmedName = AutoMineTargetsScreen.this.font.plainSubstrByWidth(this.displayName, Math.max(16, maxTextWidth - tagWidth));
                    this.cachedTrimmedNameW = AutoMineTargetsScreen.this.font.width(this.cachedTrimmedName);
                } else {
                    this.cachedTrimmedName = AutoMineTargetsScreen.this.font.plainSubstrByWidth(this.displayName, maxTextWidth);
                }
                this.cachedTrimmedId = AutoMineTargetsScreen.this.font.plainSubstrByWidth(this.blockId, maxTextWidth);
            }

            int nameColor = this.selected ? 0xFFFFFFFF : 0xFFDDDDDD;
            extractor.text(AutoMineTargetsScreen.this.font, this.cachedTrimmedName, textX, y + 3, nameColor);
            if (this.custom) {
                extractor.text(AutoMineTargetsScreen.this.font, " [Custom]", textX + this.cachedTrimmedNameW, y + 3, 0xFFFFAA00);
            }
            extractor.text(AutoMineTargetsScreen.this.font, this.cachedTrimmedId, textX, y + 14, 0xFF999999);

            this.limitBox.extractRenderState(extractor);
            this.toggleBtn.extractRenderState(extractor);
            if (this.removeBtn != null) {
                this.removeBtn.extractRenderState(extractor);
            }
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
