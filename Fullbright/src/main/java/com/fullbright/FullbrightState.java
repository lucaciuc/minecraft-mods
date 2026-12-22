package com.fullbright;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Persistent client state for Fullbright. Never modifies Minecraft's options.txt gamma;
 * LightmapMixin + LightmapRenderMixin override the lightmap render state and skip redundant GPU updates.
 */
public final class FullbrightState {
    private static final Logger LOGGER = LoggerFactory.getLogger("fullbright");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("fullbright.json");

    public static volatile boolean enabled = true;
    public static volatile boolean clearDarknessEffects = true;
    public static volatile boolean pauseDynamicLights = true;
    public static volatile boolean showToggleMessage = true;

    /** Set on any state/world change so the lightmap redraws on the next frame (even while paused). */
    public static volatile boolean dirty = true;

    /** Set true only when LightmapMixin actually populates a pure-white LightmapRenderState. */
    public static volatile boolean stateIsWhite = false;

    /** Confirmed true ONLY after Lightmap.render() actually clears/paints the GPU texture solid white. */
    public static volatile boolean gpuTextureIsWhite = false;

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Fullbright-IO");
        t.setDaemon(true);
        return t;
    });

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            IO_EXECUTOR.shutdown();
            try {
                IO_EXECUTOR.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }, "Fullbright-IO-shutdown"));
    }

    private static class ConfigData {
        boolean enabled = true;
        boolean clearDarknessEffects = true;
        boolean pauseDynamicLights = true;
        boolean showToggleMessage = true;
    }

    private FullbrightState() {}

    public static void load() {
        if (!Files.exists(CONFIG_FILE)) {
            saveAsync();
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(CONFIG_FILE, StandardCharsets.UTF_8)) {
            ConfigData data = GSON.fromJson(reader, ConfigData.class);
            if (data != null) {
                enabled = data.enabled;
                clearDarknessEffects = data.clearDarknessEffects;
                pauseDynamicLights = data.pauseDynamicLights;
                showToggleMessage = data.showToggleMessage;
            }
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("[Fullbright] Failed to read config/fullbright.json; using defaults.", e);
        }
        markDirty();
    }

    /** Serializes on the caller thread and writes atomically on a daemon IO thread (zero render-thread hitch). */
    public static void saveAsync() {
        ConfigData data = new ConfigData();
        data.enabled = enabled;
        data.clearDarknessEffects = clearDarknessEffects;
        data.pauseDynamicLights = pauseDynamicLights;
        data.showToggleMessage = showToggleMessage;

        String json = GSON.toJson(data);
        Path parent = CONFIG_FILE.getParent();
        Path tempFile = CONFIG_FILE.resolveSibling("fullbright.json.tmp");

        IO_EXECUTOR.execute(() -> {
            try {
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(tempFile, json, StandardCharsets.UTF_8);
                try {
                    Files.move(tempFile, CONFIG_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tempFile, CONFIG_FILE, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                LOGGER.warn("[Fullbright] Failed to save config/fullbright.json.", e);
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        });
    }

    public static void markDirty() {
        dirty = true;
        stateIsWhite = false;
        gpuTextureIsWhite = false;
    }

    public static void toggle() {
        enabled = !enabled;
        markDirty();
        saveAsync();
    }

    public static void toggleClearDarkness() {
        clearDarknessEffects = !clearDarknessEffects;
        markDirty();
        saveAsync();
    }

    public static void togglePauseDynamicLights() {
        pauseDynamicLights = !pauseDynamicLights;
        saveAsync();
    }

    public static void toggleShowMessage() {
        showToggleMessage = !showToggleMessage;
        saveAsync();
    }
}
