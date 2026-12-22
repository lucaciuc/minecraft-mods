package com.spawners.client.gui;

import com.spawners.client.Teleporter;
import com.spawners.data.DeathPoint;
import com.spawners.data.SpawnersManager;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The "Deaths" tab: every recorded death location (pinned first, then newest first), with pin, teleport, and delete. */
public class DeathsScreen extends Screen {
    private Button deathsTab;
    private Button clearAllButton;
    private DeathListWidget listWidget;
    private double savedScroll = 0.0;

    public DeathsScreen() {
        super(Component.literal("Spawners Menu - Deaths"));
    }

    @Override
    protected void init() {
        super.init();

        int centerX = this.width / 2;
        int y = SpawnersTabs.CONTENT_Y;

        List<Button> tabs = SpawnersTabs.create(this.minecraft, this.width, true);
        for (Button tab : tabs) {
            this.addRenderableWidget(tab);
        }
        this.deathsTab = tabs.get(1);

        this.clearAllButton = Button.builder(Component.literal("Clear All Deaths"), b -> confirmClearAll())
                .bounds(centerX - 150, y, 300, 20).build();
        this.addRenderableWidget(this.clearAllButton);
        updateClearButton();

        int listY = y + 25;
        int listHeight = Math.max(40, this.height - listY);
        this.listWidget = new DeathListWidget(this.minecraft, this, this.width, listHeight, listY, 30);
        this.addRenderableWidget(this.listWidget);
        this.listWidget.refresh(false);
        if (this.savedScroll > 0.0) {
            this.listWidget.setScrollAmount(this.savedScroll);
            this.listWidget.refreshScrollAmount();
        }
    }

    private void rememberScroll() {
        if (this.listWidget != null) {
            this.savedScroll = this.listWidget.scrollAmount();
        }
    }

    private void updateClearButton() {
        if (this.clearAllButton == null) return;
        int total = SpawnersManager.deaths.size();
        int pinned = SpawnersManager.countPinnedDeaths();
        int unpinned = total - pinned;

        if (total == 0) {
            this.clearAllButton.setMessage(Component.literal("Clear All Deaths"));
            this.clearAllButton.active = false;
            this.clearAllButton.setTooltip(null);
        } else if (pinned == 0) {
            this.clearAllButton.setMessage(Component.literal("Clear All Deaths"));
            this.clearAllButton.active = true;
            this.clearAllButton.setTooltip(null);
        } else if (unpinned > 0) {
            this.clearAllButton.setMessage(Component.literal("Clear Unpinned Deaths (" + unpinned + ")"));
            this.clearAllButton.active = true;
            this.clearAllButton.setTooltip(Tooltip.create(Component.literal(
                    "Deletes " + unpinned + " unpinned death(s) and keeps your " + pinned + " pinned death(s)."
            )));
        } else {
            this.clearAllButton.setMessage(Component.literal("Clear Unpinned Deaths (All Pinned)"));
            this.clearAllButton.active = false;
            this.clearAllButton.setTooltip(Tooltip.create(Component.literal(
                    "All recorded deaths are pinned. Unpin one or click X to delete it."
            )));
        }
    }

    public void togglePin(DeathPoint death) {
        SpawnersManager.togglePinDeath(death);
        if (this.listWidget != null) {
            this.listWidget.refresh(true);
        }
        updateClearButton();
    }

    public void teleportTo(DeathPoint death) {
        boolean forceOriginal = this.minecraft != null && this.minecraft.hasShiftDown();
        Teleporter.teleportToDeath(this.minecraft, death, forceOriginal);
        this.onClose();
    }

    public void delete(DeathPoint death) {
        if (death.isPinned()) {
            rememberScroll();
            this.minecraft.setScreenAndShow(new ConfirmScreen(
                    confirmed -> {
                        if (confirmed) SpawnersManager.removeDeath(death);
                        this.minecraft.setScreenAndShow(this);
                    },
                    Component.literal("Delete pinned death?"),
                    Component.literal("[" + death.getDimensionLabel() + "] " + death.getCoordsLabel() + " is pinned. Delete it anyway?")
            ));
            return;
        }
        SpawnersManager.removeDeath(death);
        if (this.listWidget != null) {
            this.listWidget.refresh(true);
        }
        if (this.deathsTab != null) {
            this.deathsTab.setMessage(Component.literal("Deaths (" + SpawnersManager.deaths.size() + ")"));
        }
        updateClearButton();
    }

    private void confirmClearAll() {
        int pinned = SpawnersManager.countPinnedDeaths();
        int unpinned = SpawnersManager.deaths.size() - pinned;
        if (unpinned <= 0) return;

        Component title = pinned > 0
                ? Component.literal("Clear unpinned death locations?")
                : Component.literal("Clear all death locations?");
        Component desc = pinned > 0
                ? Component.literal("All " + unpinned + " unpinned deaths will be deleted. Your " + pinned + " pinned death(s) will be kept.")
                : Component.literal("All " + unpinned + " recorded deaths will be deleted. This can't be undone.");

        this.minecraft.setScreenAndShow(new ConfirmScreen(
                confirmed -> {
                    if (confirmed) SpawnersManager.clearUnpinnedDeaths();
                    this.minecraft.setScreenAndShow(new DeathsScreen());
                },
                title,
                desc
        ));
    }
}
