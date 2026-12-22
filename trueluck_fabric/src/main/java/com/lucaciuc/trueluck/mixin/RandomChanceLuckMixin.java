package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.Holder;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.storage.loot.providers.number.floats.ContextFloatProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LootItemRandomChanceCondition.class)
public abstract class RandomChanceLuckMixin {
    @Shadow
    @Final
    private Holder<ContextFloatProvider> chance;

    @Inject(method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z", at = @At("HEAD"), cancellable = true)
    private void trueluck$scaleChance(LootContext context, CallbackInfoReturnable<Boolean> cir) {
        float thornsLuck = TrueLuckHelper.THORNS_LUCK.get();
        if (thornsLuck > 0.0f) {
            float base = this.chance.value().getFloat(context);
            float adjusted = TrueLuckHelper.adjustThornsChance(base, thornsLuck);
            cir.setReturnValue(context.getRandom().nextFloat() < adjusted);
            return;
        }
        float luck = context.getLuck();
        if (luck <= 0.0f) {
            return;
        }
        float base = this.chance.value().getFloat(context);
        float adjusted = TrueLuckHelper.adjustRandomChance(base, luck);
        cir.setReturnValue(context.getRandom().nextFloat() < adjusted);
    }
}
