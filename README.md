# SpawnProtect

Paper plugin (Minecraft 1.21+, Java 21) that protects a square area around spawn.

## Build

    mvn package

The jar is created at `target/SpawnProtect-1.0.0.jar`. Drop it in your server's `plugins/` folder.

## What it does inside the protected square (every height)

- No breaking or placing blocks, no bucket use, no item frames / paintings / armor stand edits.
- No PvP (melee, arrows, tridents, snowballs, fishing-rod hooks). Applies if either player is in spawn.
- Items can't be used. Right-clicking with an item is denied, so nothing is consumed or thrown:
  wind charges, pearls, potions, food, buckets, bows, etc. all stay in the inventory.
- Blocks can't be used, except the ones listed in `interactable-blocks` (ENDER_CHEST by default).
- Mobs can't spawn, walk or teleport in, and mobs already inside are moved just outside.
- Blocks are also protected from explosions, fire, liquid flowing in, pistons and endermen.

## Commands (permission `spawnprotect.admin`, default op)

    /spawnprotect info
    /spawnprotect setradius <n>              square radius, applied instantly and saved
    /spawnprotect setcenter                  block you are looking at
    /spawnprotect setcenter <x> <y> <z>      supports ~ relative coordinates
    /spawnprotect setcenter <world> <x> <y> <z>
    /spawnprotect reload                     re-read config.yml
    /spawnprotect bypass                     toggle your own bypass so you can build in spawn

Radius 50 means 101 x 101 blocks (center block plus 50 in each direction on X and Z).

Permission `spawnprotect.bypass` (default: nobody, not even ops) lets someone build and use items
in spawn permanently. PvP and mob rules cannot be bypassed.

See `config.yml` for everything else (messages, allowed mobs, allowed spawn reasons, ...).
