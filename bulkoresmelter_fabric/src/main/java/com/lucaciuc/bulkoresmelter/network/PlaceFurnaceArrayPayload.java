package com.lucaciuc.bulkoresmelter.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Sent client -> server when the player confirms their dragged 3D wireframe furnace array.
 * Carries up to 64 packed BlockPos coordinates validated strictly on the server.
 */
public record PlaceFurnaceArrayPayload(
        BlockPos anchorPos,
        Direction facing,
        boolean anchorIsBlast,
        int width,
        int height,
        boolean floorMode,
        long[] positions
) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("bulkoresmelter", "place_furnace_array");
    public static final Type<PlaceFurnaceArrayPayload> TYPE = new Type<>(ID);
    public static final int MAX_POSITIONS = 64;

    public static final StreamCodec<RegistryFriendlyByteBuf, PlaceFurnaceArrayPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public PlaceFurnaceArrayPayload decode(RegistryFriendlyByteBuf buf) {
                    BlockPos anchor = BlockPos.STREAM_CODEC.decode(buf);
                    Direction dir = Direction.STREAM_CODEC.decode(buf);
                    boolean blast = buf.readBoolean();
                    int w = buf.readVarInt();
                    int h = buf.readVarInt();
                    boolean floor = buf.readBoolean();
                    int count = Math.max(0, Math.min(MAX_POSITIONS, buf.readVarInt()));
                    long[] arr = new long[count];
                    for (int i = 0; i < count; i++) {
                        arr[i] = buf.readLong();
                    }
                    return new PlaceFurnaceArrayPayload(anchor, dir, blast, w, h, floor, arr);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PlaceFurnaceArrayPayload value) {
                    BlockPos.STREAM_CODEC.encode(buf, value.anchorPos);
                    Direction.STREAM_CODEC.encode(buf, value.facing);
                    buf.writeBoolean(value.anchorIsBlast);
                    buf.writeVarInt(value.width);
                    buf.writeVarInt(value.height);
                    buf.writeBoolean(value.floorMode);
                    int count = value.positions != null ? Math.min(MAX_POSITIONS, value.positions.length) : 0;
                    buf.writeVarInt(count);
                    for (int i = 0; i < count; i++) {
                        buf.writeLong(value.positions[i]);
                    }
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
