package com.truesilktouch;

import com.truesilktouch.mixin.CandleCakeBlockAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;

import java.util.ArrayList;
import java.util.List;

/**
 * Enables Silk Touch on logical survival blocks vanilla refuses to drop:
 * Budding Amethyst, Monster Spawner, Trial Spawner, Reinforced Deepslate,
 * Suspicious Sand &amp; Gravel, uneaten Cake &amp; Candle Cakes, Farmland, Dirt Path,
 * Frogspawn, and Chorus Plant.
 */
public final class TrueSilkTouchHelper {
    public static final String SAVED_BE_KEY = "truesilktouch_be";

    private TrueSilkTouchHelper() {
    }

    public static boolean hasSilkTouch(ItemInstance tool, Level level) {
        if (tool == null || level == null) return false;
        var opt = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SILK_TOUCH);
        if (opt.isEmpty()) return false;
        return EnchantmentHelper.getItemEnchantmentLevel(opt.get(), tool) > 0;
    }

    public static boolean isPickaxe(ItemInstance tool) {
        return tool instanceof ItemStack stack && stack.is(ItemTags.PICKAXES);
    }

    /**
     * Returns custom Silk Touch drops for supported blocks, or {@code null} to fall back to vanilla drops.
     */
    public static List<ItemStack> getSilkDrops(
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            BlockEntity blockEntity,
            Entity breaker,
            ItemInstance tool
    ) {
        if (!hasSilkTouch(tool, level)) return null;

        Block block = state.getBlock();

        if (block == Blocks.BUDDING_AMETHYST && isPickaxe(tool)) {
            return List.of(new ItemStack(Items.BUDDING_AMETHYST));
        }

        if (block == Blocks.REINFORCED_DEEPSLATE && isPickaxe(tool)) {
            return List.of(new ItemStack(Items.REINFORCED_DEEPSLATE));
        }

        if (block == Blocks.SPAWNER && isPickaxe(tool)) {
            ItemStack drop = new ItemStack(Items.SPAWNER);
            if (blockEntity != null) {
                CompoundTag beTag = blockEntity.saveCustomOnly(level.registryAccess());
                storeBlockEntityTag(drop, beTag);
                Component mobName = extractSpawnerMobName(beTag);
                if (mobName != null) {
                    drop.set(DataComponents.LORE, new ItemLore(List.of(
                            Component.literal("Spawns: ").withStyle(ChatFormatting.GRAY)
                                    .append(mobName.copy().withStyle(ChatFormatting.AQUA))
                    )));
                }
            }
            return List.of(drop);
        }

        if (block == Blocks.TRIAL_SPAWNER && isPickaxe(tool)) {
            ItemStack drop = new ItemStack(Items.TRIAL_SPAWNER);
            if (blockEntity != null) {
                CompoundTag beTag = blockEntity.saveCustomOnly(level.registryAccess());
                storeBlockEntityTag(drop, beTag);
                drop.set(DataComponents.LORE, new ItemLore(List.of(
                        Component.literal("Preserves Trial Spawner configuration").withStyle(ChatFormatting.GRAY)
                )));
            }
            return List.of(drop);
        }

        if (block == Blocks.SUSPICIOUS_SAND || block == Blocks.SUSPICIOUS_GRAVEL) {
            ItemStack drop = new ItemStack(block == Blocks.SUSPICIOUS_SAND ? Items.SUSPICIOUS_SAND : Items.SUSPICIOUS_GRAVEL);
            if (blockEntity != null) {
                CompoundTag beTag = blockEntity.saveCustomOnly(level.registryAccess());
                storeBlockEntityTag(drop, beTag);
                drop.set(DataComponents.LORE, new ItemLore(List.of(
                        Component.literal("Preserves buried archaeology loot").withStyle(ChatFormatting.GOLD)
                )));
            }
            return List.of(drop);
        }

        if (block == Blocks.CAKE && state.getValue(CakeBlock.BITES) == 0) {
            return List.of(new ItemStack(Items.CAKE));
        }

        if (block instanceof CandleCakeBlock candleCake) {
            List<ItemStack> drops = new ArrayList<>(2);
            drops.add(new ItemStack(Items.CAKE));
            Block candle = ((CandleCakeBlockAccessor) candleCake).truesilktouch$getCandleBlock();
            if (candle != null) {
                drops.add(new ItemStack(candle));
            }
            return drops;
        }

        if (block == Blocks.FARMLAND) {
            return List.of(new ItemStack(Items.FARMLAND));
        }

        if (block == Blocks.DIRT_PATH) {
            return List.of(new ItemStack(Items.DIRT_PATH));
        }

        if (block == Blocks.FROGSPAWN) {
            return List.of(new ItemStack(Items.FROGSPAWN));
        }

        if (block == Blocks.CHORUS_PLANT) {
            return List.of(new ItemStack(Items.CHORUS_PLANT));
        }

        return null;
    }

    private static void storeBlockEntityTag(ItemStack stack, CompoundTag beTag) {
        if (beTag == null || beTag.isEmpty()) return;
        CompoundTag wrapper = new CompoundTag();
        wrapper.put(SAVED_BE_KEY, beTag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(wrapper));
    }

    /** Restores saved Spawner / Trial Spawner / Suspicious Sand/Gravel NBT on survival placement. */
    public static boolean restorePlacedBlockEntity(Level level, BlockPos pos, ItemStack stack) {
        if (level.isClientSide() || stack.isEmpty()) return false;
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null || customData.isEmpty()) return false;

        CompoundTag root = customData.copyTag();
        if (!root.contains(SAVED_BE_KEY)) return false;

        CompoundTag beTag = root.getCompound(SAVED_BE_KEY).orElse(null);
        if (beTag == null || beTag.isEmpty()) return false;

        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return false;

        ValueInput input = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), beTag);
        be.loadCustomOnly(input);
        be.setChanged();
        BlockState state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
        return true;
    }

    private static Component extractSpawnerMobName(CompoundTag beTag) {
        CompoundTag spawnData = beTag.getCompound("SpawnData").orElse(null);
        if (spawnData == null) return null;
        CompoundTag entityTag = spawnData.getCompound("entity").orElse(null);
        if (entityTag == null) return null;
        String idStr = entityTag.getString("id").orElse("");
        if (idStr.isEmpty()) return null;
        Identifier id = Identifier.tryParse(idStr);
        if (id == null) return null;
        return BuiltInRegistries.ENTITY_TYPE.get(id)
                .map(ref -> ref.value().getDescription())
                .orElse(Component.literal(idStr));
    }
}
