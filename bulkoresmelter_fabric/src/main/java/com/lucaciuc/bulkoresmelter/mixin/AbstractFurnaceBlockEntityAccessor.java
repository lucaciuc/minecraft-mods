package com.lucaciuc.bulkoresmelter.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractFurnaceBlockEntity.class)
public interface AbstractFurnaceBlockEntityAccessor {
    @Accessor("litTimeRemaining")
    int bulkoresmelter$getLitTimeRemaining();

    @Invoker("getBurnDuration")
    int bulkoresmelter$getBurnDuration(ServerLevel level, ItemStack stack);
}
