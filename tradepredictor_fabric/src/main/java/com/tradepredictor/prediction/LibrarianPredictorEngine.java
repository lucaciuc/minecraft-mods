package com.tradepredictor.prediction;

import com.tradepredictor.mixin.AbstractVillagerAccessor;
import com.tradepredictor.mixin.RandomSequenceAccessor;
import com.tradepredictor.mixin.RandomSequencesAccessor;
import com.tradepredictor.mixin.Xoroshiro128PlusPlusAccessor;
import com.tradepredictor.mixin.XoroshiroRandomSourceAccessor;
import com.tradepredictor.model.PredictedRoll;
import com.tradepredictor.model.TargetBook;
import com.tradepredictor.model.TargetMatch;
import com.tradepredictor.network.TradePredictionPayload;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.RandomSequences;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.item.trading.TradeSets;
import net.minecraft.world.item.trading.VillagerTrade;
import net.minecraft.world.level.levelgen.Xoroshiro128PlusPlus;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Exact server-side predictor for Minecraft 26.4's {@code minecraft:trade_set/librarian/level_1}
 * {@link RandomSequence}. Clones the live Xoroshiro128++ state without marking {@link RandomSequences}
 * dirty or advancing any RNG stream, and runs the exact vanilla {@link TradeSet} + {@link VillagerTrade}
 * pipeline in memory.
 */
public final class LibrarianPredictorEngine {

    public static final Identifier LIBRARIAN_LEVEL_1_SEQ =
            Identifier.fromNamespaceAndPath("minecraft", "trade_set/librarian/level_1");

    private static final WeakHashMap<MinecraftServer, Villager> VIRTUAL_VILLAGERS = new WeakHashMap<>();

    private LibrarianPredictorEngine() {
    }

    public record RngState(long seedLo, long seedHi) {
    }

    public record NearbyNoviceInfo(
            String status,
            boolean hasBook,
            String enchantmentId,
            int level,
            int emeraldCost,
            String summary,
            @Nullable Villager sampleVillager
    ) {
        public static final NearbyNoviceInfo NONE = new NearbyNoviceInfo("NONE", false, "", 0, 0, "", null);

        public String signature() {
            return status + "|" + hasBook + "|" + enchantmentId + "|" + level + "|" + emeraldCost + "|" + summary;
        }
    }

    /**
     * Reads the exact next (seedLo, seedHi) of {@code minecraft:trade_set/librarian/level_1}
     * without mutating {@link RandomSequences}.
     */
    public static RngState readLiveLibrarianSequenceState(MinecraftServer server) {
        RandomSequences seqs = server.getRandomSequences();
        RandomSequencesAccessor acc = (RandomSequencesAccessor) seqs;
        RandomSequence seq = acc.tradepredictor$getSequences().get(LIBRARIAN_LEVEL_1_SEQ);

        if (seq == null) {
            long worldSeed = server.getWorldGenSettings().options().seed();
            long effectiveSeed = (acc.tradepredictor$getIncludeWorldSeed() ? worldSeed : 0L) ^ (long) acc.tradepredictor$getSalt();
            Optional<Identifier> seqIdOpt = acc.tradepredictor$getIncludeSequenceId()
                    ? Optional.of(LIBRARIAN_LEVEL_1_SEQ)
                    : Optional.empty();
            seq = new RandomSequence(effectiveSeed, seqIdOpt);
        }

        XoroshiroRandomSource source = ((RandomSequenceAccessor) (Object) seq).tradepredictor$getSource();
        Xoroshiro128PlusPlus gen = ((XoroshiroRandomSourceAccessor) (Object) source).tradepredictor$getGenerator();
        Xoroshiro128PlusPlusAccessor genAcc = (Xoroshiro128PlusPlusAccessor) (Object) gen;
        return new RngState(genAcc.tradepredictor$getSeedLo(), genAcc.tradepredictor$getSeedHi());
    }

    /**
     * Inspects nearby novice villagers within 10 blocks without calling {@code getOffers()} (so zero RNG advance).
     */
    public static NearbyNoviceInfo inspectNearbyNoviceVillager(ServerPlayer player) {
        ServerLevel level = player.level();
        AABB box = player.getBoundingBox().inflate(10.0);
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class, box, v -> v != null && v.isAlive() && !v.isBaby());
        if (villagers.isEmpty()) {
            return NearbyNoviceInfo.NONE;
        }

        villagers.sort(Comparator.comparingDouble(v -> v.distanceToSqr(player)));

        Villager tradingLibrarian = null;
        Villager rolledLibrarian = null;
        Villager waitingLibrarian = null;
        Villager unemployed = null;

        for (Villager v : villagers) {
            VillagerData data = v.getVillagerData();
            if (data.profession().is(VillagerProfession.LIBRARIAN) && data.level() == 1 && v.getVillagerXp() == 0) {
                MerchantOffers rawOffers = ((AbstractVillagerAccessor) v).tradepredictor$getRawOffers();
                if (v.getTradingPlayer() == player && rawOffers != null) {
                    tradingLibrarian = v;
                    break;
                }
                if (rawOffers != null && rolledLibrarian == null) {
                    rolledLibrarian = v;
                } else if (rawOffers == null && waitingLibrarian == null) {
                    waitingLibrarian = v;
                }
            } else if (data.profession().is(VillagerProfession.NONE) && v.getVillagerXp() == 0 && unemployed == null) {
                unemployed = v;
            }
        }

        Villager chosen = tradingLibrarian != null ? tradingLibrarian : rolledLibrarian;
        if (chosen != null) {
            MerchantOffers rawOffers = ((AbstractVillagerAccessor) chosen).tradepredictor$getRawOffers();
            if (rawOffers != null) {
                BookExtract extracted = extractOffersSummary(rawOffers);
                return new NearbyNoviceInfo(
                        "ROLLED",
                        extracted.hasBook,
                        extracted.enchantmentId,
                        extracted.level,
                        extracted.emeraldCost,
                        extracted.summary,
                        chosen
                );
            }
        }

        if (waitingLibrarian != null) {
            return new NearbyNoviceInfo("WAITING", false, "", 0, 0, "Waiting to generate offers", waitingLibrarian);
        }
        if (unemployed != null) {
            return new NearbyNoviceInfo("UNEMPLOYED", false, "", 0, 0, "Place Lectern", unemployed);
        }
        return NearbyNoviceInfo.NONE;
    }

    public static TradePredictionPayload computePrediction(
            MinecraftServer server,
            ServerPlayer player,
            int maxSearchRolls,
            int previewCount,
            List<TargetBook> targets
    ) {
        NearbyNoviceInfo nearby = inspectNearbyNoviceVillager(player);
        RngState rngState = readLiveLibrarianSequenceState(server);
        boolean tradeRebalance = server.overworld().enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE);

        Optional<TradeSet> tradeSetOpt = server.overworld()
                .registryAccess()
                .lookupOrThrow(Registries.TRADE_SET)
                .getOptional(TradeSets.LIBRARIAN_LEVEL_1);

        if (tradeSetOpt.isEmpty()) {
            return new TradePredictionPayload(
                    rngState.seedLo(), rngState.seedHi(), tradeRebalance,
                    nearby.status(), nearby.hasBook(), nearby.enchantmentId(), nearby.level(), nearby.emeraldCost(), nearby.summary(),
                    List.of(), buildUnmatchedList(targets)
            );
        }

        TradeSet tradeSet = tradeSetOpt.get();
        ServerLevel simLevel = player.level();
        Villager simEntity = nearby.sampleVillager() != null ? nearby.sampleVillager() : getOrCreateVirtualVillager(server, simLevel);
        float playerLuck = Math.max(0.0f, player.getLuck());
        LootParams.Builder paramsBuilder = new LootParams.Builder(simLevel)
                .withParameter(LootContextParams.ORIGIN, nearby.sampleVillager() != null ? nearby.sampleVillager().position() : player.position())
                .withParameter(LootContextParams.THIS_ENTITY, simEntity)
                .withParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED, Unit.INSTANCE);
        if (playerLuck > 0.0f) {
            paramsBuilder.withLuck(playerLuck);
        }
        LootParams params = paramsBuilder.create(LootContextParamSets.VILLAGER_TRADE);

        XoroshiroRandomSource simRandom = new XoroshiroRandomSource(rngState.seedLo(), rngState.seedHi());
        LootContext simContext = new LootContext.Builder(params)
                .withOptionalRandomSource(simRandom)
                .create(Optional.empty());

        List<Holder<VillagerTrade>> poolSource = new ArrayList<>();
        tradeSet.trades().forEach(poolSource::add);
        boolean allowDuplicates = tradeSet.allowDuplicates();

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
        int unmatchedCount = 0;
        for (int i = 0; i < firstHitRoll.length; i++) {
            firstHitRoll[i] = -1;
            unmatchedCount++;
        }

        List<PredictedRoll> upcoming = new ArrayList<>(clampedPreview);

        for (int roll = 1; roll <= clampedMax; roll++) {
            if (roll > clampedPreview && unmatchedCount == 0) {
                break;
            }

            List<MerchantOffer> generated = simulateOneRoll(tradeSet, poolSource, allowDuplicates, simContext, simRandom);
            BookExtract extracted = extractOffersSummary(generated);

            if (roll <= clampedPreview) {
                upcoming.add(new PredictedRoll(
                        roll,
                        extracted.hasBook,
                        extracted.enchantmentId,
                        extracted.level,
                        extracted.emeraldCost,
                        extracted.summary
                ));
            }

            if (extracted.hasBook && unmatchedCount > 0) {
                for (int t = 0; t < enabledTargets.size(); t++) {
                    if (firstHitRoll[t] == -1 && enabledTargets.get(t).matches(extracted.enchantmentId, extracted.level, extracted.emeraldCost)) {
                        firstHitRoll[t] = roll;
                        firstHitLevel[t] = extracted.level;
                        firstHitCost[t] = extracted.emeraldCost;
                        unmatchedCount--;
                    }
                }
            }
        }

        List<TargetMatch> matches = new ArrayList<>(enabledTargets.size());
        for (int t = 0; t < enabledTargets.size(); t++) {
            TargetBook tb = enabledTargets.get(t);
            matches.add(new TargetMatch(
                    tb.enchantmentId,
                    tb.minLevel,
                    tb.maxEmeraldCost,
                    firstHitRoll[t],
                    firstHitLevel[t],
                    firstHitCost[t]
            ));
        }

        return new TradePredictionPayload(
                rngState.seedLo(),
                rngState.seedHi(),
                tradeRebalance,
                nearby.status(),
                nearby.hasBook(),
                nearby.enchantmentId(),
                nearby.level(),
                nearby.emeraldCost(),
                nearby.summary(),
                upcoming,
                matches
        );
    }

    private static List<MerchantOffer> simulateOneRoll(
            TradeSet tradeSet,
            List<Holder<VillagerTrade>> poolSource,
            boolean allowDuplicates,
            LootContext context,
            XoroshiroRandomSource random
    ) {
        int amount = tradeSet.calculateNumberOfTrades(context);
        List<Holder<VillagerTrade>> pool = new ArrayList<>(poolSource);
        List<MerchantOffer> offers = new ArrayList<>(amount);

        int added = 0;
        if (allowDuplicates) {
            while (added < amount && !pool.isEmpty()) {
                int idx = random.nextInt(pool.size());
                MerchantOffer offer = pool.get(idx).value().getOffer(context);
                if (offer == null) {
                    pool.remove(idx);
                } else {
                    offers.add(offer);
                    added++;
                }
            }
        } else {
            while (added < amount && !pool.isEmpty()) {
                Holder<VillagerTrade> picked = pool.remove(random.nextInt(pool.size()));
                MerchantOffer offer = picked.value().getOffer(context);
                if (offer != null) {
                    offers.add(offer);
                    added++;
                }
            }
        }
        return offers;
    }

    private static final class BookExtract {
        final boolean hasBook;
        final String enchantmentId;
        final int level;
        final int emeraldCost;
        final String summary;

        BookExtract(boolean hasBook, String enchantmentId, int level, int emeraldCost, String summary) {
            this.hasBook = hasBook;
            this.enchantmentId = enchantmentId;
            this.level = level;
            this.emeraldCost = emeraldCost;
            this.summary = summary;
        }
    }

    public static BookExtract extractOffersSummary(List<MerchantOffer> offers) {
        if (offers == null || offers.isEmpty()) {
            return new BookExtract(false, "", 0, 0, "Empty offers");
        }
        boolean hasPaper = false;
        boolean hasBookshelf = false;
        for (MerchantOffer offer : offers) {
            ItemStack result = offer.getResult();
            if (result.is(Items.ENCHANTED_BOOK)) {
                ItemEnchantments enchants = result.get(DataComponents.STORED_ENCHANTMENTS);
                if (enchants != null && !enchants.isEmpty()) {
                    Object2IntMap.Entry<Holder<Enchantment>> entry = enchants.entrySet().iterator().next();
                    String enchId = entry.getKey().unwrapKey()
                            .map(k -> k.identifier().toString())
                            .orElse("");
                    int lvl = entry.getIntValue();
                    int emeralds = offer.getBaseCostA().getCount();
                    return new BookExtract(true, enchId, lvl, emeralds, enchId);
                }
            } else if (result.is(Items.EMERALD) && offer.getBaseCostA().is(Items.PAPER)) {
                hasPaper = true;
            } else if (result.is(Items.BOOKSHELF)) {
                hasBookshelf = true;
            }
        }

        if (hasPaper && hasBookshelf) {
            return new BookExtract(false, "", 0, 0, "Paper + Bookshelf");
        }
        if (hasPaper) {
            return new BookExtract(false, "", 0, 0, "Paper only");
        }
        if (hasBookshelf) {
            return new BookExtract(false, "", 0, 0, "Bookshelf only");
        }
        return new BookExtract(false, "", 0, 0, "No enchanted book");
    }

    private static List<TargetMatch> buildUnmatchedList(List<TargetBook> targets) {
        List<TargetMatch> out = new ArrayList<>();
        if (targets != null) {
            for (TargetBook tb : targets) {
                if (tb != null && tb.enabled) {
                    out.add(new TargetMatch(tb.enchantmentId, tb.minLevel, tb.maxEmeraldCost, -1, 0, 0));
                }
            }
        }
        return out;
    }

    private static Villager getOrCreateVirtualVillager(MinecraftServer server, ServerLevel level) {
        Villager cached = VIRTUAL_VILLAGERS.get(server);
        if (cached != null && cached.level() == level) {
            return cached;
        }
        Villager v = new Villager(EntityTypes.VILLAGER, level);
        VIRTUAL_VILLAGERS.put(server, v);
        return v;
    }

    public static void clearCache(MinecraftServer server) {
        if (server != null) {
            VIRTUAL_VILLAGERS.remove(server);
        }
    }
}
