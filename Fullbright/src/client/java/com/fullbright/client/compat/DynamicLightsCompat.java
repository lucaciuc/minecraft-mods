package com.fullbright.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Safely pauses LambDynamicLights while in-world with True Fullbright active so invisible moving light
 * sources don't trigger chunk-mesh rebuilds.
 * <p>
 * Verified against LambDynamicLights 4.14.0+26.4: {@code setDynamicLightsMode(OFF)} mutates both the
 * runtime {@code dynamicLightsMode} field and the backing NightConfig TOML map ({@code config.set("mode", "off")}).
 * To guarantee that hotkeys (e.g. {@code TOGGLE_FPS_DYNAMIC_LIGHTING}) or third-party screens calling
 * {@code config.save()} can NEVER overwrite {@code lambdynlights.toml} with {@code mode = "off"}, this bridge
 * immediately restores the TOML map's {@code "mode"} entry to the user's real mode while keeping the runtime
 * field paused at {@code OFF}.
 */
public final class DynamicLightsCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("fullbright");
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("lambdynlights");

    private static boolean resolved;
    private static boolean broken;
    private static Object config;
    private static Method getMode;
    private static Method setMode;
    private static Object offMode;

    // Optional TOML-map protection handles (verified in LambDynamicLights 4.14.0+26.4)
    private static Object tomlConfig;
    private static Method tomlSet;
    private static Method modeGetName;

    /** The user's mode while we hold LDL off; null when we are not holding it. */
    private static Object savedMode;

    private DynamicLightsCompat() {}

    public static boolean isPresent() {
        return PRESENT && !broken;
    }

    public static void setPaused(boolean paused) {
        if (!PRESENT || broken || !resolve()) {
            return;
        }
        try {
            Object current = getMode.invoke(config);
            if (paused) {
                if (savedMode == null && current != offMode) {
                    savedMode = current;
                    setMode.invoke(config, offMode);
                    restoreTomlMode(savedMode);
                }
            } else if (savedMode != null) {
                if (current == offMode) {
                    setMode.invoke(config, savedMode);
                }
                savedMode = null;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            disable(e);
        }
    }

    private static void restoreTomlMode(Object realMode) {
        if (tomlConfig == null || tomlSet == null || modeGetName == null || realMode == null) {
            return;
        }
        try {
            Object modeName = modeGetName.invoke(realMode);
            if (modeName != null) {
                tomlSet.invoke(tomlConfig, "mode", modeName);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Non-fatal: screen-open unpausing still protects normal SettingsScreen saves.
            tomlConfig = null;
            tomlSet = null;
        }
    }

    private static boolean resolve() {
        if (resolved) {
            return true;
        }
        try {
            Class<?> modClass = Class.forName("dev.lambdaurora.lambdynlights.LambDynLights");
            Object mod = modClass.getMethod("get").invoke(null);
            config = modClass.getField("config").get(mod);

            // Resolve mode getter/setter dynamically from return type so both v3 and v4 layouts work seamlessly.
            Class<?> configClass = config.getClass();
            Class<?> modeClass;
            try {
                getMode = configClass.getMethod("getDynamicLightsMode");
                modeClass = getMode.getReturnType();
                setMode = configClass.getMethod("setDynamicLightsMode", modeClass);
            } catch (NoSuchMethodException fallback) {
                getMode = configClass.getMethod("getDynamicLightingMode");
                modeClass = getMode.getReturnType();
                setMode = configClass.getMethod("setDynamicLightingMode", modeClass);
            }
            offMode = modeClass.getMethod("valueOf", String.class).invoke(null, "OFF");

            // Optional TOML-map guard so config.save() can never persist "off" while Fullbright holds LDL paused.
            try {
                Field tomlField = configClass.getDeclaredField("config");
                tomlField.setAccessible(true);
                Object backing = tomlField.get(config);
                if (backing != null) {
                    tomlSet = backing.getClass().getMethod("set", String.class, Object.class);
                    modeGetName = modeClass.getMethod("getName");
                    tomlConfig = backing;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                tomlConfig = null;
                tomlSet = null;
                modeGetName = null;
            }

            resolved = true;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
            return false;
        }
    }

    private static void disable(Throwable e) {
        broken = true;
        savedMode = null;
        LOGGER.warn("[Fullbright] LambDynamicLights integration disabled (incompatible version?)", e);
    }
}
