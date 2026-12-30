# Maid Overdrive — Addon for Touhou Little Maid (Forge 1.20.1)

**Maid Overdrive** is an addon mod for **Touhou Little Maid 1.5.3 (Minecraft 1.20.1 Forge)** that overhauls maid AI responsiveness, adds smart quality-of-life core behaviors, and introduces **6 precision utility tasks** with per-maid block filters and chest linking.

## Features

### 1. Core AI Optimization & Overhaul
- **Faster Reactivity (`MixinMaidCheckRateTask` & `MixinMaidMoveToBlockTask`)**: Scales down TLM's idle check-rate throttling (default `0.35x`, configurable) and tightens scan cadence while actively working so maids chain jobs seamlessly without stalling.
- **Auto-Tool Swapper & Durability Protection (`MaidSmartToolSwapBehavior`)**: Automatically equips the highest-tier/most-efficient matching tool from the maid's inventory or backpack and retires tools before they shatter (default 5 durability remaining).
- **Auto-Deposit (`MaidSmartDepositBehavior`)**: When a gathering maid's inventory hits 85% fullness, she walks to her linked (or nearest) chest, deposits gathered resources (keeping tools, weapons, armor, food, torches, saplings, and bone meal), and immediately returns to work.
- **Stuck Recovery (`MaidStuckRecoveryBehavior`)**: Detects stalled pathfinding, hops/clears stuck walk targets, and briefly blacklists unreachable blocks so maids never freeze on 1-block ledges.

### 2. Six New Maid Tasks
| Task | Tool / Requirement | Highlights |
| :--- | :--- | :--- |
| **Lumberjack** | Axe | Verifies natural trees via non-persistent canopy leaves & anti-house structure guard (never chops player houses!), fells top-down, auto-replants matching saplings, supports custom log filters. |
| **Vein Miner** | Pickaxe | 26-neighbor vein mining up to 32 blocks (configurable), lava-adjacency safety check, respects Fortune/Silk Touch, defaults to `#forge:ores` or any user-selected blocks/tags. |
| **Excavator (Shoveler)** | Shovel | Gathers sand, dirt, gravel, clay, soul sand, etc. with optional top-down cluster digging (never digs under her own feet). |
| **Campfire & Smoker Chef** | Linked or nearby chest | Tends lit Campfires, Smokers, Furnaces, and Blast Furnaces: pulls raw cookables from the chosen chest, refuels furnaces/smokers, collects cooked output, and returns it to the chest. |
| **Bonemeal Gardener** | Bone Meal (inv or linked chest) | Fertilizes nearby crops, saplings, sweet berries, and bamboo. Pairs with Lumberjack & Composter! |
| **Composter** | Composters nearby | Feeds surplus seeds, leaves, saplings, and organic items from her linked chest or inventory into Composters and harvests Bone Meal back to the chest. |

### 3. Configuring Blocks & Linking Chests (Two Easy Ways)
1. **Native Task Config GUI**: Open a maid's inventory and click the **Task Config** tab to toggle Whitelist/Blacklist, Vein/Tree mode, Replant mode, add exact block IDs (`minecraft:diamond_ore`) or tags (`#forge:ores`, `#minecraft:logs`), apply presets, or unlink chests.
2. **Maid Binding Wand** (`Stick` + `Iron Ingot` + `Amethyst Shard`):
   - **Shift + Right-Click a Chest/Barrel** -> Copies container coordinates.
   - **Shift + Right-Click any Block** -> Copies that block's ID.
   - **Right-Click your Maid** -> Links the copied chest OR toggles the copied block in her filter!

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
   build/libs/maidoverdrive-1.20.1-forge-1.0.0.jar
   ```
5. Drop it into your Minecraft `mods/` folder alongside `touhoulittlemaid-1.5.3-forge+mc1.20.1.jar`!

## Configuration
After launching once, edit `config/maidoverdrive-common.toml` to tune AI check-rate multipliers, max tree logs, max vein size, shovel cluster size, tool durability protection, and auto-deposit thresholds.

## Building Automatically with GitHub Actions (No Local Java Required)

1. Create a new **private** repository on GitHub and upload the contents of this folder.
2. Upload your `touhoulittlemaid-1.5.3-forge+mc1.20.1.jar` into the `libs/` folder in that repository (24 MB fits well under GitHub's 100 MB file limit).
3. Open the **Actions** tab on GitHub — the **Build Maid Overdrive** workflow runs automatically on push (or click **Run workflow**).
4. Once the build finishes, click the completed run and download **`maidoverdrive-1.20.1-forge-jar`** under **Artifacts**, then drop the `.jar` into your Minecraft `mods/` folder.
