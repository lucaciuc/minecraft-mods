package com.lucaciuc.bulkoresmelter.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Sent server -> client when a player places a Furnace or Blast Furnace while carrying additional
 * Furnaces/Blast Furnaces, initiating the interactive 3D wireframe array placer.
 */
public record StartFurnaceArrayPayload(BlockPos anchorPos, Direction facing, boolean anchorIsBlast) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("bulkoresmelter", "start_furnace_array");
    public static final Type<StartFurnaceArrayPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, StartFurnaceArrayPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            StartFurnaceArrayPayload::anchorPos,
            Direction.STREAM_CODEC,
            StartFurnaceArrayPayload::facing,
            ByteBufCodecs.BOOL,
            StartFurnaceArrayPayload::anchorIsBlast,
            StartFurnaceArrayPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
