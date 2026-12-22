package com.tradepredictor.network;

import com.tradepredictor.model.PredictedRoll;
import com.tradepredictor.model.TargetMatch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C payload carrying the live Librarian Level 1 prediction queue, target countdowns,
 * and nearby novice Librarian state (inspected read-only on the server).
 */
public record TradePredictionPayload(
        long seedLo,
        long seedHi,
        boolean tradeRebalanceActive,
        String activeStatus,
        boolean activeHasBook,
        String activeEnchantmentId,
        int activeLevel,
        int activeEmeraldCost,
        String activeSummary,
        List<PredictedRoll> upcomingRolls,
        List<TargetMatch> targetMatches
) implements CustomPacketPayload {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("tradepredictor", "trade_prediction");
    public static final Type<TradePredictionPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TradePredictionPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public TradePredictionPayload decode(RegistryFriendlyByteBuf buf) {
                    long seedLo = buf.readLong();
                    long seedHi = buf.readLong();
                    boolean rebalance = buf.readBoolean();
                    String activeStatus = buf.readUtf(32);
                    boolean activeHasBook = buf.readBoolean();
                    String activeEnchId = buf.readUtf(128);
                    int activeLvl = buf.readVarInt();
                    int activeCost = buf.readVarInt();
                    String activeSummary = buf.readUtf(128);

                    int rollCount = Math.clamp(buf.readVarInt(), 0, 64);
                    List<PredictedRoll> rolls = new ArrayList<>(rollCount);
                    for (int i = 0; i < rollCount; i++) {
                        int idx = buf.readVarInt();
                        boolean hasBook = buf.readBoolean();
                        String enchId = buf.readUtf(128);
                        int lvl = buf.readVarInt();
                        int cost = buf.readVarInt();
                        String summary = buf.readUtf(128);
                        rolls.add(new PredictedRoll(idx, hasBook, enchId, lvl, cost, summary));
                    }

                    int matchCount = Math.clamp(buf.readVarInt(), 0, 64);
                    List<TargetMatch> matches = new ArrayList<>(matchCount);
                    for (int i = 0; i < matchCount; i++) {
                        String enchId = buf.readUtf(128);
                        int minLvl = buf.readVarInt();
                        int maxCost = buf.readVarInt();
                        int remaining = buf.readVarInt();
                        int matchedLvl = buf.readVarInt();
                        int matchedCost = buf.readVarInt();
                        matches.add(new TargetMatch(enchId, minLvl, maxCost, remaining, matchedLvl, matchedCost));
                    }

                    return new TradePredictionPayload(
                            seedLo, seedHi, rebalance,
                            activeStatus, activeHasBook, activeEnchId, activeLvl, activeCost, activeSummary,
                            rolls, matches
                    );
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, TradePredictionPayload value) {
                    buf.writeLong(value.seedLo);
                    buf.writeLong(value.seedHi);
                    buf.writeBoolean(value.tradeRebalanceActive);
                    buf.writeUtf(value.activeStatus != null ? value.activeStatus : "NONE", 32);
                    buf.writeBoolean(value.activeHasBook);
                    buf.writeUtf(value.activeEnchantmentId != null ? value.activeEnchantmentId : "", 128);
                    buf.writeVarInt(value.activeLevel);
                    buf.writeVarInt(value.activeEmeraldCost);
                    buf.writeUtf(value.activeSummary != null ? value.activeSummary : "", 128);

                    List<PredictedRoll> rolls = value.upcomingRolls != null ? value.upcomingRolls : List.of();
                    int rollCount = Math.min(rolls.size(), 64);
                    buf.writeVarInt(rollCount);
                    for (int i = 0; i < rollCount; i++) {
                        PredictedRoll r = rolls.get(i);
                        buf.writeVarInt(r.rollIndex());
                        buf.writeBoolean(r.hasBook());
                        buf.writeUtf(r.enchantmentId() != null ? r.enchantmentId() : "", 128);
                        buf.writeVarInt(r.level());
                        buf.writeVarInt(r.emeraldCost());
                        buf.writeUtf(r.summary() != null ? r.summary() : "", 128);
                    }

                    List<TargetMatch> matches = value.targetMatches != null ? value.targetMatches : List.of();
                    int matchCount = Math.min(matches.size(), 64);
                    buf.writeVarInt(matchCount);
                    for (int i = 0; i < matchCount; i++) {
                        TargetMatch m = matches.get(i);
                        buf.writeUtf(m.enchantmentId() != null ? m.enchantmentId() : "", 128);
                        buf.writeVarInt(m.minLevel());
                        buf.writeVarInt(m.maxEmeraldCost());
                        buf.writeVarInt(m.rollsRemaining());
                        buf.writeVarInt(m.matchedLevel());
                        buf.writeVarInt(m.matchedEmeraldCost());
                    }
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
