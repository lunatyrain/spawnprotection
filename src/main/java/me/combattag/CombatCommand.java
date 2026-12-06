package me.combattag;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CombatCommand implements TabExecutor {

    private static final String ADMIN = "combattag.admin";
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();

    private final CombatSpawnPlugin plugin;
    private final CombatManager manager;

    public CombatCommand(CombatSpawnPlugin plugin, CombatManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // A bare /combattag shows the same page as /help combattag.
        if (args.length == 0) {
            help(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "help", "?" -> help(sender);
            case "timer" -> timer(sender, args);
            case "status" -> status(sender);
            case "untag" -> untag(sender, args);
            case "lungecooldown", "lunge" -> lunge(sender, args);
            case "reload" -> {
                if (!sender.hasPermission(ADMIN)) {
                    sender.sendMessage(plugin.msg("no-permission"));
                    return true;
                }
                plugin.reloadAll();
                sender.sendMessage(plugin.msg("reloaded"));
            }
            default -> sender.sendMessage(plugin.msg("unknown-subcommand"));
        }
        return true;
    }

    private void timer(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(plugin.msg("timer-current", "%time%", String.valueOf(manager.getDuration())));
            return;
        }

        int seconds;
        try {
            seconds = Integer.parseInt(args[1].toLowerCase(Locale.ROOT).replace("s", ""));
        } catch (NumberFormatException e) {
            sender.sendMessage(plugin.msg("timer-invalid"));
            return;
        }
        if (seconds < 1 || seconds > 600) {
            sender.sendMessage(plugin.msg("timer-invalid"));
            return;
        }

        manager.setDuration(seconds);
        sender.sendMessage(plugin.msg("timer-set", "%time%", String.valueOf(seconds)));
    }

    private void lunge(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }

        if (args.length < 2) {
            double current = manager.getLungeCooldown();
            if (current <= 0) {
                sender.sendMessage(plugin.msg("lunge-current-default"));
            } else {
                sender.sendMessage(plugin.msg("lunge-current", "%time%", CombatSpawnPlugin.formatSeconds(current)));
            }
            return;
        }

        String input = args[1].toLowerCase(Locale.ROOT);
        if (input.equals("default") || input.equals("vanilla") || input.equals("off") || input.equals("reset")) {
            manager.setLungeCooldown(-1);
            sender.sendMessage(plugin.msg("lunge-reset"));
            return;
        }

        double seconds;
        try {
            seconds = Double.parseDouble(input.endsWith("s") ? input.substring(0, input.length() - 1) : input);
        } catch (NumberFormatException e) {
            sender.sendMessage(plugin.msg("lunge-invalid"));
            return;
        }
        if (Double.isNaN(seconds) || seconds < 0.05 || seconds > 60) {
            sender.sendMessage(plugin.msg("lunge-invalid"));
            return;
        }

        manager.setLungeCooldown(seconds);
        sender.sendMessage(plugin.msg("lunge-set", "%time%", CombatSpawnPlugin.formatSeconds(manager.getLungeCooldown())));
    }

    private void status(CommandSender sender) {
        if (!sender.hasPermission("combattag.status")) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }
        sender.sendMessage(plugin.msg("timer-current", "%time%", String.valueOf(manager.getDuration())));
        if (sender instanceof Player player) {
            int left = manager.getRemainingSeconds(player.getUniqueId());
            if (left > 0) {
                sender.sendMessage(plugin.msg("status-in-combat", "%time%", String.valueOf(left)));
            } else {
                sender.sendMessage(plugin.msg("status-clear"));
            }
        }
    }

    private void untag(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }

        Player target;
        if (args.length >= 2) {
            target = plugin.getServer().getPlayerExact(args[1]);
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            target = null;
        }

        if (target == null) {
            sender.sendMessage(plugin.msg("player-not-found"));
            return;
        }

        if (manager.untag(target.getUniqueId(), true)) {
            sender.sendMessage(plugin.msg("untagged", "%player%", target.getName()));
        } else {
            sender.sendMessage(plugin.msg("not-tagged", "%player%", target.getName()));
        }
    }

    private void help(CommandSender sender) {
        sender.sendMessage(SECTION.deserialize(helpText(sender, manager.getDuration())));
    }

    /**
     * The help page, in the same style as SpookyDecor's: gold header, yellow commands,
     * gray descriptions. Shown by /help combattag (the main way) and /combattag help.
     * Admin-only commands are only listed for people who can use them.
     */
    static String helpText(CommandSender sender, int timerSeconds) {
        StringBuilder out = new StringBuilder("\u00a76--- CombatTag ---");
        line(out, "/combattag help", "show this list");
        if (sender.hasPermission("combattag.status")) {
            line(out, "/combattag status", "see the combat timer and whether you're in combat");
        }
        if (sender.hasPermission(ADMIN)) {
            line(out, "/combattag timer [seconds]", "view or set the combat timer (1 - 600)");
            line(out, "/combattag lungecooldown [seconds|default]", "view or set the spear lunge cooldown while in combat");
            line(out, "/combattag untag [player]", "remove a combat tag (yourself if no name given)");
            line(out, "/combattag reload", "reload config.yml");
        }
        out.append("\n\u00a77Hitting a player tags you both for ").append(timerSeconds)
           .append(" seconds. You'll get a chat message when you're out of combat.")
           .append(" Logging out while tagged kills you, and you can't enter spawn while tagged.")
           .append(" Aliases: /ct, /combat.");
        return out.toString();
    }

    private static void line(StringBuilder out, String command, String description) {
        out.append("\n\u00a7e").append(command).append("\u00a77 - ").append(description);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();

        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("help");
            if (sender.hasPermission("combattag.status")) options.add("status");
            if (sender.hasPermission(ADMIN)) {
                options.add("timer");
                options.add("lungecooldown");
                options.add("untag");
                options.add("reload");
            }
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String o : options) if (o.startsWith(prefix)) out.add(o);
        } else if (args.length == 2 && sender.hasPermission(ADMIN)) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String prefix = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("timer")) {
                for (String o : List.of("10", "15", "20", "30", "60")) if (o.startsWith(prefix)) out.add(o);
            } else if (sub.equals("lungecooldown") || sub.equals("lunge")) {
                for (String o : List.of("default", "0.5", "1", "1.5", "2", "3")) if (o.startsWith(prefix)) out.add(o);
            } else if (sub.equals("untag")) {
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
                }
            }
        }
        return out;
    }
}
