package com.lucaciuc.superrockets.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.superrockets.SuperRocketHelper;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Caps client-side visual explosion bursts at 16 stars so firing 256-star rockets (especially with
 * Multishot) never drops FPS, while server-side damage still uses every single star (up to 517 HP).
 */
@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin {
    @WrapOperation(
            method = "handleEntityEvent",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;createFireworks(DDDDDDLjava/util/List;Z)V"
            )
    )
    private void superrockets$capClientVisualBurst(
            Level level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            List<FireworkExplosion> explosions,
            boolean playSound,
            Operation<Void> original
    ) {
        List<FireworkExplosion> visual = explosions.size() > SuperRocketHelper.MAX_CLIENT_VISUAL_EXPLOSIONS
                ? explosions.subList(0, SuperRocketHelper.MAX_CLIENT_VISUAL_EXPLOSIONS)
                : explosions;
        original.call(level, x, y, z, vx, vy, vz, visual, playSound);
    }
}
