# CombatSpawn

One plugin for Paper/Folia (Minecraft 26.1, Java 25) that combines **CombatTag** and **SpawnProtect**.
Replaces both: remove the old CombatTag and SpawnProtect jars (and their folders) before using it.

## Build

    mvn package

The jar is `target/CombatSpawn-1.0.0.jar`. Pushing this repo to GitHub also builds it (Actions tab).

## Combat tag

- Hitting a player tags you both. **Nothing is shown above the hotbar.**
- You get a chat message when you're tagged and `You are no longer in combat.` when it ends.
- Tagged players can't enter the spawn protection area (walking, pearls, teleports).
- Everything else (logout kill, kill credit, elytra block, blocked commands, lunge cooldown) is as before.

Commands: `/combattag help|status|timer|lungecooldown|untag|reload` (aliases `/ct`, `/combat`).

## Spawn protection

Square no-build, no-PvP, no-item-use, no-mob area. Ender chests can be opened by everyone.
Commands (`spawnprotect.admin`): `/spawnprotect info|reload|setradius <n>|setcenter|bypass`.

**Ender chests and other blocks not opening for non-ops?** Set `spawn-protection=0` in
`server.properties` and restart. Vanilla's own spawn protection blocks non-ops from using blocks near
world spawn before this plugin sees the click. The plugin warns about it on startup and in `/spawnprotect info`.

All settings are in `config.yml` (`combat:` / `messages:` for combat, `spawn:` for spawn protection).
