package dev.duelos;

import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

final class DuelListener implements Listener {
    private final Duelos plugin;

    DuelListener(Duelos plugin) { this.plugin = plugin; }

    private DuelManager duels() { return plugin.duels(); }

    // ---------------------------------------------------------------- menús

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (e.getWhoClicked() instanceof Player p && e.getClickedInventory() == e.getView().getTopInventory()) {
            menu.click(p, e.getRawSlot());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- comandos

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        boolean watching = duels().spectating(e.getPlayer().getUniqueId()) != null;
        if (!watching && !duels().inDuel(e.getPlayer())) return;
        String root = e.getMessage().substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0) root = root.substring(colon + 1);
        List<String> allowed = plugin.getConfig().getStringList("allowed-commands");
        for (String a : allowed) if (a.equalsIgnoreCase(root)) return;
        e.setCancelled(true);
        plugin.lang().send(e.getPlayer(), watching ? "spectate-command-blocked" : "command-blocked");
    }

    // ---------------------------------------------------------------- combate

    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    /** Va al final para corregir lo que hayan hecho otros plugins de protección dentro de la arena. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        Player attacker = e instanceof EntityDamageByEntityEvent be ? attacker(be.getDamager()) : null;
        Duel attackerDuel = attacker == null ? null : duels().duelOf(attacker.getUniqueId());

        if (!(e.getEntity() instanceof Player victim)) {
            // un duelista no puede herir nada que no sea su rival
            if (attackerDuel != null) e.setCancelled(true);
            return;
        }
        Duel d = duels().duelOf(victim.getUniqueId());
        if (d == null) {
            if (attackerDuel != null) e.setCancelled(true); // ni a gente de fuera
            return;
        }
        if (d.state != Duel.State.FIGHT) { e.setCancelled(true); return; }
        if (attacker != null) {
            if (attacker.equals(victim)) return; // por ejemplo, su propia flecha o mazo
            if (!d.has(attacker.getUniqueId())) { e.setCancelled(true); return; }
            e.setCancelled(false); // pvp permitido entre los dos aunque otra protección lo bloquee
        }
        if (e.isCancelled()) return;
        if (e.getFinalDamage() >= victim.getHealth() && !holdsTotem(victim)) {
            // nadie muere de verdad: sin pantalla de muerte, sin tumbas y sin objetos tirados
            e.setCancelled(true);
            victim.setHealth(Math.max(1, Snapshot.maxHealth(victim)));
            victim.setFireTicks(0);
            duels().eliminate(d, victim.getUniqueId());
        }
    }

    private static boolean holdsTotem(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand(), off = p.getInventory().getItemInOffHand();
        return main.getType() == Material.TOTEM_OF_UNDYING || off.getType() == Material.TOTEM_OF_UNDYING;
    }

    /** Por si algo lo mata igualmente: nada se cae y el duelo termina. Va primero, antes que los plugins de tumbas. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Duel d = duels().duelOf(p.getUniqueId());
        if (d == null && !plugin.arenas().isArenaWorld(p.getWorld())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.setKeepInventory(false);
        e.setKeepLevel(true);
        e.deathMessage(null);
        if (d != null) {
            if (d.state == Duel.State.ENDING) return;
            duels().eliminate(d, p.getUniqueId());
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (duels().inDuel(p) || !Snapshot.exists(plugin, p.getUniqueId())) return;
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline() && !duels().inDuel(p)) duels().giveBack(p); });
    }

    // ---------------------------------------------------------------- movimiento

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Duel watched = duels().spectating(e.getPlayer().getUniqueId());
        if (watched != null) {
            if (e.getTo() != null && !watched.slot.contains(e.getTo())) e.setTo(e.getFrom()); // no se aleja de la arena
            return;
        }
        Duel d = duels().duelOf(e.getPlayer().getUniqueId());
        if (d == null || e.getTo() == null) return;
        Location from = e.getFrom(), to = e.getTo();
        if (d.state == Duel.State.COUNTDOWN && (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY())) {
            Location stay = from.clone();
            stay.setYaw(to.getYaw());
            stay.setPitch(to.getPitch());
            e.setTo(stay);
            return;
        }
        if (!d.slot.contains(to)) {
            Location back = d.slot.center().clone().add(0.5, 0, 0.5);
            Bukkit.getScheduler().runTask(plugin, () -> duels().teleport(e.getPlayer(), back));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (duels().isMoving(p.getUniqueId()) || e.getTo() == null) return;
        Duel watched = duels().spectating(p.getUniqueId());
        if (watched != null) {
            if (!watched.slot.contains(e.getTo())) e.setCancelled(true); // ni a otros jugadores fuera de la arena
            return;
        }
        Duel d = duels().duelOf(p.getUniqueId());
        if (d != null) {
            // dentro de la arena valen perlas y similares; salir de ella, no
            if (!d.slot.contains(e.getTo())) e.setCancelled(true);
            return;
        }
        if (plugin.arenas().isArenaWorld(e.getTo().getWorld()) && !plugin.arenas().isArenaWorld(e.getFrom().getWorld())
                && !p.hasPermission("duelos.admin")) {
            e.setCancelled(true); // nadie entra a mirar con /tp o /tpa
        }
    }

    /** Los objetos del kit no deben dar logros de survival. */
    @EventHandler(ignoreCancelled = true)
    public void onAdvancement(PlayerAdvancementCriterionGrantEvent e) {
        if (duels().inDuel(e.getPlayer()) || plugin.arenas().isArenaWorld(e.getPlayer().getWorld())) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- objetos y bloques

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (duels().inDuel(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (plugin.arenas().isArenaWorld(e.getBlock().getWorld()) && !canBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (plugin.arenas().isArenaWorld(e.getBlock().getWorld()) && !canBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (plugin.arenas().isArenaWorld(e.getBlock().getWorld()) && !canBuild(e.getPlayer())) e.setCancelled(true);
    }

    private boolean canBuild(Player p) { return !duels().inDuel(p) && p.hasPermission("duelos.admin"); }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (plugin.arenas().isArenaWorld(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (plugin.arenas().isArenaWorld(e.getLocation().getWorld())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!plugin.arenas().isArenaWorld(e.getLocation().getWorld())) return;
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- conexión

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        duels().onQuit(e.getPlayer());
        plugin.parties().onQuit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || duels().inDuel(p)) return;
            if (Snapshot.exists(plugin, p.getUniqueId())) {
                if (!p.isDead()) duels().giveBack(p);
            } else if (plugin.arenas().isArenaWorld(p.getWorld()) && !p.hasPermission("duelos.admin")) {
                duels().teleport(p, Bukkit.getWorlds().get(0).getSpawnLocation());
            }
        });
    }
}
