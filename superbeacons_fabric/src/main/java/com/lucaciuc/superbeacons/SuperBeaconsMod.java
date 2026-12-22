package com.lucaciuc.superbeacons;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.List;

public final class SuperBeaconsMod implements ModInitializer {
    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(
                SuperBeaconsPayloads.SyncSuperBeaconPayload.TYPE,
                SuperBeaconsPayloads.SyncSuperBeaconPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                SuperBeaconsPayloads.ApplySuperBeaconPayload.TYPE,
                SuperBeaconsPayloads.ApplySuperBeaconPayload.STREAM_CODEC
        );

        ServerPlayNetworking.registerGlobalReceiver(
                SuperBeaconsPayloads.ApplySuperBeaconPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        handleApply(context.player(), payload)
                )
        );
    }

    private static void handleApply(ServerPlayer player, SuperBeaconsPayloads.ApplySuperBeaconPayload payload) {
        if (!(player.containerMenu instanceof BeaconMenu beaconMenu)) {
            return;
        }
        if (beaconMenu.containerId != payload.containerId()) {
            return;
        }
        SuperBeaconMenuAccess menuAccess = (SuperBeaconMenuAccess) beaconMenu;
        menuAccess.superbeacons$getAccess().execute((level, pos) -> {
            BlockEntity be = level.getBlockEntity(pos);
            if (!(be instanceof BeaconBlockEntity beacon)) {
                return;
            }
            SuperBeaconAccess access = (SuperBeaconAccess) beacon;
            if (access.superbeacons$getLevels() <= 0) {
                return;
            }

            int currentMask = access.superbeacons$getEffectMask();
            int currentLevel = access.superbeacons$getChosenLevel();
            long currentOverrides = access.superbeacons$getEffectOverrides();
            int maxLevel = Math.max(1, access.superbeacons$getMaxLevel());

            int desiredMask = payload.desiredMask() & SuperBeaconLogic.ALL_EFFECTS_MASK;
            int chosenLevel = Math.clamp(payload.desiredLevel(), 1, maxLevel);
            long sanitizedOverrides = SuperBeaconLogic.sanitizeOverrides(payload.effectOverrides(), desiredMask, maxLevel);

            // Charge ONLY for newly added effects; cancelling effects or adjusting global/per-effect levels is FREE!
            int addedMask = desiredMask & ~currentMask;
            int addedCount = SuperBeaconLogic.countEffects(addedMask);

            if (addedCount > 0) {
                Container paymentContainer = menuAccess.superbeacons$getPaymentContainer();
                ItemStack payment = paymentContainer.getItem(0);
                int required = SuperBeaconLogic.getRequiredItemCount(payment, addedCount);
                if (payment.isEmpty() || payment.getCount() < required) {
                    return;
                }
                payment.shrink(required);
                paymentContainer.setItem(0, payment.isEmpty() ? ItemStack.EMPTY : payment);
            }

            access.superbeacons$setConfiguration(desiredMask, chosenLevel, sanitizedOverrides);
            applyImmediateUpdate(level, pos, access, currentMask, currentLevel, currentOverrides, desiredMask, chosenLevel, sanitizedOverrides, maxLevel);
            BeaconBlockEntity.playSound(level, pos, SoundEvents.BEACON_POWER_SELECT);
            access.superbeacons$syncToPlayer(player);
            beaconMenu.broadcastChanges();
        });
    }

    /**
     * Immediately removes cancelled or downgraded ambient beacon effects (never touching real potions)
     * and pulses active effects right away so edits feel instant.
     */
    private static void applyImmediateUpdate(
            Level level,
            BlockPos pos,
            SuperBeaconAccess access,
            int oldMask,
            int oldGlobal,
            long oldOverrides,
            int newMask,
            int newGlobal,
            long newOverrides,
            int maxLevel
    ) {
        int range = Math.max(64, access.superbeacons$getRange());
        AABB box = new AABB(pos).inflate(range).expandTowards(0.0, level.getHeight(), 0.0);
        List<Player> players = level.getEntitiesOfClass(Player.class, box);
        if (players.isEmpty()) {
            return;
        }

        for (SuperBeaconLogic.EffectOption opt : SuperBeaconLogic.EFFECTS) {
            boolean wasActive = (oldMask & (1 << opt.index())) != 0;
            boolean isActive = (newMask & (1 << opt.index())) != 0;
            int oldLvl = wasActive ? SuperBeaconLogic.getEffectiveLevel(opt, oldGlobal, oldOverrides, maxLevel) : 0;
            int newLvl = isActive ? SuperBeaconLogic.getEffectiveLevel(opt, newGlobal, newOverrides, maxLevel) : 0;

            boolean cancelledOrDowngraded = wasActive && (!isActive || newLvl < oldLvl);
            if (cancelledOrDowngraded) {
                for (Player p : players) {
                    MobEffectInstance existing = p.getEffect(opt.effect());
                    // Only remove short ambient beacon pulses — never touch non-ambient drunk potions!
                    if (existing != null && existing.isAmbient() && existing.getDuration() <= 340) {
                        p.removeEffect(opt.effect());
                    }
                }
            }
            if (isActive) {
                int amp = opt.scalable() ? (newLvl - 1) : 0;
                int dur = opt.instantPulse() ? 1 : 320;
                for (Player p : players) {
                    p.addEffect(new MobEffectInstance(opt.effect(), dur, amp, true, true));
                }
            }
        }
    }
}
