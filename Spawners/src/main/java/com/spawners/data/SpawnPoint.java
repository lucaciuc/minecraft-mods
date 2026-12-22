package com.spawners.data;

public class SpawnPoint {
    private String name;
    private String description;
    private double x;
    private double y;
    private double z;
    private String dimension;
    // Facing direction. Boxed so spawn points saved before this field existed load as null
    // ("keep the direction the player is facing") instead of 0 (south, looking straight ahead).
    private Float yaw;
    private Float pitch;
    private boolean pinned;

    public SpawnPoint(String name, String description, double x, double y, double z, String dimension, float yaw, float pitch) {
        this.name = name != null ? name : "";
        this.description = description != null ? description : "";
        this.x = Double.isFinite(x) ? x : 0.0;
        this.y = Double.isFinite(y) ? y : 64.0;
        this.z = Double.isFinite(z) ? z : 0.0;
        this.dimension = (dimension != null && !dimension.isEmpty()) ? dimension : "minecraft:overworld";
        this.yaw = Float.isFinite(yaw) ? yaw : null;
        this.pitch = Float.isFinite(pitch) ? pitch : null;
    }

    /** Repairs null or non-finite fields from hand-edited or legacy JSON. */
    void sanitize() {
        if (this.name == null) this.name = "";
        if (this.description == null) this.description = "";
        if (this.dimension == null || this.dimension.isEmpty()) this.dimension = "minecraft:overworld";
        if (!Double.isFinite(this.x)) this.x = 0.0;
        if (!Double.isFinite(this.y)) this.y = 64.0;
        if (!Double.isFinite(this.z)) this.z = 0.0;
        if (this.yaw != null && !Float.isFinite(this.yaw)) this.yaw = null;
        if (this.pitch != null && !Float.isFinite(this.pitch)) this.pitch = null;
    }

    public String getName() {
        return name != null ? name : "";
    }

    public void setName(String name) {
        this.name = name != null ? name : "";
    }

    public String getDescription() {
        return description != null ? description : "";
    }

    public void setDescription(String description) {
        this.description = description != null ? description : "";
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

    public Float getYaw() {
        return yaw;
    }

    public Float getPitch() {
        return pitch;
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

    /** Updates coordinates and dimension from manual edits while preserving any saved facing direction. */
    public void setCoordinates(double x, double y, double z, String dimension) {
        this.x = Double.isFinite(x) ? x : 0.0;
        this.y = Double.isFinite(y) ? y : 64.0;
        this.z = Double.isFinite(z) ? z : 0.0;
        this.dimension = (dimension != null && !dimension.isEmpty()) ? dimension : "minecraft:overworld";
    }

    /** Moves this spawn point to a new position, dimension and facing direction ("Save & Move Here"). */
    public void setLocation(double x, double y, double z, String dimension, float yaw, float pitch) {
        this.x = Double.isFinite(x) ? x : 0.0;
        this.y = Double.isFinite(y) ? y : 64.0;
        this.z = Double.isFinite(z) ? z : 0.0;
        this.dimension = (dimension != null && !dimension.isEmpty()) ? dimension : "minecraft:overworld";
        this.yaw = Float.isFinite(yaw) ? yaw : null;
        this.pitch = Float.isFinite(pitch) ? pitch : null;
    }

    /** "Overworld", "Nether", "End", or the path of a modded dimension id. */
    public static String dimensionLabel(String dimension) {
        if (dimension == null || dimension.isEmpty()) return "Unknown";
        return switch (dimension) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> {
                int colon = dimension.lastIndexOf(':');
                yield colon >= 0 ? dimension.substring(colon + 1) : dimension;
            }
        };
    }

    public static String coordsRaw(double x, double y, double z) {
        return (long) Math.floor(x) + ", " + (long) Math.floor(y) + ", " + (long) Math.floor(z);
    }

    public static String coordsLabel(double x, double y, double z) {
        return "(" + coordsRaw(x, y, z) + ")";
    }

    public String getDimensionLabel() {
        return dimensionLabel(getDimension());
    }

    public String getCoordsLabel() {
        return coordsLabel(x, y, z);
    }
}
