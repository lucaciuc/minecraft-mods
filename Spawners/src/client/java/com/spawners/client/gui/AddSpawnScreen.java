package com.spawners.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.spawners.data.SpawnPoint;
import com.spawners.data.SpawnersManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Adds a new spawn point or edits an existing one (name, description, coordinates, dimension). */
public class AddSpawnScreen extends Screen {
    private static final double MAX_XZ = 30_000_000.0;
    private static final double MIN_Y = -2048.0;
    private static final double MAX_Y = 2048.0;

    private final SpawnersScreen parent;
    private final SpawnPoint editing;
    private final List<String> availableDimensions = new ArrayList<>();

    private String draftName;
    private String draftDesc;
    private String draftX = "";
    private String draftY = "";
    private String draftZ = "";
    private String draftDimension = "minecraft:overworld";
    private boolean coordsInitialized = false;

    // Preserves full unrounded coordinates & facing if the user only edits name/description,
    // or snaps exact player coordinates/facing when "Use My Pos" or default new-spawn is kept.
    private String initialFormattedX = "";
    private String initialFormattedY = "";
    private String initialFormattedZ = "";
    private boolean snappedToPlayer = false;
    private double snappedX, snappedY, snappedZ;
    private float snappedYaw, snappedPitch;

    private EditBox nameBox;
    private EditBox descBox;
    private EditBox xBox;
    private EditBox yBox;
    private EditBox zBox;
    private Button dimensionButton;
    private StringWidget errorWidget;

    /** @param editing the spawn point to edit, or null to add a new one */
    public AddSpawnScreen(SpawnersScreen parent, SpawnPoint editing) {
        super(Component.literal(editing == null ? "Add New Spawn" : "Edit Spawn"));
        this.parent = parent;
        this.editing = editing;
        this.draftName = editing != null ? editing.getName() : "";
        this.draftDesc = editing != null ? editing.getDescription() : "";
        if (editing != null) {
            this.draftX = formatCoord(editing.getX());
            this.draftY = formatCoord(editing.getY());
            this.draftZ = formatCoord(editing.getZ());
            this.initialFormattedX = this.draftX;
            this.initialFormattedY = this.draftY;
            this.initialFormattedZ = this.draftZ;
            this.draftDimension = editing.getDimension();
            this.coordsInitialized = true;
        }
    }

    @Override
    protected void init() {
        super.init();

        var player = this.minecraft != null ? this.minecraft.player : null;
        if (!this.coordsInitialized && player != null) {
            capturePlayerPos(player.getX(), player.getY(), player.getZ(),
                    player.level().dimension().identifier().toString(),
                    player.getYRot(), player.getXRot());
            this.coordsInitialized = true;
        }

        rebuildDimensionChoices(player != null ? player.level().dimension().identifier().toString() : null);

        int centerX = this.width / 2;
        int leftX = centerX - 120;

        this.addRenderableWidget(new StringWidget(leftX, 12, 240, 16, this.title, this.font));

        this.addRenderableWidget(new StringWidget(leftX, 32, 240, 10, Component.literal("Name:"), this.font));
        this.nameBox = new EditBox(this.font, leftX, 43, 240, 20, Component.literal("Name"));
        this.nameBox.setMaxLength(32);
        this.nameBox.setValue(this.draftName);
        this.nameBox.setResponder(val -> {
            this.draftName = val;
            clearError();
        });
        this.addRenderableWidget(this.nameBox);
        this.setInitialFocus(this.nameBox);

        this.addRenderableWidget(new StringWidget(leftX, 68, 240, 10, Component.literal("Description:"), this.font));
        this.descBox = new EditBox(this.font, leftX, 79, 240, 20, Component.literal("Description"));
        this.descBox.setMaxLength(64);
        this.descBox.setValue(this.draftDesc);
        this.descBox.setResponder(val -> this.draftDesc = val);
        this.addRenderableWidget(this.descBox);

        this.addRenderableWidget(new StringWidget(leftX, 104, 240, 10, Component.literal("Coordinates (X / Y / Z):"), this.font));

        this.xBox = new EditBox(this.font, leftX, 115, 76, 20, Component.literal("X"));
        this.xBox.setMaxLength(16);
        this.xBox.setHint(Component.literal("X"));
        this.xBox.setValue(this.draftX);
        this.xBox.setResponder(val -> {
            this.draftX = val;
            this.snappedToPlayer = false;
            clearError();
        });
        this.addRenderableWidget(this.xBox);

        this.yBox = new EditBox(this.font, leftX + 82, 115, 76, 20, Component.literal("Y"));
        this.yBox.setMaxLength(16);
        this.yBox.setHint(Component.literal("Y"));
        this.yBox.setValue(this.draftY);
        this.yBox.setResponder(val -> {
            this.draftY = val;
            this.snappedToPlayer = false;
            clearError();
        });
        this.addRenderableWidget(this.yBox);

        this.zBox = new EditBox(this.font, leftX + 164, 115, 76, 20, Component.literal("Z"));
        this.zBox.setMaxLength(16);
        this.zBox.setHint(Component.literal("Z"));
        this.zBox.setValue(this.draftZ);
        this.zBox.setResponder(val -> {
            this.draftZ = val;
            this.snappedToPlayer = false;
            clearError();
        });
        this.addRenderableWidget(this.zBox);

        this.addRenderableWidget(new StringWidget(leftX, 140, 240, 10, Component.literal("Dimension:"), this.font));

        this.dimensionButton = Button.builder(dimensionButtonLabel(), b -> cycleDimension())
                .bounds(leftX, 151, 144, 20)
                .build();
        this.addRenderableWidget(this.dimensionButton);

        Button useMyPosButton = Button.builder(Component.literal("Use My Pos"), b -> fillFromCurrentPlayer())
                .bounds(leftX + 150, 151, 90, 20)
                .build();
        useMyPosButton.setTooltip(Tooltip.create(Component.literal("Fill X, Y, Z and Dimension with your current position.")));
        this.addRenderableWidget(useMyPosButton);

        this.errorWidget = new StringWidget(centerX - 160, 176, 320, 10, Component.empty(), this.font);
        this.addRenderableWidget(this.errorWidget);

        if (this.editing == null) {
            this.addRenderableWidget(Button.builder(Component.literal("Save"), b -> save(false))
                    .bounds(leftX, 192, 116, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                    .bounds(leftX + 124, 192, 116, 20).build());
        } else {
            this.addRenderableWidget(Button.builder(Component.literal("Save"), b -> save(false))
                    .bounds(centerX - 155, 192, 100, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Save & Move Here"), b -> save(true))
                    .bounds(centerX - 50, 192, 100, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                    .bounds(centerX + 55, 192, 100, 20).build());
        }
    }

    private void rebuildDimensionChoices(String playerDim) {
        this.availableDimensions.clear();
        addDimensionUnique("minecraft:overworld");
        addDimensionUnique("minecraft:the_nether");
        addDimensionUnique("minecraft:the_end");
        addDimensionUnique(this.draftDimension);
        addDimensionUnique(playerDim);
    }

    private void addDimensionUnique(String dim) {
        if (dim != null && !dim.isBlank() && !this.availableDimensions.contains(dim)) {
            this.availableDimensions.add(dim);
        }
    }

    private Component dimensionButtonLabel() {
        return Component.literal(SpawnPoint.dimensionLabel(this.draftDimension));
    }

    private void cycleDimension() {
        if (this.availableDimensions.isEmpty()) return;
        int idx = this.availableDimensions.indexOf(this.draftDimension);
        this.draftDimension = this.availableDimensions.get((idx + 1) % this.availableDimensions.size());
        this.snappedToPlayer = false;
        if (this.dimensionButton != null) {
            this.dimensionButton.setMessage(dimensionButtonLabel());
        }
        clearError();
    }

    private void fillFromCurrentPlayer() {
        var player = this.minecraft != null ? this.minecraft.player : null;
        if (player == null) return;

        String dim = player.level().dimension().identifier().toString();
        addDimensionUnique(dim);
        capturePlayerPos(player.getX(), player.getY(), player.getZ(), dim, player.getYRot(), player.getXRot());

        if (this.xBox != null) this.xBox.setValue(this.draftX);
        if (this.yBox != null) this.yBox.setValue(this.draftY);
        if (this.zBox != null) this.zBox.setValue(this.draftZ);
        // setValue invokes the EditBox responder, which clears snappedToPlayer — restore it here.
        this.snappedToPlayer = true;
        if (this.dimensionButton != null) {
            this.dimensionButton.setMessage(dimensionButtonLabel());
        }
        clearError();
    }

    private void capturePlayerPos(double x, double y, double z, String dim, float yaw, float pitch) {
        this.draftX = formatCoord(x);
        this.draftY = formatCoord(y);
        this.draftZ = formatCoord(z);
        this.draftDimension = dim;
        this.snappedX = x;
        this.snappedY = y;
        this.snappedZ = z;
        this.snappedYaw = yaw;
        this.snappedPitch = pitch;
        this.snappedToPlayer = true;
    }

    private void clearError() {
        if (this.errorWidget != null) {
            this.errorWidget.setMessage(Component.empty());
        }
    }

    private void showError(String message) {
        if (this.errorWidget != null) {
            this.errorWidget.setMessage(Component.literal(message).withStyle(ChatFormatting.RED));
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            save(false);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    /** @param atPlayer immediately overwrite with the player's current position, dimension and facing direction */
    private void save(boolean atPlayer) {
        var player = this.minecraft != null ? this.minecraft.player : null;
        if (player == null) return;

        String name = this.nameBox.getValue().trim();
        String description = this.descBox.getValue().trim();
        String nameError = SpawnersManager.validateName(name, this.editing);
        if (nameError != null) {
            showError(nameError);
            return;
        }

        if (atPlayer) {
            String playerDim = player.level().dimension().identifier().toString();
            if (this.editing == null) {
                SpawnersManager.addSpawn(new SpawnPoint(name, description,
                        player.getX(), player.getY(), player.getZ(),
                        playerDim, player.getYRot(), player.getXRot()));
            } else {
                this.editing.setName(name);
                this.editing.setDescription(description);
                this.editing.setLocation(player.getX(), player.getY(), player.getZ(),
                        playerDim, player.getYRot(), player.getXRot());
                SpawnersManager.saveSpawns();
            }
            this.minecraft.setScreenAndShow(this.parent);
            return;
        }

        // Parse & validate X, Y, Z from the form
        String xStr = this.xBox.getValue().trim();
        String yStr = this.yBox.getValue().trim();
        String zStr = this.zBox.getValue().trim();

        Double parsedX = parseCoord(xStr);
        if (parsedX == null || Math.abs(parsedX) > MAX_XZ) {
            showError("Invalid X coordinate (enter a number within ±30,000,000).");
            return;
        }
        Double parsedY = parseCoord(yStr);
        if (parsedY == null || parsedY < MIN_Y || parsedY > MAX_Y) {
            showError("Invalid Y coordinate (enter a number between -2048 and 2048).");
            return;
        }
        Double parsedZ = parseCoord(zStr);
        if (parsedZ == null || Math.abs(parsedZ) > MAX_XZ) {
            showError("Invalid Z coordinate (enter a number within ±30,000,000).");
            return;
        }

        if (this.editing == null) {
            if (this.snappedToPlayer) {
                SpawnersManager.addSpawn(new SpawnPoint(name, description,
                        this.snappedX, this.snappedY, this.snappedZ,
                        this.draftDimension, this.snappedYaw, this.snappedPitch));
            } else {
                // Manual coordinates: leave facing unset (NaN -> null) so TP keeps player's current look direction
                SpawnersManager.addSpawn(new SpawnPoint(name, description,
                        parsedX, parsedY, parsedZ,
                        this.draftDimension, Float.NaN, Float.NaN));
            }
        } else {
            this.editing.setName(name);
            this.editing.setDescription(description);
            if (this.snappedToPlayer) {
                this.editing.setLocation(this.snappedX, this.snappedY, this.snappedZ,
                        this.draftDimension, this.snappedYaw, this.snappedPitch);
            } else {
                boolean coordsTextUnchanged = xStr.equals(this.initialFormattedX)
                        && yStr.equals(this.initialFormattedY)
                        && zStr.equals(this.initialFormattedZ);
                if (coordsTextUnchanged) {
                    // Keep exact original doubles; only update dimension if cycled
                    this.editing.setCoordinates(this.editing.getX(), this.editing.getY(), this.editing.getZ(), this.draftDimension);
                } else {
                    this.editing.setCoordinates(parsedX, parsedY, parsedZ, this.draftDimension);
                }
            }
            SpawnersManager.saveSpawns();
        }
        this.minecraft.setScreenAndShow(this.parent);
    }

    private static Double parseCoord(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            double val = Double.parseDouble(text);
            return Double.isFinite(val) ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String formatCoord(double value) {
        if (!Double.isFinite(value)) return "0";
        double rounded = Math.rint(value * 100.0) / 100.0;
        if (rounded == -0.0) rounded = 0.0;
        if (rounded == Math.floor(rounded)) {
            return Long.toString((long) rounded);
        }
        String formatted = String.format(Locale.ROOT, "%.2f", rounded);
        if (formatted.endsWith("0")) {
            formatted = formatted.substring(0, formatted.length() - 1);
        }
        return formatted;
    }
}
