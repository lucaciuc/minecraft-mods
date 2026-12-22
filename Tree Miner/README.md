# Tree Miner

An ultra-fast, intelligent tree-felling Fabric mod by **lucaciuc**. Sneak and chop any tree log (or giant mushroom stem) with an axe to fell the trunk and owned canopy, collect merged drops & XP straight into your inventory, and automatically replant matching saplings.

## Features

- **Smart Whole-Tree & Huge Mushroom Felling** — Sneak and chop with any axe in **Instant** or **Top-Down** mode across all trees: standard trees, giant **2×2 Dark Oak, Pale Oak, Mega Spruce, and Mega Jungle** trees, **Azalea trees**, **Jungle Bushes**, **Mangrove trees (with prop roots)**, **Nether Crimson/Warped huge fungi (with embedded Shroomlights)**, and **Giant Red & Brown Mushrooms**.
- **Touching-Tree Separation** — Original `O(V + E)` flat-grid Dial's root-cluster trunk partitioner cleanly separates adjacent trees whose branches touch in dense forests and tight tree farms without false splits on hillside branch tips, keeping neighboring trees and their canopies intact.
- **Closed-Component Canopy Ownership & Build Safety** — Detects closed leaf components directly during canopy BFS (skipping foreign-chunk scanning completely on ~90%+ of trees), applies exact Voronoi bisector pruning on overlapping mega-canopies, and protects player-built wooden houses both on the server and in the live client preview.
- **Full Edge-Case Coverage** — Bridges embedded **Pale Oak Creaking Hearts** safely, preserves waterlogged fluids on **Mangrove prop roots & leaves**, cascades hanging **Vines, Pale Hanging Moss, Weeping Vines, Cocoa Beans, and Snow**, prevents thick 3×3 Nether fungi from asking for 2×2 replants, and replants **1×1 & 2×2 saplings, Azalea bushes, Nether fungi, Giant Mushrooms, and waterlogged Mangrove propagules** (even over replaceable clutter like snow layers or leaf litter).
- **Live Trunk Preview Outline** — Subtle emerald wireframe silhouette (or amber-gold next-log highlight in Top-Down mode) with optional Reversed-Z Depth-Peek through foliage; ignores wooden houses and non-tree builds.
- **Engineered for Zero Lag** — L1-resident `41×73×41` trunk bit-tensors (~115× less RAM than v1.0), borrow-free SWAR chunk-section scanning, per-palette canopy classification, direct chunk-write fast paths, batched mob-navigation updates, zero-entity in-memory drop/XP/replant merging, capped particle/sound bursts, and automatic 192-blocks/tick streaming with frozen tool snapshots.
- **In-Game Config GUI & Commands** —
  - **Sneak + Right-Click** while holding an axe to open the live configuration screen.
  - Operator commands (`/treeminer list`, `add block`, `remove block`, `update`, `globalLimit`, `damagePerBlock`, `safetyNet`, `breakLeaves`, `autoReplant`, `hugeMushrooms`, `separateTrees`, `mangroveRoots`, `chopMode instant|top_down`, `preview`, `previewThroughBlocks`).
  - Saved to `config/treeminer.json` and synced compactly on multiplayer servers.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client & Server

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
