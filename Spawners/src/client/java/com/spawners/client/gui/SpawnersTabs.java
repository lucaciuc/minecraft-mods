package com.spawners.client.gui;

import com.spawners.data.SpawnersManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The "Spawn Points | Deaths" tab row at the top of both Spawners screens. The current tab is greyed out. */
final class SpawnersTabs {
    static final int TAB_Y = 8;
    /** First y below the tab row. */
    static final int CONTENT_Y = 32;

    private SpawnersTabs() {
    }

    static List<Button> create(Minecraft minecraft, int screenWidth, boolean deathsSelected) {
        int centerX = screenWidth / 2;
        Button spawnsTab = Button.builder(Component.literal("Spawn Points (" + SpawnersManager.spawns.size() + ")"),
                b -> minecraft.setScreenAndShow(new SpawnersScreen())).bounds(centerX - 150, TAB_Y, 148, 20).build();
        Button deathsTab = Button.builder(Component.literal("Deaths (" + SpawnersManager.deaths.size() + ")"),
                b -> minecraft.setScreenAndShow(new DeathsScreen())).bounds(centerX + 2, TAB_Y, 148, 20).build();
        spawnsTab.active = deathsSelected;
        deathsTab.active = !deathsSelected;
        return List.of(spawnsTab, deathsTab);
    }
}
