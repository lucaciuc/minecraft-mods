package com.lucaciuc.pocketshulker;

import net.minecraft.core.NonNullList;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

public record ShulkerTooltipComponent(NonNullList<ItemStack> items) implements TooltipComponent {
}
