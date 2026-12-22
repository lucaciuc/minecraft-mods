package com.lucaciuc.hudinfo;

import com.lucaciuc.hudinfo.config.HudInfoConfig;
import com.lucaciuc.hudinfo.config.HudInfoConfig.CoordsFormat;
import com.lucaciuc.hudinfo.config.HudInfoConfig.ElementConfig;
import com.lucaciuc.hudinfo.config.HudInfoConfig.GroupOrder;
import com.lucaciuc.hudinfo.config.HudInfoConfig.GroupOrientation;
import com.lucaciuc.hudinfo.config.HudInfoConfig.TextAlign;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;

import java.util.ArrayList;
import java.util.List;

public final class HudInfoRenderer {
    public static final String ID_GROUPED = "grouped";
    public static final String ID_FPS = "fps";
    public static final String ID_COORDS = "coords";

    private static final int LINE_HEIGHT = 12;
    private static final int PAD_LEFT = 2;
    private static final int PAD_RIGHT = 4;
    private static final int PAD_TOP = 2;
    private static final int PAD_BOTTOM = 2;

    private HudInfoRenderer() {
    }

    public record ElementBox(
            String id,
            String displayName,
            int x,
            int y,
            int width,
            int height,
            boolean visible,
            ElementConfig config
    ) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx <= x + width && my >= y && my <= y + height;
        }
    }

    public static List<ElementBox> render(GuiGraphicsExtractor graphics, Minecraft client, HudInfoConfig cfg,
                                          int screenWidth, int screenHeight, boolean editorMode) {
        List<ElementBox> boxes = new ArrayList<>(2);
        Font font = client.font;

        int fpsValue = client.getFps();
        int px = 128;
        int py = 64;
        int pz = -256;
        LocalPlayer player = client.player;
        if (player != null) {
            px = (int) Math.floor(player.getX());
            py = (int) Math.floor(player.getY());
            pz = (int) Math.floor(player.getZ());
        }

        String fpsLine = "FPS: " + fpsValue;
        List<String> coordsLines = formatCoords(cfg.coordsFormat, px, py, pz);

        if (!cfg.separateElements) {
            boolean showFps = cfg.fps.enabled;
            boolean showCoords = cfg.coords.enabled;
            boolean visible = cfg.grouped.enabled && (showFps || showCoords);

            List<String> lines = buildGroupedLines(cfg, fpsLine, coordsLines, showFps, showCoords, editorMode);
            if (!visible && !editorMode) {
                return boxes;
            }
            ElementBox box = renderTextBlock(graphics, font, ID_GROUPED, "HUD Panel", cfg.grouped,
                    lines, screenWidth, screenHeight, visible, editorMode);
            boxes.add(box);
        } else {
            boolean fpsVisible = cfg.fps.enabled;
            if (fpsVisible || editorMode) {
                List<String> lines = fpsVisible ? List.of(fpsLine) : List.of(fpsLine + " (Hidden)");
                boxes.add(renderTextBlock(graphics, font, ID_FPS, "FPS", cfg.fps,
                        lines, screenWidth, screenHeight, fpsVisible, editorMode));
            }

            boolean coordsVisible = cfg.coords.enabled;
            if (coordsVisible || editorMode) {
                List<String> lines;
                if (coordsVisible) {
                    lines = coordsLines;
                } else {
                    lines = new ArrayList<>(coordsLines);
                    lines.set(0, lines.getFirst() + " (Hidden)");
                }
                boxes.add(renderTextBlock(graphics, font, ID_COORDS, "Coordinates", cfg.coords,
                        lines, screenWidth, screenHeight, coordsVisible, editorMode));
            }
        }

        return boxes;
    }

    private static List<String> buildGroupedLines(HudInfoConfig cfg, String fpsLine, List<String> coordsLines,
                                                  boolean showFps, boolean showCoords, boolean editorMode) {
        if (!showFps && !showCoords) {
            return editorMode ? List.of("HUD Info (Hidden)") : List.of();
        }
        if (cfg.groupOrientation == GroupOrientation.HORIZONTAL && cfg.coordsFormat != CoordsFormat.STACKED) {
            String coordsJoined = coordsLines.isEmpty() ? "" : coordsLines.getFirst();
            if (showFps && showCoords) {
                String line = cfg.groupOrder == GroupOrder.FPS_FIRST
                        ? fpsLine + "  |  " + coordsJoined
                        : coordsJoined + "  |  " + fpsLine;
                return List.of(cfg.grouped.enabled ? line : line + " (Hidden)");
            }
            String single = showFps ? fpsLine : coordsJoined;
            return List.of(cfg.grouped.enabled ? single : single + " (Hidden)");
        }

        List<String> lines = new ArrayList<>(4);
        if (cfg.groupOrder == GroupOrder.FPS_FIRST) {
            if (showFps) lines.add(fpsLine);
            if (showCoords) lines.addAll(coordsLines);
        } else {
            if (showCoords) lines.addAll(coordsLines);
            if (showFps) lines.add(fpsLine);
        }
        if (!cfg.grouped.enabled && !lines.isEmpty()) {
            lines.set(0, lines.getFirst() + " (Hidden)");
        }
        return lines;
    }

    private static List<String> formatCoords(CoordsFormat format, int x, int y, int z) {
        return switch (format) {
            case COMPACT -> List.of("XYZ: " + x + " / " + y + " / " + z);
            case LABELED -> List.of("X: " + x + "  Y: " + y + "  Z: " + z);
            case STACKED -> List.of("X: " + x, "Y: " + y, "Z: " + z);
        };
    }

    private static ElementBox renderTextBlock(GuiGraphicsExtractor graphics, Font font, String id, String label,
                                              ElementConfig elem, List<String> lines, int screenWidth, int screenHeight,
                                              boolean visible, boolean editorMode) {
        int maxTextWidth = 0;
        for (String line : lines) {
            maxTextWidth = Math.max(maxTextWidth, font.width(line));
        }

        int unscaledW = maxTextWidth + PAD_LEFT + PAD_RIGHT;
        int unscaledH = lines.size() * LINE_HEIGHT + PAD_TOP + PAD_BOTTOM;

        float scale = elem.scale;
        int scaledW = Math.max(8, Math.round(unscaledW * scale));
        int scaledH = Math.max(8, Math.round(unscaledH * scale));

        int screenX = elem.computeScreenX(scaledW, screenWidth);
        int screenY = elem.computeScreenY(scaledH, screenHeight);

        graphics.pose().pushMatrix();
        graphics.pose().translate(screenX, screenY);
        graphics.pose().scale(scale, scale);

        if (elem.showBackground && elem.backgroundOpacity > 0.005f) {
            int bg = visible ? elem.backgroundArgb() : 0x55101010;
            graphics.fill(0, 0, unscaledW, unscaledH, bg);
        } else if (editorMode && !visible) {
            graphics.fill(0, 0, unscaledW, unscaledH, 0x44101010);
        }

        int color = visible ? elem.textColor : 0xFF888888;
        int ty = PAD_TOP;
        for (String line : lines) {
            int lineW = font.width(line);
            int tx = switch (elem.textAlign) {
                case LEFT -> PAD_LEFT;
                case CENTER -> PAD_LEFT + (maxTextWidth - lineW) / 2;
                case RIGHT -> PAD_LEFT + (maxTextWidth - lineW);
            };
            graphics.text(font, line, tx, ty, color, elem.textShadow);
            ty += LINE_HEIGHT;
        }

        graphics.pose().popMatrix();

        return new ElementBox(id, label, screenX, screenY, scaledW, scaledH, visible, elem);
    }
}
