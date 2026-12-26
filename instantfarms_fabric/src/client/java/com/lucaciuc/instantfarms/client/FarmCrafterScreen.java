package com.lucaciuc.instantfarms.client;

import com.lucaciuc.instantfarms.FarmBlueprint;
import com.lucaciuc.instantfarms.FarmBuilderService;
import com.lucaciuc.instantfarms.FarmRegistry;
import com.lucaciuc.instantfarms.network.CraftFarmPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Responsive 3-column Farm Crafter Studio GUI for Instant Farms 1.0.0 by lucaciuc.
 * <p>
 * Left column: scrollable catalog of all 20 essential farms with category pills &amp; craftable checkmarks.
 * Center column: real-time rotating 3D shaded {@link FarmVoxelRenderer} preview.
 * Right column: exact 1:1 Bill of Materials (real MC item icons, live have/need counts) &amp; Craft button.
 */
public final class FarmCrafterScreen extends Screen {
    private static final int CARD_H = 26;
    private static final int CARD_GAP = 2;
    private static final int BOM_ROW_H = 20;

    private final FarmVoxelRenderer viewport = new FarmVoxelRenderer();
    private final List<FarmBlueprint> filteredFarms = new ArrayList<>();
    private final Map<Item, Integer> cachedHave = new LinkedHashMap<>();
    private final Map<Item, ItemStack> iconCache = new LinkedHashMap<>();
    private final Map<String, Boolean> craftableCache = new LinkedHashMap<>();

    private FarmBlueprint.Category activeFilter = null; // null = All
    private FarmBlueprint selected = FarmRegistry.all().get(0);
    private int listScroll = 0;
    private int bomScroll = 0;
    private boolean draggingOrbit = false;
    private int refreshCooldown = 0;

    private String toast = "";
    private int toastCol = 0xFF66FFAA;
    private long toastUntilMs = 0L;

    // Layout geometry
    private int listX, listY, listW, listH;
    private int vpX, vpY, vpW, vpH;
    private int inspX, inspY, inspW, inspH;
    private int bomY, bomH;

    private Button craftBtn;
    private Button spinBtn;
    private final List<Button> filterBtns = new ArrayList<>();

    public FarmCrafterScreen() {
        super(Component.literal("Instant Farms Crafter"));
        rebuildFiltered();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        int margin = 8;
        int topBarBottom = 26;
        int footerTop = this.height - 22;

        this.listW = Math.max(122, Math.min(168, (int) (this.width * 0.27)));
        this.inspW = Math.max(134, Math.min(182, (int) (this.width * 0.30)));
        this.listX = margin;
        this.listY = topBarBottom + 2;
        this.listH = Math.max(60, footerTop - this.listY);

        this.inspX = this.width - margin - this.inspW;
        this.inspY = topBarBottom + 2;
        this.inspH = Math.max(60, footerTop - this.inspY);
        this.bomY = this.inspY + 46;
        this.bomH = Math.max(36, this.inspH - 76);

        this.vpX = this.listX + this.listW + 6;
        this.vpY = topBarBottom + 2;
        this.vpW = Math.max(100, this.inspX - 6 - this.vpX);
        this.vpH = Math.max(80, footerTop - this.vpY - 22);

        // Top bar category filter pills
        filterBtns.clear();
        String[] labels = {"All", "Crop", "Res", "Mob", "Util"};
        FarmBlueprint.Category[] cats = {null, FarmBlueprint.Category.CROP, FarmBlueprint.Category.RESOURCE,
                FarmBlueprint.Category.ANIMAL, FarmBlueprint.Category.UTILITY};
        int pillW = this.width >= 480 ? 44 : 36;
        int gap = 3;
        int fx = this.width - margin - (labels.length * pillW + (labels.length - 1) * gap);
        for (int i = 0; i < labels.length; i++) {
            final FarmBlueprint.Category c = cats[i];
            Button btn = Button.builder(Component.literal(labels[i]), b -> {
                this.activeFilter = c;
                this.listScroll = 0;
                rebuildFiltered();
                updateFilterLabels();
            }).bounds(fx + i * (pillW + gap), 4, pillW, 18).build();
            this.addRenderableWidget(btn);
            filterBtns.add(btn);
        }
        updateFilterLabels();

        // Viewport camera presets directly below viewport
        int camY = this.vpY + this.vpH + 4;
        int cw = Math.min(44, (this.vpW - 12) / 5);
        int startX = this.vpX + (this.vpW - (cw * 5 + 12)) / 2;
        this.addRenderableWidget(Button.builder(Component.literal("Iso"), b -> viewport.setPresetView(36, 24, 1.0F))
                .bounds(startX, camY, cw, 16).build());
        this.addRenderableWidget(Button.builder(Component.literal("Front"), b -> viewport.setPresetView(0, 12, 1.05F))
                .bounds(startX + (cw + 3), camY, cw, 16).build());
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> viewport.setPresetView(180, 14, 1.05F))
                .bounds(startX + (cw + 3) * 2, camY, cw, 16).build());
        this.addRenderableWidget(Button.builder(Component.literal("Top"), b -> viewport.setPresetView(0, 76, 1.0F))
                .bounds(startX + (cw + 3) * 3, camY, cw, 16).build());
        this.spinBtn = Button.builder(Component.literal(viewport.isAutoSpin() ? "Spin" : "Hold"), b -> {
            viewport.setAutoSpin(!viewport.isAutoSpin());
            b.setMessage(Component.literal(viewport.isAutoSpin() ? "Spin" : "Hold"));
        }).bounds(startX + (cw + 3) * 4, camY, cw, 16).build();
        this.addRenderableWidget(this.spinBtn);

        // Right column Craft button
        this.craftBtn = Button.builder(Component.literal("CRAFT FARM KIT"), b -> performCraft())
                .bounds(this.inspX + 6, this.inspY + this.inspH - 24, this.inspW - 12, 20)
                .build();
        this.addRenderableWidget(this.craftBtn);

        // Footer Done button
        this.addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(this.width - margin - 62, this.height - 20, 62, 16).build());

        refreshInventoryCounts();
    }

    private void updateFilterLabels() {
        FarmBlueprint.Category[] cats = {null, FarmBlueprint.Category.CROP, FarmBlueprint.Category.RESOURCE,
                FarmBlueprint.Category.ANIMAL, FarmBlueprint.Category.UTILITY};
        String[] names = {"All", "Crop", "Res", "Mob", "Util"};
        for (int i = 0; i < filterBtns.size(); i++) {
            boolean active = cats[i] == activeFilter;
            filterBtns.get(i).setMessage(Component.literal(active ? "[" + names[i] + "]" : names[i]));
        }
    }

    private void rebuildFiltered() {
        filteredFarms.clear();
        for (FarmBlueprint bp : FarmRegistry.all()) {
            if (activeFilter == null || bp.category == activeFilter) {
                filteredFarms.add(bp);
            }
        }
        if (!filteredFarms.contains(selected) && !filteredFarms.isEmpty()) {
            selected = filteredFarms.get(0);
            bomScroll = 0;
        }
    }

    private void refreshInventoryCounts() {
        Minecraft mc = Minecraft.getInstance();
        cachedHave.clear();
        craftableCache.clear();
        if (mc.player == null) return;
        boolean creative = mc.player.isCreative();
        Inventory inv = mc.player.getInventory();

        for (FarmBlueprint bp : FarmRegistry.all()) {
            boolean ok = true;
            for (Map.Entry<Item, Integer> e : bp.cost().entrySet()) {
                Item item = e.getKey();
                int have = cachedHave.computeIfAbsent(item, it -> FarmBuilderService.countItem(inv, it));
                if (!creative && have < e.getValue()) {
                    ok = false;
                }
            }
            craftableCache.put(bp.id, ok);
        }

        if (craftBtn != null && selected != null) {
            boolean canCraft = Boolean.TRUE.equals(craftableCache.get(selected.id));
            craftBtn.active = canCraft;
            craftBtn.setMessage(Component.literal(creative ? "CREATE KIT (CREATIVE)" : (canCraft ? "CRAFT FARM KIT" : "MISSING MATERIALS")));
            craftBtn.setTooltip(Tooltip.create(Component.literal(canCraft
                    ? "Consumes the exact 1:1 materials above and gives you 1 placeable " + selected.displayName + " Kit."
                    : "Gather all red ingredients in your inventory to craft this farm kit.")));
        }
    }

    private void performCraft() {
        if (selected == null) return;
        refreshInventoryCounts();
        if (!Boolean.TRUE.equals(craftableCache.get(selected.id))) return;
        ClientPlayNetworking.send(new CraftFarmPayload(selected.id));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15F, 0.25F));
        this.toast = "Crafted " + selected.displayName + " Kit!";
        this.toastCol = 0xFF66FFAA;
        this.toastUntilMs = System.currentTimeMillis() + 2500L;
        this.refreshCooldown = 2; // Re-read inventory right after server packet roundtrip
    }

    private ItemStack iconFor(Item item) {
        return iconCache.computeIfAbsent(item, ItemStack::new);
    }

    @Override
    public void tick() {
        super.tick();
        if (++refreshCooldown >= 8) {
            refreshCooldown = 0;
            refreshInventoryCounts();
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        // Rendered cleanly inside extractRenderState so widgets never get blurred over
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX();
        int mouseY = g.mouseY();

        // Dark translucent Studio backdrop
        g.fill(0, 0, this.width, this.height, 0xB8070B12);

        // Top bar title
        g.text(this.font, "§b§lINSTANT FARMS §f· 1:1 Crafter Studio", 10, 9, 0xFFFFFFFF);

        // --- Left sidebar: Farm Catalog ---
        g.fill(listX, listY, listX + listW, listY + listH, 0xCC0D1420);
        g.enableScissor(listX, listY, listX + listW, listY + listH);
        int y = listY + 2 - listScroll;
        for (FarmBlueprint bp : filteredFarms) {
            if (y + CARD_H >= listY && y <= listY + listH) {
                boolean isSel = (bp == selected);
                boolean hov = mouseX >= listX && mouseX < listX + listW && mouseY >= Math.max(listY, y) && mouseY < Math.min(listY + listH, y + CARD_H);
                int bg = isSel ? 0xE01B3B54 : (hov ? 0xCC182538 : 0x80101826);
                g.fill(listX + 2, y, listX + listW - 2, y + CARD_H, bg);
                g.fill(listX + 2, y + 2, listX + 5, y + CARD_H - 2, bp.category.color);
                if (isSel) {
                    g.fill(listX + 2, y, listX + listW - 2, y + 1, 0xFF38E4FF);
                    g.fill(listX + 2, y + CARD_H - 1, listX + listW - 2, y + CARD_H, 0xFF38E4FF);
                }

                boolean canCraft = Boolean.TRUE.equals(craftableCache.get(bp.id));
                String status = canCraft ? "§a✓" : "";
                int textMaxW = listW - (canCraft ? 22 : 12);
                String name = trim(bp.displayName, textMaxW);
                g.text(this.font, name, listX + 9, y + 4, isSel ? 0xFFFFFFFF : 0xFFE2E8F0);
                if (canCraft) {
                    g.text(this.font, status, listX + listW - 14, y + 4, 0xFF55FF88);
                }
                String meta = bp.category.shortLabel + " · " + bp.sizeX + "×" + bp.sizeY + "×" + bp.sizeZ;
                g.text(this.font, meta, listX + 9, y + 14, 0xFF94A3B8);
            }
            y += CARD_H + CARD_GAP;
        }
        g.disableScissor();

        // --- Center column: Live 3D Shaded Voxel Viewport ---
        g.fill(vpX, vpY, vpX + vpW, vpY + vpH, 0xCC09101A);
        drawOutline(g, vpX, vpY, vpW, vpH, 0xAA38E4FF);
        viewport.render(g, vpX + 1, vpY + 1, vpW - 2, vpH - 2, selected);

        if (selected != null) {
            String header = selected.displayName + " · " + selected.sizeX + "×" + selected.sizeY + "×" + selected.sizeZ
                    + " · " + selected.totalBlockCount + " blk";
            String th = trim(header, vpW - 16);
            g.fill(vpX + 4, vpY + 4, vpX + 10 + this.font.width(th), vpY + 16, 0xC0070D15);
            g.text(this.font, th, vpX + 7, vpY + 6, 0xFF38E4FF);

            if (!selected.entitySummary.isEmpty()) {
                String es = trim("Includes: " + selected.entitySummary, vpW - 16);
                g.fill(vpX + 4, vpY + vpH - 18, vpX + 10 + this.font.width(es), vpY + vpH - 6, 0xC0070D15);
                g.text(this.font, es, vpX + 7, vpY + vpH - 16, 0xFFFFD24C);
            }
        }
        if (System.currentTimeMillis() < toastUntilMs && !toast.isEmpty()) {
            int tw = this.font.width(toast);
            int tx = vpX + (vpW - tw) / 2;
            g.fill(tx - 5, vpY + vpH - 36, tx + tw + 5, vpY + vpH - 22, 0xE0081612);
            g.text(this.font, toast, tx, vpY + vpH - 33, toastCol);
        }

        // --- Right column: 1:1 Bill of Materials ---
        g.fill(inspX, inspY, inspX + inspW, inspY + inspH, 0xCC0D1420);
        drawOutline(g, inspX, inspY, inspW, inspH, 0x5538E4FF);
        if (selected != null) {
            g.text(this.font, "§bEXACT 1:1 MATERIALS", inspX + 7, inspY + 6, 0xFF38E4FF);
            Minecraft mc = Minecraft.getInstance();
            boolean creative = mc.player != null && mc.player.isCreative();
            int totalTypes = selected.cost().size();
            int readyTypes = 0;
            for (Map.Entry<Item, Integer> e : selected.cost().entrySet()) {
                int have = cachedHave.getOrDefault(e.getKey(), 0);
                if (creative || have >= e.getValue()) readyTypes++;
            }
            String sub = creative ? "Creative Mode (free)" : readyTypes + " / " + totalTypes + " ingredients ready";
            g.text(this.font, sub, inspX + 7, inspY + 18, readyTypes == totalTypes ? 0xFF66FFAA : 0xFFFFAA66);
            String desc = trim(selected.subtitle, inspW - 14);
            g.text(this.font, desc, inspX + 7, inspY + 30, 0xFF94A3B8);

            g.enableScissor(inspX + 2, bomY, inspX + inspW - 2, bomY + bomH);
            int by = bomY + 1 - bomScroll;
            for (Map.Entry<Item, Integer> e : selected.cost().entrySet()) {
                if (by + BOM_ROW_H >= bomY && by <= bomY + bomH) {
                    Item item = e.getKey();
                    int need = e.getValue();
                    int have = cachedHave.getOrDefault(item, 0);
                    boolean ok = creative || have >= need;

                    g.fill(inspX + 4, by, inspX + inspW - 4, by + BOM_ROW_H - 1, ok ? 0x44123828 : 0x443B151B);
                    ItemStack icon = iconFor(item);
                    g.item(icon, inspX + 6, by + 1);
                    String countText = creative ? "×" + need : (have + "/" + need);
                    int cw = this.font.width(countText);
                    String iName = trim(icon.getHoverName().getString(), inspW - cw - 32);
                    g.text(this.font, iName, inspX + 25, by + 6, 0xFFE5EAF0);
                    g.text(this.font, countText, inspX + inspW - cw - 8, by + 6, ok ? 0xFF55FF99 : 0xFFFF6677);
                }
                by += BOM_ROW_H;
            }
            g.disableScissor();
        }

        // Subtle footer controls hint
        g.text(this.font, "Drag 3D: Orbit · Scroll: Zoom / Lists · +Z Gold Arrow = Front Chest", 10, this.height - 15, 0xFF94A3B8);

        super.extractRenderState(g);
    }

    private void drawOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int col) {
        g.fill(x, y, x + w, y + 1, col);
        g.fill(x, y + h - 1, x + w, y + h, col);
        g.fill(x, y, x + 1, y + h, col);
        g.fill(x + w - 1, y, x + w, y + h, col);
    }

    private String trim(String text, int maxW) {
        if (this.font.width(text) <= maxW) return text;
        String dots = "…";
        int dw = this.font.width(dots);
        String out = text;
        while (!out.isEmpty() && this.font.width(out) + dw > maxW) {
            out = out.substring(0, out.length() - 1);
        }
        return out + dots;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();

        // Sidebar farm selection
        if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH && event.isLeftMouse()) {
            int idx = (int) ((my - listY - 2 + listScroll) / (CARD_H + CARD_GAP));
            if (idx >= 0 && idx < filteredFarms.size()) {
                selected = filteredFarms.get(idx);
                bomScroll = 0;
                refreshInventoryCounts();
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F, 0.25F));
                return true;
            }
        }

        // Orbit drag inside 3D viewport
        if (mx >= vpX && mx < vpX + vpW && my >= vpY && my < vpY + vpH) {
            draggingOrbit = true;
            if (spinBtn != null) spinBtn.setMessage(Component.literal("Hold"));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingOrbit) {
            viewport.orbitBy(dragX, dragY);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingOrbit = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            int maxScroll = Math.max(0, filteredFarms.size() * (CARD_H + CARD_GAP) - listH + 4);
            listScroll = Math.max(0, Math.min(maxScroll, listScroll - (int) (scrollY * 24)));
            return true;
        }
        if (mouseX >= inspX && mouseX < inspX + inspW && mouseY >= bomY && mouseY < bomY + bomH && selected != null) {
            int maxScroll = Math.max(0, selected.cost().size() * BOM_ROW_H - bomH + 4);
            bomScroll = Math.max(0, Math.min(maxScroll, bomScroll - (int) (scrollY * 22)));
            return true;
        }
        if (mouseX >= vpX && mouseX < vpX + vpW && mouseY >= vpY && mouseY < vpY + vpH) {
            viewport.zoomBy(scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
