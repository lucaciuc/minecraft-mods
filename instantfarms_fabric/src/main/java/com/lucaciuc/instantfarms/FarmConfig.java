package com.lucaciuc.instantfarms;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/** Settings in config/instantfarms.json. 20 ticks are one second; 0 switches that job off. */
public final class FarmConfig {
    static final Logger LOG = LoggerFactory.getLogger("Instant Farms");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static FarmConfig current = new FarmConfig();

    /** One mob every this many ticks in the mob grinder. */
    int mobGrinderTicks = 100;
    /** One creeper every this many ticks. Gunpowder per hour is about 72,000 divided by this. */
    int creeperTicks = 120;
    /** One skeleton every this many ticks in the bone meal farm. */
    int boneMealSkeletonTicks = 200;
    /** The cobblestone and basalt farms mine one block by themselves every this many ticks. */
    int autoMineTicks = 100;
    /** The cow farm breeds its cows by itself. */
    boolean feedCows = true;
    /** Breeding uses up wheat from the farm's barrel. */
    boolean cowsNeedWheat = true;

    /** Seconds after which this server pauses without players, or 0 if it never does. */
    static int pauseSeconds(MinecraftServer server) {
        return server instanceof DedicatedServer dedicated ? Math.max(0, dedicated.pauseWhenEmptySeconds()) : 0;
    }

    static FarmConfig get() {
        return current;
    }

    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("instantfarms.json");
        try {
            if (Files.exists(file)) {
                FarmConfig read = GSON.fromJson(Files.readString(file), FarmConfig.class);
                if (read != null) current = read;
            } else {
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(current));
            }
        } catch (Exception e) {
            LOG.warn("Could not read {}, using the standard settings", file, e);
        }
    }
}
