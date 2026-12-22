package com.spawners.client.gui;

import com.spawners.client.Teleporter;
import com.spawners.data.SpawnPoint;
import com.spawners.data.SpawnersManager;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class SpawnersScreen extends Screen {
    private SpawnerListWidget listWidget;
    // Survives re-init (e.g. coming back from the edit or delete-confirm screens).
    private String filter = "";
    private double savedScroll = 0.0;

    public SpawnersScreen() {
        super(Component.literal("Spawners Menu"));
    }

    @Override
    protected void init() {
        super.init();

        int centerX = this.width / 2;
        int y = SpawnersTabs.CONTENT_Y;

        for (Button tab : SpawnersTabs.create(this.minecraft, this.width, false)) {
            this.addRenderableWidget(tab);
        }

        // Add Current Location Button
        this.addRenderableWidget(Button.builder(Component.literal("Add Current Location"), b -> {
            rememberScroll();
            this.minecraft.setScreenAndShow(new AddSpawnScreen(this, null));
        }).bounds(centerX - 150, y, 195, 20).build());

        // Back: return to where you were before your last Spawners teleport
        Button backButton = Button.builder(Component.literal("Back"), b -> {
            SpawnPoint back = SpawnersManager.backPoint;
            if (back != null) {
                teleportTo(back);
                this.onClose();
            }
        }).bounds(centerX + 50, y, 100, 20).build();
        backButton.active = SpawnersManager.backPoint != null;
        this.addRenderableWidget(backButton);

        EditBox searchBox = new EditBox(this.font, centerX - 150, y + 25, 300, 20, Component.literal("Search"));
        searchBox.setHint(Component.literal("Search by name or description..."));
        searchBox.setValue(this.filter);
        searchBox.setResponder(text -> {
            this.filter = text;
            this.savedScroll = 0.0;
            this.listWidget.refresh(text, true);
        });
        this.addRenderableWidget(searchBox);

        int listY = y + 50;
        int listHeight = Math.max(40, this.height - listY);
        this.listWidget = new SpawnerListWidget(this.minecraft, this, this.width, listHeight, listY, 30);
        this.addRenderableWidget(this.listWidget);
        this.listWidget.refresh(this.filter, true);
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

    public void togglePin(SpawnPoint spawn) {
        SpawnersManager.togglePinSpawn(spawn);
        if (this.listWidget != null) {
            this.listWidget.refresh(this.filter, false);
        }
    }

    public void editSpawn(SpawnPoint spawn) {
        rememberScroll();
        this.minecraft.setScreenAndShow(new AddSpawnScreen(this, spawn));
    }

    public void confirmDelete(SpawnPoint spawn) {
        rememberScroll();
        this.minecraft.setScreenAndShow(new ConfirmScreen(
                confirmed -> {
                    if (confirmed) SpawnersManager.removeSpawn(spawn);
                    this.minecraft.setScreenAndShow(this);
                },
                Component.literal("Delete spawn point?"),
                Component.literal("\"" + spawn.getName() + "\" " + spawn.getCoordsLabel() + " will be deleted. This can't be undone.")
        ));
    }

    public void teleportTo(SpawnPoint spawn) {
        Teleporter.teleport(this.minecraft, spawn);
    }
}
