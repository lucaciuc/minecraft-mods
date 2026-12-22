# Remote Storage

A lightweight, lag-free Fabric mod by **lucaciuc** that indexes your Chests, Double Chests, Barrels, Shulker Boxes, and Ender Chest across all dimensions so you can search, withdraw, and deposit items remotely from a single terminal — with **zero always-loaded chunks**.

## Features

- **Unified Cross-Dimension Storage Terminal** — Press **`J`** (rebindable) anywhere in the Overworld, Nether, or End to search every indexed Chest, Trapped Chest, Double Chest, Barrel, Shulker Box, and your personal Ender Chest.
- **Deep Shulker Search** — Automatically sees and searches items stored *inside* Shulker Boxes sitting in your chests or barrels.
- **Remote Take & Deposit** — Withdraw or deposit stacks directly through the terminal, even if the target chest is thousands of blocks away or in another dimension.
- **Zero Always-Loaded Chunks** — Keeps an efficient world index and only loads unloaded target chunks on-demand during an actual transfer, avoiding permanent chunk-loader TPS overhead.
- **Automatic Indexing & Quick Scan** — Containers are indexed automatically when placed, opened, closed, or broken. Already have a huge storage room? Click **Scan Nearby** inside the terminal or run `/remotestorage scan [radius]` (`4`–`64` blocks).
- **Large-Base Ready** — Supports large storage networks smoothly via high-capacity sync packets.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API
- **Java:** `25+`
- **Side:** Client & Server

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
