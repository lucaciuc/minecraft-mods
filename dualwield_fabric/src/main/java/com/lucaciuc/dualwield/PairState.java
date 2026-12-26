package com.lucaciuc.dualwield;

import net.minecraft.world.item.ItemStack;

/** What one player's two hands are doing. */
public final class PairState {
    public final RangedClock ranged = new RangedClock();

    /** True while the off hand weapon stands in for the main hand one, see {@link DualMelee#withOffHand}. */
    boolean swapped;
    /** The off hand's own attack cooldown. The game only counts one for the main hand. */
    int offAttackTicker;
    int offItemSwapTicker;
    private ItemStack lastOffHand = ItemStack.EMPTY;

    boolean offSwingNext;
    int lastSwing = -1000;

    public boolean offMinesNext;
    public boolean offMineSwingNext;

    public boolean isSwapped() {
        return this.swapped;
    }

    public void tick(ItemStack offHand) {
        this.offAttackTicker++;
        this.offItemSwapTicker++;
        if (!ItemStack.isSameItem(this.lastOffHand, offHand)) {
            this.offAttackTicker = 0;
        }
        this.lastOffHand = offHand;
    }
}
