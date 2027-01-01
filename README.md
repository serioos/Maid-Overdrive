# Maid Overdrive — Addon for Touhou Little Maid (Forge 1.20.1)

**Maid Overdrive** is an addon mod for **Touhou Little Maid 1.5.3 (Minecraft 1.20.1 Forge)** that overhauls maid AI responsiveness, adds smart quality-of-life core behaviors, and introduces **12 precision utility tasks** with per-maid block filters, visual pickers, multi-chest overflow, and wand linking.

## 2.0.0-alpha.15 (not yet compiled or play-tested)

- Many more speech lines.
- Maids remember how their master has died (from this version on) and tease them about it at tea and while working.

## 2.0.0-alpha.14 (not yet compiled or play-tested)

- Evening report at dusk for maids within 96 blocks (`eveningReport`).
- Keepsakes: maids at favorability level 2+ may give a small present once a day when you are close (`keepsakes`).

## 2.0.0-alpha.13 (not yet compiled or play-tested)

- Tea breaks use a nearby picnic mat: free maids walk over and sit together.
- They gossip about their master according to favorability, and get flustered if the owner is close enough to hear.

## 2.0.0-alpha.12 (not yet compiled or play-tested)

- Traits: every maid has one (Tea lover, Chatterbox, Cheerful or Night owl), shown when you hover her name in the household menu.

## 2.0.0-alpha.11 (not yet compiled or play-tested)

- Tea breaks: two nearby maids in home mode with nothing pressing sometimes stop for a cup together during the day. Set `teaBreakMinutes` (0 = off).

## 2.0.0-alpha.10 (not yet compiled or play-tested)

- Torch deliveries: a Crafter takes torches from her chests to a Strip-Miner or Lighter of the same owner who has run out (within 48 blocks).

## 2.0.0-alpha.9 (not yet compiled or play-tested)

- Crafter stock targets: a Crafter in home mode gets a Keep setting in the household menu. She stops at that amount of each recipe's output and, if short of materials, says so (hover her name to see which).

## 2.0.0-alpha.8 (not yet compiled or play-tested)

- Household menu: Chest button for guided linking (shift-click for overflow). Hover a maid to see chest names (name chests in an anvil) and today's work.
- Maids chat with each other when working close by.

## 2.0.0-alpha.7 (not yet compiled or play-tested)

- Household menu: per-maid Home radius and Follow distance. Auto keeps the Touhou Little Maid value. Home is the same setting as the work radius.
- Maids say why they stopped and sometimes remark on their work. The Chat button mutes one maid.

## 2.0.0-alpha.6 (not yet compiled or play-tested)

- A full backpack stops a lumberjack mid-tree again. She deposits, then returns to finish that tree.

## 2.0.0-alpha.5 (not yet compiled or play-tested)

- Lumberjacks finish big trees: the limit is now 512 logs (`maxLogsPerTree`), and neither the work area nor a full backpack stops a tree partway.

## 2.0.0-alpha.4 (not yet compiled or play-tested)

- With Felled installed, maids break logs instantly and should not topple trees (needs Felled's `sneakToChopNormally`, on by default). The alpha.3 physics felling is removed.

## 2.0.0-alpha.2 (not yet compiled or play-tested)

- Household menu (right-click empty air with the wand), with Find, Deposit and Attack buttons. Green means on.
- With Felled installed, maids break blocks under a stand-in carrying the owner's UUID.

## 2.0.0-alpha.1 (not yet compiled or play-tested)

- Torch, sapling and bridge placement now fire the Forge place event, and offline owners keep their identity for claim checks.
- AI speed-up applies only to Maid Overdrive tasks by default (`aiOptimizeOwnTasksOnly`).
- Composter, Crafter and Chef fuel skip named, enchanted and filled items.
- Household report: right-click empty air with the Binding Wand.
- Job ranks for block, ranch and trade work.

## Features

### 1. Core AI Optimization & Overhaul
- **Faster Reactivity (`MixinMaidCheckRateTask` & `MixinMaidMoveToBlockTask`)**: Scales down TLM's idle check-rate throttling (default `0.35x`, configurable) and tightens scan cadence while actively working so maids chain jobs seamlessly without stalling.
- **Auto-Tool Swapper & Durability Protection (`MaidSmartToolSwapBehavior`)**: Automatically equips the highest-tier/most-efficient matching tool from the maid's inventory or backpack, upgrades when a better tool appears, and retires tools before they shatter (default 5 durability remaining).
- **Auto-Deposit (`MaidSmartDepositBehavior`)**: When a gathering maid's inventory hits 85% fullness, she walks to her linked (or nearest) chest, deposits gathered resources with multi-chest overflow support (keeping tools, weapons, armor, food, torches, saplings, and bone meal), and immediately returns to work.
- **Stuck Recovery (`MaidStuckRecoveryBehavior`)**: Detects stalled pathfinding, hops/clears stuck walk targets, and briefly blacklists unreachable blocks so maids never freeze on 1-block ledges.

### 2. Twelve Precision Maid Tasks
| Task | Tool / Requirement | Highlights |
| :--- | :--- | :--- |
| **Lumberjack** | Axe | Verifies natural trees via non-persistent canopy leaves & anti-house structure guard (never chops player houses!), fells top-down, auto-replants matching saplings (1x1 & 2x2), and restocks saplings/axes from her linked chest. |
| **Vein Miner** | Pickaxe | 26-neighbor vein mining up to 32 blocks (configurable), lava-adjacency safety check, respects Fortune/Silk Touch, defaults to `#forge:ores` or any user-selected blocks/tags. |
| **Excavator (Shoveler)** | Shovel | Gathers sand, dirt, gravel, clay, soul sand, etc. with optional top-down cluster digging (never digs under her own feet). |
| **Campfire & Smoker Chef** | Linked or nearby chest | Tends lit Campfires, Smokers, Furnaces, and Blast Furnaces: pulls raw cookables & fuel from the input chest and deposits cooked output into a separate overflow/adjacent chest. |
| **Bonemeal Gardener** | Bone Meal (inv or linked chest) | Fertilizes nearby crops, saplings, sweet berries, and bamboo. Pairs with Lumberjack & Composter. |
| **Composter** | Composters nearby | Feeds surplus seeds, leaves, and excess crops (sparing saplings and crafted foods) from her linked chest or inventory into Composters and harvests Bone Meal directly. |
| **Lighter** | Torches (inv or linked chest) | Patrols her Home Mode area (or follows you while mining) and places torches whenever block light drops below the configured threshold. |
| **Strip-Miner / Quarry** | Pickaxe | Excavates clean 3x3 strip-mine tunnels (optionally bridging lava/caves) or clears a wand-marked 3D Quarry bounding box top-down. |
| **Rancher** | Linked or nearby chest | Breeds animals up to a configurable species cap, shears sheep, milks cows, collects nearby eggs/feathers, and optionally butchers excess adults down to `keepCount` (preferring Looting). |
| **Sorter** | Linked Input + filtered/linked Output chests | Moves items from a linked Input Chest into wand-filtered chests within her work radius (Left-Click chests with the Binding Wand) or manually linked Output Chests using explicit item/mod/tag rules or NBT-aware auto-matching. |
| **Crafter** | Linked Input + Output chest | Pulls ingredients from her linked chest and adjacent chests (supporting chained recipes), crafts her configured recipes (with proper container leftovers), and outputs into her overflow/adjacent chest. |
| **Trader** | Linked Input + Output chest | Pulls payment items from her linked chest, trades with nearby idle Villagers for configured target items, and deposits purchases into her overflow/adjacent chest. |

### 3. Configuring Blocks & Linking Chests (Two Easy Ways)
1. **Native Task Config GUI**: Open a maid's inventory and click the **Task Config** tab to use the visual Block & Item Pickers, toggle Whitelist/Blacklist, Vein/Tree/Replant/Deposit/Overflow modes, adjust Home Mode work radius, apply presets, or Copy/Paste full maid configurations.
2. **Maid Binding Wand** (`Stick` + `Iron Ingot` + `Amethyst Shard`):
   - **Left-Click a Chest/Barrel** -> Opens the Chest Filter picker to assign Sorter item filters directly to that container.
   - **Shift + Right-Click Air** -> Cycles bind mode (Primary Chest / Overflow-Output Chest / Quarry Corners / Chest Filter Copy-Paste).
   - **In Chest Filter Copy-Paste Mode** -> Shift + Right-Click a filtered chest to copy its filter; Right-Click any other chest(s) to paste it.
   - **Shift + Right-Click a Chest/Barrel** -> Copies container coordinates (same-dimension validated).
   - **Shift + Right-Click any Block** -> Copies that block's ID (or marks Quarry Corner 1 / Corner 2).
   - **Shift + Right-Click an owned Maid** -> Copies her full Maid Overdrive config onto the wand.
   - **Right-Click your Maid** -> Links the copied chest, applies Quarry corners, toggles the copied block in her filter, or pastes her config.

## How to Build the `.jar`

1. Install **Java 17 (JDK 17)** and **Gradle 8.x** (or open this folder directly in IntelliJ IDEA).
2. Copy your `touhoulittlemaid-1.5.3-forge+mc1.20.1.jar` into the `libs/` folder inside this project.
3. Run:
   ```bash
   gradle build
   ```
   (or via IntelliJ IDEA's Gradle tool window -> `Tasks -> build -> build`).
4. Find the compiled mod JAR in:
   ```
   build/libs/maidoverdrive-1.20.1-forge-2.0.0-alpha.15.jar
   ```
5. Drop it into your Minecraft `mods/` folder alongside `touhoulittlemaid-1.5.3-forge+mc1.20.1.jar`!

## Configuration
After launching once, edit `config/maidoverdrive-common.toml` to tune AI check-rate multipliers, max tree logs, max vein size, shovel cluster size, tool durability protection, auto-deposit thresholds, and per-task automation limits.

## Building Automatically with GitHub Actions (No Local Java Required)

1. Create a new **private** repository on GitHub and upload the contents of this folder.
2. Upload your `touhoulittlemaid-1.5.3-forge+mc1.20.1.jar` into the `libs/` folder in that repository (24 MB fits well under GitHub's 100 MB file limit).
3. Open the **Actions** tab on GitHub — the **Build Maid Overdrive** workflow runs automatically on push (or click **Run workflow**).
4. Once the build finishes, click the completed run and download **`maidoverdrive-1.20.1-forge-jar`** under **Artifacts**, then drop the `.jar` into your Minecraft `mods/` folder.
