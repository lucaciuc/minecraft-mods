# Bow Looting

**Created by lucaciuc**

Allows **Looting** on **Bows** and **Crossbows** (preserving bonuses across arrows, Crossbow fireworks, and arrow-redirected Ghast fireballs), and unifies Bow ↔ Crossbow enchantments and lets **Infinity** and **Mending** go on the same weapon.

## Features
- **Looting on Bows & Crossbows:** Apply Looting I–III via Enchanting Table, Anvil, or commands.
  - Increases mob drop counts (`+1` max drop per level).
  - Increases rare loot-table drop chances (Wither Skeleton Skulls, Blaze Rods, Ender Pearls, Totems, etc.).
  - Increases mob equipment drop chances (`+1%` per level, matching vanilla Looting).
- **Fireworks & Arrow-Redirected Fireballs:** Crossbow-fired firework rockets and projectiles redirected by your arrows (such as shooting a Ghast's fireball back at it) remember the originating Bow/Crossbow and keep full Looting bonuses even if you swap slots before impact.
- **No Hotbar-Swap Quirk:** Off-hand shots and mid-flight hotbar swaps keep full Looting (and switching to a higher-Looting weapon takes the higher level).
- **Bow → Crossbow Enchantments:** **Power** (I–V), **Punch** (I–II), **Flame** (I), and **Infinity** (I — keeps regular arrows infinite; still consumes tipped arrows and fireworks).
- **Crossbow → Bow Enchantments:** **Piercing** (I–IV), **Multishot** (I — fires 3 arrows), and **Quick Charge** (I–III — `+25%` faster draw charge per level).
- **Infinity + Mending Together:** Both can go on the same Bow or Crossbow, and on the same Enchanted Book.
- **Vanilla Exclusivity Kept:** `Multishot` remains exclusive with `Piercing`.

## How to Use
- Apply any supported enchantment in an Enchanting Table, Anvil, or via `/enchant`.

## Requirements
- **Minecraft:** 26.4
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Java:** 25+
- **Side:** Server (also works in Singleplayer; optional on clients joining a modded server)

## License
Copyright (c) 2026 **lucaciuc**. All Rights Reserved.
