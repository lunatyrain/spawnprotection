package me.combattag;

import me.combattag.spawn.Region;
import me.combattag.spawn.SpawnProtection;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ties combat tagging to spawn protection. Spawn is a no-PvP safe zone, so a player who is in
 * combat can't walk, pearl or teleport into it to get away from a fight.
 */
public final class SpawnEntryListener implements Listener {

    private static final long NOTICE_COOLDOWN_MS = 1500L;

    private final CombatSpawnPlugin plugin;
    private final CombatManager manager;
    private final SpawnProtection spawn;
    private final Map<UUID, Long> lastNotice = new ConcurrentHashMap<>();

    public SpawnEntryListener(CombatSpawnPlugin plugin, CombatManager manager, SpawnProtection spawn) {
        this.plugin = plugin;
        this.manager = manager;
        this.spawn = spawn;
    }

    /** Walking (or being knocked) across the spawn border from outside. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        // Cheap early exit: most move events stay inside the same block column.
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;
        if (!manager.isBlockSpawnEntry()) return;

        Player player = event.getPlayer();
        if (!manager.isTagged(player)) return;

        Region region = spawn.region();
        if (region.contains(from) || !region.contains(to)) return;

        event.setCancelled(true);
        notice(player);
    }

    /** Ender pearls, chorus fruit, commands and other teleports into spawn. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!manager.isBlockSpawnEntry()) return;

        Player player = event.getPlayer();
        if (!manager.isTagged(player)) return;

        Location to = event.getTo();
        if (to == null) return;

        Region region = spawn.region();
        if (region.contains(event.getFrom()) || !region.contains(to)) return;

        event.setCancelled(true);
        notice(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastNotice.remove(event.getPlayer().getUniqueId());
    }

    private void notice(Player player) {
        long now = System.currentTimeMillis();
        Long last = lastNotice.get(player.getUniqueId());
        if (last != null && now - last < NOTICE_COOLDOWN_MS) return;
        lastNotice.put(player.getUniqueId(), now);
        player.sendMessage(plugin.msg("spawn-blocked"));
    }
}
