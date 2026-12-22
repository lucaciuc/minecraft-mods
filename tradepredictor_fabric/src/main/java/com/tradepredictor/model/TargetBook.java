package com.tradepredictor.model;

/**
 * User-configured target enchanted book rule (e.g. Mending >= I costing <= 64 emeralds).
 */
public class TargetBook {
    public String enchantmentId = "minecraft:mending";
    public int minLevel = 1;
    public int maxEmeraldCost = 64;
    public boolean enabled = true;

    public TargetBook() {
    }

    public TargetBook(String enchantmentId, int minLevel, int maxEmeraldCost, boolean enabled) {
        this.enchantmentId = enchantmentId;
        this.minLevel = Math.max(1, minLevel);
        this.maxEmeraldCost = Math.clamp(maxEmeraldCost, 1, 64);
        this.enabled = enabled;
    }

    public TargetBook copy() {
        return new TargetBook(this.enchantmentId, this.minLevel, this.maxEmeraldCost, this.enabled);
    }

    public boolean matches(String enchId, int level, int emeraldCost) {
        if (!this.enabled || enchId == null || enchId.isEmpty()) {
            return false;
        }
        return this.enchantmentId.equals(enchId)
                && level >= this.minLevel
                && emeraldCost <= this.maxEmeraldCost;
    }
}
