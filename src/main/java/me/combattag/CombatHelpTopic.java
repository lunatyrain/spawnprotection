package me.combattag;

import org.bukkit.command.CommandSender;
import org.bukkit.help.HelpTopic;

/** The page shown by "/help combattag" (and "/help ct", "/help combat"). */
public final class CombatHelpTopic extends HelpTopic {

    private final CombatSpawnPlugin plugin;

    public CombatHelpTopic(CombatSpawnPlugin plugin, String name) {
        this.plugin = plugin;
        this.name = name;
        this.shortText = "CombatTag commands";
        this.fullText = "CombatTag commands";
    }

    @Override
    public boolean canSee(CommandSender sender) {
        return true;
    }

    @Override
    public String getFullText(CommandSender sender) {
        return CombatCommand.helpText(sender, plugin.getCombatManager().getDuration());
    }
}
