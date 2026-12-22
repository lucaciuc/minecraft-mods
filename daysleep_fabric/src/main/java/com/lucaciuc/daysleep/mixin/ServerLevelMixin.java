package com.lucaciuc.daysleep.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ClockTimeMarker;
import net.minecraft.world.clock.ClockTimeMarkers;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * When players finish sleeping during a bright day, advances the world clock to {@link ClockTimeMarkers#NIGHT}
 * (13000 ticks) instead of morning; sleeping at night or during a thunderstorm still advances to morning.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/clock/ServerClockManager;moveToTimeMarker(Lnet/minecraft/core/Holder;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/clock/ServerClockManager$MoveResult;"
            )
    )
    private ServerClockManager.MoveResult daysleep$skipToNightIfDay(
            ServerClockManager clockManager,
            Holder<WorldClock> clock,
            ResourceKey<ClockTimeMarker> marker,
            Operation<ServerClockManager.MoveResult> original
    ) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (ClockTimeMarkers.WAKE_UP_FROM_SLEEP.equals(marker) && !self.isDarkOutside()) {
            return original.call(clockManager, clock, ClockTimeMarkers.NIGHT);
        }
        return original.call(clockManager, clock, marker);
    }
}
