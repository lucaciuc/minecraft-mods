package com.lucaciuc.dualwield;

import com.lucaciuc.dualwield.mixin.LivingEntityAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Melee with a weapon in each hand: left-click swings them in turns, each with its own cooldown. */
public final class DualMelee {
    private DualMelee() {
    }

    /** Swords, axes, maces, tridents, spears and tools all carry one of these components, also those of other mods. */
    private static boolean isWeapon(ItemStack stack) {
        return stack.has(DataComponents.WEAPON) || stack.has(DataComponents.PIERCING_WEAPON);
    }

    public static boolean isPair(LivingEntity entity) {
        return isWeapon(entity.getMainHandItem()) && isWeapon(entity.getOffhandItem());
    }

    private record Applied(AttributeInstance attribute, AttributeModifier modifier) {
    }

    /**
     * Runs an action with the off hand weapon in place of the main hand one, including its damage, speed and cooldown.
     * All of the game's attack code only looks at the main hand, so this keeps enchantments, critical hits, sweeping
     * and so on working. The two stacks are swapped back by position, so an action that breaks or drops one of them
     * can not bring it back.
     */
    public static <T> T withOffHand(Player player, Supplier<T> action) {
        PairState state = PairUser.state(player);
        if (state.swapped) {
            return action.get();
        }
        List<Applied> mainModifiers = new ArrayList<>();
        player.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            AttributeInstance instance = player.getAttribute(attribute);
            AttributeModifier applied = instance == null ? null : instance.getModifier(modifier.id());
            if (applied != null) {
                instance.removeModifier(applied.id());
                mainModifiers.add(new Applied(instance, applied));
            }
        });
        List<Applied> offModifiers = new ArrayList<>();
        player.getOffhandItem().forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null && !instance.hasModifier(modifier.id())) {
                instance.addTransientModifier(modifier);
                offModifiers.add(new Applied(instance, modifier));
            }
        });
        swapHands(player, state);
        state.swapped = true;
        try {
            return action.get();
        } finally {
            state.swapped = false;
            swapHands(player, state);
            offModifiers.forEach(applied -> applied.attribute.removeModifier(applied.modifier.id()));
            mainModifiers.forEach(applied -> {
                if (!applied.attribute.hasModifier(applied.modifier.id())) {
                    applied.attribute.addTransientModifier(applied.modifier);
                }
            });
        }
    }

    private static void swapHands(Player player, PairState state) {
        ItemStack main = player.getMainHandItem();
        Inventory inventory = player.getInventory();
        inventory.setSelectedItem(player.getOffhandItem());
        inventory.setItem(Inventory.SLOT_OFFHAND, main);

        LivingEntityAccessor tickers = (LivingEntityAccessor) player;
        int attackTicker = tickers.dualwield$getAttackStrengthTicker();
        int itemSwapTicker = tickers.dualwield$getItemSwapTicker();
        tickers.dualwield$setAttackStrengthTicker(state.offAttackTicker);
        tickers.dualwield$setItemSwapTicker(state.offItemSwapTicker);
        state.offAttackTicker = attackTicker;
        state.offItemSwapTicker = itemSwapTicker;
    }

    /** How far the off hand weapon has recovered, from 0 to 1. */
    public static float offHandStrength(Player player) {
        return withOffHand(player, () -> player.getAttackStrengthScale(0.0F));
    }

    /** The hands take turns, but a weapon that is still recovering lets a ready one go first. */
    public static boolean isOffHandNext(Player player) {
        PairState state = PairUser.state(player);
        boolean mainReady = player.getAttackStrengthScale(0.0F) >= 1.0F;
        boolean offReady = offHandStrength(player) >= 1.0F;
        return mainReady == offReady ? state.offSwingNext : offReady;
    }

    public static void swung(Player player, boolean offHand) {
        PairState state = PairUser.state(player);
        state.offSwingNext = !offHand;
        state.lastSwing = player.tickCount;
    }

    /** Whether holding left-click should swing again: a weapon has recovered, and the swings are evenly spaced. */
    public static boolean isReadyToRepeat(Player player) {
        float mainDelay = player.getCurrentItemAttackStrengthDelay();
        float offDelay = withOffHand(player, player::getCurrentItemAttackStrengthDelay);
        return player.tickCount - PairUser.state(player).lastSwing >= Math.min(mainDelay, offDelay) / 2.0F
                && (player.getAttackStrengthScale(0.0F) >= 1.0F || offHandStrength(player) >= 1.0F);
    }

    /** Called before every melee hit. Only a recovered weapon gets through, so clicking faster gains nothing. */
    public static void beforeHit(Player player, Entity target) {
        if (!player.level().isClientSide() && DualConfig.get().everySwingHurtsMobs && isPair(player) && player.getAttackStrengthScale(0.5F) > 0.9F) {
            HurtCooldown.clear(target);
        }
    }

    /** Server side of an off hand swing. Goes through the game's own packet handlers for their reach and target checks. */
    static void handleOffHandAttack(ServerPlayer player, int entityId) {
        if (!isPair(player) || player.isSpectator()) {
            return;
        }
        withOffHand(player, () -> {
            if (player.getMainHandItem().has(DataComponents.PIERCING_WEAPON)) {
                player.connection.handlePlayerAction(
                        new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STAB, BlockPos.ZERO, Direction.DOWN));
                return null;
            }
            if (entityId != OffHandAttackPayload.NO_ENTITY) {
                player.connection.handleAttack(new ServerboundAttackPacket(entityId));
            }
            player.connection.handlePunch(ServerboundPunchPacket.INSTANCE);
            return null;
        });
    }
}
