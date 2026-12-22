package com.spawners.data;

/**
 * Where the player died, when, and (if the death screen showed it) the death message.
 * When the exact death spot was unsafe (void, lava, suffocation, mid-air, etc.),
 * {@code x/y/z} holds the safe landing spot while {@code originalX/Y/Z} preserves
 * the exact death coordinates (displayed in brackets in the UI).
 */
public class DeathPoint {
    private double x;
    private double y;
    private double z;
    private String dimension;
    private long time;
    private String cause;

    // Boxed/nullable so legacy deaths.json entries load cleanly with zero breaking changes.
    private Double originalX;
    private Double originalY;
    private Double originalZ;
    private String safeReason;
    private boolean pinned;

    public DeathPoint(double x, double y, double z, String dimension, long time, String cause) {
        this(x, y, z, dimension, time, cause, null, null, null, null);
    }

    public DeathPoint(
            double x, double y, double z,
            String dimension, long time, String cause,
            Double originalX, Double originalY, Double originalZ, String safeReason
    ) {
        this.x = Double.isFinite(x) ? x : 0.0;
        this.y = Double.isFinite(y) ? y : 64.0;
        this.z = Double.isFinite(z) ? z : 0.0;
        this.dimension = (dimension != null && !dimension.isEmpty()) ? dimension : "minecraft:overworld";
        this.time = time;
        this.cause = (cause != null && !cause.isBlank()) ? cause : null;
        if (originalX != null && originalY != null && originalZ != null
                && Double.isFinite(originalX) && Double.isFinite(originalY) && Double.isFinite(originalZ)) {
            this.originalX = originalX;
            this.originalY = originalY;
            this.originalZ = originalZ;
            this.safeReason = (safeReason != null && !safeReason.isBlank()) ? safeReason : null;
        }
    }

    void sanitize() {
        if (this.dimension == null || this.dimension.isEmpty()) this.dimension = "minecraft:overworld";
        if (!Double.isFinite(this.x)) this.x = 0.0;
        if (!Double.isFinite(this.y)) this.y = 64.0;
        if (!Double.isFinite(this.z)) this.z = 0.0;
        if (this.cause != null && this.cause.isBlank()) this.cause = null;
        if (this.originalX == null || this.originalY == null || this.originalZ == null
                || !Double.isFinite(this.originalX)
                || !Double.isFinite(this.originalY)
                || !Double.isFinite(this.originalZ)) {
            this.originalX = null;
            this.originalY = null;
            this.originalZ = null;
            this.safeReason = null;
        } else if (this.safeReason != null && this.safeReason.isBlank()) {
            this.safeReason = null;
        }
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public String getDimension() {
        return (dimension != null && !dimension.isEmpty()) ? dimension : "minecraft:overworld";
    }

    /** Real-world time of death, in epoch milliseconds. */
    public long getTime() {
        return time;
    }

    /** The death message (e.g. "Steve was slain by Zombie"), or null when it wasn't seen. */
    public String getCause() {
        return cause;
    }

    public void setCause(String cause) {
        this.cause = (cause != null && !cause.isBlank()) ? cause : null;
    }

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    public void togglePinned() {
        this.pinned = !this.pinned;
    }

    /** True when the main TP coordinates were adjusted away from an unsafe death location. */
    public boolean hasSafeCorrection() {
        return originalX != null && originalY != null && originalZ != null;
    }

    /** True death X (equals {@link #getX()} when no safe correction was needed). */
    public double getOriginalX() {
        return originalX != null ? originalX : x;
    }

    /** True death Y (equals {@link #getY()} when no safe correction was needed). */
    public double getOriginalY() {
        return originalY != null ? originalY : y;
    }

    /** True death Z (equals {@link #getZ()} when no safe correction was needed). */
    public double getOriginalZ() {
        return originalZ != null ? originalZ : z;
    }

    /** Short reason the original spot was unsafe (e.g. "Void", "Lava", "Suffocation"), or null. */
    public String getSafeReason() {
        return safeReason;
    }

    /**
     * Updates the main TP location to a safe landing spot while preserving the very first
     * recorded death coordinates in {@code originalX/Y/Z}.
     */
    public void applySafeLanding(double safeX, double safeY, double safeZ, String reason) {
        if (!Double.isFinite(safeX) || !Double.isFinite(safeY) || !Double.isFinite(safeZ)) return;
        if (!hasSafeCorrection()) {
            this.originalX = this.x;
            this.originalY = this.y;
            this.originalZ = this.z;
        }
        this.x = safeX;
        this.y = safeY;
        this.z = safeZ;
        if (reason != null && !reason.isBlank()) {
            this.safeReason = reason;
        }
    }

    /**
     * Checks proximity against both the main (safe) coordinates and the original death coordinates,
     * so secondary reports (e.g. {@code getLastDeathLocation} reporting raw coords) still merge cleanly.
     */
    public boolean isNear(String dimension, double qx, double qy, double qz, double maxDistance) {
        if (dimension == null || !getDimension().equals(dimension)) return false;
        double maxSq = maxDistance * maxDistance;
        if (distSq(this.x, this.y, this.z, qx, qy, qz) <= maxSq) {
            return true;
        }
        if (hasSafeCorrection()) {
            return distSq(this.originalX, this.originalY, this.originalZ, qx, qy, qz) <= maxSq;
        }
        return false;
    }

    private static double distSq(double ax, double ay, double az, double bx, double by, double bz) {
        double dx = ax - bx;
        double dy = ay - by;
        double dz = az - bz;
        return dx * dx + dy * dy + dz * dz;
    }

    public String getDimensionLabel() {
        return SpawnPoint.dimensionLabel(getDimension());
    }

    public String getCoordsLabel() {
        return SpawnPoint.coordsLabel(x, y, z);
    }

    /** Formatted raw original death coords (e.g. "-1608, -232, -476"), or null if uncorrected. */
    public String getOriginalCoordsRaw() {
        if (!hasSafeCorrection()) return null;
        return SpawnPoint.coordsRaw(originalX, originalY, originalZ);
    }
}
