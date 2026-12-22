package com.lucaciuc.remotestorage.client;

import com.lucaciuc.remotestorage.RemoteStoragePayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RemoteStorageScreen extends Screen {
    private static final int PANEL_W = 412;
    private static final int PANEL_H = 232;
    private static final int LEFT_W = 228;
    private static final int ROW_H = 22;
    private static final int VISIBLE_ROWS = 7;

    private static final String[] DIM_FILTERS = {"All", "Overworld", "Nether", "End", "Ender"};

    private int leftPos;
    private int topPos;

    private EditBox searchBox;
    private Button dimFilterBtn;
    private Button targetBtn;

    private String query = "";
    private int dimFilterIndex = 0;
    private int scrollOffset = 0;
    // -1 = Smart Match, 0..N-1 = index into lastContainers
    private int depositTargetIndex = -1;

    private final List<RemoteStoragePayloads.RemoteItemView> filtered = new ArrayList<>();

    public RemoteStorageScreen() {
        super(Component.literal("Remote Storage Terminal"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        this.leftPos = (this.width - PANEL_W) / 2;
        this.topPos = (this.height - PANEL_H) / 2;

        this.searchBox = new EditBox(this.font, this.leftPos + 8, this.topPos + 20, 148, 16, Component.literal("Search"));
        this.searchBox.setMaxLength(64);
        this.searchBox.setHint(Component.literal("Search item or enchant...").withStyle(ChatFormatting.DARK_GRAY));
        this.searchBox.setValue(this.query);
        this.searchBox.setResponder(text -> {
            this.query = text == null ? "" : text;
            this.scrollOffset = 0;
            rebuildFilteredList();
        });
        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);

        this.dimFilterBtn = Button.builder(Component.literal(DIM_FILTERS[this.dimFilterIndex]), btn -> {
            this.dimFilterIndex = (this.dimFilterIndex + 1) % DIM_FILTERS.length;
            btn.setMessage(Component.literal(DIM_FILTERS[this.dimFilterIndex]));
            this.scrollOffset = 0;
            rebuildFilteredList();
        }).bounds(this.leftPos + 160, this.topPos + 19, 64, 18).build();
        this.addRenderableWidget(this.dimFilterBtn);

        Button scanBtn = Button.builder(Component.literal("Scan 32m"), btn -> {
            if (ClientPlayNetworking.canSend(RemoteStoragePayloads.RequestSyncPayload.TYPE)) {
                ClientPlayNetworking.send(new RemoteStoragePayloads.RequestSyncPayload(true));
            }
        }).bounds(this.leftPos + 228, this.topPos + 19, 58, 18).build();
        this.addRenderableWidget(scanBtn);

        this.targetBtn = Button.builder(Component.literal(getTargetButtonLabel()), btn -> {
            int count = RemoteStorageClientMod.lastContainers.size();
            if (count == 0) {
                this.depositTargetIndex = -1;
            } else {
                this.depositTargetIndex++;
                if (this.depositTargetIndex >= count) {
                    this.depositTargetIndex = -1;
                }
            }
            btn.setMessage(Component.literal(getTargetButtonLabel()));
        }).bounds(this.leftPos + 240, this.topPos + 44, 164, 18).build();
        this.addRenderableWidget(this.targetBtn);

        Button quickStackBtn = Button.builder(Component.literal("Quick Stack All").withStyle(ChatFormatting.AQUA), btn -> {
            if (ClientPlayNetworking.canSend(RemoteStoragePayloads.DepositItemPayload.TYPE)) {
                ClientPlayNetworking.send(new RemoteStoragePayloads.DepositItemPayload(
                        0, 0, true, true, false, "", BlockPos.ZERO
                ));
            }
        }).bounds(this.leftPos + 240, this.topPos + 184, 164, 18).build();
        this.addRenderableWidget(quickStackBtn);

        Button refreshBtn = Button.builder(Component.literal("Refresh"), btn -> {
            if (ClientPlayNetworking.canSend(RemoteStoragePayloads.RequestSyncPayload.TYPE)) {
                ClientPlayNetworking.send(new RemoteStoragePayloads.RequestSyncPayload(false));
            }
        }).bounds(this.leftPos + 290, this.topPos + 19, 54, 18).build();
        this.addRenderableWidget(refreshBtn);

        Button closeBtn = Button.builder(Component.literal("Close"), btn -> this.onClose())
                .bounds(this.leftPos + 348, this.topPos + 19, 56, 18).build();
        this.addRenderableWidget(closeBtn);

        rebuildFilteredList();
    }

    public void onDataSynced() {
        if (this.depositTargetIndex >= RemoteStorageClientMod.lastContainers.size()) {
            this.depositTargetIndex = -1;
        }
        if (this.targetBtn != null) {
            this.targetBtn.setMessage(Component.literal(getTargetButtonLabel()));
        }
        rebuildFilteredList();
    }

    private String getTargetButtonLabel() {
        if (this.depositTargetIndex < 0 || this.depositTargetIndex >= RemoteStorageClientMod.lastContainers.size()) {
            return "Put Target: Smart Match";
        }
        String label = RemoteStorageClientMod.lastContainers.get(this.depositTargetIndex).label();
        if (label.length() > 22) {
            label = label.substring(0, 21) + "..";
        }
        return "To: " + label;
    }

    private void rebuildFilteredList() {
        this.filtered.clear();
        String q = this.query.trim().toLowerCase(Locale.ROOT);
        String dimFilter = DIM_FILTERS[this.dimFilterIndex];

        for (RemoteStoragePayloads.RemoteItemView view : RemoteStorageClientMod.lastItems) {
            if (!matchesDimFilter(view, dimFilter)) {
                continue;
            }
            if (!q.isEmpty() && !matchesQuery(view, q)) {
                continue;
            }
            this.filtered.add(view);
        }
        int maxScroll = Math.max(0, this.filtered.size() - VISIBLE_ROWS);
        this.scrollOffset = Math.clamp(this.scrollOffset, 0, maxScroll);
    }

    private static boolean matchesDimFilter(RemoteStoragePayloads.RemoteItemView view, String filter) {
        return switch (filter) {
            case "Overworld" -> !view.isEnder() && "minecraft:overworld".equals(view.dimension());
            case "Nether" -> !view.isEnder() && "minecraft:the_nether".equals(view.dimension());
            case "End" -> !view.isEnder() && "minecraft:the_end".equals(view.dimension());
            case "Ender" -> view.isEnder();
            default -> true;
        };
    }

    private static boolean matchesQuery(RemoteStoragePayloads.RemoteItemView view, String q) {
        ItemStack stack = view.stack();
        if (stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (view.sourceLabel().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        if (!enchants.isEmpty()) {
            for (Holder<Enchantment> h : enchants.keySet()) {
                if (h.getRegisteredName().toLowerCase(Locale.ROOT).contains(q)) {
                    return true;
                }
                if (h.value().description().getString().toLowerCase(Locale.ROOT).contains(q)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        // Dark terminal panel background
        extractor.fill(this.leftPos, this.topPos, this.leftPos + PANEL_W, this.topPos + PANEL_H, 0xEC161820);
        extractor.outline(this.leftPos, this.topPos, PANEL_W, PANEL_H, 0xFF4D5875);

        // Title bar
        String titleStr = "Remote Storage  (" + RemoteStorageClientMod.lastTotalContainers + " containers | " + this.filtered.size() + " stacks)";
        extractor.text(this.font, titleStr, this.leftPos + 10, this.topPos + 7, 0xFF88E4FF, true);

        // Left list container box
        int listX = this.leftPos + 8;
        int listY = this.topPos + 44;
        int listH = VISIBLE_ROWS * ROW_H + 4;
        extractor.fill(listX, listY, listX + LEFT_W, listY + listH, 0xCC0F1117);
        extractor.outline(listX, listY, LEFT_W, listH, 0xFF394158);

        int mx = extractor.mouseX();
        int my = extractor.mouseY();
        ItemStack hoveredStack = ItemStack.EMPTY;

        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int idx = this.scrollOffset + row;
            if (idx >= this.filtered.size()) {
                break;
            }
            RemoteStoragePayloads.RemoteItemView view = this.filtered.get(idx);
            int rx = listX + 2;
            int ry = listY + 2 + row * ROW_H;
            int rw = LEFT_W - 10;
            boolean hovered = mx >= rx && mx < rx + rw && my >= ry && my < ry + ROW_H;

            extractor.fill(rx, ry, rx + rw, ry + ROW_H - 1, hovered ? 0xFF28344D : (row % 2 == 0 ? 0x801C202B : 0x80161922));
            extractor.item(view.stack(), rx + 2, ry + 2);
            extractor.itemDecorations(this.font, view.stack(), rx + 2, ry + 2);

            String name = trimToWidth(view.stack().getHoverName().getString(), rw - 24);
            String loc = trimToWidth(view.sourceLabel(), rw - 24);
            extractor.text(this.font, name, rx + 22, ry + 2, 0xFFFFFFFF, false);
            extractor.text(this.font, loc, rx + 22, ry + 12, view.isEnder() ? 0xFFC58CFF : 0xFF8FA0B8, false);

            if (hovered) {
                hoveredStack = view.stack();
            }
        }

        if (this.filtered.isEmpty()) {
            extractor.centeredText(this.font, "No matching items (click Scan 32m!)", listX + LEFT_W / 2, listY + 68, 0xFF9099AD);
        }

        // Scrollbar thumb
        int maxScroll = Math.max(0, this.filtered.size() - VISIBLE_ROWS);
        if (maxScroll > 0) {
            int barX = listX + LEFT_W - 6;
            int barH = listH - 4;
            int thumbH = Math.max(16, (barH * VISIBLE_ROWS) / this.filtered.size());
            int thumbY = listY + 2 + ((barH - thumbH) * this.scrollOffset) / maxScroll;
            extractor.fill(barX, listY + 2, barX + 4, listY + listH - 2, 0x60101218);
            extractor.fill(barX, thumbY, barX + 4, thumbY + thumbH, 0xFF6B85B8);
        }

        // Right panel: Player Inventory Deposit Grid (9x4)
        int invX = this.leftPos + 240;
        int invY = this.topPos + 66;
        extractor.text(this.font, "Your Inventory (Click to Store)", invX, invY, 0xFFD0D8E8, false);

        int gridY = invY + 12;
        if (this.minecraft != null && this.minecraft.player != null) {
            Inventory inv = this.minecraft.player.getInventory();
            for (int r = 0; r < 4; r++) {
                int yOff = r == 3 ? 6 : 0; // small gap before hotbar row
                for (int c = 0; c < 9; c++) {
                    int invSlot = (r < 3) ? (9 + r * 9 + c) : c;
                    int sx = invX + c * 18;
                    int sy = gridY + r * 18 + yOff;
                    boolean hov = mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18;

                    extractor.fill(sx + 1, sy + 1, sx + 17, sy + 17, hov ? 0xFF334766 : 0xA0232734);
                    extractor.outline(sx, sy, 18, 18, hov ? 0xFF7FA8E8 : 0x80424A60);

                    ItemStack stack = inv.getItem(invSlot);
                    if (!stack.isEmpty()) {
                        extractor.item(stack, sx + 1, sy + 1);
                        extractor.itemDecorations(this.font, stack, sx + 1, sy + 1);
                        if (hov) {
                            hoveredStack = stack;
                        }
                    }
                }
            }
        }

        // Bottom status bar
        String footer = !RemoteStorageClientMod.lastStatusMessage.isEmpty()
                ? RemoteStorageClientMod.lastStatusMessage
                : "Left-click: Stack | Right-click: 1 | Scroll to browse";
        extractor.text(this.font, trimToWidth(footer, PANEL_W - 20), this.leftPos + 10, this.topPos + PANEL_H - 18, 0xFFA4E8A0, false);

        // Render buttons & search EditBox on top
        super.extractRenderState(extractor);

        if (!hoveredStack.isEmpty()) {
            extractor.setTooltipForNextFrame(this.font, hoveredStack, mx, my);
        }
    }

    private String trimToWidth(String text, int maxPx) {
        if (this.font.width(text) <= maxPx) {
            return text;
        }
        String suffix = "...";
        int limit = Math.max(10, maxPx - this.font.width(suffix));
        return this.font.plainSubstrByWidth(text, limit) + suffix;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxScroll = Math.max(0, this.filtered.size() - VISIBLE_ROWS);
        if (maxScroll > 0) {
            int delta = scrollY > 0 ? -1 : 1;
            this.scrollOffset = Math.clamp(this.scrollOffset + delta, 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        double mx = event.x();
        double my = event.y();
        boolean isLeft = event.isLeftMouse();
        boolean isRight = event.isRightMouse();
        if (!isLeft && !isRight) {
            return false;
        }

        // Check click on Left Remote Storage Item List (Take)
        int listX = this.leftPos + 10;
        int listY = this.topPos + 46;
        int rw = LEFT_W - 10;
        if (mx >= listX && mx < listX + rw && my >= listY && my < listY + VISIBLE_ROWS * ROW_H) {
            int row = (int) ((my - listY) / ROW_H);
            int idx = this.scrollOffset + row;
            if (idx >= 0 && idx < this.filtered.size()) {
                RemoteStoragePayloads.RemoteItemView view = this.filtered.get(idx);
                int amount = isRight ? 1 : view.stack().getCount();
                if (ClientPlayNetworking.canSend(RemoteStoragePayloads.TakeItemPayload.TYPE)) {
                    ClientPlayNetworking.send(new RemoteStoragePayloads.TakeItemPayload(
                            view.isEnder(),
                            view.dimension(),
                            view.pos(),
                            view.containerSlot(),
                            view.shulkerSlot(),
                            amount
                    ));
                }
                return true;
            }
        }

        // Check click on Right Player Inventory Grid (Deposit)
        int invX = this.leftPos + 240;
        int gridY = this.topPos + 78;
        if (this.minecraft != null && this.minecraft.player != null) {
            Inventory inv = this.minecraft.player.getInventory();
            for (int r = 0; r < 4; r++) {
                int yOff = r == 3 ? 6 : 0;
                for (int c = 0; c < 9; c++) {
                    int sx = invX + c * 18;
                    int sy = gridY + r * 18 + yOff;
                    if (mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18) {
                        int invSlot = (r < 3) ? (9 + r * 9 + c) : c;
                        ItemStack stack = inv.getItem(invSlot);
                        if (!stack.isEmpty() && ClientPlayNetworking.canSend(RemoteStoragePayloads.DepositItemPayload.TYPE)) {
                            int amount = isRight ? 1 : stack.getCount();
                            boolean smart = this.depositTargetIndex < 0 || this.depositTargetIndex >= RemoteStorageClientMod.lastContainers.size();
                            boolean targetEnder = false;
                            String targetDim = "";
                            BlockPos targetPos = BlockPos.ZERO;
                            if (!smart) {
                                RemoteStoragePayloads.ContainerSummary target = RemoteStorageClientMod.lastContainers.get(this.depositTargetIndex);
                                targetEnder = target.isEnder();
                                targetDim = target.dimension();
                                targetPos = target.pos();
                            }
                            ClientPlayNetworking.send(new RemoteStoragePayloads.DepositItemPayload(
                                    invSlot, amount, false, smart, targetEnder, targetDim, targetPos
                            ));
                        }
                        return true;
                    }
                }
            }
        }

        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.input() == InputConstants.KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        // Close with J when search box isn't focused (or allow typing 'j' freely while typing in search!)
        if (!this.searchBox.isFocused() && RemoteStorageClientMod.openTerminalKey.matches(event)) {
            this.onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
