package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.dualwield.DualConfig;
import com.lucaciuc.dualwield.DualMelee;
import com.lucaciuc.dualwield.DualTools;
import com.lucaciuc.dualwield.OffHandAttackPayload;
import com.lucaciuc.dualwield.PairState;
import com.lucaciuc.dualwield.PairUser;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Left-click with a weapon in each hand. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    public LocalPlayer player;
    @Shadow
    public ClientLevel level;
    @Shadow
    public MultiPlayerGameMode gameMode;
    @Shadow
    public HitResult hitResult;
    @Shadow
    protected int missTime;

    /** The kind of mob that was clicked, for as long as left-click stays down. */
    @Unique
    private EntityType<?> dualwield$heldOn;

    @Shadow
    private boolean startAttack() {
        throw new AssertionError();
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void dualwield$takeTurns(CallbackInfoReturnable<Boolean> cir) {
        this.dualwield$heldOn = null;
        if (this.missTime > 0 || this.hitResult == null || this.player.isHandsBusy() || this.gameMode.isSpectator()
                || !DualMelee.isPair(this.player) || !ClientPlayNetworking.canSend(OffHandAttackPayload.TYPE)) {
            return;
        }
        if (this.hitResult instanceof EntityHitResult hit) {
            this.dualwield$heldOn = hit.getEntity().getType();
        }
        boolean offHand = DualMelee.isOffHandNext(this.player);
        ItemStack weapon = offHand ? this.player.getOffhandItem() : this.player.getMainHandItem();
        boolean mining = this.hitResult instanceof BlockHitResult block && this.hitResult.getType() == HitResult.Type.BLOCK
                && !this.level.getBlockState(block.getBlockPos()).isAir();
        if (mining && !weapon.has(DataComponents.PIERCING_WEAPON) || !weapon.isItemEnabled(this.level.enabledFeatures())) {
            return;
        }
        if (offHand) {
            DualMelee.withOffHand(this.player, () -> {
                this.dualwield$attackWithOffHand();
                return null;
            });
            cir.setReturnValue(false);
        }
        DualMelee.swung(this.player, offHand);
    }

    /** The game's own steps for a main hand attack, with one packet that names the off hand. */
    @Unique
    private void dualwield$attackWithOffHand() {
        ItemStack weapon = this.player.getMainHandItem();
        if (this.player.cannotAttackWithItem(weapon, 0)) {
            return;
        }
        SwingAnimation animation = weapon.getAttackAnimation();
        PiercingWeapon piercing = weapon.get(DataComponents.PIERCING_WEAPON);
        if (piercing != null) {
            ClientPlayNetworking.send(new OffHandAttackPayload(OffHandAttackPayload.NO_ENTITY));
            this.player.onAttack();
            this.player.postPiercingAttack();
            this.player.swing(InteractionHand.MAIN_HAND, animation, false);
            piercing.makeSound(this.player);
            return;
        }
        int target = OffHandAttackPayload.NO_ENTITY;
        if (this.hitResult instanceof EntityHitResult hit) {
            AttackRange range = weapon.get(DataComponents.ATTACK_RANGE);
            if (range == null || range.isInRange(this.player, hit.getLocation())) {
                target = hit.getEntity().getId();
            }
        } else if (this.gameMode.hasMissTime()) {
            this.missTime = 10;
        }
        ClientPlayNetworking.send(new OffHandAttackPayload(target));
        if (target != OffHandAttackPayload.NO_ENTITY) {
            this.player.attack(((EntityHitResult) this.hitResult).getEntity());
        }
        this.player.resetAttackStrengthTicker();
        this.player.swing(InteractionHand.MAIN_HAND, animation, false);
    }

    /** Only goes on with the kind of mob that was clicked, so that a pet or villager in the way is safe. */
    @Inject(method = "continueAttack", at = @At("HEAD"))
    private void dualwield$keepSwinging(boolean down, CallbackInfo ci) {
        if (!down) {
            this.dualwield$heldOn = null;
            return;
        }
        if (this.dualwield$heldOn == null || !DualConfig.get().holdToKeepSwinging || this.missTime > 0 || this.player.isUsingItem()
                || !DualMelee.isPair(this.player) || !(this.hitResult instanceof EntityHitResult hit)) {
            return;
        }
        Entity target = hit.getEntity();
        if (target.isAlive() && target.getType() == this.dualwield$heldOn && DualMelee.isReadyToRepeat(this.player)) {
            this.startAttack();
        }
    }

    /** Two tools swing in turns while mining. */
    @WrapOperation(
            method = "continueAttack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z")
    )
    private boolean dualwield$mineInTurns(LocalPlayer player, InteractionHand hand, SwingAnimation animation, boolean send, Operation<Boolean> original) {
        PairState state = PairUser.state(player);
        boolean both = this.hitResult instanceof BlockHitResult block && DualTools.bothFit(player, this.level.getBlockState(block.getBlockPos()));
        boolean started = both && state.offMineSwingNext
                ? original.call(player, InteractionHand.OFF_HAND, player.getOffhandItem().getAttackAnimation(), send)
                : original.call(player, hand, animation, send);
        if (started) {
            state.offMineSwingNext = !state.offMineSwingNext;
        }
        return started;
    }
}
