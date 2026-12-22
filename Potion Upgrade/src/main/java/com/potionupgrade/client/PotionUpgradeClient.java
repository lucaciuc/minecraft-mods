package com.potionupgrade.client;

import com.potionupgrade.PotionUpgradeMod;
import com.potionupgrade.cauldron.PotionCauldronBlock;
import com.potionupgrade.cauldron.PotionCauldronBlockEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.List;
import java.util.Set;

/**
 * Registers dynamic potion liquid tinting for {@link PotionCauldronBlock} via Fabric's
 * {@link BlockColorRegistry} and thread-safe {@code RenderDataBlockEntity} attachments
 * (compatible with Vanilla Vulkan, Sodium, and Iris).
 */
public class PotionUpgradeClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockTintSource cauldronTint = new BlockTintSource() {
            @Override
            public int color(BlockState state) {
                return PotionCauldronBlockEntity.AMETHYST_ATTUNED_COLOR;
            }

            @Override
            public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
                if (state.getValue(PotionCauldronBlock.ATTUNED)) {
                    return PotionCauldronBlockEntity.AMETHYST_ATTUNED_COLOR;
                }
                if (level != null) {
                    Object renderData = level.getBlockEntityRenderData(pos);
                    if (renderData instanceof Integer color) {
                        return color;
                    }
                    if (level.getBlockEntity(pos) instanceof PotionCauldronBlockEntity be) {
                        return be.getLiquidColor();
                    }
                }
                return PotionCauldronBlockEntity.AMETHYST_ATTUNED_COLOR;
            }

            @Override
            public int colorAsTerrainParticle(BlockState state, BlockAndTintGetter level, BlockPos pos) {
                return this.colorInWorld(state, level, pos);
            }

            @Override
            public Set<Property<?>> relevantProperties() {
                return Set.of(PotionCauldronBlock.ATTUNED);
            }
        };

        BlockColorRegistry.register(List.of(cauldronTint), PotionUpgradeMod.POTION_CAULDRON);
    }
}
