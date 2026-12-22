package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.BonusLevelTableCondition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Scales {@code minecraft:table_bonus} conditions (Gravel -&gt; Flint, Leaf Apples, Saplings, Sticks)
 * upward when positive Luck is present.
 */
@Mixin(BonusLevelTableCondition.class)
public abstract class BonusLevelTableLuckMixin {
    @Shadow
    @Final
    private Holder<Enchantment> enchantment;

    @Shadow
    @Final
    private List<Float> values;

    @Inject(method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z", at = @At("HEAD"), cancellable = true)
    private void trueluck$scaleTableBonus(LootContext context, CallbackInfoReturnable<Boolean> cir) {
        float luck = context.getLuck();
        if (luck <= 0.0f || this.values.isEmpty()) {
            return;
        }
        ItemInstance tool = context.getOptional(LootContextParams.TOOL);
        int level = tool != null ? EnchantmentHelper.getItemEnchantmentLevel(this.enchantment, tool) : 0;
        int idx = Math.clamp(level, 0, this.values.size() - 1);
        float base = this.values.get(idx);
        float adjusted = TrueLuckHelper.adjustRandomChance(base, luck);
        cir.setReturnValue(context.getRandom().nextFloat() < adjusted);
    }
}
