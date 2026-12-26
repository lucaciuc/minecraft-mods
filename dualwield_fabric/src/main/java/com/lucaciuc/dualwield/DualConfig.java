package com.lucaciuc.dualwield;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings in {@code config/dualwield.json}, read when the game starts. */
public final class DualConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static DualConfig current = new DualConfig();

    /** Ticks one crossbow needs to reload at Quick Charge X. 2 = 20 shots per second from the pair. Bows never go below it. */
    public float fastestReloadTicks = 2.0F;
    /** Each Haste level makes a pair of bows or crossbows reload 10% faster. */
    public boolean hasteSpeedsUpReload = true;
    /** Lets every arrow and rocket of a pair hurt a mob, instead of only two per second. */
    public boolean everyArrowHurtsMobs = true;
    /** Walking speed while firing. The game uses 0.2 for a single bow or crossbow. */
    public float walkSpeedWhileFiring = 0.6F;
    /** Lets every fully recovered swing of a pair hurt a mob. */
    public boolean everySwingHurtsMobs = true;
    /** Holding left-click on a mob keeps swinging at it. */
    public boolean holdToKeepSwinging = true;
    /** Two fitting tools add up their mining speed and share the wear. */
    public boolean twoToolsMineFaster = true;

    public static DualConfig get() {
        return current;
    }

    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("dualwield.json");
        try {
            if (Files.exists(file)) {
                DualConfig read = GSON.fromJson(Files.readString(file), DualConfig.class);
                if (read != null) {
                    current = read;
                }
            }
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(current));
        } catch (JsonParseException e) {
            DualWieldMod.LOG.warn("{} is not valid, using the default settings", file, e);
        } catch (IOException e) {
            DualWieldMod.LOG.warn("Could not read or write {}", file, e);
        }
        current.fastestReloadTicks = Math.clamp(current.fastestReloadTicks, 1.0F, 4.0F);
        current.walkSpeedWhileFiring = Math.clamp(current.walkSpeedWhileFiring, 0.0F, 1.0F);
    }
}
