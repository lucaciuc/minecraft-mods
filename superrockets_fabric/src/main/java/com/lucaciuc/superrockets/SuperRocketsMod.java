package com.lucaciuc.superrockets;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Main entrypoint for Super Rockets by lucaciuc. */
public final class SuperRocketsMod implements ModInitializer {
    public static final String MOD_ID = "superrockets";

    @Override
    public void onInitialize() {
        Registry.register(
                BuiltInRegistries.RECIPE_SERIALIZER,
                Identifier.fromNamespaceAndPath(MOD_ID, "super_rocket"),
                SuperRocketRecipe.SERIALIZER
        );
    }
}
