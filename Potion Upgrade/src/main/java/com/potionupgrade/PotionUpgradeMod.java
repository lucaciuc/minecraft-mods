package com.potionupgrade;

import com.potionupgrade.cauldron.AlchemicalCauldronEvents;
import com.potionupgrade.cauldron.PotionCauldronBlock;
import com.potionupgrade.cauldron.PotionCauldronBlockEntity;
import com.potionupgrade.recipe.PotionCloningRecipe;
import com.potionupgrade.recipe.PotionRevertRecipe;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public class PotionUpgradeMod implements ModInitializer {
    public static final String MOD_ID = "potionupgrade";

    public static final ResourceKey<Block> POTION_CAULDRON_KEY = ResourceKey.create(
            Registries.BLOCK,
            Identifier.fromNamespaceAndPath(MOD_ID, "potion_cauldron")
    );

    public static final Block POTION_CAULDRON = Registry.register(
            BuiltInRegistries.BLOCK,
            POTION_CAULDRON_KEY,
            new PotionCauldronBlock(
                    BlockBehaviour.Properties.ofFullCopy(Blocks.WATER_CAULDRON)
                            .setId(POTION_CAULDRON_KEY)
                            .overrideLootTable(Blocks.CAULDRON.getLootTable())
            )
    );

    public static final BlockEntityType<PotionCauldronBlockEntity> POTION_CAULDRON_BLOCK_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            Identifier.fromNamespaceAndPath(MOD_ID, "potion_cauldron"),
            FabricBlockEntityTypeBuilder.create(PotionCauldronBlockEntity::new, POTION_CAULDRON).build()
    );

    @Override
    public void onInitialize() {
        Registry.register(
                BuiltInRegistries.RECIPE_SERIALIZER,
                Identifier.fromNamespaceAndPath(MOD_ID, "crafting_special_potion_cloning"),
                PotionCloningRecipe.SERIALIZER
        );
        Registry.register(
                BuiltInRegistries.RECIPE_SERIALIZER,
                Identifier.fromNamespaceAndPath(MOD_ID, "crafting_special_potion_revert"),
                PotionRevertRecipe.SERIALIZER
        );
        AlchemicalCauldronEvents.register();
    }
}
