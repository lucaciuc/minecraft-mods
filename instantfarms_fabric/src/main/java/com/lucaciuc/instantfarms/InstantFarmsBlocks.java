package com.lucaciuc.instantfarms;

import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.LinkedHashMap;
import java.util.Map;

/** Registers the Farm Crafter block, all 20 Farm Kit items, and the Instant Farms Creative Tab. */
public final class InstantFarmsBlocks {
    public static final ResourceKey<Block> FARM_CRAFTER_BLOCK_KEY = ResourceKey.create(
            Registries.BLOCK, Identifier.fromNamespaceAndPath(InstantFarmsMod.MOD_ID, "farm_crafter")
    );
    public static final Block FARM_CRAFTER_BLOCK = Registry.register(
            BuiltInRegistries.BLOCK,
            FARM_CRAFTER_BLOCK_KEY,
            new FarmCrafterBlock(
                    BlockBehaviour.Properties.ofFullCopy(Blocks.CRAFTING_TABLE)
                            .setId(FARM_CRAFTER_BLOCK_KEY)
            )
    );

    public static final ResourceKey<Item> FARM_CRAFTER_ITEM_KEY = ResourceKey.create(
            Registries.ITEM, Identifier.fromNamespaceAndPath(InstantFarmsMod.MOD_ID, "farm_crafter")
    );
    public static final Item FARM_CRAFTER_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            FARM_CRAFTER_ITEM_KEY,
            new BlockItem(FARM_CRAFTER_BLOCK, new Item.Properties().setId(FARM_CRAFTER_ITEM_KEY).useBlockDescriptionPrefix())
    );

    public static final Map<String, Item> FARM_KIT_ITEMS = new LinkedHashMap<>();

    static {
        for (FarmBlueprint bp : FarmRegistry.all()) {
            ResourceKey<Item> key = ResourceKey.create(
                    Registries.ITEM, Identifier.fromNamespaceAndPath(InstantFarmsMod.MOD_ID, "farm_" + bp.id)
            );
            Item.Properties props = new Item.Properties().setId(key).stacksTo(16);
            if (bp.megaOf != null) props.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            Item item = Registry.register(BuiltInRegistries.ITEM, key, new FarmKitItem(bp.id, props));
            FARM_KIT_ITEMS.put(bp.id, item);
        }
    }

    public static final ResourceKey<CreativeModeTab> TAB_KEY = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath(InstantFarmsMod.MOD_ID, "farms")
    );

    public static void initialize() {
        Registry.register(
                BuiltInRegistries.CREATIVE_MODE_TAB,
                TAB_KEY,
                FabricCreativeModeTab.builder()
                        .icon(() -> new ItemStack(FARM_CRAFTER_ITEM))
                        .title(Component.translatable("itemGroup.instantfarms.farms"))
                        .displayItems((params, output) -> {
                            output.accept(FARM_CRAFTER_ITEM);
                            for (Item kit : FARM_KIT_ITEMS.values()) {
                                output.accept(kit);
                            }
                        })
                        .build()
        );
    }

    public static Item getKitItem(String farmId) {
        return FARM_KIT_ITEMS.get(farmId);
    }

    private InstantFarmsBlocks() {
    }
}
