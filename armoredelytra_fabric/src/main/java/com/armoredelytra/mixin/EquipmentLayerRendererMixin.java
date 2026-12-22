package com.armoredelytra.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla EquipmentLayerRenderer tries to render Armor Trims on every non-baby LayerType,
 * including WINGS (where no trim textures exist, causing missing-texture purple/black wings
 * and suppressing wing enchantment glint when wearing a trimmed Armored Elytra).
 * Suppressing TRIM lookup on LayerType.WINGS keeps trims crisp on the Chestplate AND keeps
 * our bespoke 3D Armored Wings + enchantment glint clean!
 */
@Mixin(EquipmentLayerRenderer.class)
public abstract class EquipmentLayerRendererMixin {
    @WrapOperation(
            method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)I",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;get(Lnet/minecraft/core/component/DataComponentType;)Ljava/lang/Object;"
            )
    )
    private Object armoredelytra$skipTrimOnWingsLayer(
            ItemStack stack,
            DataComponentType<?> componentType,
            Operation<Object> original,
            @Local(argsOnly = true) EquipmentClientInfo.LayerType layerType
    ) {
        if (layerType == EquipmentClientInfo.LayerType.WINGS && componentType == DataComponents.TRIM) {
            return null;
        }
        return original.call(stack, componentType);
    }
}
