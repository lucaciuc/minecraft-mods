package com.lucaciuc.bulkoresmelter;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;

/**
 * Collects all the smelting XP released by one click in a furnace screen (the opened furnace plus every
 * connected furnace emptied by it) and drops it as a single orb on the player, instead of the many
 * fixed-size orbs vanilla makes per furnace, which are only absorbed one every 2 ticks.
 *
 * <p>Only used on the server thread, inside one {@code clicked} call.
 */
public final class FurnaceXpCollector {
    /** Orbs save their value as a short, so anything above this needs another orb. */
    private static final int MAX_ORB_VALUE = Short.MAX_VALUE;

    private static boolean active = false;
    private static long collected = 0L;

    private FurnaceXpCollector() {
    }

    /** Starts collecting. Returns false if a click is already being collected, so the outer one keeps ownership. */
    public static boolean begin() {
        if (active) {
            return false;
        }
        active = true;
        collected = 0L;
        return true;
    }

    /** Takes the XP if a click is being collected; otherwise the caller must drop it the vanilla way. */
    public static boolean collect(int amount) {
        if (!active) {
            return false;
        }
        if (amount > 0) {
            collected += amount;
        }
        return true;
    }

    /** Stops collecting and drops everything on the player as one orb. */
    public static void finish(ServerPlayer player) {
        long remaining = collected;
        active = false;
        collected = 0L;

        ServerLevel level = player.level();
        while (remaining > 0L) {
            int value = (int) Math.min(MAX_ORB_VALUE, remaining);
            remaining -= value;
            ExperienceOrb orb = new ExperienceOrb(level, player.position(), Vec3.ZERO, value);
            orb.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(orb);
        }
    }
}
