# Trade Predictor

A Fabric mod by **lucaciuc** that predicts upcoming Librarian villager enchanted book trades in real time — telling you the exact number of lectern resets until **Mending** or any custom target book and emerald price.

## Features

- **Exact Upcoming Trade Queue** — Simulates Minecraft's deterministic Librarian trade RNG sequence to show the upcoming enchanted books, levels, and emerald costs before you break and replace the lectern.
- **Luck-Aware Predictions** — Automatically accounts for your active **Luck** attribute and refreshes predictions whenever your Luck changes, staying 100% synced with vanilla Luck and **True Luck**.
- **Custom Target Books** — Comes pre-configured for **Mending**, and lets you add or toggle any enchantment with custom minimum levels and maximum emerald prices.
- **Live HUD & Villager Trade Screen Integration** — Displays the countdown right on your HUD and inside the Librarian trade screen, updating automatically as you roll trades.
- **Singleplayer, Modded Multiplayer & Vanilla Server Support** —
  - Automatically syncs live RNG state in Singleplayer and when installed on a Fabric server.
  - Includes a built-in client-side seed configuration screen so you can also track rolls on vanilla servers where you know the world seed.
- **Quick Controls & Mod Menu Support** —
  - Press **`K`** (rebindable) or open via **Mod Menu** to configure targets, search horizon, preview length, and HUD visibility.
  - Bind the optional **Toggle HUD** key to quickly cycle HUD display modes.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client & Server (optional on servers if using client-side seed mode; optional: Mod Menu)

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
