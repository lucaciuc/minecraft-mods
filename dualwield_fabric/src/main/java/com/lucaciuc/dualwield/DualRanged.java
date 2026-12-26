package com.lucaciuc.dualwield;

import com.lucaciuc.dualwield.mixin.CrossbowItemAccessor;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * Firing with a bow or crossbow in each hand. The player "uses" the main hand one for as long as right-click is held,
 * which the game already keeps in sync, and every tick of that use drives both from here. The server loads and shoots;
 * the client runs the same clock only to animate. A pair of tridents is thrown together.
 */
public final class DualRanged {
    /** Marks arrows, rockets and tridents from a pair. */
    public static final String PAIR_TAG = "dualwield.pair";
    /** Marks those that came from the off hand. */
    public static final String OFF_HAND_TAG = "dualwield.off_hand";
    /** Reload at Quick Charge V, where the game's own formula reaches zero and stops helping. */
    private static final float QUICK_CHARGE_5_TICKS = 4.0F;
    private static final float SIDE_OFFSET = 0.18F;

    private DualRanged() {
    }

    private static boolean isRanged(ItemStack stack) {
        return stack.is(Items.BOW) || stack.is(Items.CROSSBOW);
    }

    public static boolean isPair(LivingEntity entity) {
        return isRanged(entity.getMainHandItem()) && isRanged(entity.getOffhandItem());
    }

    /** True while right-click is held with a bow or crossbow in each hand. */
    public static boolean isFiring(LivingEntity entity) {
        return isUsingMainHand(entity) && isPair(entity);
    }

    /** Two tridents that can both be thrown. Riptide moves the player instead, so it stays as it is. */
    public static boolean isTridentPair(LivingEntity entity) {
        return isThrowable(entity.getMainHandItem(), entity) && isThrowable(entity.getOffhandItem(), entity);
    }

    private static boolean isThrowable(ItemStack stack, LivingEntity entity) {
        return stack.is(Items.TRIDENT) && !stack.nextDamageWillBreak() && EnchantmentHelper.getTridentSpinAttackStrength(stack, entity) <= 0.0F;
    }

    /** True while both hands are busy with their own weapon. */
    public static boolean isUsingBoth(LivingEntity entity) {
        return isUsingMainHand(entity) && (isPair(entity) || isTridentPair(entity));
    }

    private static boolean isUsingMainHand(LivingEntity entity) {
        return entity.isUsingItem() && entity.getUsedItemHand() == InteractionHand.MAIN_HAND;
    }

    public static RangedClock clock(Player player) {
        return PairUser.state(player).ranged;
    }

    /**
     * With both hands full, a crossbow could never get rockets, which the game only takes from the other hand. So a
     * pair takes the first arrows or rockets of the inventory, hotbar first. Rockets without a star do no damage and
     * are most likely meant for an Elytra, so they are left alone. Returns null to let the game decide.
     */
    public static ItemStack findAmmo(Player player, ItemStack weapon) {
        if (!weapon.is(Items.CROSSBOW) || !isPair(player) || !(weapon.getItem() instanceof ProjectileWeaponItem item)) {
            return null;
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (item.getAllSupportedProjectiles().test(stack) || isRocketWithStar(stack)) {
                return stack;
            }
        }
        return null;
    }

    private static boolean isRocketWithStar(ItemStack stack) {
        Fireworks fireworks = stack.is(Items.FIREWORK_ROCKET) ? stack.get(DataComponents.FIREWORKS) : null;
        return fireworks != null && !fireworks.explosions().isEmpty();
    }

    public static InteractionResult use(Player player, InteractionHand hand) {
        ItemStack main = player.getMainHandItem();
        ItemStack off = player.getOffhandItem();
        boolean canFire = CrossbowItem.isCharged(main) || CrossbowItem.isCharged(off)
                || !player.getProjectile(main).isEmpty() || !player.getProjectile(off).isEmpty();
        if (hand != InteractionHand.MAIN_HAND || !canFire) {
            return InteractionResult.FAIL;
        }
        start(player);
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    private static void start(Player player) {
        RangedClock clock = clock(player);
        clock.start(CrossbowItem.isCharged(player.getMainHandItem()), CrossbowItem.isCharged(player.getOffhandItem()));
        clock.lastTick = player.tickCount;
    }

    public static void tick(Level level, Player player) {
        RangedClock clock = clock(player);
        if (player.tickCount - clock.lastTick > 1) {
            // Other players seen by this client never go through use().
            start(player);
        }
        clock.lastTick = player.tickCount;

        load(level, player, player.getMainHandItem(), clock.main);
        load(level, player, player.getOffhandItem(), clock.off);
        clock.countDown();
        for (int i = 0; i < 2; i++) {
            InteractionHand hand = clock.nextShot();
            if (hand == null) {
                return;
            }
            RangedClock.Weapon weapon = clock.shot(hand);
            if (level.isClientSide()) {
                weapon.shotAt = player.tickCount;
            } else {
                shoot(level, player, hand, clock, BowItem.MAX_DRAW_DURATION);
            }
        }
    }

    /**
     * Right-click was let go. A tap still fires a loaded crossbow, and bows that were let go early shoot together with
     * the draw they have. After the first shot of a hold nothing more is fired, so stopping wastes no arrows.
     */
    public static void release(Level level, Player player) {
        RangedClock clock = clock(player);
        if (!clock.fired) {
            tick(level, player);
        }
        if (clock.fired) {
            return;
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            RangedClock.Weapon weapon = hand == InteractionHand.MAIN_HAND ? clock.main : clock.off;
            if (!stack.is(Items.BOW)) {
                continue;
            }
            // Bow Looting stretches the draw time by Quick Charge again when the bow is let go.
            int drawTicks = Math.round(weapon.load / weapon.reload * BowItem.MAX_DRAW_DURATION / bowSpeed(quickCharge(stack, player)));
            if (level.isClientSide()) {
                weapon.shotAt = player.tickCount;
            } else {
                shoot(level, player, hand, clock, drawTicks);
            }
        }
    }

    private static void load(Level level, Player player, ItemStack stack, RangedClock.Weapon weapon) {
        boolean server = !level.isClientSide();
        boolean crossbow = stack.is(Items.CROSSBOW);
        weapon.reload = reloadTicks(stack, player);
        if (server && crossbow) {
            weapon.loaded = CrossbowItem.isCharged(stack);
        }
        boolean ready = weapon.advance();
        if (weapon.loaded) {
            return;
        }
        // The loading sounds are longer than a fast reload, so they would only pile up.
        boolean sounds = server && crossbow && weapon.reload > 5.0F;
        CrossbowItem.ChargingSounds chargingSounds = sounds ? CrossbowItemAccessor.dualwield$getChargingSounds(stack) : null;
        if (sounds && !weapon.startSoundPlayed && weapon.load >= weapon.reload * 0.2F) {
            weapon.startSoundPlayed = true;
            play(level, player, chargingSounds.start(), 0.5F);
        }
        if (sounds && !weapon.midSoundPlayed && weapon.load >= weapon.reload * 0.5F) {
            weapon.midSoundPlayed = true;
            play(level, player, chargingSounds.mid(), 0.5F);
        }
        if (!ready) {
            return;
        }
        weapon.loaded = server && crossbow
                ? CrossbowItemAccessor.dualwield$tryLoadProjectiles(player, stack)
                : !player.getProjectile(stack).isEmpty();
        if (weapon.loaded && sounds) {
            play(level, player, chargingSounds.end(), 1.0F);
        }
    }

    private static void play(Level level, Player player, Optional<Holder<SoundEvent>> sound, float volume) {
        sound.ifPresent(s -> level.playSound(null, player.getX(), player.getY(), player.getZ(), s.value(), player.getSoundSource(), volume, 1.0F));
    }

    private static void shoot(Level level, Player player, InteractionHand hand, RangedClock clock, int drawTicks) {
        ItemStack stack = player.getItemInHand(hand);
        clock.shooting = hand;
        try {
            if (stack.getItem() instanceof CrossbowItem crossbow) {
                ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);
                if (charged != null) {
                    crossbow.performShooting(level, player, hand, stack, CrossbowItemAccessor.dualwield$getShootingPower(charged), 1.0F, null);
                }
            } else {
                stack.getItem().releaseUsing(stack, level, player, stack.getUseDuration(player) - drawTicks);
            }
        } finally {
            clock.shooting = null;
        }
    }

    /** Throws the off hand trident along with the main hand one. */
    public static void throwOffHandTrident(Level level, Player player, int remainingTicks) {
        ItemStack stack = player.getOffhandItem();
        stack.getItem().releaseUsing(stack, level, player, remainingTicks);
    }

    /**
     * Lets what is shot leave from the side of the weapon that fired it. The offset stays inside the player's own width.
     * Does nothing unless a pair is shooting right now.
     */
    public static void prepareProjectile(Projectile projectile, LivingEntity shooter) {
        InteractionHand hand = shooter instanceof Player player ? clock(player).shooting : null;
        if (hand == null || !projectile.addTag(PAIR_TAG)) {
            return;
        }
        if (hand == InteractionHand.OFF_HAND) {
            projectile.addTag(OFF_HAND_TAG);
        }
        float yaw = shooter.getYRot() * Mth.DEG_TO_RAD;
        float side = hand.asArm(shooter.getMainArm()) == HumanoidArm.RIGHT ? SIDE_OFFSET : -SIDE_OFFSET;
        projectile.setPos(projectile.getX() - Mth.cos(yaw) * side, projectile.getY(), projectile.getZ() - Mth.sin(yaw) * side);
    }

    /**
     * Ticks this weapon needs to reload as part of a pair. Crossbows: 25 plain, 10 at Quick Charge III, 4 at V, 2 at X.
     * Bows: 20, and faster with the Quick Charge that Bow Looting allows on them, down to 5.7 at X.
     */
    public static float reloadTicks(ItemStack stack, LivingEntity user) {
        DualConfig config = DualConfig.get();
        int quickCharge = quickCharge(stack, user);
        float ticks;
        if (stack.is(Items.BOW)) {
            ticks = BowItem.MAX_DRAW_DURATION / bowSpeed(quickCharge);
        } else if (quickCharge < 5) {
            ticks = CrossbowItem.getChargeDuration(stack, user);
        } else {
            ticks = Mth.lerp(Math.min(quickCharge - 5, 5) / 5.0F, QUICK_CHARGE_5_TICKS, config.fastestReloadTicks);
        }
        MobEffectInstance haste = config.hasteSpeedsUpReload ? user.getEffect(MobEffects.HASTE) : null;
        if (haste != null) {
            ticks /= 1.0F + 0.1F * (haste.getAmplifier() + 1);
        }
        return Math.max(ticks, config.fastestReloadTicks);
    }

    private static int quickCharge(ItemStack stack, LivingEntity user) {
        return user.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.QUICK_CHARGE)
                .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack)).orElse(0);
    }

    /** The same 25% per level as Bow Looting. */
    private static float bowSpeed(int quickCharge) {
        return 1.0F + 0.25F * quickCharge;
    }
}
