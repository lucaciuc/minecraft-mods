package com.tradepredictor.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.tradepredictor.client.TradePredictorClientState;
import com.tradepredictor.client.TradePredictorClientState.EnchantmentOption;
import com.tradepredictor.config.TradePredictorConfig;
import com.tradepredictor.model.PredictedRoll;
import com.tradepredictor.model.TargetBook;
import com.tradepredictor.model.TargetMatch;
import com.tradepredictor.network.TradePredictionPayload;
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
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Target configuration and RoyaleAPI roll-queue preview screen with full enchantment autocomplete.
 */
public class TradePredictorScreen extends Screen {

    private static final int ITEM_HEIGHT = 26;
    private static final int DROPDOWN_ROW_HEIGHT = 11;
    private static final int MAX_DROPDOWN_ITEMS = 8;

    private final Screen parent;

    private Button hudModeBtn;
    private Button cornerBtn;
    private Button searchDepthBtn;
    private Button nonBookBtn;
    private TargetList targetList;

    private Button addTargetToggleBtn;
    private EditBox addTargetBox;
    private Button confirmAddBtn;
    private Button cancelAddBtn;

    private Button mpSeedBtn;
    private Button doneBtn;

    private boolean addingTarget = false;
    private String addInput = "";
    private boolean pendingFocusAddBox = false;
    private boolean isCycling = false;

    private final List<EnchantmentOption> allEnchantments = new ArrayList<>();
    private final List<EnchantmentOption> autocompleteMatches = new ArrayList<>();
    private int autocompleteIndex = 0;

    private int dropdownX;
    private int dropdownY;
    private int dropdownW;
    private int dropdownH;
    private int dropdownStartIndex;
    private int dropdownVisibleCount;

    private String statusMessage = "";
    private int statusColor = 0xFF55FF55;
    private long statusExpiresAtMs = 0L;

    private int panelWidth;

    public TradePredictorScreen(Screen parent) {
        super(Component.literal("Trade Predictor Targets"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        TradePredictorConfig cfg = TradePredictorConfig.get();
        cfg.normalize();

        this.allEnchantments.clear();
        this.allEnchantments.addAll(TradePredictorClientState.getTradeableEnchantmentOptions());

        int cx = this.width / 2;
        this.panelWidth = Math.min(390, this.width - 20);
        int left = cx - this.panelWidth / 2;
        int gap = 4;

        // Top Control Row (4 buttons)
        int topY = 22;
        int w1 = (this.panelWidth - gap * 3) * 32 / 100;
        int w2 = (this.panelWidth - gap * 3) * 24 / 100;
        int w3 = (this.panelWidth - gap * 3) * 22 / 100;
        int w4 = this.panelWidth - w1 - w2 - w3 - gap * 3;

        this.hudModeBtn = Button.builder(hudModeLabel(), btn -> {
            cfg.hudVisibility = cfg.hudVisibility.next();
            cfg.save();
            btn.setMessage(hudModeLabel());
        }).bounds(left, topY, w1, 20)
                .tooltip(Tooltip.create(Component.literal("When to show the in-world HUD overlay.")))
                .build();
        this.addRenderableWidget(this.hudModeBtn);

        this.cornerBtn = Button.builder(Component.literal("Corner: " + cfg.hudCorner.displayName), btn -> {
            cfg.hudCorner = cfg.hudCorner.next();
            cfg.save();
            btn.setMessage(Component.literal("Corner: " + cfg.hudCorner.displayName));
        }).bounds(left + w1 + gap, topY, w2, 20).build();
        this.addRenderableWidget(this.cornerBtn);

        this.searchDepthBtn = Button.builder(Component.literal("Scan: " + cfg.maxSearchRolls), btn -> {
            cfg.maxSearchRolls = nextScanDepth(cfg.maxSearchRolls);
            cfg.save();
            btn.setMessage(Component.literal("Scan: " + cfg.maxSearchRolls));
            TradePredictorClientState.pushRequestToServerOrFallback();
        }).bounds(left + w1 + gap + w2 + gap, topY, w3, 20)
                .tooltip(Tooltip.create(Component.literal("How many future lectern resets to search ahead.")))
                .build();
        this.addRenderableWidget(this.searchDepthBtn);

        this.nonBookBtn = Button.builder(nonBookLabel(), btn -> {
            cfg.showNonBookRolls = !cfg.showNonBookRolls;
            cfg.save();
            btn.setMessage(nonBookLabel());
        }).bounds(left + w1 + gap + w2 + gap + w3 + gap, topY, w4, 20)
                .tooltip(Tooltip.create(Component.literal("Show rolls that only contain Paper / Bookshelf (no enchanted book).")))
                .build();
        this.addRenderableWidget(this.nonBookBtn);

        int listTop = 68;
        int listHeight = Math.max(44, this.height - 128);
        this.targetList = new TargetList(this.minecraft, this.width, listHeight, listTop, ITEM_HEIGHT);
        this.addRenderableWidget(this.targetList);
        rebuildList();

        int addRowY = this.height - 52;
        this.addTargetToggleBtn = Button.builder(Component.literal("+ Add Enchantment Target (Autocomplete)"), btn -> {
            openAddBar();
        }).bounds(left, addRowY, this.panelWidth, 20).build();
        this.addRenderableWidget(this.addTargetToggleBtn);

        int addBtnW = 48;
        int cancelBtnW = 54;
        int boxW = Math.max(80, this.panelWidth - addBtnW - cancelBtnW - gap * 2);

        this.addTargetBox = new EditBox(this.font, left, addRowY, boxW, 20, Component.literal("Enchantment"));
        this.addTargetBox.setMaxLength(128);
        this.addTargetBox.setHint(Component.literal("Type enchantment (e.g. mending, efficiency)..."));
        this.addTargetBox.setValue(this.addInput);
        this.addTargetBox.setResponder(this::updateAutocomplete);
        this.addRenderableWidget(this.addTargetBox);

        this.confirmAddBtn = Button.builder(Component.literal("Add"), btn -> addTargetFromBox())
                .bounds(left + boxW + gap, addRowY, addBtnW, 20).build();
        this.addRenderableWidget(this.confirmAddBtn);

        this.cancelAddBtn = Button.builder(Component.literal("Cancel"), btn -> closeAddBar())
                .bounds(left + boxW + gap + addBtnW + gap, addRowY, cancelBtnW, 20).build();
        this.addRenderableWidget(this.cancelAddBtn);

        int bottomY = this.height - 26;
        int mpW = 128;
        int doneW = Math.max(120, this.panelWidth - mpW - gap);
        this.mpSeedBtn = Button.builder(Component.literal("Multiplayer Seed"), btn -> {
            if (this.minecraft != null) {
                this.minecraft.setScreenAndShow(new MultiplayerSeedScreen(this));
            }
        }).bounds(left, bottomY, mpW, 20)
                .tooltip(Tooltip.create(Component.literal("Configure seed & roll calibration when playing on an unmodded server.")))
                .build();
        this.addRenderableWidget(this.mpSeedBtn);

        this.doneBtn = Button.builder(Component.literal("Done"), btn -> onClose())
                .bounds(left + mpW + gap, bottomY, doneW, 20).build();
        this.addRenderableWidget(this.doneBtn);

        updateAddVisibility();
        if (this.addingTarget) {
            this.setFocused(this.addTargetBox);
            this.addTargetBox.setFocused(true);
            updateAutocomplete(this.addTargetBox.getValue());
        }
    }

    private Component hudModeLabel() {
        return Component.literal("HUD: " + switch (TradePredictorConfig.get().hudVisibility) {
            case AUTO -> "Auto";
            case ALWAYS -> "Always";
            case MERCHANT_ONLY -> "Trade UI";
            case OFF -> "Off";
        });
    }

    private Component nonBookLabel() {
        boolean on = TradePredictorConfig.get().showNonBookRolls;
        return Component.literal("Empty Rolls: ").append(
                Component.literal(on ? "ON" : "OFF").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED)
        );
    }

    private static int nextScanDepth(int current) {
        return switch (current) {
            case 500 -> 1000;
            case 1000 -> 2000;
            case 2000 -> 5000;
            default -> 500;
        };
    }

    private void openAddBar() {
        this.addingTarget = true;
        this.pendingFocusAddBox = true;
        updateAddVisibility();
        this.setFocused(this.addTargetBox);
        this.addTargetBox.setFocused(true);
        updateAutocomplete(this.addTargetBox.getValue());
    }

    private void closeAddBar() {
        this.addingTarget = false;
        this.addInput = "";
        this.isCycling = true;
        this.addTargetBox.setValue("");
        this.addTargetBox.setSuggestion("");
        this.isCycling = false;
        this.autocompleteMatches.clear();
        this.autocompleteIndex = 0;
        this.addTargetBox.setFocused(false);
        updateAddVisibility();
    }

    private void updateAddVisibility() {
        this.addTargetToggleBtn.setVisible(!this.addingTarget);
        this.addTargetToggleBtn.active = !this.addingTarget;
        this.addTargetBox.setVisible(this.addingTarget);
        this.addTargetBox.active = this.addingTarget;
        this.confirmAddBtn.setVisible(this.addingTarget);
        this.confirmAddBtn.active = this.addingTarget;
        this.cancelAddBtn.setVisible(this.addingTarget);
        this.cancelAddBtn.active = this.addingTarget;
    }

    private void updateAutocomplete(String raw) {
        if (this.isCycling) {
            return;
        }
        this.addInput = raw;
        this.autocompleteMatches.clear();
        this.autocompleteIndex = 0;
        this.addTargetBox.setSuggestion("");

        String q = raw.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return;
        }

        List<EnchantmentOption> prefix = new ArrayList<>();
        List<EnchantmentOption> contains = new ArrayList<>();
        for (EnchantmentOption opt : this.allEnchantments) {
            String nameL = opt.displayName().toLowerCase(Locale.ROOT);
            String idL = opt.id().toLowerCase(Locale.ROOT);
            String shortId = idL.startsWith("minecraft:") ? idL.substring(10) : idL;
            if (nameL.startsWith(q) || idL.startsWith(q) || shortId.startsWith(q)) {
                prefix.add(opt);
            } else if (nameL.contains(q) || idL.contains(q)) {
                contains.add(opt);
            }
        }
        this.autocompleteMatches.addAll(prefix);
        this.autocompleteMatches.addAll(contains);

        updateInlineSuggestion();
    }

    private void updateInlineSuggestion() {
        if (this.autocompleteMatches.isEmpty()) {
            this.addTargetBox.setSuggestion("");
            return;
        }
        EnchantmentOption opt = this.autocompleteMatches.get(this.autocompleteIndex);
        String typed = this.addTargetBox.getValue();
        String typedLower = typed.toLowerCase(Locale.ROOT);
        if (opt.displayName().toLowerCase(Locale.ROOT).startsWith(typedLower)) {
            this.addTargetBox.setSuggestion(opt.displayName().substring(typed.length()));
        } else {
            String shortId = opt.id().startsWith("minecraft:") ? opt.id().substring(10) : opt.id();
            if (shortId.startsWith(typedLower)) {
                this.addTargetBox.setSuggestion(shortId.substring(typed.length()));
            } else {
                this.addTargetBox.setSuggestion("");
            }
        }
    }

    private void addTargetFromBox() {
        EnchantmentOption chosen = null;
        if (!this.autocompleteMatches.isEmpty()) {
            chosen = this.autocompleteMatches.get(Math.clamp(this.autocompleteIndex, 0, this.autocompleteMatches.size() - 1));
        } else {
            String raw = this.addTargetBox.getValue().trim().toLowerCase(Locale.ROOT);
            for (EnchantmentOption opt : this.allEnchantments) {
                String shortId = opt.id().startsWith("minecraft:") ? opt.id().substring(10) : opt.id();
                if (opt.id().equalsIgnoreCase(raw) || shortId.equalsIgnoreCase(raw) || opt.displayName().equalsIgnoreCase(raw)) {
                    chosen = opt;
                    break;
                }
            }
        }

        if (chosen == null) {
            setStatus("Unknown enchantment: '" + this.addTargetBox.getValue().trim() + "'", 0xFFFF7777);
            return;
        }

        TradePredictorConfig cfg = TradePredictorConfig.get();
        for (TargetBook existing : cfg.targets) {
            if (existing.enchantmentId.equals(chosen.id())) {
                existing.enabled = true;
                cfg.save();
                rebuildList();
                TradePredictorClientState.pushRequestToServerOrFallback();
                closeAddBar();
                setStatus("Enabled existing target: " + chosen.displayName(), 0xFF55FF55);
                return;
            }
        }

        cfg.targets.add(new TargetBook(chosen.id(), chosen.maxLevel(), 64, true));
        cfg.save();
        rebuildList();
        TradePredictorClientState.pushRequestToServerOrFallback();
        closeAddBar();
        setStatus("Added target: " + chosen.displayName() + " " + PredictedRoll.toRoman(chosen.maxLevel()), 0xFF55FF55);
    }

    private void rebuildList() {
        if (this.targetList != null) {
            this.targetList.reload();
        }
    }

    private void setStatus(String msg, int color) {
        this.statusMessage = msg;
        this.statusColor = color;
        this.statusExpiresAtMs = System.currentTimeMillis() + 3500L;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.pendingFocusAddBox && this.addingTarget && this.addTargetBox != null) {
            this.pendingFocusAddBox = false;
            this.setFocused(this.addTargetBox);
            this.addTargetBox.setFocused(true);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE && this.addingTarget) {
            closeAddBar();
            return true;
        }
        if (this.addingTarget && this.addTargetBox != null && this.addTargetBox.isFocused()) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                addTargetFromBox();
                return true;
            }
            if (key == InputConstants.KEY_TAB && !this.autocompleteMatches.isEmpty()) {
                EnchantmentOption opt = this.autocompleteMatches.get(this.autocompleteIndex);
                this.isCycling = true;
                this.addTargetBox.setValue(opt.displayName());
                this.addTargetBox.setSuggestion("");
                this.isCycling = false;
                this.addInput = opt.displayName();
                this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                return true;
            }
            if (key == InputConstants.KEY_DOWN && !this.autocompleteMatches.isEmpty()) {
                this.autocompleteIndex = (this.autocompleteIndex + 1) % this.autocompleteMatches.size();
                updateInlineSuggestion();
                return true;
            }
            if (key == InputConstants.KEY_UP && !this.autocompleteMatches.isEmpty()) {
                this.autocompleteIndex = (this.autocompleteIndex - 1 + this.autocompleteMatches.size()) % this.autocompleteMatches.size();
                updateInlineSuggestion();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (this.addingTarget && this.dropdownVisibleCount > 0) {
            double mx = event.x();
            double my = event.y();
            if (mx >= this.dropdownX && mx <= this.dropdownX + this.dropdownW
                    && my >= this.dropdownY && my <= this.dropdownY + this.dropdownH) {
                int relRow = (int) ((my - this.dropdownY - 2) / DROPDOWN_ROW_HEIGHT);
                int idx = this.dropdownStartIndex + relRow;
                if (idx >= 0 && idx < this.autocompleteMatches.size()) {
                    this.autocompleteIndex = idx;
                    addTargetFromBox();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        TradePredictorConfig.get().save();
        TradePredictorClientState.pushRequestToServerOrFallback();
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);

        int cx = this.width / 2;
        g.centeredText(this.font, Component.literal("Trade Predictor - Librarian Targets"), cx, 8, 0xFFFFD166);

        // Live countdown summary strip below top controls
        TradePredictionPayload pred = TradePredictorClientState.getCurrentPrediction();
        String banner;
        int bannerColor;
        if (pred == null) {
            banner = TradePredictorClientState.getActiveMultiplayerSeed().isBlank()
                    ? "Live sync active in Singleplayer / modded server (use Multiplayer Seed on vanilla servers)"
                    : "Calibrating client-side seed... roll a novice Librarian 2-3x to sync";
            bannerColor = 0xFFAAAAAA;
        } else {
            TargetMatch closest = TradePredictorClientState.findClosestTargetMatch(pred);
            if (closest != null) {
                String name = TradePredictorClientState.resolveEnchantmentName(closest.enchantmentId());
                String lvl = closest.matchedLevel() > 1 ? " " + PredictedRoll.toRoman(closest.matchedLevel()) : "";
                String word = closest.rollsRemaining() == 1 ? "lectern reset" : "lectern resets";
                banner = "Next match: " + name + lvl + " in " + closest.rollsRemaining() + " " + word
                        + " (" + closest.matchedEmeraldCost() + " em)";
                bannerColor = closest.rollsRemaining() <= 3 ? 0xFF55FF55 : 0xFFFFEE77;
            } else {
                banner = "No enabled target found within next " + TradePredictorConfig.get().maxSearchRolls + " lectern resets";
                bannerColor = 0xFFFFAA55;
            }
        }
        g.centeredText(this.font, banner, cx, 50, bannerColor);

        if (!this.statusMessage.isEmpty()) {
            if (System.currentTimeMillis() < this.statusExpiresAtMs) {
                g.centeredText(this.font, this.statusMessage, cx, this.height - 64, this.statusColor);
            } else {
                this.statusMessage = "";
            }
        }

        renderAutocompleteDropdown(g);
    }

    private void renderAutocompleteDropdown(GuiGraphicsExtractor g) {
        this.dropdownVisibleCount = 0;
        if (!this.addingTarget || this.addTargetBox == null || this.autocompleteMatches.isEmpty()) {
            return;
        }

        int total = this.autocompleteMatches.size();
        int visible = Math.min(MAX_DROPDOWN_ITEMS, total);
        int start = 0;
        if (total > visible) {
            start = Math.max(0, Math.min(this.autocompleteIndex - visible / 2, total - visible));
        }

        this.dropdownVisibleCount = visible;
        this.dropdownStartIndex = start;
        this.dropdownW = this.addTargetBox.getWidth();
        this.dropdownH = visible * DROPDOWN_ROW_HEIGHT + 4;
        this.dropdownX = this.addTargetBox.getX();
        this.dropdownY = Math.max(4, this.addTargetBox.getY() - this.dropdownH - 2);

        g.fill(this.dropdownX, this.dropdownY, this.dropdownX + this.dropdownW, this.dropdownY + this.dropdownH, 0xEE10131C);
        g.outline(this.dropdownX, this.dropdownY, this.dropdownW, this.dropdownH, 0xFF55FFFF);

        for (int i = 0; i < visible; i++) {
            int idx = start + i;
            EnchantmentOption opt = this.autocompleteMatches.get(idx);
            int rowY = this.dropdownY + 2 + i * DROPDOWN_ROW_HEIGHT;
            boolean selected = idx == this.autocompleteIndex;
            if (selected) {
                g.fill(this.dropdownX + 1, rowY, this.dropdownX + this.dropdownW - 1, rowY + DROPDOWN_ROW_HEIGHT, 0xFF2B3A55);
            }
            String label = opt.displayName() + (opt.doublePrice() ? " (2x)" : "");
            int color = selected ? 0xFFFFFF77 : 0xFFE6ECF5;
            g.text(this.font, label, this.dropdownX + 5, rowY + 2, color, true);
        }
    }

    class TargetList extends ContainerObjectSelectionList<TargetEntry> {
        public TargetList(Minecraft client, int width, int height, int y, int itemHeight) {
            super(client, width, height, y, itemHeight);
        }

        public void reload() {
            double prevScroll = this.scrollAmount();
            this.clearEntries();
            for (TargetBook tb : TradePredictorConfig.get().targets) {
                this.addEntry(new TargetEntry(tb));
            }
            this.setScrollAmount(prevScroll);
            this.refreshScrollAmount();
        }

        @Override
        public int getRowWidth() {
            return TradePredictorScreen.this.panelWidth;
        }

        @Override
        protected int scrollBarX() {
            return this.width / 2 + this.getRowWidth() / 2 + 4;
        }
    }

    class TargetEntry extends ContainerObjectSelectionList.Entry<TargetEntry> {
        private final TargetBook book;
        private final EnchantmentOption opt;
        private final Button lvlMinus;
        private final Button lvlPlus;
        private final Button costMinus;
        private final Button costPlus;
        private final Button toggleBtn;
        private final Button removeBtn;
        private final List<GuiEventListener> children = new ArrayList<>();
        private final List<NarratableEntry> narratables = new ArrayList<>();

        TargetEntry(TargetBook book) {
            this.book = book;
            this.opt = TradePredictorClientState.findEnchantmentOption(book.enchantmentId);
            int maxLvl = this.opt != null ? Math.max(1, this.opt.maxLevel()) : 5;
            book.minLevel = Math.clamp(book.minLevel, 1, maxLvl);

            this.lvlMinus = Button.builder(Component.literal("-"), b -> {
                book.minLevel = Math.max(1, book.minLevel - 1);
                saveAndSync();
            }).bounds(0, 0, 14, 18).build();
            this.lvlPlus = Button.builder(Component.literal("+"), b -> {
                book.minLevel = Math.min(maxLvl, book.minLevel + 1);
                saveAndSync();
            }).bounds(0, 0, 14, 18).build();

            this.costMinus = Button.builder(Component.literal("-"), b -> {
                book.maxEmeraldCost = stepEmeraldCost(book.maxEmeraldCost, -1);
                saveAndSync();
            }).bounds(0, 0, 14, 18).build();
            this.costPlus = Button.builder(Component.literal("+"), b -> {
                book.maxEmeraldCost = stepEmeraldCost(book.maxEmeraldCost, +1);
                saveAndSync();
            }).bounds(0, 0, 14, 18).build();

            this.toggleBtn = Button.builder(toggleLabel(), b -> {
                book.enabled = !book.enabled;
                b.setMessage(toggleLabel());
                saveAndSync();
            }).bounds(0, 0, 32, 18).build();

            this.removeBtn = Button.builder(Component.literal("X"), b -> {
                TradePredictorConfig.get().targets.remove(book);
                saveAndSync();
                TradePredictorScreen.this.rebuildList();
            }).bounds(0, 0, 18, 18).build();

            for (Button b : List.of(this.lvlMinus, this.lvlPlus, this.costMinus, this.costPlus, this.toggleBtn, this.removeBtn)) {
                this.children.add(b);
                this.narratables.add(b);
            }
        }

        private Component toggleLabel() {
            return Component.literal(this.book.enabled ? "ON" : "OFF")
                    .withStyle(this.book.enabled ? ChatFormatting.GREEN : ChatFormatting.RED);
        }

        private void saveAndSync() {
            TradePredictorConfig.get().save();
            TradePredictorClientState.pushRequestToServerOrFallback();
        }

        private static int stepEmeraldCost(int current, int dir) {
            int step = dir < 0 ? (current > 20 ? -4 : -1) : (current >= 20 ? 4 : 1);
            return Math.clamp(current + step, 5, 64);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor g, boolean hovered) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();

            if (hovered) {
                g.fill(x, y, x + w, y + ITEM_HEIGHT - 2, 0x22FFFFFF);
            }

            String name = this.opt != null ? this.opt.displayName() : TradePredictorClientState.resolveEnchantmentName(this.book.enchantmentId);
            int nameColor = this.book.enabled ? 0xFFFFFFFF : 0xFF888888;
            g.text(TradePredictorScreen.this.font, name, x + 6, y + 7, nameColor, true);

            // Right-aligned controls: [ - Lvl + ] [ - MaxEm + ] [ON/OFF] [X]
            int rx = x + w - 4;
            this.removeBtn.setX(rx - 18);
            this.removeBtn.setY(y + 3);
            this.removeBtn.extractRenderState(g);
            rx -= 22;

            this.toggleBtn.setX(rx - 32);
            this.toggleBtn.setY(y + 3);
            this.toggleBtn.extractRenderState(g);
            rx -= 38;

            this.costPlus.setX(rx - 14);
            this.costPlus.setY(y + 3);
            this.costPlus.extractRenderState(g);
            String costTxt = this.book.maxEmeraldCost >= 64 ? "Any" : ("<=" + this.book.maxEmeraldCost);
            int costTxtW = 28;
            g.centeredText(TradePredictorScreen.this.font, costTxt, rx - 14 - costTxtW / 2, y + 8, 0xFF55FF88);
            this.costMinus.setX(rx - 14 - costTxtW - 14);
            this.costMinus.setY(y + 3);
            this.costMinus.extractRenderState(g);
            rx -= (14 + costTxtW + 14 + 8);

            this.lvlPlus.setX(rx - 14);
            this.lvlPlus.setY(y + 3);
            this.lvlPlus.extractRenderState(g);
            String lvlTxt = PredictedRoll.toRoman(this.book.minLevel) + "+";
            int lvlTxtW = 22;
            g.centeredText(TradePredictorScreen.this.font, lvlTxt, rx - 14 - lvlTxtW / 2, y + 8, 0xFFFFD700);
            this.lvlMinus.setX(rx - 14 - lvlTxtW - 14);
            this.lvlMinus.setY(y + 3);
            this.lvlMinus.extractRenderState(g);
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
