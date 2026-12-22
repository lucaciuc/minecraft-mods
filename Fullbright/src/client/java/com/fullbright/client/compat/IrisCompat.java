package com.fullbright.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * Optional zero-dependency compatibility bridge for Iris Shaders (verified against Iris 1.12.4+mc26.4).
 * <ul>
 *   <li>Detects whether a shader pack is actively in use ({@code Iris.isPackInUseQuick()}) so Fullbright
 *       does not pause LambDynamicLights or freeze Iris uniforms when a shader pack overrides lighting.</li>
 *   <li>Clears {@code CapturedRenderingState.INSTANCE.setDarknessLightFactor(0.0F)} when Fullbright
 *       short-circuits lightmap extraction so Iris cannot retain a stale darkness factor.</li>
 * </ul>
 */
public final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("fullbright");
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("iris");

    private static boolean resolved;
    private static boolean broken;
    private static Method isPackInUseQuick;
    private static Object capturedRenderingState;
    private static Method setDarknessLightFactor;

    private IrisCompat() {}

    public static boolean isShaderPackInUse() {
        if (!PRESENT || broken || !resolve() || isPackInUseQuick == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(isPackInUseQuick.invoke(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            disable(e);
            return false;
        }
    }

    public static void clearDarknessLightFactor() {
        if (!PRESENT || broken || !resolve() || capturedRenderingState == null || setDarknessLightFactor == null) {
            return;
        }
        try {
            setDarknessLightFactor.invoke(capturedRenderingState, 0.0F);
        } catch (ReflectiveOperationException | RuntimeException e) {
            disable(e);
        }
    }

    private static boolean resolve() {
        if (resolved) {
            return true;
        }
        try {
            Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
            isPackInUseQuick = irisClass.getMethod("isPackInUseQuick");

            try {
                Class<?> stateClass = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
                capturedRenderingState = stateClass.getField("INSTANCE").get(null);
                setDarknessLightFactor = stateClass.getMethod("setDarknessLightFactor", float.class);
            } catch (ReflectiveOperationException ignored) {
                // Optional: shader-pack detection still works even if CapturedRenderingState changes in a future Iris release.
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
        LOGGER.warn("[Fullbright] Iris compatibility hook disabled (incompatible Iris version?)", e);
    }
}
