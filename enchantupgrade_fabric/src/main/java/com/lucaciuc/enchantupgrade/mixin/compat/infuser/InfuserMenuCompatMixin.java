package com.lucaciuc.enchantupgrade.mixin.compat.infuser;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.InfuserOverlevelAccess;
import fuzs.enchantinginfuser.common.world.inventory.InfuserMenu;
import fuzs.enchantinginfuser.common.world.item.enchantment.EnchantingBehavior;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InfuserMenu.class)
public abstract class InfuserMenuCompatMixin implements InfuserOverlevelAccess {
    @Shadow
    private Object2IntMap<Holder<Enchantment>> enchantmentLevels;

    @Shadow
    private ItemEnchantments getOriginalEnchantments() {
        throw new AssertionError();
    }

    @Shadow
    public abstract ItemEnchantments getItemEnchantments();

    @Override
    public int enchantupgrade$getOverlevelSteps() {
        if (this.enchantmentLevels == null || this.enchantmentLevels.isEmpty()) {
            return 0;
        }
        ItemEnchantments orig = this.getOriginalEnchantments();
        int steps = 0;
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : this.enchantmentLevels.object2IntEntrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int curLvl = entry.getIntValue();
            int vanMax = EnchantingBehavior.get().getMaxLevel(holder);
            int origOver = Math.max(0, orig.getLevel(holder) - vanMax);
            int curOver = Math.max(0, curLvl - vanMax);
            if (curOver > origOver) {
                steps += (curOver - origOver);
            }
        }
        return steps;
    }

    @Unique
    private ItemEnchantments enchantupgrade$capToVanilla(ItemEnchantments enchants) {
        if (enchants == null || enchants.isEmpty()) {
            return ItemEnchantments.EMPTY;
        }
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int lvl = entry.getIntValue();
            int vanMax = EnchantingBehavior.get().getMaxLevel(holder);
            if (lvl > 0) {
                mutable.set(holder, Math.min(lvl, vanMax));
            }
        }
        return mutable.toImmutable();
    }

    @ModifyReturnValue(method = "getEnchantmentValues", at = @At("RETURN"))
    private InfuserMenu.EnchantmentValues enchantupgrade$extendInfuserValues(
            InfuserMenu.EnchantmentValues values,
            Holder<Enchantment> enchantment
    ) {
        if (!EnchantUpgradeHelper.isScalable(enchantment)) {
            return values;
        }
        int vanMax = values.maxLevel();
        int effMax = Math.max(vanMax, EnchantUpgradeHelper.MAX_OVERLEVEL);
        int rawAvail = values.availableLevel();
        int existing = this.enchantmentLevels != null ? this.enchantmentLevels.getInt(enchantment) : 0;
        int effAvail = rawAvail >= vanMax ? effMax : Math.max(rawAvail, existing);
        return new InfuserMenu.EnchantmentValues(
                effMax,
                effAvail,
                values.enchantmentPower(),
                values.requiredEnchantmentPower()
        );
    }

    @WrapOperation(
            method = "clickEnchantmentLevelButton",
            at = @At(
                    value = "INVOKE",
                    target = "Lfuzs/enchantinginfuser/common/world/item/enchantment/EnchantingBehavior;getMaxLevel(Lnet/minecraft/core/Holder;)I"
            )
    )
    private int enchantupgrade$allowOverlevelMaxInClick(
            EnchantingBehavior behavior,
            Holder<Enchantment> enchantment,
            Operation<Integer> original
    ) {
        int vanMax = original.call(behavior, enchantment);
        return EnchantUpgradeHelper.isScalable(enchantment) ? Math.max(vanMax, EnchantUpgradeHelper.MAX_OVERLEVEL) : vanMax;
    }

    @WrapOperation(
            method = "clickEnchantmentLevelButton",
            at = @At(
                    value = "INVOKE",
                    target = "Lfuzs/enchantinginfuser/common/world/inventory/InfuserMenu;getAvailableEnchantmentLevel(Lnet/minecraft/core/Holder;)I"
            )
    )
    private int enchantupgrade$allowOverlevelAvailableInClick(
            InfuserMenu menu,
            Holder<Enchantment> enchantment,
            Operation<Integer> original
    ) {
        int rawAvail = original.call(menu, enchantment);
        if (!EnchantUpgradeHelper.isScalable(enchantment)) {
            return rawAvail;
        }
        int vanMax = EnchantingBehavior.get().getMaxLevel(enchantment);
        int existing = this.enchantmentLevels != null ? this.enchantmentLevels.getInt(enchantment) : 0;
        return rawAvail >= vanMax ? Math.max(vanMax, EnchantUpgradeHelper.MAX_OVERLEVEL) : Math.max(rawAvail, existing);
    }

    /**
     * Evaluates Infuser XP cost strictly on vanilla-range levels (1..vanillaMax),
     * so overlevels above vanilla max never add extra XP cost.
     */
    @ModifyVariable(method = "getScaledEnchantmentCosts", at = @At("HEAD"), argsOnly = true)
    private ItemEnchantments enchantupgrade$excludeOverlevelsFromXpCost(ItemEnchantments itemEnchantments) {
        return this.enchantupgrade$capToVanilla(itemEnchantments);
    }

    @ModifyReturnValue(method = "calculateEnchantingCost", at = @At("RETURN"))
    private int enchantupgrade$zeroXpWhenPureOverlevel(int xpCost) {
        if (xpCost == 1 && this.enchantupgrade$getOverlevelSteps() > 0) {
            ItemEnchantments curVan = this.enchantupgrade$capToVanilla(this.getItemEnchantments());
            ItemEnchantments origVan = this.enchantupgrade$capToVanilla(this.getOriginalEnchantments());
            if (curVan.equals(origVan)) {
                return 0;
            }
        }
        return xpCost;
    }

    @ModifyReturnValue(method = "canEnchant", at = @At("RETURN"))
    private boolean enchantupgrade$requireCatalystForOverlevel(boolean canEnchant, Player player) {
        if (!canEnchant) {
            return false;
        }
        int steps = this.enchantupgrade$getOverlevelSteps();
        if (steps <= 0) {
            return true;
        }
        return EnchantUpgradeHelper.canAffordInventoryCatalyst(player, steps);
    }

    @Inject(method = "lambda$clickEnchantButton$0", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$consumeCatalystOnInfuse(Player player, Level level, BlockPos pos, CallbackInfo ci) {
        int steps = this.enchantupgrade$getOverlevelSteps();
        if (steps > 0 && !player.hasInfiniteMaterials()) {
            if (!EnchantUpgradeHelper.consumeInventoryCatalyst(player, steps)) {
                ci.cancel();
            }
        }
    }
}
