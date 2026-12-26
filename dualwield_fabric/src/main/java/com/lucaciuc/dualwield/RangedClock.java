package com.lucaciuc.dualwield;

import net.minecraft.world.InteractionHand;

/**
 * Reload and firing clock of one player's two bows or crossbows. Times are fractions of ticks, and what is left over
 * carries into the next shot, so a reload of 2.4 ticks really is faster than one of 3.
 */
public final class RangedClock {
    /** Most time that may carry over. Less than a tick, so that a pause never turns into a burst. */
    private static final float MAX_LEFT_OVER = 0.99F;

    public static final class Weapon {
        public float load;
        public float reload = 25.0F;
        public boolean loaded;
        public boolean startSoundPlayed;
        public boolean midSoundPlayed;
        /** Player age at the last shot, used for the kick in first person. */
        public int shotAt = -1000;

        void start(boolean alreadyLoaded, float progress) {
            this.load = progress;
            this.loaded = alreadyLoaded;
            this.startSoundPlayed = false;
            this.midSoundPlayed = false;
        }

        /** How far it is loaded or drawn, from 0 to 1. */
        public float progress(float partialTicks) {
            return this.loaded ? 1.0F : Math.min((this.load + partialTicks) / this.reload, 1.0F);
        }

        /** Counts one tick and returns true once the crossbow is ready. Also runs while it waits for its turn. */
        boolean advance() {
            this.load = Math.min(this.load + 1.0F, this.reload + MAX_LEFT_OVER);
            return this.load >= this.reload;
        }
    }

    public final Weapon main = new Weapon();
    public final Weapon off = new Weapon();
    public int lastTick = -1000;
    /** Whether anything was shot since right-click went down. */
    boolean fired;
    /** The hand that is shooting right now, only set while its arrows are being made. */
    public InteractionHand shooting;
    private boolean offHandNext;
    private float wait;

    void start(boolean mainLoaded, boolean offLoaded) {
        this.main.start(mainLoaded, 0.0F);
        this.off.start(offLoaded, 0.0F);
        this.wait = 0.0F;
        this.fired = false;
    }

    void countDown() {
        this.wait = Math.max(this.wait - 1.0F, -MAX_LEFT_OVER);
    }

    /** The hand that may fire now, or null. The hands take turns, but an empty weapon never holds up a loaded one. */
    InteractionHand nextShot() {
        if (this.wait > 0.0F || !this.main.loaded && !this.off.loaded) {
            return null;
        }
        boolean offHand = this.offHandNext ? this.off.loaded : !this.main.loaded;
        return offHand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    /** Books a shot. The other one waits half a reload, so that the shots are evenly spaced. */
    Weapon shot(InteractionHand hand) {
        boolean offHand = hand == InteractionHand.OFF_HAND;
        Weapon weapon = offHand ? this.off : this.main;
        weapon.start(false, Math.clamp(weapon.load - weapon.reload, 0.0F, MAX_LEFT_OVER));
        this.fired = true;
        this.offHandNext = !offHand;
        this.wait += Math.min(this.main.reload, this.off.reload) / 2.0F;
        return weapon;
    }
}
