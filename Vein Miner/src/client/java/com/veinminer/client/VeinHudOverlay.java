package com.veinminer.client;

import com.veinminer.MiningShape;
import com.veinminer.VeinMinerConfig;
import com.veinminer.VeinMiningLogic;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;

/**
 * Lightweight, zero-allocation client HUD overlay by lucaciuc:
 * <ul>
 *   <li>Crisp 8x8 crosshair eligibility micro-icon + live block count badge</li>
 *   <li>Animated Shape Roulette Carousel (slides smoothly on Activation+Scroll or G)</li>
 *   <li>Live 16-segment Depth Bar (on Activation+Ctrl+Scroll or Alt+Scroll)</li>
 * </ul>
 */
public final class VeinHudOverlay {
    private static final long ROULETTE_DURATION_MS = 2200L;
    private static final long DEPTH_BAR_DURATION_MS = 1900L;

    private static long rouletteShownAtMs = 0L;
    private static long depthBarShownAtMs = 0L;
    private static float slideOffset = 0.0F;
    private static long lastFrameNs = 0L;

    private VeinHudOverlay() {
    }

    public static void initialize() {
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("veinminer", "hud_overlay"),
                VeinHudOverlay::render
        );
    }

    public static void triggerRoulette(int direction) {
        rouletteShownAtMs = System.currentTimeMillis();
        slideOffset = Math.max(-2.0F, Math.min(2.0F, slideOffset + direction));
    }

    public static void triggerDepthBar() {
        depthBarShownAtMs = System.currentTimeMillis();
    }

    public static void reset() {
        rouletteShownAtMs = 0L;
        depthBarShownAtMs = 0L;
        slideOffset = 0.0F;
    }

    private static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return;
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) return;

        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016F : Math.min(0.1F, (nowNs - lastFrameNs) * 1.0E-9F);
        lastFrameNs = nowNs;
        slideOffset *= (float) Math.exp(-16.0 * dt);
        if (Math.abs(slideOffset) < 0.005F) slideOffset = 0.0F;

        VeinMinerConfig cfg = VeinMinerConfig.get();
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        int cx = sw / 2;
        int cy = sh / 2;
        Font font = mc.font;

        if (cfg.showCrosshairIcon) {
            renderCrosshairMicroIcon(g, font, player, level, mc.hitResult, cx, cy);
        }

        long nowMs = System.currentTimeMillis();
        long rouletteAge = nowMs - rouletteShownAtMs;
        if (rouletteShownAtMs != 0L && rouletteAge >= 0L && rouletteAge < ROULETTE_DURATION_MS) {
            float alpha = computeFadeAlpha(rouletteAge, ROULETTE_DURATION_MS);
            renderShapeRoulette(g, font, cfg, cx, sh - 68, alpha);
        }

        long depthAge = nowMs - depthBarShownAtMs;
        if (depthBarShownAtMs != 0L && depthAge >= 0L && depthAge < DEPTH_BAR_DURATION_MS) {
            float alpha = computeFadeAlpha(depthAge, DEPTH_BAR_DURATION_MS);
            int barY = (rouletteShownAtMs != 0L && rouletteAge < ROULETTE_DURATION_MS) ? (sh - 96) : (sh - 68);
            renderDepthBar(g, font, cfg, cx, barY, alpha);
        }
    }

    private static float computeFadeAlpha(long ageMs, long durationMs) {
        if (ageMs < 120L) {
            return ageMs / 120.0F;
        }
        long fadeStart = durationMs - 450L;
        if (ageMs > fadeStart) {
            return Math.max(0.0F, 1.0F - (ageMs - fadeStart) / 450.0F);
        }
        return 1.0F;
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    /** Crisp 8x8 pixel diamond indicator tucked neatly bottom-right of the crosshair. */
    private static void renderCrosshairMicroIcon(
            GuiGraphicsExtractor g,
            Font font,
            LocalPlayer player,
            ClientLevel level,
            HitResult hit,
            int cx,
            int cy
    ) {
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        boolean previewReady = VeinPreviewRenderer.isPreviewActiveNow();
        boolean eligible = previewReady || VeinPreviewRenderer.isAimEligible(player, level, blockHit);
        if (!eligible) return;

        boolean safetyBlocked = VeinMiningLogic.isToolBlockedBySafetyNet(player);
        int ix = cx + 9;
        int iy = cy + 6;

        int fillCol;
        int rimCol;
        if (safetyBlocked) {
            fillCol = 0xEEFF4444;
            rimCol = 0xFF660000;
        } else if (previewReady) {
            fillCol = VeinPreviewRenderer.isLastPreviewShaped() ? 0xEEFFCC33 : 0xEE38EEFF;
            rimCol = 0xCC0A1822;
        } else {
            // Subtle idle ready indicator before activation key/sneak is pressed
            fillCol = 0x88A8E8F5;
            rimCol = 0x550A1822;
        }

        // Crisp 8x8 diamond cluster glyph
        g.fill(ix + 3, iy, ix + 5, iy + 8, rimCol);
        g.fill(ix, iy + 3, ix + 8, iy + 5, rimCol);
        g.fill(ix + 1, iy + 2, ix + 7, iy + 6, rimCol);
        g.fill(ix + 2, iy + 1, ix + 6, iy + 7, rimCol);
        // Bright inner crystal
        g.fill(ix + 3, iy + 1, ix + 5, iy + 7, fillCol);
        g.fill(ix + 1, iy + 3, ix + 7, iy + 5, fillCol);
        g.fill(ix + 2, iy + 2, ix + 6, iy + 6, fillCol);
        g.fill(ix + 3, iy + 2, ix + 4, iy + 4, 0xCCFFFFFF);

        if (safetyBlocked) {
            g.text(font, "!", ix + 10, iy, 0xFFFF5555, true);
        } else if (previewReady) {
            int count = VeinPreviewRenderer.getLastPreviewBlockCount();
            if (count > 1) {
                int txtCol = VeinPreviewRenderer.isLastPreviewShaped() ? 0xFFFFDD66 : 0xFF70F4FF;
                g.text(font, "x" + count, ix + 10, iy, txtCol, true);
            }
        }
    }

    /** Smooth animated 3-slot Shape Roulette Carousel above the hotbar. */
    private static void renderShapeRoulette(GuiGraphicsExtractor g, Font font, VeinMinerConfig cfg, int cx, int y, float alpha) {
        if (alpha <= 0.04F) return;
        List<String> all = MiningShape.getAllShapeIds(cfg);
        if (all.isEmpty()) return;

        int curIdx = all.indexOf(cfg.activeMiningShape);
        if (curIdx < 0) curIdx = 0;
        int prevIdx = (curIdx - 1 + all.size()) % all.size();
        int nextIdx = (curIdx + 1) % all.size();

        String prevName = MiningShape.getDisplayName(cfg, all.get(prevIdx));
        String curId = all.get(curIdx);
        String curName = MiningShape.getDisplayName(cfg, curId);
        String nextName = MiningShape.getDisplayName(cfg, all.get(nextIdx));

        MiningShape.BuiltInInfo curInfo = MiningShape.getBuiltIn(curId);
        String badge;
        if (MiningShape.isShapeless(curId)) {
            badge = "Vein";
        } else if (MiningShape.isPlaneFloodShape(curId)) {
            badge = "2D Flood";
        } else if (curInfo != null && curInfo.usesTunnelDepth()) {
            badge = "D:" + cfg.shapedTunnelDepth + " · " + MiningShape.countShapeBlocks(cfg, curId, cfg.shapedTunnelDepth) + "b";
        } else {
            badge = MiningShape.countShapeBlocks(cfg, curId, cfg.shapedTunnelDepth) + " blk";
        }

        int slidePx = Math.round(slideOffset * 38.0F);
        int pillW = Math.max(126, font.width(curName) + 26);
        int pillH = 22;
        int px = cx - pillW / 2 + slidePx;

        // Neighbor pills (prev on left, next on right, dimmed)
        if (all.size() > 1) {
            String prevTrim = font.plainSubstrByWidth(prevName, 84);
            int pw = font.width(prevTrim) + 12;
            int plx = px - pw - 6;
            g.fill(plx, y + 3, plx + pw, y + pillH - 3, withAlpha(0x0F1722, alpha * 0.55F));
            g.outline(plx, y + 3, pw, pillH - 6, withAlpha(0x3B536E, alpha * 0.45F));
            g.text(font, prevTrim, plx + 6, y + 7, withAlpha(0x9FB2C8, alpha * 0.65F), false);

            String nextTrim = font.plainSubstrByWidth(nextName, 84);
            int nw = font.width(nextTrim) + 12;
            int nrx = px + pillW + 6;
            g.fill(nrx, y + 3, nrx + nw, y + pillH - 3, withAlpha(0x0F1722, alpha * 0.55F));
            g.outline(nrx, y + 3, nw, pillH - 6, withAlpha(0x3B536E, alpha * 0.45F));
            g.text(font, nextTrim, nrx + 6, y + 7, withAlpha(0x9FB2C8, alpha * 0.65F), false);
        }

        // Active center pill
        boolean shapeless = MiningShape.isShapeless(curId);
        int accent = shapeless ? 0x38EEFF : 0xFFCC33;
        g.fill(px, y, px + pillW, y + pillH, withAlpha(0x0B131E, alpha * 0.88F));
        g.outline(px, y, pillW, pillH, withAlpha(accent, alpha * 0.95F));
        g.fill(px + 1, y + 1, px + 3, y + pillH - 1, withAlpha(accent, alpha));

        g.centeredText(font, curName, px + pillW / 2, y + 3, withAlpha(0xFFFFFF, alpha));
        g.centeredText(font, badge, px + pillW / 2, y + 13, withAlpha(accent, alpha * 0.9F));
    }

    /** Live 16-segment depth adjustment bar. */
    private static void renderDepthBar(GuiGraphicsExtractor g, Font font, VeinMinerConfig cfg, int cx, int y, float alpha) {
        if (alpha <= 0.04F) return;
        int depth = cfg.shapedTunnelDepth;
        int segs = MiningShape.MAX_TUNNEL_DEPTH;
        int segW = 8;
        int gap = 2;
        int barInnerW = segs * segW + (segs - 1) * gap;
        int boxW = barInnerW + 16;
        int boxH = 22;
        int bx = cx - boxW / 2;

        g.fill(bx, y, bx + boxW, y + boxH, withAlpha(0x0B131E, alpha * 0.88F));
        g.outline(bx, y, boxW, boxH, withAlpha(0x38EEFF, alpha * 0.85F));

        String header = "Tunnel Depth: " + depth + " / " + segs;
        g.centeredText(font, header, cx, y + 3, withAlpha(0xE8F7FF, alpha));

        int sx = bx + 8;
        int sy = y + 13;
        for (int i = 0; i < segs; i++) {
            int col = (i < depth)
                    ? withAlpha(i < 8 ? 0x38EEFF : 0xFFCC33, alpha)
                    : withAlpha(0x223244, alpha * 0.7F);
            g.fill(sx + i * (segW + gap), sy, sx + i * (segW + gap) + segW, sy + 5, col);
        }
    }
}
