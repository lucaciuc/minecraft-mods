package com.potionupgrade.cauldron;

import com.potionupgrade.PotionUpgradeMod;
import com.potionupgrade.PotionUpgrades;
import net.fabricmc.fabric.api.blockgetter.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Stores the exact potion {@link ItemStack} (preserving all DataComponents such as upgraded amplifiers,
 * extended durations, custom names, Splash/Lingering form, and Ominous Bottle levels) inside an
 * {@link PotionCauldronBlock}.
 */
public class PotionCauldronBlockEntity extends BlockEntity implements RenderDataBlockEntity {
    /** Vivid amethyst violet shown while a full water cauldron is attuned and awaiting a source potion. */
    public static final int AMETHYST_ATTUNED_COLOR = 0xFFA86BF0;

    private ItemStack potion = ItemStack.EMPTY;

    public PotionCauldronBlockEntity(BlockPos pos, BlockState state) {
        super(PotionUpgradeMod.POTION_CAULDRON_BLOCK_ENTITY, pos, state);
    }

    public ItemStack getPotion() {
        return this.potion;
    }

    public void setPotion(ItemStack stack) {
        this.potion = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        this.setChanged();
        if (this.level != null && !this.level.isClientSide()) {
            BlockState state = this.getBlockState();
            this.level.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    public int getLiquidColor() {
        if (this.potion.isEmpty()) {
            return AMETHYST_ATTUNED_COLOR;
        }
        return PotionUpgrades.getPotionLiquidColor(this.potion);
    }

    @Override
    public Object getRenderData() {
        return this.getLiquidColor();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (!this.potion.isEmpty()) {
            output.store("potion", ItemStack.CODEC, this.potion);
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        int previousColor = this.getLiquidColor();
        super.loadAdditional(input);
        this.potion = input.read("potion", ItemStack.CODEC).orElse(ItemStack.EMPTY);
        if (this.level != null && this.level.isClientSide() && this.getLiquidColor() != previousColor) {
            BlockState state = this.getBlockState();
            this.level.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return this.saveCustomOnly(registries);
    }
}
