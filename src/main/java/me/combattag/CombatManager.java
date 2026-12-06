package me.combattag;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks who is in combat. Safe to use on Paper and Folia: every per-player
 * task runs on that player's own scheduler.
 */
public final class CombatManager {

    private static final class Tag {
        volatile long expiresAt;
        volatile UUID opponent;
        volatile UUID lastHitBy; // the last player who actually damaged this player
        volatile ScheduledTask task;
    }

    private final CombatSpawnPlugin plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    private final NamespacedKey lungeKey;
    /** Last accepted lunge jab per player (System.nanoTime). Keyed by player, never by item or slot. */
    private final Map<UUID, Long> lungeGate = new ConcurrentHashMap<>();

    private volatile int duration = 15;
    private volatile boolean killOnLogout = true;
    private volatile boolean broadcastLogout = true;
    private volatile boolean killCredit = true;
    private volatile boolean disableElytra = true;
    /** Seconds between lunges while in combat; -1 = vanilla (don't touch attack speed). */
    private volatile double lungeCooldown = -1;
    private volatile Set<String> blockedCommands = Set.of();
    private volatile Set<String> disabledWorlds = Set.of();
    private volatile boolean blockSpawnEntry = true;

    public CombatManager(CombatSpawnPlugin plugin) {
        this.plugin = plugin;
        this.lungeKey = new NamespacedKey(plugin, "lunge_cooldown");
    }

    // ---------------------------------------------------------------- config

    public void reload() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();

        duration = clamp(c.getInt("combat.duration", 15));
        killOnLogout = c.getBoolean("combat.kill-on-logout", true);
        broadcastLogout = c.getBoolean("combat.broadcast-logout", true);
        killCredit = c.getBoolean("combat.kill-credit", true);
        disableElytra = c.getBoolean("combat.disable-elytra", true);
        blockSpawnEntry = c.getBoolean("combat.block-spawn-entry", true);
        lungeCooldown = normalizeLunge(c.getDouble("combat.lunge-cooldown", -1.0));

        Set<String> blocked = new HashSet<>();
        for (String s : c.getStringList("combat.blocked-commands")) {
            blocked.add(s.toLowerCase(Locale.ROOT).replace("/", "").trim());
        }
        blockedCommands = blocked;
        disabledWorlds = new HashSet<>(c.getStringList("combat.disabled-worlds"));
    }

    public int getDuration() {
        return duration;
    }

    /** Changes the combat timer and saves it to config.yml. Affects tags applied from now on. */
    public void setDuration(int seconds) {
        duration = clamp(seconds);
        plugin.getConfig().set("combat.duration", duration);
        plugin.saveConfig();
    }

    public static int clamp(int seconds) {
        return Math.max(1, Math.min(600, seconds));
    }

    /** Lunge cooldown in seconds while in combat, or -1 for vanilla. */
    public double getLungeCooldown() {
        return lungeCooldown;
    }

    /** Sets the in-combat lunge cooldown (seconds, 0.05 - 60; 0 or less = vanilla) and saves it. */
    public void setLungeCooldown(double seconds) {
        lungeCooldown = normalizeLunge(seconds);
        plugin.getConfig().set("combat.lunge-cooldown", lungeCooldown);
        plugin.saveConfig();
        // Players already in combat pick the new value up on their next tick (within 0.5s).
    }

    private static double normalizeLunge(double seconds) {
        if (seconds <= 0 || Double.isNaN(seconds)) return -1;
        return Math.max(0.05, Math.min(60.0, seconds));
    }

    public boolean isElytraDisabled() {
        return disableElytra;
    }

    /** True if tagged players are kept out of the spawn protection area. */
    public boolean isBlockSpawnEntry() {
        return blockSpawnEntry;
    }

    public boolean isBlocked(String commandRoot) {
        return blockedCommands.contains(commandRoot);
    }

    // ------------------------------------------------------------------ query

    public boolean isTagged(UUID id) {
        Tag tag = tags.get(id);
        return tag != null && tag.expiresAt > System.currentTimeMillis();
    }

    public boolean isTagged(Player player) {
        return isTagged(player.getUniqueId());
    }

    /** Seconds left (rounded up), or 0 if not in combat. */
    public int getRemainingSeconds(UUID id) {
        Tag tag = tags.get(id);
        if (tag == null) return 0;
        long left = tag.expiresAt - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    // ---------------------------------------------------------------- tagging

    /** Tags both players as fighting each other. */
    public void tagBoth(Player attacker, Player victim) {
        tag(attacker, victim, false);
        tag(victim, attacker, true); // the victim remembers who hit them
    }

    /** Tags {@code player} against {@code opponent}. */
    public void tag(Player player, Player opponent) {
        tag(player, opponent, false);
    }

    private void tag(Player player, Player opponent, boolean wasHitByOpponent) {
        UUID opponentId = opponent.getUniqueId();
        String opponentName = opponent.getName();
        runOn(player, () -> applyTag(player, opponentId, opponentName, wasHitByOpponent));
    }

    private void applyTag(Player player, UUID opponentId, String opponentName, boolean wasHitByOpponent) {
        if (!player.isOnline()) return;
        if (player.hasPermission("combattag.bypass")) return;

        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return;
        if (disabledWorlds.contains(player.getWorld().getName())) return;

        UUID id = player.getUniqueId();
        boolean fresh = false;
        Tag tag = tags.get(id);
        if (tag == null) {
            Tag created = new Tag();
            Tag existing = tags.putIfAbsent(id, created);
            if (existing == null) {
                tag = created;
                fresh = true;
            } else {
                tag = existing;
            }
        }

        tag.expiresAt = System.currentTimeMillis() + duration * 1000L;
        tag.opponent = opponentId;
        if (disableElytra && player.isGliding()) {
            player.setGliding(false); // knocked out of the sky the moment combat starts
        }
        if (wasHitByOpponent) tag.lastHitBy = opponentId;

        if (fresh) {
            player.sendMessage(plugin.msg("tagged",
                    "%player%", opponentName,
                    "%time%", String.valueOf(duration)));

            final Tag created = tag;
            ScheduledTask task = player.getScheduler().runAtFixedRate(
                    plugin,
                    st -> tick(player, st),
                    () -> tags.remove(id, created), // player was removed from the world
                    1L, 10L);
            if (task == null) {
                tags.remove(id, created);
            } else {
                created.task = task;
            }
        }
    }

    private void tick(Player player, ScheduledTask task) {
        UUID id = player.getUniqueId();
        Tag tag = tags.get(id);
        if (tag == null) {
            task.cancel();
            return;
        }

        long left = tag.expiresAt - System.currentTimeMillis();
        if (left <= 0) {
            tags.remove(id, tag);
            task.cancel();
            removeLunge(player);
            player.sendMessage(plugin.msg("ended"));
            return;
        }

        refreshLunge(player);
    }

    /** Removes a player's tag. Returns true if they were tagged. */
    public boolean untag(UUID id, boolean notify) {
        Tag tag = tags.remove(id);
        if (tag == null) return false;

        ScheduledTask task = tag.task;
        if (task != null) task.cancel();

        Player player = plugin.getServer().getPlayer(id);
        if (player != null) {
            runOn(player, () -> {
                removeLunge(player);
                if (notify) player.sendMessage(plugin.msg("ended"));
            });
        }
        return true;
    }

    // ------------------------------------------------------------ lunge cooldown

    /**
     * In Java Edition a spear's jab (and so its Lunge) is limited only by the spear's attack
     * cooldown, which is 20 / attack_speed ticks. While a tagged player holds a Lunge spear we
     * add a temporary attack-speed modifier so the effective cooldown equals the configured value.
     */
    private void refreshLunge(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.ATTACK_SPEED);
        if (attr == null) return;

        removeLunge(attr);

        double seconds = lungeCooldown;
        if (seconds <= 0 || !isTagged(player) || !isLungeSpear(player.getInventory().getItemInMainHand())) {
            return;
        }

        double desired = Math.min(1024.0, 1.0 / seconds); // attacks per second
        double difference = desired - attr.getValue();     // value now excludes our modifier
        if (Math.abs(difference) < 0.0001) return;

        // Transient: never saved with the player, so it can't get "stuck" after a crash.
        attr.addTransientModifier(new AttributeModifier(lungeKey, difference, AttributeModifier.Operation.ADD_NUMBER));
    }

    private void removeLunge(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.ATTACK_SPEED);
        if (attr != null) removeLunge(attr);
    }

    private void removeLunge(AttributeInstance attr) {
        for (AttributeModifier modifier : attr.getModifiers()) {
            if (modifier.getKey().equals(lungeKey)) {
                attr.removeModifier(modifier);
            }
        }
    }

    /**
     * The hard limit behind the lunge cooldown. The attack-speed modifier above is only a convenience
     * (it lets the cooldown be shorter than vanilla); this timer is the actual rule. It lives on the
     * player, so switching slots, swapping hands, swapping spears or anything that changes attributes
     * can't reset or shorten it.
     *
     * Call this for every spear swing / spear hit. The first call of a jab starts the timer and is
     * allowed; further calls from the same jab (the swing event, then one damage event per target hit)
     * arrive within a few milliseconds and are allowed too. Anything else inside the cooldown is refused.
     * The timer keeps running while the player isn't tagged, but is only enforced while they are.
     */
    public boolean tryLunge(Player player) {
        double seconds = lungeCooldown;
        if (seconds <= 0 || !isLungeSpear(player.getInventory().getItemInMainHand())) return true;

        final boolean enforce = isTagged(player);
        final long now = System.nanoTime();
        final long cooldown = (long) (seconds * 1_000_000_000L);
        final long grace = Math.min(50_000_000L, cooldown / 2); // same-jab window (about one tick)
        final boolean[] allowed = {false};

        lungeGate.compute(player.getUniqueId(), (id, last) -> {
            if (last == null || now - last >= cooldown) {
                allowed[0] = true;
                return now;                       // a new jab: start the timer
            }
            if (now - last <= grace) {
                allowed[0] = true;                // still the same jab
                return last;
            }
            if (!enforce) {
                allowed[0] = true;                // not in combat: vanilla rules, but keep the timer honest
                return now;
            }
            return last;                          // too soon, refused
        });
        return allowed[0];
    }

    private static boolean isLungeSpear(ItemStack item) {
        return item != null
                && item.getType().name().endsWith("_SPEAR")
                && item.containsEnchantment(Enchantment.LUNGE);
    }

    /** Called right before the held item changes, so the old spear's speed doesn't leak onto the next item. */
    public void onHandChange(Player player) {
        if (lungeCooldown <= 0 || !isTagged(player)) return;
        removeLunge(player);
        player.getScheduler().runDelayed(plugin, st -> refreshLunge(player), null, 1L);
    }

    // ----------------------------------------------------------- death / quit

    /**
     * Runs early in the death event (before HeadDrop and other plugins read the killer).
     * If the player dies while tagged from something that isn't a player (fall, lava,
     * void, mobs...), the last player who hit them gets the kill.
     */
    public void creditKill(Player dead) {
        if (!killCredit) return;
        if (dead.getKiller() != null) return; // a player already killed them

        Tag tag = tags.get(dead.getUniqueId());
        if (tag == null || tag.expiresAt <= System.currentTimeMillis()) return; // timer ran out
        UUID creditId = tag.lastHitBy;
        if (creditId == null) return;

        Player killer = plugin.getServer().getPlayer(creditId);
        if (killer == null || !killer.isOnline() || killer.equals(dead)) return;
        dead.setKiller(killer);
    }

    /** Called when a player dies: clears their tag and their opponents' tags that pointed at them. */
    public void handleDeath(Player dead) {
        Tag tag = tags.get(dead.getUniqueId());
        Set<UUID> others = new HashSet<>();
        if (tag != null) {
            if (tag.opponent != null) others.add(tag.opponent);
            if (tag.lastHitBy != null) others.add(tag.lastHitBy);
        }
        untag(dead.getUniqueId(), false);

        for (UUID otherId : others) {
            Tag other = tags.get(otherId);
            if (other != null && dead.getUniqueId().equals(other.opponent)) {
                untag(otherId, true);
            }
        }
    }

    /** Called when a player leaves. Kills them if they were in combat. */
    public void handleLogout(Player player, boolean kicked) {
        lungeGate.remove(player.getUniqueId());
        Tag tag = tags.get(player.getUniqueId());
        boolean wasTagged = tag != null && tag.expiresAt > System.currentTimeMillis();
        UUID opponentId = tag == null ? null : (tag.lastHitBy != null ? tag.lastHitBy : tag.opponent);
        untag(player.getUniqueId(), false);

        if (!wasTagged || !killOnLogout) return;
        // Don't punish admin kicks or the server shutting down.
        if (kicked || plugin.getServer().isStopping()) return;
        if (player.isDead()) return;

        if (broadcastLogout) {
            plugin.getServer().broadcast(plugin.msg("logout-broadcast", "%player%", player.getName()));
        }

        Player attacker = opponentId == null ? null : plugin.getServer().getPlayer(opponentId);

        // Damaging "as" the opponent makes this a real PvP kill: the death message,
        // getKiller() and HeadDrop's pvp mode all see the opponent as the killer.
        if (attacker != null && attacker.isOnline()) {
            try {
                player.damage(10_000.0, attacker);
            } catch (Throwable ignored) {
                // fall through to the plain kill below
            }
        }
        if (!player.isDead()) {
            // totem popped or the damage was cancelled: still make sure the opponent gets credit
            if (attacker != null && attacker.isOnline()) player.setKiller(attacker);
            player.setHealth(0.0);
        }
    }

    public void shutdown() {
        lungeGate.clear();
        for (UUID id : Set.copyOf(tags.keySet())) {
            untag(id, false);
        }
    }

    // ---------------------------------------------------------------- helpers

    private void runOn(Player player, Runnable action) {
        if (plugin.getServer().isOwnedByCurrentRegion(player)) {
            action.run();
        } else {
            player.getScheduler().run(plugin, st -> action.run(), null);
        }
    }
}
