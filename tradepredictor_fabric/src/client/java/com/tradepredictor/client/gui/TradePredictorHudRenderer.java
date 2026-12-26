package com.tradepredictor.client.gui;

import com.tradepredictor.client.TradePredictorClientState;
import com.tradepredictor.client.VanillaClientPredictor;
import com.tradepredictor.config.TradePredictorConfig;
import com.tradepredictor.model.PredictedRoll;
import com.tradepredictor.model.TargetBook;
import com.tradepredictor.model.TargetMatch;
import com.tradepredictor.network.TradePredictionPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.effect.MobEffectInstance;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Renders the RoyaleAPI-style upcoming Librarian trade cycle overlay both as an in-world HUD
 * and as a companion panel next to the Villager {@link MerchantScreen}.
 */
public final class TradePredictorHudRenderer {

    private static final int HUD_GAP = 4;

    private TradePredictorHudRenderer() {
    }

    public static void renderHudOverlay(GuiGraphicsExtractor graphics) {
        Minecraft client = Minecraft.getInstance();
        if (!TradePredictorClientState.shouldShowHudOverlay(client)) {
            return;
        }

        TradePredictorConfig cfg = TradePredictorConfig.get();
        TradePredictionPayload pred = TradePredictorClientState.getCurrentPrediction();
        List<LineSpec> lines = buildCardLines(pred, cfg, true);

        Font font = client.font;
        int panelW = computeWidth(font, lines, 176);
        int lineH = 11;
        int headerH = 16;
        int pad = 6;
        int panelH = headerH + lines.size() * lineH + pad;

        int sw = graphics.guiWidth();
        int sh = graphics.guiHeight();
        int topPotionOffset = computePotionTopOffset(client);

        int x;
        int y;
        switch (cfg.hudCorner) {
            case TOP_LEFT -> {
                x = 6;
                y = 6;
            }
            case BOTTOM_LEFT -> {
                x = 6;
                y = Math.max(6, sh - panelH - 6);
            }
            case BOTTOM_RIGHT -> {
                x = Math.max(6, sw - panelW - 6);
                y = Math.max(6, sh - panelH - 6);
            }
            case TOP_RIGHT -> {
                x = Math.max(6, sw - panelW - 6);
                y = 6 + topPotionOffset;
            }
            default -> {
                x = Math.max(6, sw - panelW - 6);
                y = 6 + topPotionOffset;
            }
        }

        boolean fromBottom = cfg.hudCorner == TradePredictorConfig.HudCorner.BOTTOM_LEFT
                || cfg.hudCorner == TradePredictorConfig.HudCorner.BOTTOM_RIGHT;
        int[] spot = keepClearOfDurabilityHud(x, y, panelW, panelH, sw, sh, fromBottom);
        drawCard(graphics, font, spot[0], spot[1], panelW, panelH, pred, lines, true);
    }

    /** Moves the card below (or above) the counters of Durability HUD, or beside them if there is no room for that. */
    private static int[] keepClearOfDurabilityHud(int x, int y, int w, int h, int sw, int sh, boolean fromBottom) {
        if (!(FabricLoader.getInstance().getObjectShare().get("durabilityhud:shown_boxes") instanceof Supplier<?> shared)
                || !(shared.get() instanceof List<?> boxes)) {
            return new int[]{x, y};
        }
        int[] first = firstOverlap(boxes, x, y, w, h);
        if (first == null) {
            return new int[]{x, y};
        }
        int movedY = y;
        for (int[] box = first; box != null; box = firstOverlap(boxes, x, movedY, w, h)) {
            movedY = fromBottom ? box[1] - h - HUD_GAP : box[1] + box[3] + HUD_GAP;
            if (movedY < 0 || movedY + h > sh) {
                int movedX = x > sw / 2 - w / 2 ? first[0] - w - HUD_GAP : first[0] + first[2] + HUD_GAP;
                return new int[]{Math.clamp(movedX, 0, Math.max(0, sw - w)), y};
            }
        }
        return new int[]{x, movedY};
    }

    private static int[] firstOverlap(List<?> boxes, int x, int y, int w, int h) {
        for (Object entry : boxes) {
            if (entry instanceof int[] box && box.length == 4
                    && x < box[0] + box[2] && box[0] < x + w && y < box[1] + box[3] && box[1] < y + h) {
                return box;
            }
        }
        return null;
    }

    public static void renderMerchantOverlay(
            MerchantScreen screen,
            GuiGraphicsExtractor graphics,
            int leftPos,
            int topPos,
            int imageWidth,
            int imageHeight
    ) {
        TradePredictorConfig cfg = TradePredictorConfig.get();
        if (!cfg.showMerchantPanel) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }

        TradePredictionPayload pred = TradePredictorClientState.getCurrentPrediction();
        List<LineSpec> lines = buildCardLines(pred, cfg, false);

        Font font = client.font;
        int panelW = computeWidth(font, lines, 162);
        int lineH = 11;
        int headerH = 16;
        int pad = 6;
        int panelH = headerH + lines.size() * lineH + pad;

        int sw = screen.width;
        int sh = screen.height;

        int x;
        int y = Math.clamp(topPos, 4, Math.max(4, sh - panelH - 4));

        // Prefer right side of Merchant GUI; fall back to left side; otherwise clamp at screen right edge.
        if (leftPos + imageWidth + 6 + panelW <= sw - 4) {
            x = leftPos + imageWidth + 6;
        } else if (leftPos - 6 - panelW >= 4) {
            x = leftPos - 6 - panelW;
        } else {
            x = Math.max(4, sw - panelW - 4);
        }

        drawCard(graphics, font, x, y, panelW, panelH, pred, lines, false);
    }

    private record LineSpec(String text, int color, boolean dividerAbove) {
    }

    private static List<LineSpec> buildCardLines(
            TradePredictionPayload pred,
            TradePredictorConfig cfg,
            boolean compactHud
    ) {
        List<LineSpec> lines = new ArrayList<>();

        if (pred == null) {
            VanillaClientPredictor fb = TradePredictorClientState.getFallback();
            String seed = TradePredictorClientState.getActiveMultiplayerSeed();
            if (seed == null || seed.isBlank()) {
                lines.add(new LineSpec("Server mod not detected.", 0xFFFFAA55, false));
                lines.add(new LineSpec("Press K to set MP Seed", 0xFFAAAAAA, false));
                lines.add(new LineSpec("& calibrate rolls.", 0xFFAAAAAA, false));
            } else if (!fb.isCalibrated()) {
                int obs = fb.getObservations().size();
                lines.add(new LineSpec("Calibrating (" + obs + "/3 rolls)", 0xFF55FFFF, false));
                if (obs < 2) {
                    lines.add(new LineSpec("Break & open Librarian", 0xFFAAAAAA, false));
                    lines.add(new LineSpec("2-3x to sync position.", 0xFFAAAAAA, false));
                } else {
                    lines.add(new LineSpec("No unique match yet (" + fb.getLastMatchedCount() + ")", 0xFFFFAA55, false));
                    lines.add(new LineSpec("Roll 1 more lectern.", 0xFFAAAAAA, false));
                }
            }
            return lines;
        }

        // 1. Current nearby/open Novice Librarian state (if rolled)
        if ("ROLLED".equals(pred.activeStatus())) {
            boolean hitNow = pred.activeHasBook()
                    && TradePredictorClientState.matchesAnyActiveTarget(
                    pred.activeEnchantmentId(), pred.activeLevel(), pred.activeEmeraldCost());
            if (hitNow) {
                String name = formatBookLabel(pred.activeEnchantmentId(), pred.activeLevel(), pred.activeEmeraldCost());
                lines.add(new LineSpec("READY! " + name, 0xFF55FF55, false));
            } else if (pred.activeHasBook()) {
                String name = formatBookLabel(pred.activeEnchantmentId(), pred.activeLevel(), pred.activeEmeraldCost());
                lines.add(new LineSpec("Now: " + name, 0xFFB8C0CC, false));
            } else {
                lines.add(new LineSpec("Now: " + pred.activeSummary(), 0xFF8892A0, false));
            }
        } else if ("WAITING".equals(pred.activeStatus()) && compactHud) {
            lines.add(new LineSpec("Villager: open UI to roll #1", 0xFFAAAAAA, false));
        }

        // 2. Target countdowns (RoyaleAPI chests-until-Mending style!)
        List<TargetMatch> matches = pred.targetMatches() != null ? pred.targetMatches() : List.of();
        int shownTargets = 0;
        for (TargetMatch m : matches) {
            if (shownTargets >= (compactHud ? 3 : 4)) {
                break;
            }
            String displayName = TradePredictorClientState.resolveEnchantmentName(m.enchantmentId());
            if (m.minLevel() > 1) {
                displayName += " " + PredictedRoll.toRoman(m.minLevel()) + "+";
            }
            if (m.isFound()) {
                String matchedLvl = (m.matchedLevel() > 1 || m.minLevel() > 1)
                        ? " " + PredictedRoll.toRoman(m.matchedLevel())
                        : "";
                String rollWord = m.rollsRemaining() == 1 ? "reset" : "resets";
                int color = m.rollsRemaining() == 1 ? 0xFFFFD700 : (m.rollsRemaining() <= 5 ? 0xFF55FF88 : 0xFFFFEE77);
                String text = "\u2605 " + TradePredictorClientState.resolveEnchantmentName(m.enchantmentId())
                        + matchedLvl + ": " + m.rollsRemaining() + " " + rollWord
                        + " (" + m.matchedEmeraldCost() + " em)";
                lines.add(new LineSpec(text, color, shownTargets == 0 && !lines.isEmpty()));
            } else {
                String reason = pred.tradeRebalanceActive() ? "not in biome L1" : ">" + cfg.maxSearchRolls + " rolls";
                lines.add(new LineSpec("\u2605 " + displayName + ": " + reason, 0xFFFF7777, shownTargets == 0 && !lines.isEmpty()));
            }
            shownTargets++;
        }

        if (matches.isEmpty()) {
            boolean hasAnyEnabled = false;
            for (TargetBook tb : cfg.targets) {
                if (tb.enabled) {
                    hasAnyEnabled = true;
                    break;
                }
            }
            if (!hasAnyEnabled) {
                lines.add(new LineSpec("No targets (press K)", 0xFFAAAAAA, !lines.isEmpty()));
            }
        }

        if (pred.tradeRebalanceActive()) {
            lines.add(new LineSpec("Trade Rebalance ON", 0xFFFFAA55, false));
        }

        // 3. RoyaleAPI Upcoming Roll Queue (#1, #2, #3...)
        List<PredictedRoll> rolls = pred.upcomingRolls() != null ? pred.upcomingRolls() : List.of();
        int maxQueue = compactHud ? Math.min(6, cfg.queueDisplayCount) : cfg.queueDisplayCount;
        int renderedQueue = 0;
        boolean needQueueDivider = !lines.isEmpty();

        for (PredictedRoll r : rolls) {
            if (renderedQueue >= maxQueue) {
                break;
            }
            if (!cfg.showNonBookRolls && !r.hasBook()) {
                continue;
            }
            String prefix = "#" + r.rollIndex() + " ";
            if (r.hasBook()) {
                boolean isTarget = TradePredictorClientState.matchesAnyActiveTarget(
                        r.enchantmentId(), r.level(), r.emeraldCost());
                String label = formatBookLabel(r.enchantmentId(), r.level(), r.emeraldCost());
                String text = isTarget ? prefix + "\u2605 " + label : prefix + label;
                int color = isTarget ? 0xFFFFD700 : 0xFFE6ECF5;
                lines.add(new LineSpec(text, color, needQueueDivider));
            } else {
                lines.add(new LineSpec(prefix + r.summary(), 0xFF7D8594, needQueueDivider));
            }
            needQueueDivider = false;
            renderedQueue++;
        }

        return lines;
    }

    private static String formatBookLabel(String enchId, int level, int cost) {
        String name = TradePredictorClientState.resolveEnchantmentName(enchId);
        TradePredictorClientState.EnchantmentOption opt = TradePredictorClientState.findEnchantmentOption(enchId);
        boolean singleLevel = opt != null && opt.maxLevel() == 1 && level == 1;
        String lvlStr = (!singleLevel && level > 0) ? " " + PredictedRoll.toRoman(level) : "";
        return name + lvlStr + " (" + cost + " em)";
    }

    private static int computeWidth(Font font, List<LineSpec> lines, int minWidth) {
        int maxW = font.width("Librarian Cycle   LIVE") + 28;
        for (LineSpec line : lines) {
            maxW = Math.max(maxW, font.width(line.text()) + 14);
        }
        return Math.max(minWidth, Math.min(250, maxW));
    }

    private static void drawCard(
            GuiGraphicsExtractor g,
            Font font,
            int x,
            int y,
            int w,
            int h,
            TradePredictionPayload pred,
            List<LineSpec> lines,
            boolean showKeyHint
    ) {
        // Dark translucent slate card + crisp 1px border
        g.fill(x, y, x + w, y + h, 0xCC11141C);
        g.fill(x, y, x + w, y + 15, 0xDD1A202E);
        g.outline(x, y, w, h, 0xFF3C4966);

        // Tiny enchanted book icon & title
        g.text(font, "Librarian Cycle", x + 6, y + 4, 0xFFFFD166, true);

        String badge = TradePredictorClientState.isServerSynced()
                ? "LIVE"
                : (pred != null ? "CAL" : (showKeyHint ? "[K]" : ""));
        if (!badge.isEmpty()) {
            int bw = font.width(badge);
            int badgeColor = TradePredictorClientState.isServerSynced() ? 0xFF55FF88 : 0xFF55FFFF;
            g.text(font, badge, x + w - bw - 6, y + 4, badgeColor, true);
        }

        int curY = y + 18;
        for (LineSpec line : lines) {
            if (line.dividerAbove()) {
                g.horizontalLine(x + 4, x + w - 5, curY - 2, 0xFF2B3447);
            }
            g.text(font, line.text(), x + 6, curY, line.color(), true);
            curY += 11;
        }
    }

    private static int computePotionTopOffset(Minecraft client) {
        if (client.player == null || client.player.getActiveEffects().isEmpty()) {
            return 0;
        }
        boolean hasBeneficial = false;
        boolean hasHarmful = false;
        for (MobEffectInstance inst : client.player.getActiveEffects()) {
            if (inst.showIcon()) {
                if (inst.getEffect().value().isBeneficial()) {
                    hasBeneficial = true;
                } else {
                    hasHarmful = true;
                }
            }
        }
        int rows = (hasBeneficial ? 1 : 0) + (hasHarmful ? 1 : 0);
        return rows * 28;
    }
}
