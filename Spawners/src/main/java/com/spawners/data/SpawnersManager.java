package com.spawners.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class SpawnersManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("spawners");
    private static final Path SERVERS_DIR = CONFIG_DIR.resolve("servers");
    private static final String SPAWNS_FILE = "spawns.json";
    private static final String DEATHS_FILE = "deaths.json";

    private static final Type SPAWNS_LIST_TYPE = new TypeToken<ArrayList<SpawnPoint>>() {}.getType();
    private static final Type DEATHS_LIST_TYPE = new TypeToken<ArrayList<DeathPoint>>() {}.getType();

    /** Window for merging DeathScreen and getLastDeathLocation reports of the same death. */
    private static final long DEATH_MERGE_WINDOW_MS = 15_000L;

    public static final int MAX_DEATHS = 50;

    public static List<SpawnPoint> spawns = new ArrayList<>();
    public static List<DeathPoint> deaths = new ArrayList<>();
    /** Where the player was before their last Spawners teleport (for "Back"). Kept for the current session only. */
    public static volatile SpawnPoint backPoint = null;

    private static Path currentStorageDir = null;

    // Daemon thread: a non-daemon executor would trip Minecraft's client shutdown watchdog.
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Spawners-IO");
        thread.setDaemon(true);
        return thread;
    });

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            IO_EXECUTOR.shutdown();
            try {
                IO_EXECUTOR.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }, "Spawners-IO-shutdown"));
    }

    public static boolean isWorldLoaded() {
        return currentStorageDir != null;
    }

    /**
     * Loads spawns and deaths stored directly inside a singleplayer world's save folder
     * ({@code <world>/spawners/spawns.json} and {@code deaths.json}).
     *
     * <p>Performs a one-time exact-folder move from the old {@code config/spawners/world_<folder>.json}
     * files if present, then permanently isolates this world from all other worlds.
     */
    public static void loadSingleplayerWorld(Path worldRoot) {
        flushPendingIO();
        Path normalizedRoot = worldRoot.toAbsolutePath().normalize();
        Path targetDir = normalizedRoot.resolve("spawners");

        Path folderName = normalizedRoot.getFileName();
        if (folderName != null) {
            String legacyBase = "world_" + folderName.toString().replaceAll("[^a-zA-Z0-9.-]", "_");
            migrateFileOnce(CONFIG_DIR.resolve(legacyBase + ".json"), targetDir.resolve(SPAWNS_FILE));
            migrateFileOnce(CONFIG_DIR.resolve(legacyBase + ".deaths.json"), targetDir.resolve(DEATHS_FILE));
        }

        loadFromDirectory(targetDir);
    }

    /**
     * Loads spawns and deaths for a multiplayer server, Realm, or LAN host under
     * {@code config/spawners/servers/<serverKey>/}.
     */
    public static void loadServerWorld(String serverKey, String legacyFlatBaseName) {
        flushPendingIO();
        Path targetDir = SERVERS_DIR.resolve(serverKey);

        if (legacyFlatBaseName != null && !legacyFlatBaseName.isEmpty()) {
            migrateFileOnce(CONFIG_DIR.resolve(legacyFlatBaseName + ".json"), targetDir.resolve(SPAWNS_FILE));
            migrateFileOnce(CONFIG_DIR.resolve(legacyFlatBaseName + ".deaths.json"), targetDir.resolve(DEATHS_FILE));
        }

        loadFromDirectory(targetDir);
    }

    /** Clears all in-memory world state on disconnect after flushing pending writes. */
    public static void clearSession() {
        flushPendingIO();
        currentStorageDir = null;
        spawns = new ArrayList<>();
        deaths = new ArrayList<>();
        backPoint = null;
    }

    /** Builds a human-readable, collision-free folder name from a prefix and arbitrary server/realm/LAN identifier. */
    public static String buildServerKey(String prefix, String rawIdentifier) {
        String safe = rawIdentifier.replaceAll("[^a-zA-Z0-9.-]", "_");
        if (safe.length() > 32) {
            safe = safe.substring(0, 32);
        }
        if (safe.isEmpty()) {
            safe = "world";
        }
        return prefix + "_" + safe + "_" + shortHash(rawIdentifier);
    }

    private static String shortHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    /** Moves a legacy per-folder/per-server file into the new directory once, so it can never pollute another world. */
    private static void migrateFileOnce(Path oldFile, Path newFile) {
        if (!Files.exists(oldFile) || Files.exists(newFile)) return;
        try {
            Path parent = newFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.move(oldFile, newFile);
        } catch (IOException e) {
            // Fallback across drives/filesystems: copy then delete source
            try {
                Files.copy(oldFile, newFile);
                Files.deleteIfExists(oldFile);
            } catch (IOException ex) {
                ex.printStackTrace();
            }
        }
    }

    private static void loadFromDirectory(Path dir) {
        currentStorageDir = dir;
        backPoint = null;

        List<SpawnPoint> loadedSpawns = readList(dir.resolve(SPAWNS_FILE), SPAWNS_LIST_TYPE);
        List<SpawnPoint> cleanSpawns = new ArrayList<>(loadedSpawns.size());
        for (SpawnPoint sp : loadedSpawns) {
            if (sp != null) {
                sp.sanitize();
                cleanSpawns.add(sp);
            }
        }
        spawns = cleanSpawns;

        List<DeathPoint> loadedDeaths = readList(dir.resolve(DEATHS_FILE), DEATHS_LIST_TYPE);
        List<DeathPoint> cleanDeaths = new ArrayList<>(loadedDeaths.size());
        for (DeathPoint dp : loadedDeaths) {
            if (dp != null) {
                dp.sanitize();
                cleanDeaths.add(dp);
            }
        }
        deaths = cleanDeaths;
    }

    private static <T> List<T> readList(Path file, Type listType) {
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            List<T> list = GSON.fromJson(reader, listType);
            return list != null ? list : new ArrayList<>();
        } catch (IOException | JsonParseException e) {
            e.printStackTrace();
            return new ArrayList<>();
        }
    }

    private static void flushPendingIO() {
        try {
            Future<?> barrier = IO_EXECUTOR.submit(() -> {});
            barrier.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Serializes the snapshot on the calling thread to eliminate mutation races, then atomically writes it on IO_EXECUTOR.
     */
    private static void writeListAsync(String fileName, List<?> list) {
        Path dir = currentStorageDir;
        if (dir == null) return;

        String json = GSON.toJson(list);
        Path file = dir.resolve(fileName);
        Path tempFile = dir.resolve(fileName + ".tmp");

        IO_EXECUTOR.execute(() -> {
            try {
                Files.createDirectories(dir);
                Files.writeString(tempFile, json, StandardCharsets.UTF_8);
                try {
                    Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                e.printStackTrace();
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        });
    }

    public static SpawnPoint findByName(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        for (SpawnPoint spawn : spawns) {
            if (spawn.getName().equalsIgnoreCase(trimmed)) return spawn;
        }
        return null;
    }

    /**
     * Returns an error message, or null if the name is usable. Names are unique (case-insensitive).
     *
     * @param editing the spawn point being renamed, which may keep its own name; null when adding
     */
    public static String validateName(String name, SpawnPoint editing) {
        if (name == null || name.trim().isEmpty()) return "The name can't be empty.";
        SpawnPoint clash = findByName(name);
        if (clash != null && clash != editing) return "You already have a spawn point called \"" + clash.getName() + "\".";
        return null;
    }

    public static void saveSpawns() {
        writeListAsync(SPAWNS_FILE, spawns);
    }

    public static void addSpawn(SpawnPoint spawn) {
        if (spawn == null) return;
        spawn.sanitize();
        spawns.add(spawn);
        saveSpawns();
    }

    public static void removeSpawn(SpawnPoint spawn) {
        spawns.remove(spawn);
        saveSpawns();
    }

    public static void togglePinSpawn(SpawnPoint spawn) {
        if (spawn == null) return;
        spawn.togglePinned();
        saveSpawns();
    }

    /**
     * Records a death. A single death can be reported twice (by the death screen, then by the server's
     * last-death location after respawning), so reports within 4 blocks AND 15 seconds of the latest death
     * are merged (filling in the death message or safe landing correction if missing).
     * Later deaths in the same location are always kept.
     */
    public static DeathPoint recordDeath(double x, double y, double z, String dimension, String cause) {
        return recordDeath(x, y, z, dimension, cause, null, null, null, null);
    }

    public static DeathPoint recordDeath(
            double x, double y, double z,
            String dimension, String cause,
            Double origX, Double origY, Double origZ, String safeReason
    ) {
        if (currentStorageDir == null) return null;
        long now = System.currentTimeMillis();
        double matchX = origX != null ? origX : x;
        double matchY = origY != null ? origY : y;
        double matchZ = origZ != null ? origZ : z;

        if (!deaths.isEmpty()) {
            DeathPoint latest = deaths.get(0);
            if (Math.abs(now - latest.getTime()) <= DEATH_MERGE_WINDOW_MS
                    && latest.isNear(dimension, matchX, matchY, matchZ, 4.0)) {
                boolean dirty = false;
                if (latest.getCause() == null && cause != null && !cause.isBlank()) {
                    latest.setCause(cause);
                    dirty = true;
                }
                if (!latest.hasSafeCorrection() && origX != null && origY != null && origZ != null) {
                    latest.applySafeLanding(x, y, z, safeReason);
                    dirty = true;
                }
                if (dirty) {
                    saveDeaths();
                }
                return latest;
            }
        }
        DeathPoint created = new DeathPoint(x, y, z, dimension, now, cause, origX, origY, origZ, safeReason);
        deaths.add(0, created);
        // Prune oldest unpinned deaths beyond MAX_DEATHS so pinned deaths are never auto-evicted.
        while (deaths.size() > MAX_DEATHS) {
            int removeIdx = -1;
            for (int i = deaths.size() - 1; i >= 0; i--) {
                if (!deaths.get(i).isPinned()) {
                    removeIdx = i;
                    break;
                }
            }
            if (removeIdx < 0) {
                break;
            }
            deaths.remove(removeIdx);
        }
        saveDeaths();
        return created;
    }

    public static void removeDeath(DeathPoint death) {
        deaths.remove(death);
        saveDeaths();
    }

    public static void togglePinDeath(DeathPoint death) {
        if (death == null) return;
        death.togglePinned();
        saveDeaths();
    }

    public static int countPinnedDeaths() {
        int count = 0;
        for (DeathPoint death : deaths) {
            if (death.isPinned()) count++;
        }
        return count;
    }

    /** Clears all unpinned death locations while keeping pinned ones safe. */
    public static void clearUnpinnedDeaths() {
        deaths.removeIf(death -> !death.isPinned());
        saveDeaths();
    }

    public static void clearDeaths() {
        deaths.clear();
        saveDeaths();
    }

    public static void saveDeaths() {
        writeListAsync(DEATHS_FILE, deaths);
    }
}
