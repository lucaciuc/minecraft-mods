package com.tradepredictor.client;

import com.tradepredictor.mixin.RandomSequenceAccessor;
import com.tradepredictor.mixin.Xoroshiro128PlusPlusAccessor;
import com.tradepredictor.mixin.XoroshiroRandomSourceAccessor;
import com.tradepredictor.model.PredictedRoll;
import com.tradepredictor.model.TargetBook;
import com.tradepredictor.model.TargetMatch;
import com.tradepredictor.network.TradePredictionPayload;
import com.tradepredictor.prediction.LibrarianPredictorEngine;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.Mth;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.levelgen.Xoroshiro128PlusPlus;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Client-only seed + roll-sequence predictor used as a fallback when connected to an
 * unmodded multiplayer server where the user provides the world seed.
 * <p>
 * Replicates vanilla 26.4 {@code minecraft:trade_set/librarian/level_1} exactly:
 * pool order {@code [paper_emerald, emerald_and_book_enchanted_book, emerald_bookshelf]},
 * {@code amount = 2}, {@code allow_duplicates = false}, {@code enchant_randomly(#minecraft:tradeable)}.
 */
public final class VanillaClientPredictor {

    private static final int CALIBRATION_SCAN_LIMIT = 10000;
    private static final int TRADE_POOL_SIZE = 3; // 0 = paper, 1 = enchanted_book, 2 = bookshelf

    public record ObservedRoll(
            boolean hasBook,
            String enchantmentId,
            int level,
            int emeraldCost,
            String rawFingerprint
    ) {
        public String shortDisplay(Minecraft client) {
            if (!hasBook) {
                return "Paper + Bookshelf";
            }
            String name = TradePredictorClientState.resolveEnchantmentName(enchantmentId);
            String lvl = level > 0 ? " " + PredictedRoll.toRoman(level) : "";
            return name + lvl + " (" + emeraldCost + " em)";
        }
    }

    private final List<ObservedRoll> observations = new ArrayList<>();
    private Long calibratedSeed = null;
    private int calibratedRollIndex = -1; // Index of the most recent matched roll; next roll is calibratedRollIndex + 1
    private int lastMatchedCount = 0;

    public void reset() {
        this.observations.clear();
        this.calibratedSeed = null;
        this.calibratedRollIndex = -1;
        this.lastMatchedCount = 0;
    }

    public void clearObservationsKeepSeed() {
        this.observations.clear();
        this.calibratedRollIndex = -1;
        this.lastMatchedCount = 0;
    }

    public List<ObservedRoll> getObservations() {
        return List.copyOf(this.observations);
    }

    public boolean isCalibrated() {
        return this.calibratedRollIndex >= 0;
    }

    public int getNextRollOffset() {
        return this.calibratedRollIndex >= 0 ? this.calibratedRollIndex + 1 : -1;
    }

    public int getLastMatchedCount() {
        return this.lastMatchedCount;
    }

    public static OptionalLong parseWorldSeed(String raw) {
        if (raw == null) return OptionalLong.empty();
        String s = raw.trim();
        if (s.isEmpty()) return OptionalLong.empty();
        try {
            return OptionalLong.of(Long.parseLong(s));
        } catch (NumberFormatException e) {
            return OptionalLong.of((long) s.hashCode());
        }
    }

    public void recordManualObservation(ObservedRoll obs) {
        if (obs == null) return;
        this.observations.add(obs);
        if (this.observations.size() > 6) {
            this.observations.remove(0);
        }
        recalibrateOrAdvance();
    }

    /**
     * Called when MerchantScreen opens or refreshes offers for a Novice (Level 1, 0 XP) Librarian.
     */
    public void onMerchantOffersReceived(MerchantOffers offers, int traderLevel, int traderXp, boolean newOpen) {
        if (TradePredictorClientState.isServerSynced()) {
            return;
        }
        if (traderLevel != 1 || traderXp != 0 || offers == null || offers.isEmpty()) {
            return;
        }
        ObservedRoll obs = extractObservation(offers);
        if (obs == null) {
            return;
        }
        if (!newOpen && !this.observations.isEmpty()) {
            ObservedRoll last = this.observations.get(this.observations.size() - 1);
            if (last.rawFingerprint().equals(obs.rawFingerprint())) {
                return;
            }
        }
        recordManualObservation(obs);
    }

    private void recalibrateOrAdvance() {
        Minecraft client = Minecraft.getInstance();
        String seedStr = TradePredictorClientState.getActiveMultiplayerSeed();
        OptionalLong seedOpt = parseWorldSeed(seedStr);
        if (seedOpt.isEmpty() || client.getConnection() == null) {
            this.calibratedRollIndex = -1;
            return;
        }

        long worldSeed = seedOpt.getAsLong();
        if (this.calibratedSeed == null || this.calibratedSeed != worldSeed) {
            this.calibratedSeed = worldSeed;
            this.calibratedRollIndex = -1;
        }

        Registry<Enchantment> enchRegistry = client.getConnection()
                .registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT);

        Optional<HolderSet.Named<Enchantment>> tradeableOpt = enchRegistry.get(EnchantmentTags.TRADEABLE);
        Optional<HolderSet.Named<Enchantment>> doubleOpt = enchRegistry.get(EnchantmentTags.DOUBLE_TRADE_PRICE);
        if (tradeableOpt.isEmpty()) {
            this.calibratedRollIndex = -1;
            return;
        }

        List<Holder<Enchantment>> tradeableList = new ArrayList<>();
        tradeableOpt.get().forEach(tradeableList::add);
        if (tradeableList.isEmpty()) {
            this.calibratedRollIndex = -1;
            return;
        }
        HolderSet<Enchantment> doubleSet = doubleOpt.orElse(null);

        // Build base sequence from world seed
        RandomSequence baseSeq = new RandomSequence(worldSeed, LibrarianPredictorEngine.LIBRARIAN_LEVEL_1_SEQ);
        XoroshiroRandomSource source = ((RandomSequenceAccessor) (Object) baseSeq).tradepredictor$getSource();
        Xoroshiro128PlusPlus gen = ((XoroshiroRandomSourceAccessor) (Object) source).tradepredictor$getGenerator();
        Xoroshiro128PlusPlusAccessor acc = (Xoroshiro128PlusPlusAccessor) (Object) gen;
        XoroshiroRandomSource rng = new XoroshiroRandomSource(acc.tradepredictor$getSeedLo(), acc.tradepredictor$getSeedHi());

        // Fast check: if already calibrated, see if the very next roll matches our newest observation
        if (this.calibratedRollIndex >= 0 && !this.observations.isEmpty()) {
            ObservedRoll latest = this.observations.get(this.observations.size() - 1);
            XoroshiroRandomSource stepRng = new XoroshiroRandomSource(acc.tradepredictor$getSeedLo(), acc.tradepredictor$getSeedHi());
            PredictedRoll expectedNext = null;
            for (int r = 1; r <= this.calibratedRollIndex + 1; r++) {
                expectedNext = simulateVanillaRoll(r, stepRng, tradeableList, doubleSet);
            }
            if (expectedNext != null && matchesObservation(expectedNext, latest)) {
                this.calibratedRollIndex = this.calibratedRollIndex + 1;
                this.lastMatchedCount = 1;
                rebuildFallbackPayload(worldSeed, tradeableList, doubleSet);
                return;
            }
        }

        // Full window scan for calibration when 2+ observations exist
        if (this.observations.size() < 2) {
            this.calibratedRollIndex = -1;
            this.lastMatchedCount = 0;
            return;
        }

        List<PredictedRoll> history = new ArrayList<>(CALIBRATION_SCAN_LIMIT);
        for (int r = 1; r <= CALIBRATION_SCAN_LIMIT; r++) {
            history.add(simulateVanillaRoll(r, rng, tradeableList, doubleSet));
        }

        int m = this.observations.size();
        int matchCount = 0;
        int lastFoundEndRoll = -1;
        for (int start = 0; start <= history.size() - m; start++) {
            boolean ok = true;
            for (int j = 0; j < m; j++) {
                if (!matchesObservation(history.get(start + j), this.observations.get(j))) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                matchCount++;
                lastFoundEndRoll = start + m; // 1-based roll index of the latest observation
            }
        }

        this.lastMatchedCount = matchCount;
        if (matchCount == 1) {
            this.calibratedRollIndex = lastFoundEndRoll;
            rebuildFallbackPayload(worldSeed, tradeableList, doubleSet);
        } else {
            this.calibratedRollIndex = -1;
        }
    }

    public TradePredictionPayload computeFallbackPayload(int maxSearchRolls, int previewCount, List<TargetBook> targets) {
        Minecraft client = Minecraft.getInstance();
        OptionalLong seedOpt = parseWorldSeed(TradePredictorClientState.getActiveMultiplayerSeed());
        if (seedOpt.isEmpty() || client.getConnection() == null || this.calibratedRollIndex < 0) {
            return null;
        }
        Registry<Enchantment> enchRegistry = client.getConnection()
                .registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT);
        Optional<HolderSet.Named<Enchantment>> tradeableOpt = enchRegistry.get(EnchantmentTags.TRADEABLE);
        Optional<HolderSet.Named<Enchantment>> doubleOpt = enchRegistry.get(EnchantmentTags.DOUBLE_TRADE_PRICE);
        if (tradeableOpt.isEmpty()) {
            return null;
        }
        List<Holder<Enchantment>> tradeableList = new ArrayList<>();
        tradeableOpt.get().forEach(tradeableList::add);
        if (tradeableList.isEmpty()) {
            return null;
        }
        HolderSet<Enchantment> doubleSet = doubleOpt.orElse(null);

        RandomSequence baseSeq = new RandomSequence(seedOpt.getAsLong(), LibrarianPredictorEngine.LIBRARIAN_LEVEL_1_SEQ);
        XoroshiroRandomSource source = ((RandomSequenceAccessor) (Object) baseSeq).tradepredictor$getSource();
        Xoroshiro128PlusPlus gen = ((XoroshiroRandomSourceAccessor) (Object) source).tradepredictor$getGenerator();
        Xoroshiro128PlusPlusAccessor acc = (Xoroshiro128PlusPlusAccessor) (Object) gen;
        XoroshiroRandomSource rng = new XoroshiroRandomSource(acc.tradepredictor$getSeedLo(), acc.tradepredictor$getSeedHi());

        for (int r = 1; r <= this.calibratedRollIndex; r++) {
            simulateVanillaRoll(r, rng, tradeableList, doubleSet);
        }

        int clampedMax = Math.clamp(maxSearchRolls, 100, 5000);
        int clampedPreview = Math.clamp(previewCount, 3, 25);

        List<TargetBook> enabledTargets = new ArrayList<>();
        if (targets != null) {
            for (TargetBook tb : targets) {
                if (tb != null && tb.enabled && tb.enchantmentId != null && !tb.enchantmentId.isEmpty()) {
                    enabledTargets.add(tb);
                }
            }
        }

        int[] firstHitRoll = new int[enabledTargets.size()];
        int[] firstHitLevel = new int[enabledTargets.size()];
        int[] firstHitCost = new int[enabledTargets.size()];
        int remaining = enabledTargets.size();
        for (int i = 0; i < firstHitRoll.length; i++) {
            firstHitRoll[i] = -1;
        }

        List<PredictedRoll> upcoming = new ArrayList<>(clampedPreview);
        for (int r = 1; r <= clampedMax; r++) {
            if (r > clampedPreview && remaining == 0) {
                break;
            }
            PredictedRoll sim = simulateVanillaRoll(r, rng, tradeableList, doubleSet);
            if (r <= clampedPreview) {
                upcoming.add(sim);
            }
            if (sim.hasBook() && remaining > 0) {
                for (int t = 0; t < enabledTargets.size(); t++) {
                    if (firstHitRoll[t] == -1 && enabledTargets.get(t).matches(sim.enchantmentId(), sim.level(), sim.emeraldCost())) {
                        firstHitRoll[t] = r;
                        firstHitLevel[t] = sim.level();
                        firstHitCost[t] = sim.emeraldCost();
                        remaining--;
                    }
                }
            }
        }

        List<TargetMatch> matches = new ArrayList<>(enabledTargets.size());
        for (int t = 0; t < enabledTargets.size(); t++) {
            TargetBook tb = enabledTargets.get(t);
            matches.add(new TargetMatch(tb.enchantmentId, tb.minLevel, tb.maxEmeraldCost, firstHitRoll[t], firstHitLevel[t], firstHitCost[t]));
        }

        Xoroshiro128PlusPlus simGen = ((XoroshiroRandomSourceAccessor) (Object) rng).tradepredictor$getGenerator();
        Xoroshiro128PlusPlusAccessor simAcc = (Xoroshiro128PlusPlusAccessor) (Object) simGen;

        ObservedRoll lastObs = this.observations.isEmpty() ? null : this.observations.get(this.observations.size() - 1);
        return new TradePredictionPayload(
                simAcc.tradepredictor$getSeedLo(),
                simAcc.tradepredictor$getSeedHi(),
                false,
                lastObs != null ? "ROLLED" : "NONE",
                lastObs != null && lastObs.hasBook(),
                lastObs != null ? lastObs.enchantmentId() : "",
                lastObs != null ? lastObs.level() : 0,
                lastObs != null ? lastObs.emeraldCost() : 0,
                lastObs != null ? (lastObs.hasBook() ? lastObs.enchantmentId() : "Paper + Bookshelf") : "",
                upcoming,
                matches
        );
    }

    private void rebuildFallbackPayload(long worldSeed, List<Holder<Enchantment>> tradeableList, HolderSet<Enchantment> doubleSet) {
        var cfg = com.tradepredictor.config.TradePredictorConfig.get();
        TradePredictionPayload payload = computeFallbackPayload(cfg.maxSearchRolls, Math.max(15, cfg.queueDisplayCount), cfg.targets);
        if (payload != null) {
            TradePredictorClientState.setFallbackPrediction(payload);
        }
    }

    private static PredictedRoll simulateVanillaRoll(
            int rollIndex,
            XoroshiroRandomSource random,
            List<Holder<Enchantment>> tradeableList,
            HolderSet<Enchantment> doublePriceSet
    ) {
        // Pool indices in #minecraft:librarian/level_1: [0 = paper_emerald, 1 = emerald_and_book_enchanted_book, 2 = emerald_bookshelf]
        List<Integer> remaining = new ArrayList<>(TRADE_POOL_SIZE);
        remaining.add(0);
        remaining.add(1);
        remaining.add(2);

        boolean pickedBook = false;
        String enchId = "";
        int enchLevel = 0;
        int emeraldCost = 0;
        boolean hasPaper = false;
        boolean hasShelf = false;

        for (int i = 0; i < 2; i++) {
            int entry = remaining.remove(random.nextInt(remaining.size()));
            if (entry == 0) {
                hasPaper = true;
            } else if (entry == 2) {
                hasShelf = true;
            } else {
                pickedBook = true;
                Holder<Enchantment> chosen = tradeableList.get(random.nextInt(tradeableList.size()));
                int minLvl = chosen.value().getMinLevel();
                int maxLvl = chosen.value().getMaxLevel();
                enchLevel = Mth.nextInt(random, minLvl, maxLvl);
                int cost = 2 + random.nextInt(5 + enchLevel * 10) + 3 * enchLevel;
                if (doublePriceSet != null && doublePriceSet.contains(chosen)) {
                    cost *= 2;
                }
                emeraldCost = Math.clamp(cost, 0, 64);
                enchId = chosen.unwrapKey().map(k -> k.identifier().toString()).orElse("");
            }
        }

        if (pickedBook) {
            return new PredictedRoll(rollIndex, true, enchId, enchLevel, emeraldCost, enchId);
        }
        String summary = (hasPaper && hasShelf) ? "Paper + Bookshelf" : "No enchanted book";
        return new PredictedRoll(rollIndex, false, "", 0, 0, summary);
    }

    private static boolean matchesObservation(PredictedRoll sim, ObservedRoll obs) {
        if (sim.hasBook() != obs.hasBook()) {
            return false;
        }
        if (!obs.hasBook()) {
            return true;
        }
        return sim.enchantmentId().equals(obs.enchantmentId())
                && sim.level() == obs.level()
                && sim.emeraldCost() == obs.emeraldCost();
    }

    private static ObservedRoll extractObservation(MerchantOffers offers) {
        boolean hasPaper = false;
        boolean hasBookshelf = false;
        StringBuilder fp = new StringBuilder();
        for (MerchantOffer offer : offers) {
            ItemStack result = offer.getResult();
            if (result.is(Items.ENCHANTED_BOOK)) {
                ItemEnchantments enchs = result.get(DataComponents.STORED_ENCHANTMENTS);
                if (enchs != null && !enchs.isEmpty()) {
                    Object2IntMap.Entry<Holder<Enchantment>> e = enchs.entrySet().iterator().next();
                    String id = e.getKey().unwrapKey().map(k -> k.identifier().toString()).orElse("");
                    int lvl = e.getIntValue();
                    int cost = offer.getBaseCostA().getCount();
                    fp.append("BOOK:").append(id).append(':').append(lvl).append(':').append(cost).append(';');
                    return new ObservedRoll(true, id, lvl, cost, fp.toString());
                }
            } else if (result.is(Items.EMERALD) && offer.getBaseCostA().is(Items.PAPER)) {
                hasPaper = true;
                fp.append("PAPER;");
            } else if (result.is(Items.BOOKSHELF)) {
                hasBookshelf = true;
                fp.append("SHELF;");
            }
        }
        if (hasPaper && hasBookshelf) {
            return new ObservedRoll(false, "", 0, 0, fp.toString());
        }
        return null;
    }
}
