package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.world.entity.animal.cow.MushroomCow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MushroomCow.class)
public abstract class MooshroomLuckMixin {
    @Shadow
    public abstract MushroomCow.Variant getVariant();

    /**
     * Boosts Red &lt;-&gt; Brown Mooshroom mutation chance when breeding near a lucky player (base 1/1024 -&gt; up to 15% at Luck X).
     */
    @ModifyReturnValue(method = "getOffspringVariant", at = @At("RETURN"))
    private MushroomCow.Variant trueluck$boostBrownMooshroomMutation(MushroomCow.Variant original, MushroomCow partner) {
        MushroomCow self = (MushroomCow) (Object) this;
        if (partner != null && self.getVariant() == partner.getVariant() && original == self.getVariant()) {
            float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 24.0);
            if (luck > 0.0f && self.getRandom().nextFloat() < Math.min(0.15f, luck * 0.015f)) {
                return self.getVariant() == MushroomCow.Variant.BROWN ? MushroomCow.Variant.RED : MushroomCow.Variant.BROWN;
            }
        }
        return original;
    }
}
