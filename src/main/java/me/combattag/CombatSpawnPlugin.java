package me.combattag;

import me.combattag.spawn.ProtectionListener;
import me.combattag.spawn.SpawnCommand;
import me.combattag.spawn.SpawnProtection;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** Combat tagging and square spawn protection in one plugin. */
public final class CombatSpawnPlugin extends JavaPlugin {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private CombatManager manager;
    private SpawnProtection spawn;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        manager = new CombatManager(this);
        manager.reload();

        spawn = new SpawnProtection(this);
        spawn.start();

        getServer().getPluginManager().registerEvents(new CombatListener(this, manager), this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this, spawn), this);
        // Keeps tagged players out of spawn (the two halves of this plugin working together).
        getServer().getPluginManager().registerEvents(new SpawnEntryListener(this, manager, spawn), this);

        PluginCommand combat = getCommand("combattag");
        if (combat != null) {
            CombatCommand handler = new CombatCommand(this, manager);
            combat.setExecutor(handler);
            combat.setTabCompleter(handler);
        }

        PluginCommand spawnCommand = getCommand("spawnprotect");
        if (spawnCommand != null) {
            SpawnCommand handler = new SpawnCommand(this, spawn);
            spawnCommand.setExecutor(handler);
            spawnCommand.setTabCompleter(handler);
        }

        // /help combattag (also /help ct and /help combat) shows the command list.
        // Same approach as SpookyDecor: topics are registered in onEnable, before the
        // server generates its own, and the first registration of a name wins.
        for (String topic : new String[]{"combattag", "ct", "combat"}) {
            getServer().getHelpMap().addTopic(new CombatHelpTopic(this, topic));
        }

        if (getServer().getPluginManager().isPluginEnabled("HeadDrop")) {
            getLogger().info("HeadDrop detected - combat log kills will drop heads like any other death.");
        }
    }

    @Override
    public void onDisable() {
        if (manager != null) {
            manager.shutdown();
        }
        if (spawn != null) {
            spawn.stop();
        }
    }

    /** Re-reads config.yml and applies it to both the combat and the spawn protection settings. */
    public void reloadAll() {
        reloadConfig();
        manager.reload();
        spawn.loadSettings();
    }

    /** Public API for other plugins: the combat manager. */
    public CombatManager getCombatManager() {
        return manager;
    }

    /** Public API for other plugins: the spawn protection. */
    public SpawnProtection getSpawnProtection() {
        return spawn;
    }

    public Component color(String text) {
        return LEGACY.deserialize(text);
    }

    /** Builds a prefixed message from config. Replacements are placeholder/value pairs. */
    public Component msg(String key, String... replacements) {
        String prefix = getConfig().getString("messages.prefix", "");
        String text = getConfig().getString("messages." + key, "&cMissing message: " + key);
        return color(prefix + apply(text, replacements));
    }

    /** 1.0 -> "1", 0.50 -> "0.5", 1.25 -> "1.25". */
    public static String formatSeconds(double seconds) {
        return java.math.BigDecimal.valueOf(seconds).stripTrailingZeros().toPlainString();
    }

    public static String apply(String text, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            text = text.replace(pairs[i], pairs[i + 1]);
        }
        return text;
    }
}
