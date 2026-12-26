# Dual Wield

**Created by lucaciuc**

Fight with a weapon in each hand. Hold the button, and both hands take turns. Any mix works, such as a sword and an axe or a bow and a crossbow. With a single weapon the game stays as it is.

## Bows and Crossbows (hold right-click)
- Both load on their own and fire in turns until you let go.
- Let go early with bows, and both shoot together with the draw they have.
- **Quick Charge** makes them faster up to Level X (on bows it needs Bow Looting). **Haste** adds 10% per level.
- **Any arrow works:** the first ammo in your inventory is used, hotbar first from left to right.
- **Rockets:** a pair with a crossbow also takes Firework Rockets from the inventory. Rockets without a star do no damage, so they are left for your Elytra. Rocket explosions can hurt you too.
- You walk at 60% speed while firing, not 20%.
- Arrows that cannot be picked up (Infinity, extra Multishot arrows) vanish 10 seconds after landing, not 60.

| Quick Charge | Two crossbows, shots per second | Two bows, shots per second |
| :---: | :---: | :---: |
| none | 1.6 | 2 |
| III | 4 | 3.5 |
| V | 10 | 4.5 |
| X | 20 | 7 |

## Tridents (hold right-click, let go)
Both fly at once. With Loyalty, the second one returns to your off hand. Riptide works as before.

## Swords, Axes, Maces, Spears and tools (left-click)
- Each click swings the next hand, and each hand has its own cooldown, so a pair attacks twice as often.
- Hold left-click on a mob to keep swinging at full strength. It only goes on hitting the kind of mob you clicked, so pets and villagers in the way are safe.
- The off hand weapon uses its own damage, speed and enchantments.
- Charging with a spear (right-click) uses the main hand.

## Mining
Two tools that both fit the block add up their speed, Efficiency included, and wear out in turns. Fortune and Silk Touch come from the main hand.

## Every hit counts
A mob that was just hurt normally ignores other hits for half a second. Arrows, rockets and recovered swings of a pair skip that. Players keep the protection.

## Settings
`config/dualwield.json`, read when the game starts:

| Setting | Default | Meaning |
| :--- | :---: | :--- |
| `fastestReloadTicks` | `2.0` | Reload of one crossbow at Quick Charge X, 1 to 4 ticks. `4.0` halves the top speed. |
| `hasteSpeedsUpReload` | `true` | Haste makes bows and crossbows of a pair faster. |
| `everyArrowHurtsMobs` | `true` | Arrows, rockets and tridents of a pair skip the protection after a hit. |
| `walkSpeedWhileFiring` | `0.6` | Walking speed while firing, 0 to 1. |
| `everySwingHurtsMobs` | `true` | Recovered swings of a pair skip the protection after a hit. |
| `holdToKeepSwinging` | `true` | Holding left-click on a mob keeps swinging. |
| `twoToolsMineFaster` | `true` | Two fitting tools mine together. |

## Requirements
- **Minecraft:** 26.4
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Fabric API**
- **Java:** 25+
- **Side:** Both (server and client)

Replaces the Dual Crossbows mod. Remove that one first.

## License
Copyright (c) 2026 **lucaciuc**. All Rights Reserved.
