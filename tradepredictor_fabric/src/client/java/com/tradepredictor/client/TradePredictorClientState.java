package com.tradepredictor.client;

import com.tradepredictor.config.TradePredictorConfig;
import com.tradepredictor.model.TargetBook;
import com.tradepredictor.model.TargetMatch;
import com.tradepredictor.network.RequestPredictionPayload;
import com.tradepredictor.network.TradePredictionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class TradePredictorClientState {

    public record EnchantmentOption(String id, String displayName, int maxLevel, boolean doublePrice) {
    }

    private static TradePredictionPayload serverPrediction = null;
    private static TradePredictionPayload fallbackPrediction = null;
    private static boolean serverSynced = false;
    private static boolean syncedInitialRequest = false;
    private static final VanillaClientPredictor VANILLA_FALLBACK = new VanillaClientPredictor();

    private TradePredictorClientState() {
    }

    public static VanillaClientPredictor getFallback() {
        return VANILLA_FALLBACK;
    }

    public static void onServerPayload(TradePredictionPayload payload) {
        serverPrediction = payload;
        serverSynced = true;
        if (!syncedInitialRequest) {
            syncedInitialRequest = true;
            pushRequestToServerOrFallback();
        }
    }

    public static void setFallbackPrediction(TradePredictionPayload payload) {
        fallbackPrediction = payload;
    }

    public static void resetOnDisconnect() {
        serverPrediction = null;
        fallbackPrediction = null;
        serverSynced = false;
        syncedInitialRequest = false;
        VANILLA_FALLBACK.reset();
    }

    public static boolean isServerSynced() {
        return serverSynced;
    }

    public static TradePredictionPayload getCurrentPrediction() {
        return serverSynced ? serverPrediction : fallbackPrediction;
    }

    public static String getActiveMultiplayerSeed() {
        return TradePredictorConfig.get().multiplayerSeed;
    }

    public static void pushRequestToServerOrFallback() {
        TradePredictorConfig cfg = TradePredictorConfig.get();
        cfg.normalize();

        if (ClientPlayNetworking.canSend(RequestPredictionPayload.TYPE)) {
            ClientPlayNetworking.send(new RequestPredictionPayload(
                    cfg.maxSearchRolls,
                    Math.max(15, cfg.queueDisplayCount),
                    cfg.copyTargets()
            ));
        }

        if (!serverSynced && VANILLA_FALLBACK.isCalibrated()) {
            fallbackPrediction = VANILLA_FALLBACK.computeFallbackPayload(
                    cfg.maxSearchRolls,
                    Math.max(15, cfg.queueDisplayCount),
                    cfg.targets
            );
        }
    }

    public static boolean shouldShowHudOverlay(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            return false;
        }
        if (client.gui.hud.isHidden() || client.getDebugOverlay().showDebugScreen()) {
            return false;
        }
        if (client.gui.screen() != null) {
            return false; // MerchantScreen renders its own dedicated side overlay
        }

        TradePredictorConfig.HudVisibility mode = TradePredictorConfig.get().hudVisibility;
        if (mode == TradePredictorConfig.HudVisibility.OFF || mode == TradePredictorConfig.HudVisibility.MERCHANT_ONLY) {
            return false;
        }
        if (mode == TradePredictorConfig.HudVisibility.ALWAYS) {
            return true;
        }

        // AUTO mode: visible whenever holding Lectern, aiming at Lectern/Villager, or near a Novice Librarian/Unemployed Villager
        if (client.player.getMainHandItem().is(Items.LECTERN) || client.player.getOffhandItem().is(Items.LECTERN)) {
            return true;
        }
        if (client.hitResult instanceof BlockHitResult bhr) {
            if (client.level.getBlockState(bhr.getBlockPos()).is(Blocks.LECTERN)) {
                return true;
            }
        } else if (client.hitResult instanceof EntityHitResult ehr) {
            Entity target = ehr.getEntity();
            if (target instanceof Villager) {
                return true;
            }
        }

        TradePredictionPayload pred = getCurrentPrediction();
        if (pred != null && !"NONE".equals(pred.activeStatus())) {
            return true;
        }

        AABB box = client.player.getBoundingBox().inflate(10.0);
        List<Villager> nearby = client.level.getEntitiesOfClass(Villager.class, box,
                v -> v != null && v.isAlive() && !v.isBaby()
                        && (v.getVillagerData().profession().is(VillagerProfession.LIBRARIAN)
                        || v.getVillagerData().profession().is(VillagerProfession.NONE)));
        return !nearby.isEmpty();
    }

    public static boolean matchesAnyActiveTarget(String enchantmentId, int level, int emeraldCost) {
        if (enchantmentId == null || enchantmentId.isEmpty()) {
            return false;
        }
        for (TargetBook tb : TradePredictorConfig.get().targets) {
            if (tb.matches(enchantmentId, level, emeraldCost)) {
                return true;
            }
        }
        return false;
    }

    public static TargetMatch findClosestTargetMatch(TradePredictionPayload payload) {
        if (payload == null || payload.targetMatches() == null || payload.targetMatches().isEmpty()) {
            return null;
        }
        TargetMatch best = null;
        for (TargetMatch m : payload.targetMatches()) {
            if (m.isFound()) {
                if (best == null || m.rollsRemaining() < best.rollsRemaining()) {
                    best = m;
                }
            }
        }
        return best;
    }

    public static String resolveEnchantmentName(String enchantmentId) {
        if (enchantmentId == null || enchantmentId.isEmpty()) {
            return "Unknown";
        }
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) {
            Identifier parsed = Identifier.tryParse(enchantmentId);
            if (parsed != null) {
                Optional<Holder.Reference<Enchantment>> ref = client.level.registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .get(ResourceKey.create(Registries.ENCHANTMENT, parsed));
                if (ref.isPresent()) {
                    return ref.get().value().description().getString();
                }
            }
        }
        return prettifyId(enchantmentId);
    }

    public static List<EnchantmentOption> getTradeableEnchantmentOptions() {
        List<EnchantmentOption> out = new ArrayList<>();
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) {
            Registry<Enchantment> reg = client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            Optional<HolderSet.Named<Enchantment>> tradeable = reg.get(EnchantmentTags.TRADEABLE);
            Optional<HolderSet.Named<Enchantment>> doublePrice = reg.get(EnchantmentTags.DOUBLE_TRADE_PRICE);
            HolderSet<Enchantment> doubleSet = doublePrice.orElse(null);

            if (tradeable.isPresent()) {
                tradeable.get().forEach(holder -> {
                    String id = holder.unwrapKey().map(k -> k.identifier().toString()).orElse("");
                    if (!id.isEmpty()) {
                        String name = holder.value().description().getString();
                        int maxLvl = holder.value().getMaxLevel();
                        boolean dbl = doubleSet != null && doubleSet.contains(holder);
                        out.add(new EnchantmentOption(id, name, maxLvl, dbl));
                    }
                });
            } else {
                reg.listElements().forEach(holder -> {
                    String id = holder.key().identifier().toString();
                    String name = holder.value().description().getString();
                    int maxLvl = holder.value().getMaxLevel();
                    boolean dbl = doubleSet != null && doubleSet.contains(holder);
                    out.add(new EnchantmentOption(id, name, maxLvl, dbl));
                });
            }
        }

        if (out.isEmpty()) {
            // Static offline fallback when called from main menu Mod Menu before entering a world
            out.add(new EnchantmentOption("minecraft:mending", "Mending", 1, true));
            out.add(new EnchantmentOption("minecraft:unbreaking", "Unbreaking", 3, false));
            out.add(new EnchantmentOption("minecraft:efficiency", "Efficiency", 5, false));
            out.add(new EnchantmentOption("minecraft:fortune", "Fortune", 3, false));
            out.add(new EnchantmentOption("minecraft:silk_touch", "Silk Touch", 1, false));
            out.add(new EnchantmentOption("minecraft:protection", "Protection", 4, false));
            out.add(new EnchantmentOption("minecraft:sharpness", "Sharpness", 5, false));
            out.add(new EnchantmentOption("minecraft:looting", "Looting", 3, false));
            out.add(new EnchantmentOption("minecraft:feather_falling", "Feather Falling", 4, false));
            out.add(new EnchantmentOption("minecraft:infinity", "Infinity", 1, false));
            out.add(new EnchantmentOption("minecraft:power", "Power", 5, false));
        } else {
            out.sort(Comparator.comparing(a -> a.displayName().toLowerCase()));
        }
        return out;
    }

    public static EnchantmentOption findEnchantmentOption(String id) {
        if (id == null) return null;
        for (EnchantmentOption opt : getTradeableEnchantmentOptions()) {
            if (opt.id().equals(id)) {
                return opt;
            }
        }
        return null;
    }

    private static String prettifyId(String raw) {
        int colon = raw.indexOf(':');
        String path = colon >= 0 ? raw.substring(colon + 1) : raw;
        String[] parts = path.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.toString();
    }
}
