package com.lucaciuc.pocketshulker;

import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PocketShulkerAutoRefill {
    private static final Map<UUID, Boolean> ENABLED = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_DROP_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, HandSnapshot> SNAPSHOTS = new ConcurrentHashMap<>();

    private record HandSnapshot(int selectedSlot, ItemStack mainHand, ItemStack offHand) {}

    private PocketShulkerAutoRefill() {}

    public static boolean isEnabled(UUID playerId) {
        return ENABLED.getOrDefault(playerId, true);
    }

    public static boolean toggle(ServerPlayer player) {
        boolean next = !isEnabled(player.getUUID());
        ENABLED.put(player.getUUID(), next);
        player.sendOverlayMessage(Component.literal("Pocket Shulkers Auto-Refill: ")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(next ? "ON" : "OFF")
                        .withStyle(next ? ChatFormatting.GREEN : ChatFormatting.RED)));
        return next;
    }

    public static void markPlayerDropped(ServerPlayer player) {
        LAST_DROP_TICK.put(player.getUUID(), player.level().getGameTime());
    }

    public static void onPlayerDisconnect(UUID playerId) {
        SNAPSHOTS.remove(playerId);
        LAST_DROP_TICK.remove(playerId);
    }

    public static void tickServer(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            tickPlayer(player);
        }
    }

    private static void tickPlayer(ServerPlayer player) {
        UUID id = player.getUUID();
        Inventory inv = player.getInventory();
        int currentSlot = inv.getSelectedSlot();
        ItemStack currentMain = inv.getItem(currentSlot);
        ItemStack currentOff = inv.getItem(Inventory.SLOT_OFFHAND);

        HandSnapshot prev = SNAPSHOTS.get(id);
        boolean canRefill = isEnabled(id)
                && player.isAlive()
                && !player.isSpectator()
                && player.containerMenu == player.inventoryMenu
                && (player.level().getGameTime() - LAST_DROP_TICK.getOrDefault(id, -100L)) > 2L;

        if (canRefill && prev != null) {
            if (prev.selectedSlot() == currentSlot && !prev.mainHand().isEmpty() && currentMain.isEmpty()) {
                if (isAutoRefillCandidate(prev.mainHand())) {
                    ItemStack refilled = pullMatchingFromShulkers(inv, prev.mainHand());
                    if (!refilled.isEmpty()) {
                        inv.setItem(currentSlot, refilled);
                        currentMain = refilled;
                        notifyRefill(player, refilled);
                    }
                }
            }
            if (!prev.offHand().isEmpty() && currentOff.isEmpty()) {
                if (isAutoRefillCandidate(prev.offHand())) {
                    ItemStack refilled = pullMatchingFromShulkers(inv, prev.offHand());
                    if (!refilled.isEmpty()) {
                        inv.setItem(Inventory.SLOT_OFFHAND, refilled);
                        currentOff = refilled;
                        notifyRefill(player, refilled);
                    }
                }
            }
        }

        SNAPSHOTS.put(id, new HandSnapshot(
                currentSlot,
                currentMain.isEmpty() ? ItemStack.EMPTY : currentMain.copy(),
                currentOff.isEmpty() ? ItemStack.EMPTY : currentOff.copy()
        ));
    }

    private static boolean isAutoRefillCandidate(ItemStack stack) {
        if (stack.isEmpty() || PocketShulkerHelper.isShulkerBox(stack)) {
            return false;
        }
        // Stackable items (blocks, rockets, food, torches, arrows, pearls, bone meal, etc.)
        // Avoid auto-swapping broken tools/armor unless they are stackable consumables.
        return stack.getMaxStackSize() > 1;
    }

    private static ItemStack pullMatchingFromShulkers(Inventory inv, ItemStack template) {
        // Scan hotbar + main inventory + offhand for any Shulker Box containing a matching stack.
        for (int i = 0; i < 36; i++) {
            ItemStack pulled = pullFromSingleShulker(inv.getItem(i), template);
            if (!pulled.isEmpty()) {
                return pulled;
            }
        }
        return pullFromSingleShulker(inv.getItem(Inventory.SLOT_OFFHAND), template);
    }

    private static ItemStack pullFromSingleShulker(ItemStack shulker, ItemStack template) {
        if (!PocketShulkerHelper.isShulkerBox(shulker) || shulker.getCount() != 1) {
            return ItemStack.EMPTY;
        }
        NonNullList<ItemStack> items = PocketShulkerHelper.readContents(shulker);
        for (int s = 0; s < items.size(); s++) {
            ItemStack candidate = items.get(s);
            if (!candidate.isEmpty() && ItemStack.isSameItemSameComponents(candidate, template)) {
                items.set(s, ItemStack.EMPTY);
                PocketShulkerHelper.writeContents(shulker, items);
                return candidate;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void notifyRefill(ServerPlayer player, ItemStack refilled) {
        player.level().playSound(null, player.blockPosition(), SoundEvents.BUNDLE_REMOVE_ONE, SoundSource.PLAYERS, 0.45f, 1.2f);
        player.sendOverlayMessage(Component.literal("Refilled ")
                .withStyle(ChatFormatting.AQUA)
                .append(refilled.getHoverName().copy().withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" x" + refilled.getCount()).withStyle(ChatFormatting.GRAY)));
    }
}
