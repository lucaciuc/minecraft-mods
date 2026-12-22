# Spawners

A polished client-side waypoint and death manager for Fabric by **lucaciuc** featuring cross-dimension teleportation, editable coordinates, pinning, Back history, and smart safe-landing recovery when you die in hazards like the Void or Nether lava.

## Features

### Spawn Points (Waypoints)
- **Quick Menu** — Press **`M`** (rebindable under *Options → Controls → Spawners*) to open the tabbed manager.
- **Add & Edit Anywhere** — Save your current location with a unique name and optional description, or edit existing waypoints later (including **directly editing X / Y / Z coordinates** or clicking **Save & Move Here**).
- **Cross-Dimension Teleport & Back** — Teleport directly to any saved point across the Overworld, Nether, and End (preserving your saved facing direction), or click **Back** to return to where you stood before your last teleport.
- **Pin Favorites (`☆` / `★`)** — Pin important spawn points to keep them highlighted in gold at the top of your list.
- **Search & Smart Sorting** — Live search by name or description, sorted with pinned items and current-dimension nearest waypoints first, showing live distance.

### Smart Deaths Tab
- **Automatic Death Logging** — Records every death (including with `doImmediateRespawn` enabled) with dimension, coordinates, distance, timestamp, and death message.
- **Safe Landing Spot Recovery** — If you die in the Void, Nether lava, fire, suffocation, drowning, or mid-fall, Spawners scans nearby terrain and your recent safe-ground breadcrumb trail to compute a **safe teleport landing spot** as the primary TP destination while keeping the exact original death coordinates shown in brackets.
- **Pin & Protect Important Deaths (`☆` / `★`)** — Pin deaths you need to come back for so they stay at the top and are protected from auto-pruning and **Clear Unpinned**.

### Storage & Permissions
- Stored per singleplayer save folder, server address, LAN world, or Realm inside `config/spawners/`.
- Works natively in singleplayer; on multiplayer servers, teleporting uses `/execute in <dimension> run tp ...` (requires teleport command permission on the server).

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client-side only

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
