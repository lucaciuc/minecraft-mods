package com.spawners.client.gui;

import com.spawners.data.DeathPoint;
import com.spawners.data.SpawnersManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class DeathListWidget extends ContainerObjectSelectionList<DeathListWidget.DeathEntry> {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final DeathsScreen parent;

    public DeathListWidget(Minecraft minecraft, DeathsScreen parent, int width, int height, int y, int itemHeight) {
        super(minecraft, width, height, y, itemHeight);
        this.parent = parent;
    }

    @Override
    public int getRowWidth() {
        return Math.min(440, this.width - 24);
    }

    @Override
    protected int scrollBarX() {
        return this.width / 2 + this.getRowWidth() / 2 + 4;
    }

    /** Distance in blocks, or -1 when the death was in another dimension. */
    private double distanceTo(DeathPoint death) {
        var player = this.minecraft.player;
        if (player == null || !death.getDimension().equals(player.level().dimension().identifier().toString())) return -1;
        return Math.sqrt(player.distanceToSqr(death.getX(), death.getY(), death.getZ()));
    }

    public void refresh(boolean preserveScroll) {
        double prevScroll = this.scrollAmount();
        this.clearEntries();
        // SpawnersManager keeps deaths newest first; stable sort floats pinned deaths to the top.
        List<DeathPoint> ordered = new ArrayList<>(SpawnersManager.deaths);
        ordered.sort(Comparator.comparing((DeathPoint d) -> !d.isPinned()));
        for (DeathPoint death : ordered) {
            this.addEntry(new DeathEntry(death, distanceTo(death)));
        }
        this.setScrollAmount(preserveScroll ? prevScroll : 0);
        this.refreshScrollAmount();
    }

    public class DeathEntry extends ContainerObjectSelectionList.Entry<DeathEntry> {
        private final DeathPoint death;
        private final StringWidget placeWidget;
        private final StringWidget detailsWidget;
        private final Button pinButton;
        private final Button tpButton;
        private final Button deleteButton;

        public DeathEntry(DeathPoint death, double distance) {
            this.death = death;
            boolean pinned = death.isPinned();

            MutableComponent place = Component.empty();
            if (pinned) {
                place.append(Component.literal("★ ").withStyle(ChatFormatting.GOLD));
            }
            place.append(Component.literal("[" + death.getDimensionLabel() + "] " + death.getCoordsLabel()));
            if (death.hasSafeCorrection()) {
                place.append(Component.literal(" [orig: " + death.getOriginalCoordsRaw() + "]").withStyle(ChatFormatting.GRAY));
            }
            if (distance >= 0) {
                place.append(Component.literal(" - " + Math.round(distance) + "m away"));
            }
            this.placeWidget = new StringWidget(place, minecraft.font);

            String cause = death.getCause() != null ? death.getCause() : "Unknown cause";
            MutableComponent details = Component.literal(TIME_FORMAT.format(Instant.ofEpochMilli(death.getTime())) + " · ");
            if (death.hasSafeCorrection()) {
                String tag = death.getSafeReason() != null ? "Safe: " + death.getSafeReason() : "Safe TP";
                details.append(Component.literal("[" + tag + "]").withStyle(ChatFormatting.GOLD));
                details.append(Component.literal(" · "));
            }
            details.append(Component.literal(cause));
            this.detailsWidget = new StringWidget(details, minecraft.font);

            Component pinLabel = pinned
                    ? Component.literal("★").withStyle(ChatFormatting.GOLD)
                    : Component.literal("☆").withStyle(ChatFormatting.GRAY);
            this.pinButton = Button.builder(pinLabel, b -> parent.togglePin(this.death)).bounds(0, 0, 20, 20).build();
            this.pinButton.setTooltip(Tooltip.create(Component.literal(
                    pinned
                            ? "Unpin death\nPinned deaths stay at the top and are kept on Clear / auto-prune."
                            : "Pin death to top\nProtected from Clear Unpinned and 50-death auto-prune."
            )));

            this.tpButton = Button.builder(Component.literal("TP"), b -> parent.teleportTo(this.death)).bounds(0, 0, 40, 20).build();
            if (death.hasSafeCorrection()) {
                String reasonPart = death.getSafeReason() != null ? " (" + death.getSafeReason() + ")" : "";
                this.tpButton.setTooltip(Tooltip.create(Component.literal(
                        "Safe landing: " + death.getCoordsLabel()
                                + "\nOriginal death: (" + death.getOriginalCoordsRaw() + ")" + reasonPart
                                + "\nHold Shift + click to TP to original death coords."
                )));
            } else {
                this.tpButton.setTooltip(Tooltip.create(Component.literal(
                        "Teleport to death location (checked for safety on TP).\n"
                                + "Hold Shift + click to bypass safety check."
                )));
            }

            this.deleteButton = Button.builder(Component.literal("X"), b -> parent.delete(this.death)).bounds(0, 0, 20, 20).build();
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(this.pinButton, this.tpButton, this.deleteButton);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(this.pinButton, this.tpButton, this.deleteButton);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor extractor, boolean hovered) {
            int entryX = this.getX();
            int entryY = this.getY();
            int entryWidth = this.getWidth();
            int entryHeight = this.getHeight();

            if (this.death.isPinned()) {
                extractor.fill(entryX, entryY + 1, entryX + entryWidth, entryY + entryHeight - 1, 0x18FFAA00);
                extractor.fill(entryX, entryY + 1, entryX + 2, entryY + entryHeight - 1, 0xFFFFAA00);
            }

            int textX = entryX + 5;
            int maxTextWidth = Math.max(40, entryWidth - 100);

            this.placeWidget.setMaxWidth(maxTextWidth);
            this.placeWidget.setX(textX);
            this.placeWidget.setY(entryY + 2);

            this.detailsWidget.setMaxWidth(maxTextWidth);
            this.detailsWidget.setX(textX);
            this.detailsWidget.setY(entryY + 13);

            this.pinButton.setX(entryX + entryWidth - 90);
            this.pinButton.setY(entryY + 3);

            this.tpButton.setX(entryX + entryWidth - 66);
            this.tpButton.setY(entryY + 3);

            this.deleteButton.setX(entryX + entryWidth - 22);
            this.deleteButton.setY(entryY + 3);

            this.placeWidget.extractRenderState(extractor);
            this.detailsWidget.extractRenderState(extractor);
            this.pinButton.extractRenderState(extractor);
            this.tpButton.extractRenderState(extractor);
            this.deleteButton.extractRenderState(extractor);
        }
    }
}
