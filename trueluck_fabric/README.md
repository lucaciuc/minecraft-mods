# True Luck

A standalone Fabric mod by **lucaciuc** that makes Minecraft's **Luck** status effect meaningful across mob spawning, drops, XP, gear, variants, breeding, taming, chests, Trial Spawners & Vaults, bartering, fishing, mining, leaf drops, enchanting, villagers, wandering traders, random-tick growth, and more. **Bad Luck is intentionally left 100% vanilla.**

## Features

### Mobs, Spawns & Combat
- **Rarer Mob Spawn Weighting & Density Budgets** — Shifts natural hostile mob spawn weights toward rarer mobs (Ghast, Skeleton, Enderman, Witch, Slime, Zombie Villager, etc.) near lucky players, relaxes biome `spawn_costs` budgets (e.g. Soul Sand Valley), and prevents passive Striders from eating the hostile spawn-cost budget.
- **Modest Hostile Mob Cap Boost** — `+3` monster cap per Luck level (capped at `+30`, e.g. `70 → 100` at Luck X).
- **Monster & Trial Spawner Upgrades** —
  - **Monster Spawners:** Extends activation range (`+1` block/lvl, max `+16`), shortens wave delay (up to `-50%`, floor 2s), spawns more mobs per wave (`+1` to `+3`), raises the nearby entity cap (`+1` per 2 Luck, max `+6`), and shifts multi-mob `spawnPotentials` toward rarer entries.
  - **Trial Spawners:** Biases reward table selection toward **Trial Keys & Ominous Trial Keys**, adds up to `45%` chance for a bonus key, passes Luck into both reward ejections and ominous item-spawner loot, speeds up wave pacing (up to `-40%`), and accelerates the 30-minute cooldown (up to `2×` faster at Luck X).
- **Better Mob Gear & Enchantments** — Higher armor spawn chances, nudged armor tiers, boosted weapon/armor enchant odds, and higher **Drowned Trident** spawn rates.
- **Rare Mob Variants** — Boosts **Pink Sheep**, **Blue Axolotl** (breeding), **Screaming Goat**, **Red ↔ Brown Mooshroom** mutations, **Brown/Playful/Weak Panda** genes, and **Fox** mouth items (with more Emeralds).
- **Breeding Twins, Taming & Foal Stats** — Chance for twin babies when breeding, easier taming for Wolves/Cats/Parrots/Horses/Donkeys/Mules/Llamas, and better bred horse stats.
- **Mob Drops & Equipment** — `+10%/lvl` equipment drops (100% at Luck X), scaled `random_chance` & enchanted-bonus drops (e.g. Wither Skeleton Skulls: `2.5% → 18.25%` at Luck X, or `5.5% → 25.75%` with Looting III), and bonus stackable single-entry mob drops (Ghast Tears, Gunpowder, Blaze Rods, Ender Pearls, etc.; never duplicates unstackable trophies).
- **Bonus Mob XP** — `+10%` XP per Luck level (up to `2×` at Luck X) for melee, bow, crossbow, trident, and Thorns kills.
- **Thorns & Lucky Crit** — Gentle Thorns trigger-chance boost (capped at `90%`) and up to `30%` chance for a `+25%` lucky melee hit on charged attacks.
- **Smart Mending & Respiration** — Mending prefers your most damaged gear; gentle chance to preserve underwater air supply.

### World Events, Loot & Utilities
- **Chests, Vaults, Trial Spawners, Archaeology & Bartering** — Rarity-weighted loot pools + up to `+2` bonus rolls, curse avoidance on non-villager loot books, and missing `withLuck()` hooks added for **Trial Spawners**, **Hero of the Village gifts**, **Cat morning gifts** (plus up to `100%` trigger), **Sniffer digging** (plus bonus seed), and **Shearing** (plus bonus wool/mushroom).
- **Fishing Upgrades** — Faster bite rate and up to `75%` chance for a bonus catch roll.
- **Mining, Gravel, Leaves & Crops** — Scales `table_bonus` (Gravel → Flint, Leaf Apples, Saplings, Sticks) including **natural leaf decay**, `+1` bonus drop chance on ores/glowstone/mature crops (non-Silk-Touch), and chance to double mining XP orbs.
- **Enchanting, Durability & Anvil Wear** — Boosts enchanting quality (up to `+15`), chance to negate durability loss (up to `30%`), and chance to avoid anvil chip damage (up to `60%`).
- **Villager Trades & Wandering Traders** — Passes player Luck into offer rolls for higher-level enchanted books and deterministic emerald discounts (100% synced with **Trade Predictor**). Boosts Wandering Trader spawn pass rate (`10% → 75%`).
- **World Events** — Boosts **Skeleton Trap Horse** lightning strikes and **Pillager Patrol** frequency; gentle **Phantom** insomnia grace.
- **Shulker Duplication & Egg Hatches** — Easier Shulker bullet duplication and higher egg hatch / 4-chick jackpot odds.
- **Random-Tick Growth & Copper Oxidation** — Chance for one extra random tick on Amethyst, Dripstone, Vines, Kelp, Bamboo, Chorus, Mushrooms, Crops, Nether Wart, Sugar Cane, Cactus, Sweet Berries, Cocoa, and Weathering Copper within `24m`.
- **Rabbit's Foot Passive Charm** — Carrying a Rabbit's Foot grants a flat `+1` Luck bonus.

### Intentionally Left Vanilla
- **Bad Luck** — All negative Luck penalties are removed; Bad Luck behaves identically to vanilla.
- **Endermite & Zombie Reinforcements** — Left vanilla so Enderman and reinforcement XP/copper farms remain unaffected.

## Requirements

- **Minecraft:** `26.4`
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Java:** `25+`
- **Side:** Server (also works in Singleplayer; optional on clients joining a modded server)

## Author & License

Created by **lucaciuc**.
**All Rights Reserved** — free to play and include in Modrinth modpacks; redistribution or code/asset reuse requires permission.
