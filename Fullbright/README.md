# Fullbright

A fast, true client-side fullbright mod for Fabric by **lucaciuc** that brightens dark caves, oceans, and nights cleanly at the lightmap level without modifying your Minecraft `options.txt` gamma.

## Features

- **True Lightmap Fullbright** — Renders a clean pure-white lightmap and caches the GPU lightmap texture while active, skipping redundant per-frame lightmap rebuilds for maximum FPS.
- **Quick Controls & In-Game Settings**
  - Press **`G`** (rebindable) to toggle Fullbright ON/OFF with an optional action-bar notification.
  - Press **`Alt + G`**, bind a dedicated settings key, or open via **Mod Menu** to configure all options in-game.
- **Clear Darkness & Boss Fog** — Toggleable option to clear Warden Darkness (lightmap dimming, fog wall, and sky darkening), Blindness fog, and Wither boss fog/darkening.
- **Smart Mod Compatibility**
  - **LambDynamicLights** — Optionally pauses dynamic-light chunk mesh rebuilds while Fullbright is ON in-world to save FPS, while automatically staying out of the way in Video/Mod Settings screens and never modifying `lambdynlights.toml`.
  - **Iris Shaders** — Detects active shader packs automatically so dynamic lights aren't paused while shaders are enabled.
  - **Mod Menu** — Native settings screen button integration.
- **Zero-Hitch Config** — Settings save asynchronously and atomically to `config/fullbright.json`.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client-side only

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
