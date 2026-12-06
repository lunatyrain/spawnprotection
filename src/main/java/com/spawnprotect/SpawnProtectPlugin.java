package com.spawnprotect;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SpawnProtectPlugin extends JavaPlugin {

    private static final long MESSAGE_COOLDOWN_MS = 1000L;

    private volatile Region region;

    private final Set<Material> interactableBlocks = EnumSet.noneOf(Material.class);
    private final Set<String> interactableEntities = new HashSet<>();
    private final Set<String> allowedMobTypes = new HashSet<>();
    private final Set<String> allowedSpawnReasons = new HashSet<>();

    private boolean blockEntityInteraction;
    private boolean protectBlocksFromWorld;
    private boolean blockMobEntry;
    private boolean pushOutExisting;
    private boolean actionBar;

    private final Set<UUID> bypassing = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastMessage = new HashMap<>();

    private BukkitTask sweepTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();

        getServer().getPluginManager().registerEvents(new ProtectionListener(this), this);

        SpawnProtectCommand command = new SpawnProtectCommand(this);
        var pluginCommand = getCommand("spawnprotect");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        sweepTask = getServer().getScheduler().runTaskTimer(this, this::sweepMobs, 20L, 10L);
    }

    @Override
    public void onDisable() {
        if (sweepTask != null) {
            sweepTask.cancel();
        }
    }

    // ------------------------------------------------------------------ settings

    /** (Re)reads config.yml from disk and applies it immediately. */
    public void loadSettings() {
        reloadConfig();
        FileConfiguration c = getConfig();

        String world = c.getString("world", "world");
        int radius = Math.max(0, c.getInt("radius", 50));
        region = new Region(world,
                c.getInt("center.x", 0), c.getInt("center.y", 64), c.getInt("center.z", 0),
                radius);

        if (Bukkit.getWorld(world) == null) {
            getLogger().warning("World '" + world + "' from config.yml is not loaded - spawn protection is inactive until it is.");
        }

        interactableBlocks.clear();
        for (String name : c.getStringList("interactable-blocks")) {
            Material m = Material.matchMaterial(name);
            if (m == null) {
                getLogger().warning("Unknown block in interactable-blocks: " + name);
            } else {
                interactableBlocks.add(m);
            }
        }

        interactableEntities.clear();
        for (String s : c.getStringList("interactable-entities")) {
            interactableEntities.add(normalizeKey(s));
        }

        allowedMobTypes.clear();
        for (String s : c.getStringList("mobs.allowed-types")) {
            allowedMobTypes.add(normalizeKey(s));
        }

        allowedSpawnReasons.clear();
        for (String s : c.getStringList("mobs.allowed-spawn-reasons")) {
            allowedSpawnReasons.add(s.trim().toUpperCase(Locale.ROOT));
        }

        blockEntityInteraction = c.getBoolean("block-entity-interaction", true);
        protectBlocksFromWorld = c.getBoolean("protect-blocks-from-world", true);
        blockMobEntry = c.getBoolean("mobs.block-entry", true);
        pushOutExisting = c.getBoolean("mobs.push-out-existing", true);
        actionBar = c.getBoolean("messages.action-bar", true);
    }

    private static String normalizeKey(String s) {
        String k = s.trim().toLowerCase(Locale.ROOT);
        return k.startsWith("minecraft:") ? k.substring("minecraft:".length()) : k;
    }

    private static String typeKey(EntityType type) {
        try {
            return type.getKey().getKey();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    // ------------------------------------------------------------------ accessors

    public Region region() { return region; }
    public boolean blockEntityInteraction() { return blockEntityInteraction; }
    public boolean protectBlocksFromWorld() { return protectBlocksFromWorld; }
    public boolean blockMobEntry() { return blockMobEntry; }

    public boolean isInteractable(Material material) {
        return interactableBlocks.contains(material);
    }

    public boolean isInteractableEntity(EntityType type) {
        return interactableEntities.contains(typeKey(type));
    }

    public boolean isMobAllowed(EntityType type) {
        return allowedMobTypes.contains(typeKey(type));
    }

    public boolean isSpawnReasonAllowed(CreatureSpawnEvent.SpawnReason reason) {
        return allowedSpawnReasons.contains(reason.name());
    }

    // ------------------------------------------------------------------ bypass

    public boolean canBypass(Player player) {
        return bypassing.contains(player.getUniqueId()) || player.hasPermission("spawnprotect.bypass");
    }

    /** @return true if bypass is now ON for this player. */
    public boolean toggleBypass(Player player) {
        UUID id = player.getUniqueId();
        if (bypassing.remove(id)) {
            return false;
        }
        bypassing.add(id);
        return true;
    }

    public void forget(Player player) {
        bypassing.remove(player.getUniqueId());
        lastMessage.remove(player.getUniqueId());
    }

    // ------------------------------------------------------------------ messages

    /** Tells the player why something was blocked (rate limited so it never spams). */
    public void notify(Player player, String key) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUniqueId());
        if (last != null && now - last < MESSAGE_COOLDOWN_MS) {
            return;
        }
        lastMessage.put(player.getUniqueId(), now);

        String raw = getConfig().getString("messages." + key, "");
        if (raw.isEmpty()) {
            return;
        }
        Component text = LegacyComponentSerializer.legacyAmpersand().deserialize(raw);
        if (actionBar) {
            player.sendActionBar(text);
        } else {
            player.sendMessage(text);
        }
    }

    // ------------------------------------------------------------------ mob sweep

    /** Moves mobs that are already inside the region to just outside of it. */
    private void sweepMobs() {
        if (!pushOutExisting) {
            return;
        }
        Region r = region;
        World world = Bukkit.getWorld(r.worldName());
        if (world == null) {
            return;
        }
        List<Entity> inside = new ArrayList<>(world.getNearbyEntities(r.box(world),
                e -> e instanceof Mob && !e.isInsideVehicle() && !isMobAllowed(e.getType())));
        for (Entity e : inside) {
            pushOut(e, r, world);
        }
    }

    private void pushOut(Entity entity, Region r, World world) {
        Location loc = entity.getLocation();
        int x = loc.getBlockX();
        int z = loc.getBlockZ();

        int toWest = x - (r.centerX() - r.radius());
        int toEast = (r.centerX() + r.radius()) - x;
        int toNorth = z - (r.centerZ() - r.radius());
        int toSouth = (r.centerZ() + r.radius()) - z;
        int nearest = Math.min(Math.min(toWest, toEast), Math.min(toNorth, toSouth));

        int tx = x;
        int tz = z;
        if (nearest == toWest) {
            tx = r.centerX() - r.radius() - 2;
        } else if (nearest == toEast) {
            tx = r.centerX() + r.radius() + 2;
        } else if (nearest == toNorth) {
            tz = r.centerZ() - r.radius() - 2;
        } else {
            tz = r.centerZ() + r.radius() + 2;
        }

        if (!world.isChunkLoaded(tx >> 4, tz >> 4)) {
            return; // try again on the next sweep
        }

        Location dest = new Location(world, tx + 0.5, loc.getY(), tz + 0.5, loc.getYaw(), loc.getPitch());
        Block feet = dest.getBlock();
        if (feet.getType().isSolid() || feet.getRelative(BlockFace.UP).getType().isSolid()) {
            dest.setY(world.getHighestBlockYAt(tx, tz) + 1.0);
        }
        entity.teleport(dest);
    }
}
