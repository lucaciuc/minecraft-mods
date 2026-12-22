package com.armoredelytra;

import com.armoredelytra.recipe.ArmoredElytraCombineRecipe;
import com.armoredelytra.recipe.ArmoredElytraSplitRecipe;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

public final class ArmoredElytraMod implements ModInitializer {
    public static final String MOD_ID = "armoredelytra";

    @Override
    public void onInitialize() {
        Registry.register(
                BuiltInRegistries.RECIPE_SERIALIZER,
                Identifier.fromNamespaceAndPath(MOD_ID, "combine"),
                ArmoredElytraCombineRecipe.SERIALIZER
        );
        Registry.register(
                BuiltInRegistries.RECIPE_SERIALIZER,
                Identifier.fromNamespaceAndPath(MOD_ID, "split"),
                ArmoredElytraSplitRecipe.SERIALIZER
        );
    }
}
