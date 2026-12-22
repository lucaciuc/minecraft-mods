package com.potionupgrade.mixin;

import com.potionupgrade.HeroStacking;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Protects an active Omen X (Level 10+) Hero of the Village buff from being stripped by
 * Milk Buckets or Totems of Undying while still clearing all other effects normally.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Shadow
    @Final
    private Map<Holder<MobEffect>, MobEffectInstance> activeEffects;

    @Shadow
    protected abstract void onEffectsRemoved(Collection<MobEffectInstance> effects);

    @Inject(method = "removeAllEffects", at = @At("HEAD"), cancellable = true)
    private void potionupgrade$preserveOmenXHeroOnClearAll(CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level().isClientSide() || this.activeEffects.isEmpty()) {
            return;
        }
        if (!(self instanceof Player player)) {
            return;
        }
        MobEffectInstance hero = this.activeEffects.get(MobEffects.HERO_OF_THE_VILLAGE);
        if (!HeroStacking.isProtectedOmenXHero(player, hero)) {
            return;
        }

        if (this.activeEffects.size() == 1) {
            cir.setReturnValue(false);
            return;
        }

        List<MobEffectInstance> removed = new ArrayList<>(this.activeEffects.size() - 1);
        Iterator<Map.Entry<Holder<MobEffect>, MobEffectInstance>> it = this.activeEffects.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Holder<MobEffect>, MobEffectInstance> entry = it.next();
            if (!entry.getKey().equals(MobEffects.HERO_OF_THE_VILLAGE)) {
                removed.add(entry.getValue());
                it.remove();
            }
        }
        if (!removed.isEmpty()) {
            this.onEffectsRemoved(removed);
            cir.setReturnValue(true);
        } else {
            cir.setReturnValue(false);
        }
    }
}
