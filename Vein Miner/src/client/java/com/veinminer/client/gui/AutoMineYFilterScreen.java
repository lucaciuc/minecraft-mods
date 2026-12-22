package com.veinminer.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.veinminer.VeinMinerConfig;
import com.veinminer.VeinMinerConfig.AutoMineYMode;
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
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

public class AutoMineYFilterScreen extends Screen {

    private static final int ITEM_HEIGHT = 24;
    private static final int MAX_RANGE_EXPAND = 256;
    private static final Component TITLE_COMPONENT = Component.literal("Automine Y-Level Filter");

    private final Screen parent;

    private Button allModeBtn;
    private Button singleModeBtn;
    private Button intervalModeBtn;
    private Button multipleModeBtn;

    // Single Y mode widgets
    private EditBox singleYBox;

    // Interval mode widgets
    private EditBox minYBox;
    private EditBox maxYBox;

    // Multiple Ys mode widgets
    private EditBox multiAddBox;
    private YLevelList yLevelList;

    private String singleYText;
    private String minYText;
    private String maxYText;
    private String multiInputText = "";

    private String statusMessage = "";
    private int statusColor = 0xFF55FF55;
    private long statusExpiresAtMs = 0L;

    private int panelWidth;

    // Cached render strings so extractRenderState allocates 0 objects per frame
    private boolean subtitleInitialized = false;
    private Integer lastSubPlayerY = null;
    private int lastSubDimMin = Integer.MIN_VALUE;
    private int lastSubDimMax = Integer.MIN_VALUE;
    private String cachedSubtitle = "";

    private String lastSinglePreviewInput = null;
    private String cachedSinglePreview = "";
    private int cachedSinglePreviewColor = 0xFF55FF55;

    private String lastIntervalMinInput = null;
    private String lastIntervalMaxInput = null;
    private String cachedIntervalPreview = "";
    private int cachedIntervalPreviewColor = 0xFF55FF55;
    private boolean cachedIntervalSwapWarn = false;

    public AutoMineYFilterScreen(Screen parent) {
        super(Component.literal("Automine Y-Level Filter"));
        this.parent = parent;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        cfg.normalize();
        this.singleYText = String.valueOf(cfg.autoMineY);
        this.minYText = String.valueOf(cfg.autoMineYMin);
        this.maxYText = String.valueOf(cfg.autoMineYMax);
    }

    @Override
    protected void init() {
        super.init();
        VeinMinerConfig cfg = VeinMinerConfig.get();
        cfg.normalize();

        int cx = this.width / 2;
        this.panelWidth = Math.min(340, this.width - 24);
        int left = cx - this.panelWidth / 2;
        int gap = 4;

        // Clear mode-specific widget references before rebuilding
        this.singleYBox = null;
        this.minYBox = null;
        this.maxYBox = null;
        this.multiAddBox = null;
        this.yLevelList = null;

        // Top Mode Selector Row (4 buttons)
        int modeW = (this.panelWidth - gap * 3) / 4;
        int lastModeW = this.panelWidth - (modeW * 3 + gap * 3);
        int modeY = 34;

        AutoMineYMode activeMode = cfg.autoMineYMode != null ? cfg.autoMineYMode : AutoMineYMode.ALL;

        this.allModeBtn = Button.builder(
                modeLabel("All Y", activeMode == AutoMineYMode.ALL),
                btn -> switchMode(AutoMineYMode.ALL)
        ).bounds(left, modeY, modeW, 20)
                .tooltip(Tooltip.create(Component.literal("Scan every Y level in the current dimension.")))
                .build();
        this.addRenderableWidget(this.allModeBtn);

        this.singleModeBtn = Button.builder(
                modeLabel("Single Y", activeMode == AutoMineYMode.SINGLE),
                btn -> switchMode(AutoMineYMode.SINGLE)
        ).bounds(left + modeW + gap, modeY, modeW, 20)
                .tooltip(Tooltip.create(Component.literal("Scan only one exact Y coordinate.")))
                .build();
        this.addRenderableWidget(this.singleModeBtn);

        this.intervalModeBtn = Button.builder(
                modeLabel("Interval", activeMode == AutoMineYMode.INTERVAL),
                btn -> switchMode(AutoMineYMode.INTERVAL)
        ).bounds(left + (modeW + gap) * 2, modeY, modeW, 20)
                .tooltip(Tooltip.create(Component.literal("Scan all Y levels between Min Y and Max Y (inclusive).")))
                .build();
        this.addRenderableWidget(this.intervalModeBtn);

        this.multipleModeBtn = Button.builder(
                modeLabel("Multiple Ys", activeMode == AutoMineYMode.MULTIPLE),
                btn -> switchMode(AutoMineYMode.MULTIPLE)
        ).bounds(left + (modeW + gap) * 3, modeY, lastModeW, 20)
                .tooltip(Tooltip.create(Component.literal("Scan a custom list of specific Y coordinates.")))
                .build();
        this.addRenderableWidget(this.multipleModeBtn);

        Integer playerY = getPlayerY();

        switch (activeMode) {
            case ALL -> initAllMode(cx, playerY);
            case SINGLE -> initSingleMode(cx, left, gap, playerY);
            case INTERVAL -> initIntervalMode(cx, left, gap, playerY);
            case MULTIPLE -> initMultipleMode(left, gap, playerY);
        }

        // Done Button
        this.addRenderableWidget(Button.builder(Component.literal("Done"), btn -> saveAndReturn())
                .bounds(cx - 100, this.height - 26, 200, 20)
                .build());
    }

    private void initAllMode(int cx, Integer playerY) {
        if (playerY != null) {
            this.addRenderableWidget(Button.builder(
                    Component.literal("Switch to My Current Y (" + playerY + ")"),
                    btn -> {
                        VeinMinerConfig.get().autoMineY = clampY(playerY);
                        this.singleYText = String.valueOf(VeinMinerConfig.get().autoMineY);
                        switchMode(AutoMineYMode.SINGLE);
                    }
            ).bounds(cx - 105, 118, 210, 20).build());
        }
    }

    private void initSingleMode(int cx, int left, int gap, Integer playerY) {
        int rowY = 82;
        int totalW = 34 + gap + 26 + gap + 72 + gap + 26 + gap + 34; // 208
        int startX = cx - totalW / 2;

        this.addRenderableWidget(Button.builder(Component.literal("-10"), btn -> nudgeSingleY(-10))
                .bounds(startX, rowY, 34, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("-1"), btn -> nudgeSingleY(-1))
                .bounds(startX + 38, rowY, 26, 20).build());

        this.singleYBox = new EditBox(this.font, startX + 68, rowY, 72, 20, Component.literal("Target Y"));
        this.singleYBox.setMaxLength(8);
        this.singleYBox.setValue(this.singleYText);
        this.singleYBox.setResponder(val -> {
            this.singleYText = val;
            Integer parsed = tryParseInt(val);
            if (parsed != null) {
                VeinMinerConfig.get().autoMineY = clampY(parsed);
            }
        });
        this.addRenderableWidget(this.singleYBox);

        this.addRenderableWidget(Button.builder(Component.literal("+1"), btn -> nudgeSingleY(1))
                .bounds(startX + 144, rowY, 26, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+10"), btn -> nudgeSingleY(10))
                .bounds(startX + 174, rowY, 34, 20).build());

        // Quick preset row
        int presetY = 114;
        int btnW = (this.panelWidth - gap * 2) / 3;
        int lastW = this.panelWidth - (btnW * 2 + gap * 2);

        String myYLabel = playerY != null ? "My Y (" + playerY + ")" : "My Y (N/A)";
        Button myYBtn = Button.builder(Component.literal(myYLabel), btn -> {
            if (playerY != null) {
                setSingleYValue(playerY);
            }
        }).bounds(left, presetY, btnW, 20).build();
        myYBtn.active = playerY != null;
        this.addRenderableWidget(myYBtn);

        this.addRenderableWidget(Button.builder(Component.literal("Diamond (-59)"), btn -> setSingleYValue(-59))
                .bounds(left + btnW + gap, presetY, btnW, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Debris (15)"), btn -> setSingleYValue(15))
                .bounds(left + (btnW + gap) * 2, presetY, lastW, 20).build());
    }

    private void initIntervalMode(int cx, int left, int gap, Integer playerY) {
        int rowY = 82;
        int boxW = 72;
        int myW = 44;
        int midGap = 24;
        int groupW = boxW + gap + myW;
        int totalW = groupW * 2 + midGap;
        int startX = cx - totalW / 2;

        this.minYBox = new EditBox(this.font, startX, rowY, boxW, 20, Component.literal("Min Y"));
        this.minYBox.setMaxLength(8);
        this.minYBox.setValue(this.minYText);
        this.minYBox.setResponder(val -> {
            this.minYText = val;
            Integer parsed = tryParseInt(val);
            if (parsed != null) {
                VeinMinerConfig.get().autoMineYMin = clampY(parsed);
            }
        });
        this.addRenderableWidget(this.minYBox);

        Button minMyBtn = Button.builder(Component.literal("My Y"), btn -> {
            if (playerY != null) {
                int y = clampY(playerY);
                VeinMinerConfig.get().autoMineYMin = y;
                this.minYText = String.valueOf(y);
                this.minYBox.setValue(this.minYText);
            }
        }).bounds(startX + boxW + gap, rowY, myW, 20).build();
        minMyBtn.active = playerY != null;
        this.addRenderableWidget(minMyBtn);

        int rightGroupX = startX + groupW + midGap;
        this.maxYBox = new EditBox(this.font, rightGroupX, rowY, boxW, 20, Component.literal("Max Y"));
        this.maxYBox.setMaxLength(8);
        this.maxYBox.setValue(this.maxYText);
        this.maxYBox.setResponder(val -> {
            this.maxYText = val;
            Integer parsed = tryParseInt(val);
            if (parsed != null) {
                VeinMinerConfig.get().autoMineYMax = clampY(parsed);
            }
        });
        this.addRenderableWidget(this.maxYBox);

        Button maxMyBtn = Button.builder(Component.literal("My Y"), btn -> {
            if (playerY != null) {
                int y = clampY(playerY);
                VeinMinerConfig.get().autoMineYMax = y;
                this.maxYText = String.valueOf(y);
                this.maxYBox.setValue(this.maxYText);
            }
        }).bounds(rightGroupX + boxW + gap, rowY, myW, 20).build();
        maxMyBtn.active = playerY != null;
        this.addRenderableWidget(maxMyBtn);

        // Quick interval presets
        int presetY = 114;
        int w1 = Math.max(46, (int) Math.round(this.panelWidth * 0.16));
        int w2 = Math.max(70, (int) Math.round(this.panelWidth * 0.31));
        int w3 = Math.max(60, (int) Math.round(this.panelWidth * 0.24));
        int w4 = Math.max(60, this.panelWidth - w1 - w2 - w3 - gap * 3);

        Button aroundMeBtn = Button.builder(Component.literal("My Y \u00B15"), btn -> {
            if (playerY != null) {
                setIntervalValues(playerY - 5, playerY + 5);
            }
        }).bounds(left, presetY, w1, 20).build();
        aroundMeBtn.active = playerY != null;
        this.addRenderableWidget(aroundMeBtn);

        this.addRenderableWidget(Button.builder(Component.literal("Diamonds (-59..-50)"), btn -> setIntervalValues(-59, -50))
                .bounds(left + w1 + gap, presetY, w2, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Debris (8..22)"), btn -> setIntervalValues(8, 22))
                .bounds(left + w1 + gap + w2 + gap, presetY, w3, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Surface (60..120)"), btn -> setIntervalValues(60, 120))
                .bounds(left + w1 + gap + w2 + gap + w3 + gap, presetY, w4, 20).build());
    }

    private void initMultipleMode(int left, int gap, Integer playerY) {
        int inputY = 64;
        int addW = 38;
        int myW = 48;
        int clearW = 44;
        int boxW = Math.max(80, this.panelWidth - addW - myW - clearW - gap * 3);

        this.multiAddBox = new EditBox(this.font, left, inputY, boxW, 20, Component.literal("Add Y Level"));
        this.multiAddBox.setMaxLength(128);
        this.multiAddBox.setHint(Component.literal("e.g. -59 or -59, -58, 15 or -59..-54"));
        this.multiAddBox.setValue(this.multiInputText);
        this.multiAddBox.setResponder(val -> this.multiInputText = val);
        this.addRenderableWidget(this.multiAddBox);

        this.addRenderableWidget(Button.builder(Component.literal("Add"), btn -> addMultipleYsFromBox())
                .bounds(left + boxW + gap, inputY, addW, 20).build());

        Button addMyBtn = Button.builder(Component.literal("+ My Y"), btn -> {
            if (playerY != null) {
                addSpecificYs(List.of(playerY));
            }
        }).bounds(left + boxW + gap + addW + gap, inputY, myW, 20)
                .tooltip(Tooltip.create(Component.literal(playerY != null ? "Add your current Y (" + playerY + ")" : "Not in a world")))
                .build();
        addMyBtn.active = playerY != null;
        this.addRenderableWidget(addMyBtn);

        this.addRenderableWidget(Button.builder(Component.literal("Clear"), btn -> {
            VeinMinerConfig.get().autoMineYList.clear();
            rebuildYList();
            setStatus("Cleared all Y levels", 0xFFFFAA55);
        }).bounds(left + boxW + gap + addW + gap + myW + gap, inputY, clearW, 20).build());

        int listTop = 94;
        int listHeight = Math.max(40, this.height - 134);
        this.yLevelList = new YLevelList(this.minecraft, this.width, listHeight, listTop, ITEM_HEIGHT);
        this.addRenderableWidget(this.yLevelList);
        rebuildYList();
    }

    private static Component modeLabel(String text, boolean active) {
        if (active) {
            return Component.literal(text).withStyle(ChatFormatting.GREEN);
        }
        return Component.literal(text);
    }

    private void switchMode(AutoMineYMode mode) {
        commitPendingTextEdits();
        VeinMinerConfig.get().autoMineYMode = mode;
        this.statusMessage = "";
        this.rebuildWidgets();
    }

    private void nudgeSingleY(int delta) {
        Integer current = tryParseInt(this.singleYText);
        int base = current != null ? current : VeinMinerConfig.get().autoMineY;
        setSingleYValue(base + delta);
    }

    private void setSingleYValue(int y) {
        int clamped = clampY(y);
        VeinMinerConfig.get().autoMineY = clamped;
        this.singleYText = String.valueOf(clamped);
        if (this.singleYBox != null) {
            this.singleYBox.setValue(this.singleYText);
        }
    }

    private void setIntervalValues(int min, int max) {
        int cMin = clampY(Math.min(min, max));
        int cMax = clampY(Math.max(min, max));
        VeinMinerConfig.get().autoMineYMin = cMin;
        VeinMinerConfig.get().autoMineYMax = cMax;
        this.minYText = String.valueOf(cMin);
        this.maxYText = String.valueOf(cMax);
        if (this.minYBox != null) this.minYBox.setValue(this.minYText);
        if (this.maxYBox != null) this.maxYBox.setValue(this.maxYText);
    }

    private void addMultipleYsFromBox() {
        if (this.multiAddBox == null) return;
        String raw = this.multiAddBox.getValue().trim();
        if (raw.isEmpty()) {
            setStatus("Enter a Y level (e.g. -59 or -59, -58, 15)", 0xFFFF7777);
            return;
        }

        List<Integer> parsed = new ArrayList<>();
        String[] tokens = raw.split("[,;\\s]+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            int dotsIdx = token.indexOf("..");
            if (dotsIdx > 0 && dotsIdx < token.length() - 2) {
                Integer a = tryParseInt(token.substring(0, dotsIdx));
                Integer b = tryParseInt(token.substring(dotsIdx + 2));
                if (a == null || b == null) {
                    setStatus("Invalid range: '" + token + "'", 0xFFFF7777);
                    return;
                }
                int lo = clampY(Math.min(a, b));
                int hi = clampY(Math.max(a, b));
                if (hi - lo + 1 > MAX_RANGE_EXPAND) {
                    setStatus("Range too large (max " + MAX_RANGE_EXPAND + " levels at once)", 0xFFFF7777);
                    return;
                }
                for (int y = lo; y <= hi; y++) {
                    parsed.add(y);
                }
            } else {
                Integer val = tryParseInt(token);
                if (val == null) {
                    setStatus("Invalid number: '" + token + "'", 0xFFFF7777);
                    return;
                }
                parsed.add(clampY(val));
            }
        }

        if (parsed.isEmpty()) {
            setStatus("No valid Y levels found", 0xFFFF7777);
            return;
        }

        addSpecificYs(parsed);
        this.multiInputText = "";
        this.multiAddBox.setValue("");
    }

    private void addSpecificYs(List<Integer> values) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (cfg.autoMineYList == null) {
            cfg.autoMineYList = new ArrayList<>();
        }
        TreeSet<Integer> set = new TreeSet<>(cfg.autoMineYList);
        int added = 0;
        for (int v : values) {
            if (set.add(clampY(v))) {
                added++;
            }
        }
        cfg.autoMineYList = new ArrayList<>(set);
        rebuildYList();

        if (added == 0) {
            setStatus("Already in list", 0xFFFFCC55);
        } else if (added == 1) {
            setStatus("Added Y = " + clampY(values.get(0)), 0xFF55FF55);
        } else {
            setStatus("Added " + added + " Y levels", 0xFF55FF55);
        }
    }

    private void rebuildYList() {
        if (this.yLevelList == null) return;
        this.yLevelList.reload();
    }

    private void commitPendingTextEdits() {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        Integer single = tryParseInt(this.singleYText);
        if (single != null) {
            cfg.autoMineY = clampY(single);
            this.singleYText = String.valueOf(cfg.autoMineY);
        }
        Integer minV = tryParseInt(this.minYText);
        if (minV != null) {
            cfg.autoMineYMin = clampY(minV);
            this.minYText = String.valueOf(cfg.autoMineYMin);
        }
        Integer maxV = tryParseInt(this.maxYText);
        if (maxV != null) {
            cfg.autoMineYMax = clampY(maxV);
            this.maxYText = String.valueOf(cfg.autoMineYMax);
        }
        if (cfg.autoMineYMin > cfg.autoMineYMax) {
            int tmp = cfg.autoMineYMin;
            cfg.autoMineYMin = cfg.autoMineYMax;
            cfg.autoMineYMax = tmp;
            this.minYText = String.valueOf(cfg.autoMineYMin);
            this.maxYText = String.valueOf(cfg.autoMineYMax);
        }
        if (cfg.autoMineYMode == AutoMineYMode.MULTIPLE && this.multiInputText != null && !this.multiInputText.trim().isEmpty()) {
            List<Integer> parsed = parseMultipleYExpression(this.multiInputText.trim());
            if (parsed != null && !parsed.isEmpty()) {
                if (cfg.autoMineYList == null) cfg.autoMineYList = new ArrayList<>();
                TreeSet<Integer> set = new TreeSet<>(cfg.autoMineYList);
                for (int v : parsed) {
                    set.add(clampY(v));
                }
                cfg.autoMineYList = new ArrayList<>(set);
                this.multiInputText = "";
                if (this.multiAddBox != null) {
                    this.multiAddBox.setValue("");
                }
            }
        }
    }

    private List<Integer> parseMultipleYExpression(String raw) {
        List<Integer> parsed = new ArrayList<>();
        String[] tokens = raw.split("[,;\\s]+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            int dotsIdx = token.indexOf("..");
            if (dotsIdx > 0 && dotsIdx < token.length() - 2) {
                Integer a = tryParseInt(token.substring(0, dotsIdx));
                Integer b = tryParseInt(token.substring(dotsIdx + 2));
                if (a == null || b == null) return null;
                int lo = clampY(Math.min(a, b));
                int hi = clampY(Math.max(a, b));
                if (hi - lo + 1 > MAX_RANGE_EXPAND) return null;
                for (int y = lo; y <= hi; y++) {
                    parsed.add(y);
                }
            } else {
                Integer val = tryParseInt(token);
                if (val == null) return null;
                parsed.add(clampY(val));
            }
        }
        return parsed;
    }

    private void setStatus(String message, int color) {
        this.statusMessage = message;
        this.statusColor = color;
        this.statusExpiresAtMs = System.currentTimeMillis() + 3500L;
    }

    private Integer getPlayerY() {
        if (this.minecraft != null && this.minecraft.player != null) {
            return this.minecraft.player.getBlockY();
        }
        return null;
    }

    private static int clampY(int y) {
        return VeinMinerConfig.clamp(y, VeinMinerConfig.MIN_AUTOMINE_Y, VeinMinerConfig.MAX_AUTOMINE_Y);
    }

    private static Integer tryParseInt(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.equals("-") || trimmed.equals("+")) return null;
        try {
            return Integer.parseInt(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if (this.multiAddBox != null && this.multiAddBox.isFocused()
                && (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)) {
            addMultipleYsFromBox();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        saveAndReturn();
    }

    private void saveAndReturn() {
        commitPendingTextEdits();
        VeinMinerConfig.get().normalize();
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

        int cx = this.width / 2;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        AutoMineYMode mode = cfg.autoMineYMode != null ? cfg.autoMineYMode : AutoMineYMode.ALL;

        // Title & Player Y subtitle (cached so steady frames allocate zero strings)
        extractor.centeredText(this.font, TITLE_COMPONENT, cx, 8, 0xFFFFFFFF);

        Integer playerY = getPlayerY();
        int dimMin = (this.minecraft != null && this.minecraft.level != null) ? this.minecraft.level.getMinY() : Integer.MIN_VALUE;
        int dimMax = (this.minecraft != null && this.minecraft.level != null) ? (dimMin + this.minecraft.level.getHeight() - 1) : Integer.MIN_VALUE;
        if (!this.subtitleInitialized
                || !java.util.Objects.equals(playerY, this.lastSubPlayerY)
                || dimMin != this.lastSubDimMin
                || dimMax != this.lastSubDimMax) {
            this.subtitleInitialized = true;
            this.lastSubPlayerY = playerY;
            this.lastSubDimMin = dimMin;
            this.lastSubDimMax = dimMax;
            StringBuilder sub = new StringBuilder();
            if (playerY != null) {
                sub.append("Your Y: ").append(playerY);
            }
            if (dimMin != Integer.MIN_VALUE) {
                if (!sub.isEmpty()) sub.append("  |  ");
                sub.append("Dimension Y: ").append(dimMin).append(" to ").append(dimMax);
            }
            this.cachedSubtitle = sub.toString();
        }
        if (!this.cachedSubtitle.isEmpty()) {
            extractor.centeredText(this.font, this.cachedSubtitle, cx, 20, 0xFFAAAAAA);
        }

        // Green highlight border around the active mode button
        Button activeBtn = switch (mode) {
            case ALL -> this.allModeBtn;
            case SINGLE -> this.singleModeBtn;
            case INTERVAL -> this.intervalModeBtn;
            case MULTIPLE -> this.multipleModeBtn;
        };
        if (activeBtn != null) {
            extractor.outline(activeBtn.getX() - 1, activeBtn.getY() - 1, activeBtn.getWidth() + 2, activeBtn.getHeight() + 2, 0xFF55FF55);
        }

        // Mode-specific labels & previews
        switch (mode) {
            case ALL -> {
                extractor.centeredText(this.font, "Scans all Y levels in the current dimension.", cx, 78, 0xFFFFFFFF);
                extractor.centeredText(this.font, "No vertical height restriction is applied.", cx, 92, 0xFFAAAAAA);
            }
            case SINGLE -> {
                extractor.centeredText(this.font, "Target Y Coordinate", cx, 68, 0xFFFFFFFF);
                if (!java.util.Objects.equals(this.singleYText, this.lastSinglePreviewInput)) {
                    this.lastSinglePreviewInput = this.singleYText;
                    Integer parsed = tryParseInt(this.singleYText);
                    if (parsed != null) {
                        this.cachedSinglePreview = "Will only scan blocks at exact Y = " + clampY(parsed);
                        this.cachedSinglePreviewColor = 0xFF55FF55;
                    } else {
                        this.cachedSinglePreview = "Enter a valid integer (e.g. -59)";
                        this.cachedSinglePreviewColor = 0xFFFF7777;
                    }
                }
                extractor.centeredText(this.font, this.cachedSinglePreview, cx, 146, this.cachedSinglePreviewColor);
            }
            case INTERVAL -> {
                if (this.minYBox != null && this.maxYBox != null) {
                    extractor.centeredText(this.font, "Min Y", this.minYBox.getX() + this.minYBox.getWidth() / 2, 68, 0xFFFFFFFF);
                    extractor.centeredText(this.font, "Max Y", this.maxYBox.getX() + this.maxYBox.getWidth() / 2, 68, 0xFFFFFFFF);
                    int toX = (this.minYBox.getX() + this.minYBox.getWidth() + 48 + this.maxYBox.getX()) / 2;
                    extractor.centeredText(this.font, "to", toX, 88, 0xFFCCCCCC);
                }
                if (!java.util.Objects.equals(this.minYText, this.lastIntervalMinInput)
                        || !java.util.Objects.equals(this.maxYText, this.lastIntervalMaxInput)) {
                    this.lastIntervalMinInput = this.minYText;
                    this.lastIntervalMaxInput = this.maxYText;
                    Integer minV = tryParseInt(this.minYText);
                    Integer maxV = tryParseInt(this.maxYText);
                    if (minV != null && maxV != null) {
                        int lo = clampY(Math.min(minV, maxV));
                        int hi = clampY(Math.max(minV, maxV));
                        int count = hi - lo + 1;
                        this.cachedIntervalPreview = "Scans Y from " + lo + " to " + hi + " (" + count + (count == 1 ? " level" : " levels") + ", inclusive)";
                        this.cachedIntervalPreviewColor = 0xFF55FF55;
                        this.cachedIntervalSwapWarn = minV > maxV;
                    } else {
                        this.cachedIntervalPreview = "Enter valid integers for Min Y and Max Y";
                        this.cachedIntervalPreviewColor = 0xFFFF7777;
                        this.cachedIntervalSwapWarn = false;
                    }
                }
                extractor.centeredText(this.font, this.cachedIntervalPreview, cx, 146, this.cachedIntervalPreviewColor);
                if (this.cachedIntervalSwapWarn) {
                    extractor.centeredText(this.font, "(Min > Max: will auto-swap on save)", cx, 160, 0xFFFFCC55);
                }
            }
            case MULTIPLE -> {
                int count = cfg.autoMineYList != null ? cfg.autoMineYList.size() : 0;
                if (count == 0 && this.yLevelList != null) {
                    int emptyY = this.yLevelList.getY() + this.yLevelList.getHeight() / 2 - 4;
                    extractor.centeredText(this.font, "No Y levels added yet.", cx, emptyY - 6, 0xFFAAAAAA);
                    extractor.centeredText(this.font, "Type e.g. -59 or -59, -58, 15 above and click Add.", cx, emptyY + 8, 0xFF888888);
                }
            }
        }

        // Transient status toast
        if (!this.statusMessage.isEmpty()) {
            if (System.currentTimeMillis() < this.statusExpiresAtMs) {
                extractor.centeredText(this.font, this.statusMessage, cx, this.height - 38, this.statusColor);
            } else {
                this.statusMessage = "";
            }
        }
    }

    class YLevelList extends ContainerObjectSelectionList<YLevelEntry> {
        public YLevelList(Minecraft client, int width, int height, int y, int itemHeight) {
            super(client, width, height, y, itemHeight);
        }

        public void reload() {
            double prevScroll = this.scrollAmount();
            this.clearEntries();
            List<Integer> ys = VeinMinerConfig.get().autoMineYList;
            if (ys != null) {
                for (Integer yVal : ys) {
                    if (yVal != null) {
                        this.addEntry(new YLevelEntry(yVal));
                    }
                }
            }
            this.setScrollAmount(prevScroll);
            this.refreshScrollAmount();
        }

        @Override
        public int getRowWidth() {
            return AutoMineYFilterScreen.this.panelWidth;
        }

        @Override
        protected int scrollBarX() {
            return this.width / 2 + this.getRowWidth() / 2 + 4;
        }
    }

    class YLevelEntry extends ContainerObjectSelectionList.Entry<YLevelEntry> {
        private final int yValue;
        private final String label;
        private final int labelWidth;
        private final Button removeBtn;
        private final List<GuiEventListener> children = new ArrayList<>();
        private final List<NarratableEntry> narratables = new ArrayList<>();

        YLevelEntry(int yValue) {
            this.yValue = yValue;
            this.label = "Y = " + yValue;
            this.labelWidth = AutoMineYFilterScreen.this.font.width(this.label);
            this.removeBtn = Button.builder(Component.literal("Remove"), btn -> {
                VeinMinerConfig.get().autoMineYList.remove(Integer.valueOf(this.yValue));
                AutoMineYFilterScreen.this.rebuildYList();
                AutoMineYFilterScreen.this.setStatus("Removed Y = " + this.yValue, 0xFFFFAA55);
            }).bounds(0, 0, 56, 18).build();
            this.children.add(this.removeBtn);
            this.narratables.add(this.removeBtn);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor extractor, boolean hovered) {
            int x = this.getX();
            int y = this.getY();
            int entryWidth = this.getWidth();

            if (hovered) {
                extractor.fill(x, y, x + entryWidth, y + ITEM_HEIGHT - 2, 0x22FFFFFF);
            }

            Integer playerY = AutoMineYFilterScreen.this.getPlayerY();
            extractor.text(AutoMineYFilterScreen.this.font, this.label, x + 8, y + 6, 0xFFFFFFFF);
            if (playerY != null && playerY == this.yValue) {
                int tagX = x + 14 + this.labelWidth;
                extractor.text(AutoMineYFilterScreen.this.font, "(your Y)", tagX, y + 6, 0xFF55FFFF);
            }

            this.removeBtn.setX(x + entryWidth - 60);
            this.removeBtn.setY(y + 2);
            this.removeBtn.extractRenderState(extractor);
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
