package com.lucaciuc.superbeacons;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public final class SuperBeaconLogic {
    public record EffectOption(
            int index,
            String shortName,
            String compactName,
            String fullName,
            Holder<MobEffect> effect,
            boolean scalable,
            boolean instantPulse
    ) {}

    public static final List<EffectOption> EFFECTS = List.of(
            new EffectOption(0, "Speed", "Spd", "Speed", MobEffects.SPEED, true, false),
            new EffectOption(1, "Haste", "Haste", "Haste", MobEffects.HASTE, true, false),
            new EffectOption(2, "Resist", "Res", "Resistance", MobEffects.RESISTANCE, true, false),
            new EffectOption(3, "Jump", "Jump", "Jump Boost", MobEffects.JUMP_BOOST, true, false),
            new EffectOption(4, "Strength", "Str", "Strength", MobEffects.STRENGTH, true, false),
            new EffectOption(5, "Regen", "Reg", "Regeneration", MobEffects.REGENERATION, true, false),
            new EffectOption(6, "Fire Res", "Fire Res", "Fire Resistance", MobEffects.FIRE_RESISTANCE, false, false),
            new EffectOption(7, "Night Vis", "Night Vis", "Night Vision", MobEffects.NIGHT_VISION, false, false),
            new EffectOption(8, "Luck", "Luck", "Luck", MobEffects.LUCK, true, false),
            new EffectOption(9, "Water Br", "Water Br", "Water Breathing", MobEffects.WATER_BREATHING, false, false),
            new EffectOption(10, "Saturate", "Saturate", "Saturation", MobEffects.SATURATION, false, true)
    );

    public static final int ALL_EFFECTS_MASK = (1 << EFFECTS.size()) - 1;

    private SuperBeaconLogic() {}

    public record PyramidStats(int range, int maxLevel) {}

    /**
     * Evaluates active pyramid layers to compute expanded range (64..384m)
     * and material-scaled max potency (Level I..V).
     */
    public static PyramidStats evaluatePyramid(Level level, BlockPos beaconPos, int levels) {
        if (levels <= 0 || level == null) {
            return new PyramidStats(0, 1);
        }
        int totalBlocks = 0;
        int diamondBlocks = 0;
        int netheriteBlocks = 0;

        int bx = beaconPos.getX();
        int by = beaconPos.getY();
        int bz = beaconPos.getZ();

        for (int layer = 1; layer <= levels; layer++) {
            int y = by - layer;
            if (y < level.getMinY()) {
                break;
            }
            for (int x = bx - layer; x <= bx + layer; x++) {
                for (int z = bz - layer; z <= bz + layer; z++) {
                    BlockState state = level.getBlockState(new BlockPos(x, y, z));
                    totalBlocks++;
                    if (state.is(Blocks.DIAMOND_BLOCK)) {
                        diamondBlocks++;
                    } else if (state.is(Blocks.NETHERITE_BLOCK)) {
                        netheriteBlocks++;
                    }
                }
            }
        }

        float total = Math.max(1, totalBlocks);
        float diamondRatio = diamondBlocks / total;
        float netheriteRatio = netheriteBlocks / total;

        int baseRange = levels * 64;
        int bonusRange = Math.round(diamondRatio * 64.0f + netheriteRatio * 128.0f);
        int totalRange = baseRange + bonusRange;

        int maxLevel = levels >= 2 ? 2 : 1;
        float highTierScore = diamondRatio + netheriteRatio * 1.5f;
        if (levels >= 2 && highTierScore >= 0.25f) {
            maxLevel = 3;
        }
        if (levels >= 3 && highTierScore >= 0.75f) {
            maxLevel = 4;
        }
        if (levels >= 4 && netheriteRatio >= 0.50f) {
            maxLevel = 5;
        }
        return new PyramidStats(totalRange, maxLevel);
    }

    /** Returns the explicit per-effect override (1..5), or 0 when following the Global level. */
    public static int getEffectOverride(long overridesPacked, int index) {
        if (index < 0 || index >= EFFECTS.size()) {
            return 0;
        }
        int val = (int) ((overridesPacked >>> (index * 3)) & 0x7L);
        return (val >= 1 && val <= 5) ? val : 0;
    }

    /** Sets the per-effect override (0 = follow Global, 1..5 = explicit override level). */
    public static long setEffectOverride(long overridesPacked, int index, int overrideLevel) {
        if (index < 0 || index >= EFFECTS.size()) {
            return overridesPacked;
        }
        long clamped = Math.clamp(overrideLevel, 0, 5);
        long clearMask = ~(0x7L << (index * 3));
        return (overridesPacked & clearMask) | (clamped << (index * 3));
    }

    /** Cycles an effect's level override: Global (0) -> I (1) -> II (2) -> ... -> maxLevel -> Global (0). */
    public static long cycleEffectOverride(long overridesPacked, int index, int maxLevel) {
        int safeMax = Math.clamp(maxLevel, 1, 5);
        int current = getEffectOverride(overridesPacked, index);
        int next = (current >= safeMax) ? 0 : (current + 1);
        return setEffectOverride(overridesPacked, index, next);
    }

    /** Resolves the effective potency (1..maxLevel) for an effect, honoring per-effect override over Global. */
    public static int getEffectiveLevel(EffectOption opt, int globalLevel, long overridesPacked, int maxLevel) {
        if (!opt.scalable()) {
            return 1;
        }
        int safeMax = Math.max(1, maxLevel);
        int override = getEffectOverride(overridesPacked, opt.index());
        int chosen = (override > 0) ? override : globalLevel;
        return Math.clamp(chosen, 1, safeMax);
    }

    /** Normalizes overrides so disabled or non-scalable effects have 0 and active overrides clamp to maxLevel. */
    public static long sanitizeOverrides(long overridesPacked, int activeMask, int maxLevel) {
        int safeMax = Math.clamp(maxLevel, 1, 5);
        long clean = 0L;
        for (EffectOption opt : EFFECTS) {
            if (!opt.scalable() || (activeMask & (1 << opt.index())) == 0) {
                continue;
            }
            int ov = getEffectOverride(overridesPacked, opt.index());
            if (ov > 0) {
                clean = setEffectOverride(clean, opt.index(), Math.min(ov, safeMax));
            }
        }
        return clean;
    }

    public static int getPowerPerItem(ItemStack payment) {
        if (payment.isEmpty()) {
            return 0;
        }
        if (payment.is(Items.NETHERITE_INGOT)) {
            return EFFECTS.size();
        }
        if (payment.is(Items.DIAMOND)) {
            return 4;
        }
        if (payment.is(Items.EMERALD)) {
            return 3;
        }
        if (payment.is(Items.GOLD_INGOT)) {
            return 2;
        }
        if (payment.is(Items.IRON_INGOT)) {
            return 1;
        }
        return 1;
    }

    public static int getTotalOfferedSlots(ItemStack payment) {
        int power = getPowerPerItem(payment);
        if (power <= 0) {
            return 0;
        }
        return Math.min(EFFECTS.size(), power * payment.getCount());
    }

    public static int getRequiredItemCount(ItemStack payment, int newEffectCount) {
        if (newEffectCount <= 0) {
            return 0;
        }
        int power = getPowerPerItem(payment);
        if (power <= 0) {
            return Integer.MAX_VALUE;
        }
        return (newEffectCount + power - 1) / power;
    }

    public static int countEffects(int mask) {
        return Integer.bitCount(mask & ALL_EFFECTS_MASK);
    }

    public static int maskFromVanilla(Holder<MobEffect> primary, Holder<MobEffect> secondary) {
        int mask = 0;
        for (EffectOption opt : EFFECTS) {
            if (opt.effect().equals(primary) || opt.effect().equals(secondary)) {
                mask |= (1 << opt.index());
            }
        }
        return mask;
    }

    public static Holder<MobEffect> firstEffectFromMask(int mask) {
        for (EffectOption opt : EFFECTS) {
            if ((mask & (1 << opt.index())) != 0) {
                return opt.effect();
            }
        }
        return null;
    }

    public static String toRoman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(level);
        };
    }
}
