package com.spawners.client.gui;

import com.spawners.data.SpawnPoint;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class SpawnerListWidget extends ContainerObjectSelectionList<SpawnerListWidget.SpawnerEntry> {
    private final SpawnersScreen parent;

    public SpawnerListWidget(Minecraft minecraft, SpawnersScreen parent, int width, int height, int y, int itemHeight) {
        super(minecraft, width, height, y, itemHeight);
        this.parent = parent;
    }

    @Override
    public int getRowWidth() {
        return Math.min(420, this.width - 24);
    }

    @Override
    protected int scrollBarX() {
        return this.width / 2 + this.getRowWidth() / 2 + 4;
    }

    /** Distance in blocks, or -1 when the spawn point is in another dimension. */
    private double distanceTo(SpawnPoint spawn) {
        var player = this.minecraft.player;
        if (player == null || !spawn.getDimension().equals(player.level().dimension().identifier().toString())) return -1;
        return Math.sqrt(player.distanceToSqr(spawn.getX(), spawn.getY(), spawn.getZ()));
    }

    /** Spawn points matching the filter: pinned first, then this dimension (nearest first), then the rest by name. */
    public void refresh(String filter, boolean resetScroll) {
        double prevScroll = this.scrollAmount();
        this.clearEntries();
        String needle = filter != null ? filter.trim().toLowerCase(Locale.ROOT) : "";
        List<SpawnPoint> shown = new ArrayList<>();
        for (SpawnPoint spawn : SpawnersManager.spawns) {
            if (needle.isEmpty()
                    || spawn.getName().toLowerCase(Locale.ROOT).contains(needle)
                    || spawn.getDescription().toLowerCase(Locale.ROOT).contains(needle)) {
                shown.add(spawn);
            }
        }
        shown.sort(Comparator
                .comparing((SpawnPoint s) -> !s.isPinned())
                .thenComparing(s -> distanceTo(s) < 0)
                .thenComparingDouble(s -> Math.max(0, distanceTo(s)))
                .thenComparing(s -> s.getName().toLowerCase(Locale.ROOT)));
        for (SpawnPoint spawn : shown) {
            this.addEntry(new SpawnerEntry(spawn, distanceTo(spawn)));
        }
        this.setScrollAmount(resetScroll ? 0 : prevScroll);
        this.refreshScrollAmount();
    }

    public class SpawnerEntry extends ContainerObjectSelectionList.Entry<SpawnerEntry> {
        private final SpawnPoint spawn;
        private final StringWidget nameWidget;
        private final StringWidget descWidget;
        private final Button pinButton;
        private final Button editButton;
        private final Button tpButton;
        private final Button deleteButton;

        public SpawnerEntry(SpawnPoint spawn, double distance) {
            this.spawn = spawn;
            boolean pinned = spawn.isPinned();

            MutableComponent title = Component.empty();
            if (pinned) {
                title.append(Component.literal("★ ").withStyle(ChatFormatting.GOLD));
            }
            title.append(Component.literal("[" + spawn.getDimensionLabel() + "] " + spawn.getName() + " " + spawn.getCoordsLabel()));
            this.nameWidget = new StringWidget(title, minecraft.font);

            String details = spawn.getDescription();
            if (distance >= 0) details = (details.isEmpty() ? "" : details + " · ") + Math.round(distance) + "m away";
            this.descWidget = new StringWidget(Component.literal(details), minecraft.font);

            Component pinLabel = pinned
                    ? Component.literal("★").withStyle(ChatFormatting.GOLD)
                    : Component.literal("☆").withStyle(ChatFormatting.GRAY);
            this.pinButton = Button.builder(pinLabel, b -> parent.togglePin(this.spawn)).bounds(0, 0, 20, 20).build();
            this.pinButton.setTooltip(Tooltip.create(Component.literal(
                    pinned ? "Unpin spawn point (currently pinned to top)" : "Pin spawn point to top of list"
            )));

            this.editButton = Button.builder(Component.literal("Edit"), b -> parent.editSpawn(this.spawn)).bounds(0, 0, 40, 20).build();

            this.tpButton = Button.builder(Component.literal("TP"), b -> {
                parent.teleportTo(this.spawn);
                parent.onClose();
            }).bounds(0, 0, 40, 20).build();

            this.deleteButton = Button.builder(Component.literal("X"), b -> parent.confirmDelete(this.spawn)).bounds(0, 0, 20, 20).build();
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(this.pinButton, this.editButton, this.tpButton, this.deleteButton);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(this.pinButton, this.editButton, this.tpButton, this.deleteButton);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor extractor, boolean hovered) {
            int entryX = this.getX();
            int entryY = this.getY();
            int entryWidth = this.getWidth();
            int entryHeight = this.getHeight();

            if (this.spawn.isPinned()) {
                extractor.fill(entryX, entryY + 1, entryX + entryWidth, entryY + entryHeight - 1, 0x18FFAA00);
                extractor.fill(entryX, entryY + 1, entryX + 2, entryY + entryHeight - 1, 0xFFFFAA00);
            }

            int textX = entryX + 5;
            int maxTextWidth = Math.max(40, entryWidth - 144);

            this.nameWidget.setMaxWidth(maxTextWidth);
            this.nameWidget.setX(textX);
            this.nameWidget.setY(entryY + 2);

            this.descWidget.setMaxWidth(maxTextWidth);
            this.descWidget.setX(textX);
            this.descWidget.setY(entryY + 13);

            this.pinButton.setX(entryX + entryWidth - 134);
            this.pinButton.setY(entryY + 3);

            this.editButton.setX(entryX + entryWidth - 110);
            this.editButton.setY(entryY + 3);

            this.tpButton.setX(entryX + entryWidth - 66);
            this.tpButton.setY(entryY + 3);

            this.deleteButton.setX(entryX + entryWidth - 22);
            this.deleteButton.setY(entryY + 3);

            this.nameWidget.extractRenderState(extractor);
            this.descWidget.extractRenderState(extractor);
            this.pinButton.extractRenderState(extractor);
            this.editButton.extractRenderState(extractor);
            this.tpButton.extractRenderState(extractor);
            this.deleteButton.extractRenderState(extractor);
        }
    }
}
