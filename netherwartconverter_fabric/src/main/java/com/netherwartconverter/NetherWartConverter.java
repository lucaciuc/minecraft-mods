package com.netherwartconverter;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;

import java.util.List;

/**
 * Unpacks Nether Wart Blocks into 9 Nether Wart via a standard 1-to-9 crafting recipe
 * and ensures existing players receive the recipe in their Recipe Book on login.
 */
public final class NetherWartConverter implements ModInitializer {
    public static final String MOD_ID = "netherwartconverter";
    public static final ResourceKey<Recipe<?>> UNPACK_RECIPE_KEY = ResourceKey.create(
            Registries.RECIPE,
            Identifier.fromNamespaceAndPath(MOD_ID, "nether_wart_from_block")
    );

    @Override
    public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            server.execute(() -> {
                var player = handler.getPlayer();
                if (!player.getRecipeBook().contains(UNPACK_RECIPE_KEY)) {
                    player.awardRecipesByKey(List.of(UNPACK_RECIPE_KEY));
                }
            });
        });
    }
}
