package com.tradepredictor.network;

import com.tradepredictor.model.TargetBook;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * C2S payload telling the integrated/modded server which target books and search depth this client wants tracked.
 */
public record RequestPredictionPayload(int maxSearchRolls, int previewCount, List<TargetBook> targets)
        implements CustomPacketPayload {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("tradepredictor", "request_prediction");
    public static final Type<RequestPredictionPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestPredictionPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RequestPredictionPayload decode(RegistryFriendlyByteBuf buf) {
                    int maxRolls = Math.clamp(buf.readVarInt(), 100, 5000);
                    int preview = Math.clamp(buf.readVarInt(), 3, 25);
                    int count = Math.clamp(buf.readVarInt(), 0, 64);
                    List<TargetBook> list = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        String enchId = buf.readUtf(128);
                        int minLevel = buf.readVarInt();
                        int maxCost = buf.readVarInt();
                        boolean enabled = buf.readBoolean();
                        list.add(new TargetBook(enchId, minLevel, maxCost, enabled));
                    }
                    return new RequestPredictionPayload(maxRolls, preview, list);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, RequestPredictionPayload value) {
                    buf.writeVarInt(Math.clamp(value.maxSearchRolls, 100, 5000));
                    buf.writeVarInt(Math.clamp(value.previewCount, 3, 25));
                    List<TargetBook> list = value.targets != null ? value.targets : List.of();
                    int count = Math.min(list.size(), 64);
                    buf.writeVarInt(count);
                    for (int i = 0; i < count; i++) {
                        TargetBook tb = list.get(i);
                        buf.writeUtf(tb.enchantmentId != null ? tb.enchantmentId : "", 128);
                        buf.writeVarInt(tb.minLevel);
                        buf.writeVarInt(tb.maxEmeraldCost);
                        buf.writeBoolean(tb.enabled);
                    }
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
