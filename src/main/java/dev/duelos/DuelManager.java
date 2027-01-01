package dev.duelos;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Solicitudes, inicio, combate y final de los duelos. */
final class DuelManager {
    record Request(UUID sender, String senderName, String kit, long expires) {}

    private final Duelos plugin;
    private final Map<UUID, Duel> byPlayer = new HashMap<>();
    /** destinatario -> (remitente -> solicitud), en orden de llegada */
    private final Map<UUID, LinkedHashMap<UUID, Request>> requests = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();
    /** Jugadores a los que el propio plugin está teletransportando. */
    private final Set<UUID> moving = new HashSet<>();
    /** espectador -> duelo que mira */
    private final Map<UUID, Duel> spectators = new HashMap<>();

    DuelManager(Duelos plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::expireRequests, 20L, 20L);
    }

    Duel duelOf(UUID id) { return byPlayer.get(id); }

    boolean inDuel(Player p) { return byPlayer.containsKey(p.getUniqueId()); }

    boolean isMoving(UUID id) { return moving.contains(id); }

    int activeDuels() { return liveDuels().size(); }

    /** Duelos en curso, sin repetir y sin los que ya están terminando. */
    List<Duel> liveDuels() {
        List<Duel> l = new ArrayList<>();
        for (Duel d : new java.util.LinkedHashSet<>(byPlayer.values())) if (d.state != Duel.State.ENDING) l.add(d);
        return l;
    }

    Duel spectating(UUID id) { return spectators.get(id); }

    void spectate(Player p, Player target) {
        if (target == null) { lang().send(p, "not-found"); return; }
        Duel d = duelOf(target.getUniqueId());
        if (d == null || d.state == Duel.State.ENDING) { lang().send(p, "spectate-not-in-duel", "player", target.getName()); return; }
        if (inDuel(p)) { lang().send(p, "already-in-duel"); return; }
        Duel current = spectators.get(p.getUniqueId());
        if (current == null) {
            if (plugin.arenas().isArenaWorld(p.getWorld())) { lang().send(p, "already-in-duel"); return; }
            try {
                Snapshot.save(plugin, p);
            } catch (Exception ex) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "No se pudo guardar el inventario del espectador", ex);
                Snapshot.file(plugin, p.getUniqueId()).delete();
                lang().send(p, "no-arena");
                return;
            }
        }
        spectators.put(p.getUniqueId(), d);
        Location spot = d.slot.center().clone().add(0.5, 8, 0.5);
        spot.setPitch(50);
        teleport(p, spot);
        p.setGameMode(GameMode.SPECTATOR);
        if (d.party) lang().send(p, "spectate-start-party", "player", d.nameA, "count", d.names.size(), "kit", d.kit.displayName());
        else lang().send(p, "spectate-start", "a", d.nameA, "b", d.nameB, "kit", d.kit.displayName());
    }

    /** Devuelve al espectador a donde estaba, con su inventario. */
    void stopSpectating(Player p, String messageKey) {
        if (spectators.remove(p.getUniqueId()) == null) return;
        if (messageKey != null) lang().send(p, messageKey);
        if (!p.isDead()) giveBack(p);
    }

    private void releaseSpectators(Duel d) {
        for (Map.Entry<UUID, Duel> e : new ArrayList<>(spectators.entrySet())) {
            if (e.getValue() != d) continue;
            Player s = Bukkit.getPlayer(e.getKey());
            if (s != null) stopSpectating(s, "spectate-ended");
            else spectators.remove(e.getKey());
        }
    }

    List<Request> requestsFor(UUID target) {
        LinkedHashMap<UUID, Request> m = requests.get(target);
        return m == null ? List.of() : new ArrayList<>(m.values());
    }

    private Lang lang() { return plugin.lang(); }

    /** Comprueba que se pueda retar, antes de abrir el menú de kits. */
    boolean canChallenge(Player sender, Player target) {
        if (target == null) { lang().send(sender, "not-found"); return false; }
        if (target.equals(sender)) { lang().send(sender, "self"); return false; }
        if (inDuel(sender) || plugin.arenas().isArenaWorld(sender.getWorld())) { lang().send(sender, "already-in-duel"); return false; }
        if (inDuel(target) || plugin.arenas().isArenaWorld(target.getWorld())) { lang().send(sender, "target-in-duel", "player", target.getName()); return false; }
        LinkedHashMap<UUID, Request> pending = requests.get(target.getUniqueId());
        if (pending != null && pending.containsKey(sender.getUniqueId())) { lang().send(sender, "already-sent", "player", target.getName()); return false; }
        long wait = cooldown.getOrDefault(sender.getUniqueId(), 0L) - System.currentTimeMillis();
        if (wait > 0 && !sender.hasPermission("duelos.admin")) {
            lang().send(sender, "cooldown", "seconds", (wait + 999) / 1000);
            return false;
        }
        return true;
    }

    void request(Player sender, Player target, Kit kit) {
        if (!canChallenge(sender, target)) return;
        int timeout = Math.max(10, plugin.getConfig().getInt("request-timeout", 60));
        requests.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                .put(sender.getUniqueId(), new Request(sender.getUniqueId(), sender.getName(), kit.id, System.currentTimeMillis() + timeout * 1000L));
        cooldown.put(sender.getUniqueId(), System.currentTimeMillis() + plugin.getConfig().getInt("request-cooldown", 5) * 1000L);

        lang().send(sender, "request-sent", "player", target.getName(), "kit", kit.displayName());
        Component accept = lang().get("button-accept")
                .hoverEvent(HoverEvent.showText(lang().get("hover-accept")))
                .clickEvent(ClickEvent.runCommand("/duel aceptar " + sender.getName()));
        Component deny = lang().get("button-deny")
                .hoverEvent(HoverEvent.showText(lang().get("hover-deny")))
                .clickEvent(ClickEvent.runCommand("/duel rechazar " + sender.getName()));
        target.sendMessage(Component.empty());
        lang().send(target, "request-received", "player", sender.getName(), "kit", kit.displayName());
        target.sendMessage(Component.text("   ").append(accept).append(Component.text("   ")).append(deny));
        target.sendMessage(Component.text("   ").append(lang().get("request-hint", "player", sender.getName(), "seconds", timeout)));
        target.sendMessage(Component.empty());
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
    }

    /** name == null: la solicitud más reciente. */
    void accept(Player target, String name) {
        Request r = take(target, name);
        if (r == null) { lang().send(target, "no-requests"); return; }
        Player sender = Bukkit.getPlayer(r.sender());
        if (sender == null) { lang().send(target, "not-found"); return; }
        if (inDuel(target) || plugin.arenas().isArenaWorld(target.getWorld())) { lang().send(target, "already-in-duel"); return; }
        if (inDuel(sender) || plugin.arenas().isArenaWorld(sender.getWorld())) { lang().send(target, "target-in-duel", "player", sender.getName()); return; }
        Kit kit = plugin.kit(r.kit());
        if (kit == null) { lang().send(target, "kit-unavailable"); return; }
        start(sender, target, kit);
    }

    void deny(Player target, String name) {
        Request r = take(target, name);
        if (r == null) { lang().send(target, "no-requests"); return; }
        lang().send(target, "request-denied-target", "player", r.senderName());
        Player sender = Bukkit.getPlayer(r.sender());
        if (sender != null) lang().send(sender, "request-denied-sender", "player", target.getName());
    }

    private Request take(Player target, String name) {
        LinkedHashMap<UUID, Request> m = requests.get(target.getUniqueId());
        if (m == null || m.isEmpty()) return null;
        Request found = null;
        if (name == null) {
            for (Request r : m.values()) found = r; // la última que llegó
        } else {
            for (Request r : m.values()) if (r.senderName().equalsIgnoreCase(name)) found = r;
        }
        if (found != null) m.remove(found.sender());
        if (m.isEmpty()) requests.remove(target.getUniqueId());
        return found;
    }

    private void expireRequests() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, LinkedHashMap<UUID, Request>>> it = requests.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, LinkedHashMap<UUID, Request>> e = it.next();
            Player target = Bukkit.getPlayer(e.getKey());
            for (Iterator<Request> ri = e.getValue().values().iterator(); ri.hasNext(); ) {
                Request r = ri.next();
                Player sender = Bukkit.getPlayer(r.sender());
                if (now < r.expires() && target != null && sender != null) continue;
                ri.remove();
                if (sender != null) lang().send(sender, "request-expired-sender", "player", target != null ? target.getName() : "?");
                if (target != null) lang().send(target, "request-expired-target", "player", r.senderName());
            }
            if (e.getValue().isEmpty()) it.remove();
        }
    }

    // ---------------------------------------------------------------- inicio

    private void start(Player a, Player b, Kit kit) {
        if (a.isDead() || b.isDead()) return;
        ArenaManager.Slot slot = plugin.arenas().acquire(kit.arena);
        if (slot == null) { lang().send(a, "no-arena"); lang().send(b, "no-arena"); return; }
        // primero la copia en disco de los dos; si falla, nadie pierde nada
        try {
            Snapshot.save(plugin, a);
            Snapshot.save(plugin, b);
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "No se pudo guardar el inventario antes del duelo", ex);
            Snapshot.file(plugin, a.getUniqueId()).delete();
            Snapshot.file(plugin, b.getUniqueId()).delete();
            plugin.arenas().release(slot);
            lang().send(a, "no-arena");
            lang().send(b, "no-arena");
            return;
        }
        requests.remove(a.getUniqueId());
        requests.remove(b.getUniqueId());

        Duel d = new Duel(a.getUniqueId(), a.getName(), b.getUniqueId(), b.getName(), kit, slot);
        byPlayer.put(d.a, d);
        byPlayer.put(d.b, d);
        enter(a, slot.spawnA(), kit);
        enter(b, slot.spawnB(), kit);

        d.seconds = Math.max(1, plugin.getConfig().getInt("countdown", 5));
        d.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(d), 0L, 20L);
        if (plugin.getConfig().getBoolean("show-opponent-health", true)) {
            d.hud = Bukkit.getScheduler().runTaskTimer(plugin, () -> hud(d), 5L, 5L);
        }
    }

    /** Todos contra todos. players: el primero es el líder. Devuelve false si no se pudo empezar. */
    boolean startParty(List<Player> players, Kit kit) {
        for (Player p : players) if (p.isDead() || inDuel(p) || plugin.arenas().isArenaWorld(p.getWorld())) return false;
        ArenaManager.Slot slot = plugin.arenas().acquire(kit.arena);
        if (slot == null) { for (Player p : players) lang().send(p, "no-arena"); return false; }
        List<Player> saved = new ArrayList<>();
        try {
            for (Player p : players) { Snapshot.save(plugin, p); saved.add(p); }
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "No se pudo guardar el inventario antes de la party", ex);
            for (Player p : saved) Snapshot.file(plugin, p.getUniqueId()).delete();
            plugin.arenas().release(slot);
            for (Player p : players) lang().send(p, "no-arena");
            return false;
        }
        LinkedHashMap<UUID, String> names = new LinkedHashMap<>();
        for (Player p : players) {
            names.put(p.getUniqueId(), p.getName());
            requests.remove(p.getUniqueId());
        }
        Duel d = Duel.party(names, kit, slot);
        for (UUID id : d.names.keySet()) byPlayer.put(id, d);
        for (int i = 0; i < players.size(); i++) enter(players.get(i), slot.spawn(i, players.size()), kit);
        d.seconds = Math.max(1, plugin.getConfig().getInt("countdown", 5));
        d.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(d), 0L, 20L);
        if (plugin.getConfig().getBoolean("show-opponent-health", true)) {
            d.hud = Bukkit.getScheduler().runTaskTimer(plugin, () -> hud(d), 5L, 5L);
        }
        return true;
    }

    private void enter(Player p, Location spawn, Kit kit) {
        teleport(p, spawn);
        Snapshot.prepare(p);
        kit.give(p);
        p.updateInventory();
    }

    void teleport(Player p, Location to) {
        moving.add(p.getUniqueId());
        try {
            p.teleport(to);
        } finally {
            moving.remove(p.getUniqueId());
        }
    }

    private void tick(Duel d) {
        if (d.party) { tickParty(d); return; }
        Player a = Bukkit.getPlayer(d.a), b = Bukkit.getPlayer(d.b);
        if (a == null || b == null) return; // la salida la gestiona onQuit
        if (d.state == Duel.State.COUNTDOWN) {
            if (d.seconds > 0) {
                Title t = title(lang().get("countdown-title", "seconds", d.seconds), lang().get("countdown-subtitle", "kit", d.kit.displayName()), 0, 25, 0);
                for (Player p : List.of(a, b)) {
                    p.showTitle(t);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.8f + 0.1f * (5 - Math.min(5, d.seconds)));
                }
                d.seconds--;
                return;
            }
            d.state = Duel.State.FIGHT;
            a.showTitle(title(lang().get("start-title"), lang().get("start-subtitle", "player", b.getName()), 0, 30, 10));
            b.showTitle(title(lang().get("start-title"), lang().get("start-subtitle", "player", a.getName()), 0, 30, 10));
            for (Player p : List.of(a, b)) p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 0.9f);
            int max = plugin.getConfig().getInt("max-duration", 300);
            d.seconds = max <= 0 ? -1 : max;
            return;
        }
        if (d.state == Duel.State.FIGHT && d.seconds > 0) {
            d.seconds--;
            if (d.seconds == 60 || d.seconds == 30 || d.seconds == 10) {
                for (Player p : List.of(a, b)) lang().send(p, "time-warning", "seconds", d.seconds);
            }
            if (d.seconds == 0) end(d, null);
        }
    }

    private void tickParty(Duel d) {
        List<Player> all = online(d);
        if (d.state == Duel.State.COUNTDOWN) {
            if (d.seconds > 0) {
                Title t = title(lang().get("countdown-title", "seconds", d.seconds),
                        lang().get("party-countdown-subtitle", "kit", d.kit.displayName(), "count", d.names.size()), 0, 25, 0);
                for (Player p : all) {
                    p.showTitle(t);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.8f + 0.1f * (5 - Math.min(5, d.seconds)));
                }
                d.seconds--;
                return;
            }
            d.state = Duel.State.FIGHT;
            Title t = title(lang().get("start-title"), lang().get("party-start-subtitle", "count", d.alive.size()), 0, 30, 10);
            for (Player p : all) {
                p.showTitle(t);
                p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 0.9f);
            }
            int max = plugin.getConfig().getInt("party-max-duration", 600);
            d.seconds = max <= 0 ? -1 : max;
            return;
        }
        if (d.state == Duel.State.FIGHT && d.seconds > 0) {
            d.seconds--;
            if (d.seconds == 60 || d.seconds == 30 || d.seconds == 10) for (Player p : all) lang().send(p, "time-warning", "seconds", d.seconds);
            if (d.seconds == 0) end(d, null);
        }
    }

    /** Vida del rival en la barra de acción, para los dos jugadores. */
    private void hud(Duel d) {
        if (d.state != Duel.State.FIGHT) return;
        if (d.party) {
            Component line = lang().get("hud-party", "count", d.alive.size());
            for (Player p : online(d)) p.sendActionBar(line);
            return;
        }
        Player a = Bukkit.getPlayer(d.a), b = Bukkit.getPlayer(d.b);
        if (a == null || b == null) return;
        a.sendActionBar(healthLine(b));
        b.sendActionBar(healthLine(a));
    }

    private Component healthLine(Player rival) {
        double max = Math.max(1, Snapshot.maxHealth(rival));
        double hp = Math.max(0, Math.min(max, rival.getHealth() + rival.getAbsorptionAmount()));
        double ratio = Math.min(1, rival.getHealth() / max);
        int full = (int) Math.round(ratio * 10);
        String color = ratio > 0.6 ? "<green>" : ratio > 0.3 ? "<yellow>" : "<red>";
        String bar = color + "▮".repeat(full) + "<dark_gray>" + "▮".repeat(10 - full);
        return lang().get("hud-opponent", "player", rival.getName(), "bar", Lang.parse(bar),
                "hearts", String.format(Locale.ROOT, "%.1f", hp / 2.0), "max", String.format(Locale.ROOT, "%.0f", max / 2.0));
    }

    private static void stopHud(Duel d) {
        if (d.hud != null) d.hud.cancel();
    }

    private static Title title(Component main, Component sub, int in, int stay, int out) {
        return Title.title(main, sub, Title.Times.times(Duration.ofMillis(in * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(out * 50L)));
    }

    // ---------------------------------------------------------------- final

    /** Alguien cayó: en 1v1 termina el duelo; en party queda mirando hasta que haya un ganador. */
    void eliminate(Duel d, UUID victim) {
        if (d.state == Duel.State.ENDING) return;
        if (!d.party) { end(d, d.opponent(victim)); return; }
        if (!d.alive.remove(victim)) return;
        plugin.stats().party(victim, d.name(victim), false);
        Player v = byPlayer.get(victim) == d ? Bukkit.getPlayer(victim) : null; // si se fue, nada
        if (v != null) {
            v.setGameMode(GameMode.SPECTATOR);
            v.showTitle(title(lang().get("party-out-title"), lang().get("party-out-subtitle", "count", d.alive.size()), 5, 50, 15));
            v.playSound(v.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1f);
        }
        for (Player p : online(d)) lang().send(p, "party-eliminated", "player", d.name(victim), "count", d.alive.size());
        if (d.alive.size() <= 1) end(d, d.alive.isEmpty() ? null : d.alive.iterator().next());
    }

    /** winner == null: empate. */
    void end(Duel d, UUID winner) {
        if (d.state == Duel.State.ENDING) return;
        if (d.party) { endParty(d, winner); return; }
        d.state = Duel.State.ENDING;
        if (d.task != null) d.task.cancel();
        stopHud(d);
        Player a = Bukkit.getPlayer(d.a), b = Bukkit.getPlayer(d.b);
        Stats stats = plugin.stats();
        boolean broadcast = plugin.getConfig().getBoolean("broadcast-results", true);

        if (winner == null) {
            stats.draw(d.a, d.nameA);
            stats.draw(d.b, d.nameB);
            Title t = title(lang().get("draw-title"), lang().get("draw-subtitle"), 5, 50, 15);
            for (Player p : online(a, b)) p.showTitle(t);
            if (broadcast) broadcast(lang().get("broadcast-draw", "a", d.nameA, "b", d.nameB, "kit", d.kit.displayName()));
        } else {
            UUID loser = d.opponent(winner);
            stats.win(winner, d.name(winner), d.kit.id);
            stats.loss(loser, d.name(loser));
            Player w = Bukkit.getPlayer(winner), l = Bukkit.getPlayer(loser);
            String hearts = w == null ? "?" : String.format(Locale.ROOT, "%.1f", w.getHealth() / 2.0);
            if (w != null) {
                w.showTitle(title(lang().get("win-title"), lang().get("win-subtitle", "player", d.name(loser)), 5, 60, 15));
                w.playSound(w.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                firework(w.getLocation());
            }
            if (l != null) {
                l.showTitle(title(lang().get("lose-title"), lang().get("lose-subtitle", "player", d.name(winner)), 5, 60, 15));
                l.playSound(l.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1f);
                l.setGameMode(GameMode.SPECTATOR); // queda mirando, sin morir de verdad
            }
            if (broadcast) broadcast(lang().get("broadcast-win", "winner", d.name(winner), "loser", d.name(loser),
                    "kit", d.kit.displayName(), "hearts", hearts));
        }
        long delay = Math.max(1, plugin.getConfig().getInt("return-delay", 4)) * 20L;
        Bukkit.getScheduler().runTaskLater(plugin, () -> finish(d, null), delay);
    }

    private void endParty(Duel d, UUID winner) {
        d.state = Duel.State.ENDING;
        if (d.task != null) d.task.cancel();
        stopHud(d);
        boolean broadcast = plugin.getConfig().getBoolean("broadcast-results", true);
        // los que quedaban en pie (empate por tiempo) cuentan como jugada sin victoria
        for (UUID id : d.alive) if (!id.equals(winner)) plugin.stats().party(id, d.name(id), false);
        if (winner == null) {
            Title t = title(lang().get("draw-title"), lang().get("draw-subtitle"), 5, 50, 15);
            for (Player p : online(d)) p.showTitle(t);
            if (broadcast) broadcast(lang().get("broadcast-party-draw", "player", d.nameA, "count", d.names.size(), "kit", d.kit.displayName()));
        } else {
            plugin.stats().party(winner, d.name(winner), true);
            Player w = Bukkit.getPlayer(winner);
            String hearts = w == null ? "?" : String.format(Locale.ROOT, "%.1f", w.getHealth() / 2.0);
            Title others = title(lang().get("party-end-title", "player", d.name(winner)), lang().get("party-end-subtitle"), 5, 60, 15);
            for (Player p : online(d)) {
                if (p.getUniqueId().equals(winner)) continue;
                p.showTitle(others);
            }
            if (w != null) {
                w.showTitle(title(lang().get("win-title"), lang().get("party-win-subtitle", "count", d.names.size() - 1), 5, 60, 15));
                w.playSound(w.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                firework(w.getLocation());
            }
            if (broadcast) broadcast(lang().get("broadcast-party-win", "winner", d.name(winner), "count", d.names.size(),
                    "kit", d.kit.displayName(), "hearts", hearts));
        }
        long delay = Math.max(1, plugin.getConfig().getInt("return-delay", 4)) * 20L;
        Bukkit.getScheduler().runTaskLater(plugin, () -> finish(d, null), delay);
    }

    /** Sale de la party en curso: si seguía en pie, cuenta como eliminado. Vuelve a survival ya. */
    private void leaveParty(Duel d, Player p) {
        UUID id = p.getUniqueId();
        boolean wasAlive = d.alive.contains(id);
        if (wasAlive) {
            for (Player x : online(d)) lang().send(x, "forfeit", "player", p.getName());
            eliminate(d, id);
        }
        if (d.state == Duel.State.ENDING && byPlayer.get(id) != d) return; // ya devuelto
        if (byPlayer.remove(id, d)) {
            if (!p.isDead()) giveBack(p);
        }
    }

    /** Se rinde: cuenta como derrota. */
    void forfeit(Player p) {
        if (spectators.containsKey(p.getUniqueId())) { stopSpectating(p, "spectate-left"); return; }
        Duel d = duelOf(p.getUniqueId());
        if (d == null) { lang().send(p, "not-in-duel"); return; }
        if (d.state == Duel.State.ENDING) return;
        if (d.party) { leaveParty(d, p); return; }
        for (Player x : online(Bukkit.getPlayer(d.a), Bukkit.getPlayer(d.b))) lang().send(x, "forfeit", "player", p.getName());
        end(d, d.opponent(p.getUniqueId()));
    }

    /** Termina sin resultado y devuelve a los dos a survival. */
    void cancel(Duel d, UUID skip, String reasonKey, Object... kv) {
        if (d.task != null) d.task.cancel();
        stopHud(d);
        d.state = Duel.State.ENDING;
        for (Player p : online(d)) if (!p.getUniqueId().equals(skip)) lang().send(p, reasonKey, kv);
        finish(d, skip);
    }

    private void finish(Duel d, UUID skip) {
        if (d.released) return; // ya terminado
        d.released = true;
        for (UUID id : d.players()) {
            if (!byPlayer.remove(id, d)) continue; // ya había salido
            if (id.equals(skip)) continue;
            Player p = Bukkit.getPlayer(id);
            // si está desconectado o muerto, se le devuelve todo al entrar o reaparecer
            if (p != null && !p.isDead()) giveBack(p);
        }
        releaseSpectators(d);
        plugin.arenas().release(d.slot);
    }

    void giveBack(Player p) {
        moving.add(p.getUniqueId());
        try {
            if (Snapshot.restore(plugin, p)) lang().send(p, "returned");
        } finally {
            moving.remove(p.getUniqueId());
        }
    }

    void onQuit(Player p) {
        spectators.remove(p.getUniqueId()); // su copia queda en disco y se le devuelve al volver
        Duel d = duelOf(p.getUniqueId());
        LinkedHashMap<UUID, Request> mine = requests.remove(p.getUniqueId());
        if (mine != null) mine.clear();
        if (d == null) return;
        if (d.party) {
            // su copia queda en disco y se le devuelve al volver; la party sigue sin él
            byPlayer.remove(p.getUniqueId(), d);
            if (d.state != Duel.State.ENDING && d.alive.contains(p.getUniqueId())) {
                for (Player x : online(d)) lang().send(x, "party-left", "player", p.getName());
                eliminate(d, p.getUniqueId());
            }
            if (online(d).isEmpty() && d.state != Duel.State.ENDING) cancel(d, null, "cancelled-admin");
            return;
        }
        if (d.state != Duel.State.ENDING && plugin.getConfig().getBoolean("disconnect-counts-as-loss", false)) {
            UUID other = d.opponent(p.getUniqueId());
            plugin.stats().loss(p.getUniqueId(), p.getName());
            plugin.stats().win(other, d.name(other), d.kit.id);
        }
        // su copia queda en disco y se le devuelve al volver a entrar
        cancel(d, p.getUniqueId(), "cancelled-disconnect", "player", p.getName());
    }

    /** Al apagar el servidor o el plugin: todos vuelven a survival. */
    void shutdown() {
        for (Duel d : new HashSet<>(byPlayer.values())) {
            if (d.task != null) d.task.cancel();
        stopHud(d);
            d.state = Duel.State.ENDING;
            finish(d, null);
        }
        for (UUID id : new ArrayList<>(spectators.keySet())) {
            Player s = Bukkit.getPlayer(id);
            if (s != null) stopSpectating(s, null);
        }
        spectators.clear();
        requests.clear();
    }

    /** Los del duelo que siguen conectados y dentro de él. */
    private List<Player> online(Duel d) {
        List<Player> l = new ArrayList<>();
        for (UUID id : d.players()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && byPlayer.get(id) == d) l.add(p);
        }
        return l;
    }

    private static List<Player> online(Player a, Player b) {
        List<Player> l = new ArrayList<>(2);
        if (a != null) l.add(a);
        if (b != null) l.add(b);
        return l;
    }

    private void broadcast(Component c) {
        Component msg = lang().get("prefix").append(c);
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(msg);
        Bukkit.getConsoleSender().sendMessage(msg);
    }

    private void firework(Location at) {
        if (at.getWorld() == null) return;
        Firework fw = at.getWorld().spawn(at.clone().add(0, 1, 0), Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                .withColor(Color.fromRGB(0xF9D423), Color.fromRGB(0xFF4E50)).withFade(Color.WHITE).trail(true).build());
        meta.setPower(0);
        fw.setFireworkMeta(meta);
    }
}
