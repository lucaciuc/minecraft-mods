package com.lucaciuc.itemfinder;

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
 * Persistent client-side configuration for Item Finder by lucaciuc.
 * Saves atomically on a daemon IO thread so changing settings never hitches rendering.
 */
public final class ItemFinderConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("itemfinder");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("itemfinder.json");

    public static final int[] RANGE_STEPS = {16, 32, 48, 64, 96};

    public enum ColorMode {
        SMART("Smart (Rarity/Type)"),
        CYAN("Cyan"),
        GOLD("Gold"),
        WHITE("White");

        public final String label;

        ColorMode(String label) {
            this.label = label;
        }

        public ColorMode next() {
            ColorMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public enum FilterMode {
        ALL("All Items"),
        HIDE_JUNK("Hide Junk"),
        VALUABLE_ONLY("Valuable Only");

        public final String label;

        FilterMode(String label) {
            this.label = label;
        }

        public FilterMode next() {
            FilterMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public enum ThicknessPreset {
        THIN("Thin", 1.5F, 1.0F),
        NORMAL("Normal", 2.4F, 1.5F),
        THICK("Thick", 3.4F, 2.1F);

        public final String label;
        public final float frontWidth;
        public final float peekWidth;

        ThicknessPreset(String label, float frontWidth, float peekWidth) {
            this.label = label;
            this.frontWidth = frontWidth;
            this.peekWidth = peekWidth;
        }

        public ThicknessPreset next() {
            ThicknessPreset[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public static volatile boolean enabled = true;
    public static volatile boolean depthPeek = true;
    public static volatile ColorMode colorMode = ColorMode.SMART;
    public static volatile FilterMode filterMode = FilterMode.ALL;
    public static volatile int maxRange = 48;
    public static volatile ThicknessPreset thickness = ThicknessPreset.NORMAL;
    public static volatile boolean despawnPulse = true;
    public static volatile boolean valuablePin = true;
    public static volatile boolean showToggleMessage = true;

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ItemFinder-IO");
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
        }, "ItemFinder-IO-shutdown"));
    }

    private static final class ConfigData {
        boolean enabled = true;
        boolean depthPeek = true;
        ColorMode colorMode = ColorMode.SMART;
        FilterMode filterMode = FilterMode.ALL;
        int maxRange = 48;
        ThicknessPreset thickness = ThicknessPreset.NORMAL;
        boolean despawnPulse = true;
        boolean valuablePin = true;
        boolean showToggleMessage = true;
    }

    private ItemFinderConfig() {
    }

    public static void load() {
        if (!Files.exists(CONFIG_FILE)) {
            saveAsync();
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(CONFIG_FILE, StandardCharsets.UTF_8)) {
            ConfigData data = GSON.fromJson(reader, ConfigData.class);
            if (data != null) {
                enabled = data.enabled;
                depthPeek = data.depthPeek;
                colorMode = data.colorMode != null ? data.colorMode : ColorMode.SMART;
                filterMode = data.filterMode != null ? data.filterMode : FilterMode.ALL;
                maxRange = clampRange(data.maxRange);
                thickness = data.thickness != null ? data.thickness : ThicknessPreset.NORMAL;
                despawnPulse = data.despawnPulse;
                valuablePin = data.valuablePin;
                showToggleMessage = data.showToggleMessage;
            }
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("[ItemFinder] Failed to read config/itemfinder.json; using defaults.", e);
        }
    }

    private static int clampRange(int r) {
        if (r < 16) return 16;
        if (r > 96) return 96;
        return r;
    }

    public static void saveAsync() {
        ConfigData data = new ConfigData();
        data.enabled = enabled;
        data.depthPeek = depthPeek;
        data.colorMode = colorMode;
        data.filterMode = filterMode;
        data.maxRange = maxRange;
        data.thickness = thickness;
        data.despawnPulse = despawnPulse;
        data.valuablePin = valuablePin;
        data.showToggleMessage = showToggleMessage;

        String json = GSON.toJson(data);
        Path parent = CONFIG_FILE.getParent();
        Path tempFile = CONFIG_FILE.resolveSibling("itemfinder.json.tmp");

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
                LOGGER.warn("[ItemFinder] Failed to save config/itemfinder.json.", e);
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        });
    }

    public static void cycleRange() {
        int cur = maxRange;
        for (int i = 0; i < RANGE_STEPS.length; i++) {
            if (cur < RANGE_STEPS[i]) {
                maxRange = RANGE_STEPS[i];
                saveAsync();
                return;
            }
        }
        maxRange = RANGE_STEPS[0];
        saveAsync();
    }
}
