package me.combattag.spawn;

import me.combattag.CombatSpawnPlugin;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

public final class SpawnCommand implements TabExecutor {

    private static final int MAX_RADIUS = 5000;
    private static final List<String> SUBCOMMANDS = List.of("info", "reload", "setradius", "setcenter", "bypass");

    private final CombatSpawnPlugin plugin;
    private final SpawnProtection protection;

    public SpawnCommand(CombatSpawnPlugin plugin, SpawnProtection protection) {
        this.plugin = plugin;
        this.protection = protection;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("spawnprotect.admin")) {
            send(sender, "&cYou don't have permission to do that.");
            return true;
        }
        if (args.length == 0) {
            help(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "info" -> info(sender);
            case "reload" -> {
                plugin.reloadAll();
                send(sender, "&aConfig reloaded.");
                info(sender);
            }
            case "setradius" -> setRadius(sender, args);
            case "setcenter" -> setCenter(sender, args);
            case "bypass" -> bypass(sender);
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender sender, String label) {
        send(sender, "&6SpawnProtect commands:");
        send(sender, "&e/" + label + " info &7- show the protected area");
        send(sender, "&e/" + label + " setradius <n> &7- set the square radius");
        send(sender, "&e/" + label + " setcenter &7- center on the block you're looking at");
        send(sender, "&e/" + label + " setcenter <x> <y> <z> &7- center on a specific block (~ works)");
        send(sender, "&e/" + label + " reload &7- reload config.yml");
        send(sender, "&e/" + label + " bypass &7- toggle your own bypass (build in spawn)");
    }

    private void info(CommandSender sender) {
        Region r = protection.region();
        int size = r.radius() * 2 + 1;
        send(sender, "&6Spawn protection &7(world &f" + r.worldName() + "&7)");
        send(sender, "&eCenter: &f" + r.centerX() + ", " + r.centerY() + ", " + r.centerZ());
        send(sender, "&eRadius: &f" + r.radius() + " &7(" + size + " x " + size + " blocks)");
        send(sender, "&eX: &f" + (r.centerX() - r.radius()) + " &7to &f" + (r.centerX() + r.radius())
                + "  &eZ: &f" + (r.centerZ() - r.radius()) + " &7to &f" + (r.centerZ() + r.radius()));
        if (Bukkit.getWorld(r.worldName()) == null) {
            send(sender, "&cWarning: that world is not loaded, so protection is inactive.");
        }
        int vanilla = protection.vanillaSpawnProtection();
        if (vanilla > 0) {
            send(sender, "&cWarning: server.properties has spawn-protection=" + vanilla + ". Vanilla stops non-ops from "
                    + "using blocks (e.g. ender chests) near world spawn. Set it to 0 and restart.");
        }
    }

    private void setRadius(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "&cUsage: /spawnprotect setradius <0-" + MAX_RADIUS + ">");
            return;
        }
        int radius;
        try {
            radius = Integer.parseInt(args[1]);
        } catch (NumberFormatException ex) {
            send(sender, "&c'" + args[1] + "' is not a whole number.");
            return;
        }
        if (radius < 0 || radius > MAX_RADIUS) {
            send(sender, "&cRadius must be between 0 and " + MAX_RADIUS + ".");
            return;
        }
        plugin.getConfig().set("spawn.radius", radius);
        plugin.saveConfig();
        protection.loadSettings();
        int size = radius * 2 + 1;
        send(sender, "&aRadius set to &f" + radius + " &a(" + size + " x " + size + " blocks). Active now and saved to config.yml.");
    }

    private void setCenter(CommandSender sender, String[] args) {
        int coords = args.length - 1;
        String world;
        int x;
        int y;
        int z;

        try {
            if (coords == 0) {
                if (!(sender instanceof Player player)) {
                    send(sender, "&cFrom the console use: /spawnprotect setcenter <world> <x> <y> <z>");
                    return;
                }
                Block target = player.getTargetBlockExact(100);
                if (target == null) {
                    target = player.getLocation().getBlock();
                }
                world = target.getWorld().getName();
                x = target.getX();
                y = target.getY();
                z = target.getZ();
            } else if (coords == 3) {
                if (!(sender instanceof Player player)) {
                    send(sender, "&cFrom the console use: /spawnprotect setcenter <world> <x> <y> <z>");
                    return;
                }
                world = player.getWorld().getName();
                x = parse(args[1], player.getLocation().getBlockX());
                y = parse(args[2], player.getLocation().getBlockY());
                z = parse(args[3], player.getLocation().getBlockZ());
            } else if (coords == 4) {
                world = args[1];
                Player player = sender instanceof Player p ? p : null;
                x = parse(args[2], player == null ? 0 : player.getLocation().getBlockX());
                y = parse(args[3], player == null ? 0 : player.getLocation().getBlockY());
                z = parse(args[4], player == null ? 0 : player.getLocation().getBlockZ());
            } else {
                send(sender, "&cUsage: /spawnprotect setcenter  |  setcenter <x> <y> <z>  |  setcenter <world> <x> <y> <z>");
                return;
            }
        } catch (NumberFormatException ex) {
            send(sender, "&cCoordinates must be whole numbers (or ~ / ~5 for relative).");
            return;
        }

        if (Bukkit.getWorld(world) == null) {
            send(sender, "&cWorld '" + world + "' is not loaded.");
            return;
        }

        plugin.getConfig().set("spawn.world", world);
        plugin.getConfig().set("spawn.center.x", x);
        plugin.getConfig().set("spawn.center.y", y);
        plugin.getConfig().set("spawn.center.z", z);
        plugin.saveConfig();
        protection.loadSettings();
        send(sender, "&aCenter set to &f" + x + ", " + y + ", " + z + " &ain &f" + world + "&a. Active now and saved to config.yml.");
    }

    private void bypass(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            send(sender, "&cOnly players can toggle bypass.");
            return;
        }
        boolean on = protection.toggleBypass(player);
        send(sender, on
                ? "&aBypass ON - you can build, break and use items in spawn. Run it again to turn it off."
                : "&eBypass OFF - spawn protection applies to you again.");
    }

    private static int parse(String token, int base) {
        if (token.startsWith("~")) {
            String rest = token.substring(1);
            return base + (rest.isEmpty() ? 0 : Integer.parseInt(rest));
        }
        return Integer.parseInt(token);
    }

    private static void send(CommandSender sender, String legacy) {
        sender.sendMessage(LegacyComponentSerializer.legacyAmpersand().deserialize(legacy));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("spawnprotect.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args[0].equalsIgnoreCase("setcenter") && args.length <= 4) {
            return List.of("~");
        }
        if (args[0].equalsIgnoreCase("setradius") && args.length == 2) {
            return List.of(String.valueOf(protection.region().radius()));
        }
        return List.of();
    }
}
