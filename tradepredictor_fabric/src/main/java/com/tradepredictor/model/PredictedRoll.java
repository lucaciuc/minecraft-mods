package com.tradepredictor.model;

/**
 * Outcome of one simulated Novice (Level 1) Librarian trade roll ({@code amount = 2}).
 */
public record PredictedRoll(
        int rollIndex,
        boolean hasBook,
        String enchantmentId,
        int level,
        int emeraldCost,
        String summary
) {
    public String formatShort(String displayName) {
        if (!hasBook) {
            return summary;
        }
        String lvl = level > 0 && !isSingleLevelNameNeeded(displayName, level) ? " " + toRoman(level) : "";
        return displayName + lvl + " (" + emeraldCost + " em)";
    }

    private static boolean isSingleLevelNameNeeded(String displayName, int level) {
        return level <= 0;
    }

    public static String toRoman(int number) {
        return switch (number) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(number);
        };
    }
}
