package me.combattag.spawn;

import me.combattag.CombatSpawnPlugin;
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
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Square spawn protection: settings, bypass handling, messages and the mob sweep. */
public final class SpawnProtection {

    private static final long MESSAGE_COOLDOWN_MS = 1000L;

    private final CombatSpawnPlugin plugin;

    private volatile Region region;

    private final Set<Material> interactableBlocks = EnumSet.noneOf(Material.class);
    private final Set<String> interactableEntities = new HashSet<>();
    private final Set<String> allowedMobTypes = new HashSet<>();
    private final Set<String> allowedSpawnReasons = new HashSet<>();

    private boolean blockEntityInteraction;
    private boolean allowEating;
    private boolean protectBlocksFromWorld;
    private boolean blockMobEntry;
    private boolean pushOutExisting;
    private boolean actionBar;

    private final Set<UUID> bypassing = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastMessage = new ConcurrentHashMap<>();

    private BukkitTask sweepTask;

    public SpawnProtection(CombatSpawnPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        loadSettings();

        if (isFolia()) {
            // The sweep needs the global scheduler, which Folia doesn't have. Mobs are still
            // stopped from walking, spawning or teleporting in; only ones already inside stay.
            plugin.getLogger().info("Folia detected - pushing existing mobs out of spawn is disabled.");
        } else {
            sweepTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::sweepMobs, 20L, 10L);
        }

        int vanilla = vanillaSpawnProtection();
        if (vanilla > 0) {
            plugin.getLogger().warning("server.properties has spawn-protection=" + vanilla + ". Vanilla's own spawn "
                    + "protection stops non-ops from using blocks (like ender chests) near world spawn before this "
                    + "plugin can allow it. Set spawn-protection=0 and restart the server.");
        }
    }

    public void stop() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
    }

    private static boolean isFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    /**
     * Vanilla's spawn-protection radius from server.properties (16 if the key is missing),
     * or 0 when it is off or the file can't be read.
     */
    public int vanillaSpawnProtection() {
        File file = new File("server.properties");
        if (!file.isFile()) {
            return 0;
        }
        Properties props = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            props.load(in);
        } catch (IOException | RuntimeException ex) {
            return 0;
        }
        try {
            return Integer.parseInt(props.getProperty("spawn-protection", "16").trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ settings

    /** (Re)reads config.yml from disk and applies it immediately. */
    public void loadSettings() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();

        String world = c.getString("spawn.world", "world");
        int radius = Math.max(0, c.getInt("spawn.radius", 50));
        region = new Region(world,
                c.getInt("spawn.center.x", 0), c.getInt("spawn.center.y", 64), c.getInt("spawn.center.z", 0),
                radius);

        if (Bukkit.getWorld(world) == null) {
            plugin.getLogger().warning("World '" + world + "' from config.yml is not loaded - spawn protection is inactive until it is.");
        }

        interactableBlocks.clear();
        for (String name : c.getStringList("spawn.interactable-blocks")) {
            Material m = Material.matchMaterial(name);
            if (m == null) {
                plugin.getLogger().warning("Unknown block in spawn.interactable-blocks: " + name);
            } else {
                interactableBlocks.add(m);
            }
        }

        interactableEntities.clear();
        for (String s : c.getStringList("spawn.interactable-entities")) {
            interactableEntities.add(normalizeKey(s));
        }

        allowedMobTypes.clear();
        for (String s : c.getStringList("spawn.mobs.allowed-types")) {
            allowedMobTypes.add(normalizeKey(s));
        }

        allowedSpawnReasons.clear();
        for (String s : c.getStringList("spawn.mobs.allowed-spawn-reasons")) {
            allowedSpawnReasons.add(s.trim().toUpperCase(Locale.ROOT));
        }

        blockEntityInteraction = c.getBoolean("spawn.block-entity-interaction", true);
        allowEating = c.getBoolean("spawn.allow-eating", true);
        protectBlocksFromWorld = c.getBoolean("spawn.protect-blocks-from-world", true);
        blockMobEntry = c.getBoolean("spawn.mobs.block-entry", true);
        pushOutExisting = c.getBoolean("spawn.mobs.push-out-existing", true);
        actionBar = c.getBoolean("spawn.messages.action-bar", true);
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

    /** True if this item is food the player may eat in spawn (chorus fruit teleports, so it stays blocked). */
    public boolean isEatable(org.bukkit.inventory.ItemStack item) {
        return allowEating && item != null
                && item.getType().isEdible()
                && item.getType() != org.bukkit.Material.CHORUS_FRUIT;
    }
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

        String raw = plugin.getConfig().getString("spawn.messages." + key, "");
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
