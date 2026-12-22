package com.lucaciuc.enchantextractor;

import net.minecraft.world.Container;

public interface GrindstoneExtractorAccess {
    boolean enchantextractor$isExtractionMode();
    int enchantextractor$getSelectedIndex();
    int enchantextractor$getRemovableCount();
    int enchantextractor$getXpCost();
    Container enchantextractor$getRepairSlots();
    void enchantextractor$refreshResult();
}
