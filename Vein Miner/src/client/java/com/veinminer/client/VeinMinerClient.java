package com.veinminer.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.veinminer.MiningShape;
import com.veinminer.OreScanner;
import com.veinminer.VeinMinerConfig;
import com.veinminer.VeinMiningLogic;
import com.veinminer.client.gui.MiningPatternScreen;
import com.veinminer.client.gui.VeinMinerScreen;
import com.veinminer.network.AutoMinePayload;
import com.veinminer.network.ConfigPayload;
import com.veinminer.network.SelectShapePayload;
import com.veinminer.network.VeinActivationPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

public class VeinMinerClient implements ClientModInitializer {

    private static final KeyMapping.Category VEINMINER_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("veinminer", "general"));

    private static KeyMapping autoMineKey;
    private static KeyMapping cycleShapeKey;
    private static KeyMapping openPatternsKey;
    private static KeyMapping activateKey;

    private static boolean lastSentBound = false;
    private static boolean lastSentDown = false;
    private static boolean hasSentActivationOnce = false;

    public static boolean isCustomActivateKeyBound() {
        return activateKey != null && !activateKey.isUnbound();
    }

    public static boolean isLocalActivationActive(LocalPlayer player) {
        if (player == null) return false;
        if (isCustomActivateKeyBound()) {
            return activateKey.isDown();
        }
        VeinMinerConfig.ActivationMode mode = VeinMinerConfig.get().activationMode;
        if (mode == null) mode = VeinMinerConfig.ActivationMode.SNEAK_ENABLE;
        return switch (mode) {
            case SNEAK_ENABLE -> player.isShiftKeyDown();
            case SNEAK_DISABLE -> !player.isShiftKeyDown();
            case ALWAYS -> true;
        };
    }

    /**
     * Called from {@link com.veinminer.mixin.client.MouseScrollMixin} on in-game scroll wheel input.
     * Captures scroll when holding Activation (or Sneak when unbound) with a digging tool in hand
     * to spin the Shape Roulette Carousel (or adjust live tunnel depth when holding Ctrl/Alt).
     */
    public static boolean handleInGameScroll(Minecraft client, double yOffset) {
        if (client == null || client.player == null || client.gui.screen() != null || client.gui.overlay() != null) {
            return false;
        }
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (!cfg.enableScrollShapeSelect) {
            return false;
        }
        LocalPlayer player = client.player;
        ItemStack tool = player.getMainHandItem();
        if (!VeinMiningLogic.isValidDiggingTool(tool)) {
            return false;
        }
        // Sneaking with an axe is for Tree Miner. The shape key still works with an axe.
        if (VeinMiningLogic.isValidAxeTool(tool) && !VeinMiningLogic.isValidPickaxe(tool)
                && FabricLoader.getInstance().isModLoaded("treeminer")) {
            return false;
        }
        boolean customBound = isCustomActivateKeyBound();
        boolean scrollModifierHeld = customBound ? activateKey.isDown() : player.isShiftKeyDown();
        if (!scrollModifierHeld) {
            return false;
        }

        int step = yOffset > 0.0 ? -1 : 1;
        boolean adjustDepth = client.hasControlDown() || client.hasAltDown()
                || (customBound && player.isShiftKeyDown());

        if (adjustDepth) {
            int nextDepth = VeinMinerConfig.clamp(
                    cfg.shapedTunnelDepth + (yOffset > 0.0 ? 1 : -1),
                    MiningShape.MIN_TUNNEL_DEPTH,
                    MiningShape.MAX_TUNNEL_DEPTH
            );
            if (nextDepth != cfg.shapedTunnelDepth) {
                cfg.shapedTunnelDepth = nextDepth;
                if (client.hasSingleplayerServer()) {
                    cfg.save();
                }
                VeinPreviewRenderer.invalidate();
                if (client.getConnection() != null) {
                    ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
                }
                client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.35F + (nextDepth * 0.02F), 0.25F));
            }
            VeinHudOverlay.triggerDepthBar();
            return true;
        }

        cycleMiningShape(client, step);
        client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15F, 0.28F));
        return true;
    }

    @Override
    public void onInitializeClient() {
        autoMineKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.veinminer.automine",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_V,
                VEINMINER_CATEGORY
        ));

        cycleShapeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.veinminer.next_shape", // was cycle_shape on G, which is also the Fullbright key
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_B,
                VEINMINER_CATEGORY
        ));

        openPatternsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.veinminer.open_patterns",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                VEINMINER_CATEGORY
        ));

        activateKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.veinminer.activate",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                VEINMINER_CATEGORY
        ));

        ClientPlayNetworking.registerGlobalReceiver(ConfigPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> {
                VeinMinerConfig cfg = VeinMinerConfig.get();
                if (!context.client().hasSingleplayerServer()) {
                    // Preserve client-only visual/HUD toggles and active personal shape across server config syncs
                    boolean localOutline = cfg.showPreviewOutline;
                    boolean localDepthPeek = cfg.showPreviewThroughBlocks;
                    boolean localCrosshair = cfg.showCrosshairIcon;
                    boolean localScroll = cfg.enableScrollShapeSelect;
                    String localShape = cfg.activeMiningShape;
                    int localDepth = cfg.shapedTunnelDepth;

                    cfg.loadFromJson(payload.json(), false);
                    cfg.showPreviewOutline = localOutline;
                    cfg.showPreviewThroughBlocks = localDepthPeek;
                    cfg.showCrosshairIcon = localCrosshair;
                    cfg.enableScrollShapeSelect = localScroll;
                    cfg.shapedTunnelDepth = VeinMinerConfig.clamp(localDepth, MiningShape.MIN_TUNNEL_DEPTH, MiningShape.MAX_TUNNEL_DEPTH);
                    if (MiningShape.getBuiltIn(localShape) != null || cfg.findCustomPattern(localShape) != null) {
                        cfg.activeMiningShape = localShape;
                    }
                    if (context.client().getConnection() != null) {
                        ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
                    }
                } else {
                    VeinMiningLogic.invalidateConfigCache();
                    OreScanner.invalidateCache();
                }
                VeinPreviewRenderer.invalidate();
            });
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            client.execute(() -> {
                VeinMinerConfig cfg = VeinMinerConfig.get();
                hasSentActivationOnce = false;
                if (client.getConnection() != null) {
                    ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
                    boolean bound = isCustomActivateKeyBound();
                    boolean down = bound && activateKey.isDown();
                    ClientPlayNetworking.send(new VeinActivationPayload(bound, down));
                    lastSentBound = bound;
                    lastSentDown = down;
                    hasSentActivationOnce = true;
                }
                VeinPreviewRenderer.invalidate();
            });
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            OreAwarenessClientLogic.reset();
            VeinPreviewRenderer.invalidate();
            VeinHudOverlay.reset();
            hasSentActivationOnce = false;
            if (!client.hasSingleplayerServer()) {
                VeinMinerConfig.get().reloadFromDisk();
            }
        });

        OreAwarenessClientLogic.initialize();
        VeinPreviewRenderer.initialize();
        VeinHudOverlay.initialize();

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!world.isClientSide() || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (player.isShiftKeyDown() && VeinMiningLogic.isValidPickaxe(player.getMainHandItem())) {
                Minecraft client = Minecraft.getInstance();
                client.execute(() -> {
                    if (client.gui.screen() == null) {
                        client.setScreenAndShow(new VeinMinerScreen());
                    }
                });
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != null && client.getConnection() != null) {
                boolean bound = isCustomActivateKeyBound();
                boolean down = bound && client.gui.screen() == null && activateKey.isDown();
                if (!hasSentActivationOnce || bound != lastSentBound || down != lastSentDown) {
                    ClientPlayNetworking.send(new VeinActivationPayload(bound, down));
                    lastSentBound = bound;
                    lastSentDown = down;
                    hasSentActivationOnce = true;
                }
            }
            while (autoMineKey.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) {
                    ClientPlayNetworking.send(new AutoMinePayload());
                }
            }
            while (cycleShapeKey.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) {
                    if (client.hasShiftDown()) {
                        client.setScreenAndShow(new MiningPatternScreen(null));
                    } else {
                        cycleMiningShape(client, 1);
                    }
                }
            }
            while (openPatternsKey.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) {
                    client.setScreenAndShow(new MiningPatternScreen(null));
                }
            }
        });
    }

    private static void cycleMiningShape(Minecraft client, int delta) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        String nextId = MiningShape.nextShapeId(cfg, cfg.activeMiningShape, delta);
        cfg.activeMiningShape = nextId;
        if (client.hasSingleplayerServer()) {
            cfg.save();
        }
        VeinPreviewRenderer.invalidate();
        VeinHudOverlay.triggerRoulette(delta);
        if (client.getConnection() != null) {
            ClientPlayNetworking.send(new SelectShapePayload(cfg.activeMiningShape, cfg.shapedTunnelDepth));
        }
        String displayName = MiningShape.getDisplayName(cfg, nextId);
        MiningShape.BuiltInInfo builtIn = MiningShape.getBuiltIn(nextId);
        String suffix = (builtIn != null && builtIn.usesTunnelDepth())
                ? " (Depth " + cfg.shapedTunnelDepth + ")"
                : "";
        client.player.sendOverlayMessage(
                Component.literal("VeinMiner Shape: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(displayName + suffix).withStyle(ChatFormatting.WHITE))
        );
    }
}
