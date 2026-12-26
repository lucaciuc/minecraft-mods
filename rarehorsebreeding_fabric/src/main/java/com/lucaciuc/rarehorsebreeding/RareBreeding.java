package com.lucaciuc.rarehorsebreeding;

import com.lucaciuc.rarehorsebreeding.mixin.AbstractHorseInvoker;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.camel.CamelHusk;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.Mule;
import net.minecraft.world.entity.animal.equine.SkeletonHorse;
import net.minecraft.world.entity.animal.equine.ZombieHorse;

/** Skeleton Horses, Zombie Horses, Mules and Camel Husks, each with its own kind. */
public final class RareBreeding {
    private RareBreeding() {
    }

    private static boolean isUndead(Animal animal) {
        return animal instanceof SkeletonHorse || animal instanceof ZombieHorse || animal instanceof CamelHusk;
    }

    /** The same conditions as for two normal horses: tame, grown up, full health, not ridden and in love. */
    public static boolean canMate(AbstractHorse horse, Animal partner) {
        return partner != horse
                && (isUndead(horse) || horse instanceof Mule)
                && partner.getType() == horse.getType()
                && ((AbstractHorseInvoker) horse).rarehorsebreeding$canParent()
                && ((AbstractHorseInvoker) partner).rarehorsebreeding$canParent();
    }

    public static void onBred(Animal parent, Animal partner, AgeableMob child) {
        if (!(child instanceof AbstractHorse foal) || parent.getType() != foal.getType() || !isUndead(foal) && !(foal instanceof Mule)) {
            return;
        }
        // Undead ones would vanish when the player walks away.
        foal.setPersistenceRequired();
        if (isUndead(foal)) {
            // It comes from tame parents and was never wild.
            foal.setTamed(true);
            foal.setOwner(parent.getLoveCause() != null ? parent.getLoveCause() : partner.getLoveCause());
        }
        // Camels all have the same stats, also the living ones.
        if (!(foal instanceof CamelHusk)) {
            ((AbstractHorseInvoker) parent).rarehorsebreeding$setOffspringAttributes(partner, foal);
            foal.setHealth(foal.getMaxHealth());
        }
    }
}
