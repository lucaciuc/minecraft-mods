# Vein Miner

A feature-packed Fabric mining mod by **lucaciuc** that lets you sneak-mine entire ore veins (linking Stone & Deepslate variants together), carve shaped tunnels, staircases, or custom 3D patterns with a live wireframe preview, run chunk-radius & Y-filtered Automine, and optionally enable Ore Awareness.

## Features

### Smart Vein Mining & Block-Group Linking
- **Sneak-Mine Full Veins** — Sneak and break any configured ore (including Deepslate variants, Nether ores, Ancient Debris, and custom blocks) with a suitable pickaxe to harvest the connected vein.
- **Zero-Cost Block-Group Linking** — Touching Stone and Deepslate variants of the same ore (Coal, Iron, Copper, Gold, Redstone, Emerald, Lapis, Diamond — plus any custom groups in `config/veinminer.json`) seamlessly mine as one connected vein with zero extra BFS overhead.
- **Ultra-Fast Engine** — Powered by direct chunk-section palette bitmasks, 4x-unrolled single & multi-ID exact borrow-free raw `BitStorage` SWAR scanning across 4..16-bit sections with 3-cycle uniform-word fast-skip, lazy primitive binary min-heap Euclidean Automine extraction, an 8-slot direct-mapped division-free section BFS cache with same-section interior hoisting (shared across server & client), L1-cache-sized 3D spatial bit-tensors with dirty-word reset, direct chunk-write batch clearing with cached POI filtering, exterior non-air deduplicated 2-phase block updates with batched mob-pathfinding invalidation, batched durability application, automatic tick-budgeted streaming for mega-veins (>192 blocks), merged drop batching, and zero-entity-churn direct XP capture (100% compatible with Lithium, ModernFix, and True Luck).
- **Direct Drop & XP Collection** — Drops are merged into clean stacks straight into your inventory, vein-spawned XP orbs are coalesced into minimal entities (with full Mending support), and overflow items/XP gently follow you until picked up.
- **Wrong-Tool Protection & Safety Net** — Prevents accidentally breaking ores with an insufficient pickaxe tier (in Survival), stops before your tool breaks when `safetyNet` is enabled, and supports global or per-block `damagePerBlock` rules.

### Shaped Mining, Live Wireframe Preview & Visual 3D Pattern Designer
- **Live Merged-Silhouette Wireframe Preview + Depth-Peek** — While sneaking and aiming at a mineable block, renders a crisp outer-silhouette outline (electric cyan for ore veins, warm gold for shaped/custom patterns) with collinear edge merging so large veins and tunnels draw in minimal GPU lines (Sodium & Iris compatible). Optional **Depth-Peek** uses MC's Reversed-Z depth test to softly reveal buried portions of veins/tunnels behind stone with zero overdraw on exposed edges (both independently toggleable).
- **8 Built-In Mining Shapes** — Switch seamlessly between **Ore Vein (Shapeless)**, **3x3 Flat Slice**, **1x2 Tunnel**, **2x2 Tunnel**, **3x3 Tunnel**, **Stairs Up**, **Stairs Down**, and **3x3x3 Cube** (with configurable tunnel depth `1–16`).
- **Interactive 7x7x8 Visual 3D Pattern Designer** — Press **`B`** to cycle shapes, **`Shift + B`** (or click **Shape** inside the config menu) to open the visual pattern selector & interactive 3D grid editor: paint/drag cells across 8 depth layers (`D1..D8`), set forward tunnel extrusion (`x1..x16`), clone and customize built-in presets, mirror horizontally, fill 3x3, and save custom patterns to `config/veinminer.json`.
- **Safe Shaped Tool & Hardness Guards** — Works with Pickaxes, Shovels, Axes, and Hoes on matching materials; never breaks bedrock, fluids, or block entities (chests/spawners), and prevents soft blocks from accidentally excavating hard blocks like obsidian.

### Configurable Automine
- **Trigger with `V` (rebindable) or `/veinminer automine`** — Scans for the nearest qualifying vein of your selected target blocks within a configurable **chunk radius (`1–64` chunks, displaying blocks in parentheses)**, teleports you safely onto it, and mines it either instantly or one block per tick.
- **Multi-Target Picker & Custom Blocks** — Toggle any vanilla ore or add any custom block (e.g. Amethyst Clusters, Bookshelves, modded ores) with autocomplete.
- **Y-Level Filtering** — Restrict Automine to **All Y**, a **Single Y**, a **Y Interval (`min..max`)**, or **Multiple Specific Y levels**.
- **Global & Per-Target Block Caps** — Optionally limit how many blocks Automine breaks per trigger (default `0` = full vein, or any exact cap `1..1024` globally or per target block).
- **Server-Safe** — Operators can enable `automineOpOnly` to restrict Automine to server ops.

### Optional Ore Awareness & In-Game Config UI
- **Sneak + Right-Click** while holding a pickaxe to open the full live configuration GUI (saved to `config/veinminer.json`, synced seamlessly on multiplayer servers without overwriting local files).
- **Ore Awareness** — Optional toggle that highlights/turns your camera toward exposed ores you walked past.
- **Operator Commands** — `/veinminer list`, `add block`, `remove block`, `update block`, `update all`, `globalLimit`, `damagePerBlock`, `safetyNet`, `oreAwareness`, `automineOpOnly`, and `automine`.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client & Server

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
