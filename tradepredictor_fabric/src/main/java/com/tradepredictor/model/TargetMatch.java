package com.tradepredictor.model;

/**
 * Prediction countdown result for one configured {@link TargetBook}.
 */
public record TargetMatch(
        String enchantmentId,
        int minLevel,
        int maxEmeraldCost,
        int rollsRemaining,
        int matchedLevel,
        int matchedEmeraldCost
) {
    public boolean isFound() {
        return this.rollsRemaining >= 1;
    }
}
