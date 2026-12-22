package com.lucaciuc.superrockets.mixin;

import com.lucaciuc.superrockets.SuperRocketHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.Consumer;

/** Shows exact vanilla firework damage (5 + 2 × stars) in clean order and compacts tooltips above 7 stars. */
@Mixin(Fireworks.class)
public abstract class FireworksMixin {
    @Shadow
    @Final
    private int flightDuration;

    @Shadow
    @Final
    private List<FireworkExplosion> explosions;

    @Shadow
    private static void addExplosionTooltip(Consumer<Component> consumer, FireworkExplosion explosion, int count) {
    }

    @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true)
    private void superrockets$compactTooltipAndShowDamage(
            Item.TooltipContext context,
            Consumer<Component> consumer,
            TooltipFlag flag,
            DataComponentGetter getter,
            CallbackInfo ci
    ) {
        int totalStars = this.explosions.size();
        if (totalStars <= 0) {
            return;
        }

        if (this.flightDuration > 0) {
            consumer.accept(Component.translatable("item.minecraft.firework_rocket.flight_duration", this.flightDuration)
                    .withStyle(ChatFormatting.GRAY));
        }

        int maxHp = SuperRocketHelper.calculateMaxDamageHp(totalStars);
        String hearts = SuperRocketHelper.formatHearts(maxHp);
        boolean compact = totalStars > 7;

        if (compact) {
            consumer.accept(Component.literal("Stars: ")
                    .withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(totalStars + " / " + SuperRocketHelper.MAX_STARS)
                            .withStyle(totalStars >= SuperRocketHelper.MAX_STARS ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA)));
        }
        consumer.accept(Component.literal("Max Damage: ")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(maxHp + " HP (" + hearts + " hearts)")
                        .withStyle(totalStars >= SuperRocketHelper.MAX_STARS ? ChatFormatting.RED : ChatFormatting.GOLD)));

        // Group consecutive identical explosions matching vanilla; cap to 3 groups only when > 7 stars.
        int maxGroups = compact ? 3 : Integer.MAX_VALUE;
        int shownGroups = 0;
        int shownStars = 0;
        FireworkExplosion prev = null;
        int runCount = 0;
        for (FireworkExplosion exp : this.explosions) {
            if (prev == null) {
                prev = exp;
                runCount = 1;
            } else if (prev.equals(exp)) {
                runCount++;
            } else {
                if (shownGroups < maxGroups) {
                    addExplosionTooltip(consumer, prev, runCount);
                    shownGroups++;
                    shownStars += runCount;
                }
                prev = exp;
                runCount = 1;
            }
        }
        if (prev != null && shownGroups < maxGroups) {
            addExplosionTooltip(consumer, prev, runCount);
            shownStars += runCount;
        }
        int remaining = totalStars - shownStars;
        if (remaining > 0) {
            consumer.accept(Component.literal("... +" + remaining + " more star" + (remaining == 1 ? "" : "s"))
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
        ci.cancel();
    }
}
