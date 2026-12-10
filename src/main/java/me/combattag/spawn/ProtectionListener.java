package me.combattag.spawn;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import me.combattag.CombatSpawnPlugin;
import io.papermc.paper.event.entity.EntityMoveEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;

public final class ProtectionListener implements Listener {

    private final CombatSpawnPlugin owner;
    private final SpawnProtection plugin;

    public ProtectionListener(CombatSpawnPlugin owner, SpawnProtection plugin) {
        this.owner = owner;
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ helpers

    private boolean inSpawn(Location loc) {
        return plugin.region().contains(loc);
    }

    private boolean inSpawn(Block block) {
        return plugin.region().contains(block);
    }

    /** Makes the client re-sync its inventory so a "used" item visibly comes back. */
    @SuppressWarnings("deprecation")
    private void resync(Player player) {
        player.getScheduler().run(owner, task -> {
            if (player.isOnline()) {
                player.updateInventory();
            }
        }, null);
    }

    private void deny(Player player, String messageKey) {
        plugin.notify(player, messageKey);
        resync(player);
    }

    // ------------------------------------------------------------------ building

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        Player player = e.getPlayer();
        if (inSpawn(e.getBlock()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            plugin.notify(player, "cant-build");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent e) {
        Player player = e.getPlayer();
        if (inSpawn(e.getBlockPlaced()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            deny(player, "cant-build");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Player player = e.getPlayer();
        if (inSpawn(e.getBlock()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            deny(player, "cant-build");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Player player = e.getPlayer();
        if (inSpawn(e.getBlock()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            deny(player, "cant-build");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        Player player = e.getPlayer();
        if (!inSpawn(e.getEntity().getLocation())) {
            return;
        }
        if (player != null && plugin.canBypass(player)) {
            return;
        }
        e.setCancelled(true);
        if (player != null) {
            deny(player, "cant-build");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent e) {
        if (!inSpawn(e.getEntity().getLocation())) {
            return;
        }
        Player remover = null;
        if (e instanceof HangingBreakByEntityEvent byEntity) {
            Entity source = byEntity.getRemover();
            if (source instanceof Player p) {
                remover = p;
            } else if (source instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
                remover = shooter;
            }
        }
        if (remover != null && plugin.canBypass(remover)) {
            return;
        }
        e.setCancelled(true);
        if (remover != null) {
            plugin.notify(remover, "cant-build");
        }
    }

    // ------------------------------------------------------------------ using blocks and items

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player player = e.getPlayer();
        Block clicked = e.getClickedBlock();

        boolean zone = inSpawn(player.getLocation()) || (clicked != null && inSpawn(clicked));
        if (!zone || plugin.canBypass(player)) {
            return;
        }

        Action action = e.getAction();
        if (action == Action.PHYSICAL) {
            // Stop trampling farmland / turtle eggs; pressure plates etc. still work.
            if (clicked != null && (clicked.getType() == Material.FARMLAND
                    || clicked.getType() == Material.TURTLE_EGG)) {
                e.setCancelled(true);
            }
            return;
        }

        boolean rightClick = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean blockAllowed = action == Action.RIGHT_CLICK_BLOCK
                && clicked != null
                && plugin.isInteractable(clicked.getType());

        boolean blocked = false;
        if (clicked != null && !blockAllowed) {
            e.setUseInteractedBlock(Event.Result.DENY);
            blocked = true;
        }
        // Whatever is in the hand cannot be used: it is simply never consumed or thrown,
        // so wind charges, pearls, buckets, food, etc. stay in the inventory.
        // Food is the exception: players can still eat in spawn.
        if (e.hasItem() && !plugin.isEatable(e.getItem())) {
            e.setUseItemInHand(Event.Result.DENY);
            blocked = true;
        }

        if (blocked && rightClick) {
            deny(player, "cant-use");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLaunchProjectile(PlayerLaunchProjectileEvent e) {
        Player player = e.getPlayer();
        if (inSpawn(player.getLocation()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            e.setShouldConsume(false); // the thrown item goes straight back to the inventory
            deny(player, "cant-use");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShootBow(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player player
                && inSpawn(player.getLocation())
                && !plugin.canBypass(player)) {
            e.setCancelled(true);
            e.setConsumeItem(false);
            deny(player, "cant-use");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        Player player = e.getPlayer();
        if (plugin.isEatable(e.getItem())) {
            return;
        }
        if (inSpawn(player.getLocation()) && !plugin.canBypass(player)) {
            e.setCancelled(true);
            deny(player, "cant-use");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        handleEntityInteract(e.getPlayer(), e.getRightClicked(), e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent e) {
        handleEntityInteract(e.getPlayer(), e.getRightClicked(), e);
    }

    private void handleEntityInteract(Player player, Entity target, org.bukkit.event.Cancellable event) {
        if (!plugin.blockEntityInteraction()) {
            return;
        }
        if (!inSpawn(player.getLocation()) && !inSpawn(target.getLocation())) {
            return;
        }
        if (plugin.isInteractableEntity(target.getType()) || plugin.canBypass(player)) {
            return;
        }
        event.setCancelled(true);
        deny(player, "cant-use");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        Player player = e.getPlayer();
        if (!plugin.blockEntityInteraction() || !inSpawn(e.getRightClicked().getLocation())) {
            return;
        }
        if (plugin.canBypass(player)) {
            return;
        }
        e.setCancelled(true);
        deny(player, "cant-use");
    }

    // ------------------------------------------------------------------ PvP

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = null;
        Entity damager = e.getDamager();
        if (damager instanceof Player direct) {
            attacker = direct;
        } else if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            attacker = shooter;
        }
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        if (inSpawn(victim.getLocation()) || inSpawn(attacker.getLocation())) {
            e.setCancelled(true);
            plugin.notify(attacker, "no-pvp");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY
                && e.getCaught() instanceof Player victim
                && (inSpawn(victim.getLocation()) || inSpawn(e.getPlayer().getLocation()))) {
            e.setCancelled(true);
            plugin.notify(e.getPlayer(), "no-pvp");
        }
    }

    // ------------------------------------------------------------------ mobs

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent e) {
        if (!plugin.blockMobEntry() || !(e.getEntity() instanceof Mob)) {
            return;
        }
        if (!inSpawn(e.getLocation())) {
            return;
        }
        if (plugin.isMobAllowed(e.getEntityType()) || plugin.isSpawnReasonAllowed(e.getSpawnReason())) {
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobMove(EntityMoveEvent e) {
        if (!plugin.blockMobEntry() || !e.hasChangedBlock()) {
            return;
        }
        LivingEntity entity = e.getEntity();
        if (!(entity instanceof Mob)) {
            return;
        }
        Region region = plugin.region();
        if (region.contains(e.getFrom()) || !region.contains(e.getTo())) {
            return; // only stop mobs that are crossing the border from outside to inside
        }
        if (plugin.isMobAllowed(entity.getType())) {
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobTeleport(EntityTeleportEvent e) {
        if (!plugin.blockMobEntry() || !(e.getEntity() instanceof Mob)) {
            return;
        }
        Location to = e.getTo();
        if (to == null || !inSpawn(to) || inSpawn(e.getFrom())) {
            return;
        }
        if (plugin.isMobAllowed(e.getEntityType())) {
            return;
        }
        e.setCancelled(true);
    }

    // ------------------------------------------------------------------ blocks vs. the world

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (plugin.protectBlocksFromWorld()) {
            e.blockList().removeIf(block -> inSpawn(block));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (plugin.protectBlocksFromWorld()) {
            e.blockList().removeIf(block -> inSpawn(block));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (!plugin.protectBlocksFromWorld() || !inSpawn(e.getBlock())) {
            return;
        }
        if (e.getEntity() instanceof Player player && plugin.canBypass(player)) {
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (plugin.protectBlocksFromWorld() && inSpawn(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!plugin.protectBlocksFromWorld() || !inSpawn(e.getBlock())) {
            return;
        }
        Player player = e.getPlayer();
        if (player != null && plugin.canBypass(player)) {
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent e) {
        if (plugin.protectBlocksFromWorld() && !inSpawn(e.getBlock()) && inSpawn(e.getToBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (!plugin.protectBlocksFromWorld() || inSpawn(e.getBlock())) {
            return;
        }
        BlockFace dir = e.getDirection();
        if (inSpawn(e.getBlock().getRelative(dir)) || movesIntoSpawn(e.getBlocks(), dir)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (!plugin.protectBlocksFromWorld() || inSpawn(e.getBlock())) {
            return;
        }
        if (movesIntoSpawn(e.getBlocks(), e.getDirection().getOppositeFace())) {
            e.setCancelled(true);
        }
    }

    private boolean movesIntoSpawn(List<Block> moved, BlockFace direction) {
        for (Block block : moved) {
            if (inSpawn(block) || inSpawn(block.getRelative(direction))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ cleanup

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.forget(e.getPlayer());
    }
}
