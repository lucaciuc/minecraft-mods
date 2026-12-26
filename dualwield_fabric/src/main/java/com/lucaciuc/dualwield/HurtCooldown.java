package com.lucaciuc.dualwield;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.player.Player;

/** A mob that was just hurt ignores further hits for half a second, which would waste most hits of a pair. */
public final class HurtCooldown {
    private HurtCooldown() {
    }

    /** Lets the next hit count. Players keep their protection. */
    public static void clear(Entity target) {
        Entity owner = target instanceof EnderDragonPart part ? part.parentMob : target;
        if (owner instanceof LivingEntity && !(owner instanceof Player)) {
            owner.setInvulnerableTime(0);
        }
    }
}
