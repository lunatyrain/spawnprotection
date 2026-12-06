package me.combattag;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CombatListener implements Listener {

    private final CombatSpawnPlugin plugin;
    private final CombatManager manager;
    private final Map<UUID, Long> elytraNotified = new ConcurrentHashMap<>();

    public CombatListener(CombatSpawnPlugin plugin, CombatManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    /** Spear swing (the jab / lunge). Refused while the lunge cooldown is running. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        if (!manager.tryLunge(event.getPlayer())) event.setCancelled(true);
    }

    /** Backup: even if a swing slips through, a spear hit inside the cooldown does no damage. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpearHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!manager.tryLunge(attacker)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (victim.hasMetadata("NPC")) return; // Citizens etc.

        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.equals(victim)) return;

        manager.tagBoth(attacker, victim);
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    /** Stops players from starting to glide while in combat. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!event.isGliding()) return; // landing is always fine
        if (!manager.isElytraDisabled() || !manager.isTagged(player)) return;

        event.setCancelled(true);

        // Gliding can be re-attempted every tick, so only tell them every couple of seconds.
        long now = System.currentTimeMillis();
        Long last = elytraNotified.get(player.getUniqueId());
        if (last == null || now - last > 2000L) {
            elytraNotified.put(player.getUniqueId(), now);
            player.sendMessage(plugin.msg("elytra-disabled"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeldChange(PlayerItemHeldEvent event) {
        manager.onHandChange(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        manager.onHandChange(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!manager.isTagged(player)) return;
        if (player.hasPermission("combattag.bypass")) return;

        String raw = event.getMessage();
        if (raw.length() < 2) return;
        String root = raw.substring(1).trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':'); // "essentials:home" -> "home"
        if (colon >= 0) root = root.substring(colon + 1);

        if (manager.isBlocked(root)) {
            event.setCancelled(true);
            player.sendMessage(plugin.msg("command-blocked"));
        }
    }

    /** LOWEST so the credit is in place before HeadDrop (HIGHEST) and others read the killer. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeathCredit(PlayerDeathEvent event) {
        manager.creditKill(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        manager.handleDeath(event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        elytraNotified.remove(event.getPlayer().getUniqueId());
        manager.handleLogout(event.getPlayer(), event.getReason() == PlayerQuitEvent.QuitReason.KICKED);
    }
}
