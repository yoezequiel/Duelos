package dev.duelos;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Grupos de jugadores que entran juntos a un duelo todos contra todos. */
final class PartyManager {
    static final class Party {
        UUID leader;
        final LinkedHashSet<UUID> members = new LinkedHashSet<>();
        Party(UUID leader) { this.leader = leader; members.add(leader); }
    }

    private final Duelos plugin;
    private final Map<UUID, Party> byPlayer = new HashMap<>();
    /** invitado -> (líder -> vence) */
    private final Map<UUID, LinkedHashMap<UUID, Long>> invites = new HashMap<>();

    PartyManager(Duelos plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::expire, 20L, 20L);
    }

    private Lang lang() { return plugin.lang(); }

    Party of(UUID id) { return byPlayer.get(id); }

    int maxSize() { return Math.max(2, plugin.getConfig().getInt("party-max-size", 10)); }

    private static String name(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? p.getName() : String.valueOf(Bukkit.getOfflinePlayer(id).getName());
    }

    void tell(Party party, String key, Object... kv) {
        for (UUID id : party.members) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) lang().send(p, key, kv);
        }
    }

    Party create(Player p) {
        Party cur = of(p.getUniqueId());
        if (cur != null) { lang().send(p, "party-already"); return null; }
        Party party = new Party(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        lang().send(p, "party-created");
        return party;
    }

    void invite(Player leader, Player target) {
        if (target == null) { lang().send(leader, "not-found"); return; }
        if (target.equals(leader)) { lang().send(leader, "self"); return; }
        Party party = of(leader.getUniqueId());
        if (party == null) party = create(leader);
        if (party == null) return;
        if (!party.leader.equals(leader.getUniqueId())) { lang().send(leader, "party-not-leader"); return; }
        if (party.members.size() >= maxSize()) { lang().send(leader, "party-full", "max", maxSize()); return; }
        if (of(target.getUniqueId()) != null) { lang().send(leader, "party-target-in-party", "player", target.getName()); return; }
        int timeout = Math.max(10, plugin.getConfig().getInt("request-timeout", 60));
        invites.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                .put(leader.getUniqueId(), System.currentTimeMillis() + timeout * 1000L);
        lang().send(leader, "party-invite-sent", "player", target.getName());
        Component accept = lang().get("button-accept")
                .hoverEvent(HoverEvent.showText(lang().get("party-hover-accept")))
                .clickEvent(ClickEvent.runCommand("/party aceptar " + leader.getName()));
        Component deny = lang().get("button-deny")
                .hoverEvent(HoverEvent.showText(lang().get("party-hover-deny")))
                .clickEvent(ClickEvent.runCommand("/party rechazar " + leader.getName()));
        target.sendMessage(Component.empty());
        lang().send(target, "party-invite-received", "player", leader.getName(), "count", party.members.size());
        target.sendMessage(Component.text("   ").append(accept).append(Component.text("   ")).append(deny));
        target.sendMessage(Component.text("   ").append(lang().get("party-invite-hint", "player", leader.getName(), "seconds", timeout)));
        target.sendMessage(Component.empty());
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
    }

    /** name == null: la invitación más reciente. */
    private UUID takeInvite(Player p, String name) {
        LinkedHashMap<UUID, Long> m = invites.get(p.getUniqueId());
        if (m == null || m.isEmpty()) return null;
        UUID found = null;
        for (UUID leader : m.keySet()) if (name == null || name(leader).equalsIgnoreCase(name)) found = leader;
        if (found != null) m.remove(found);
        if (m.isEmpty()) invites.remove(p.getUniqueId());
        return found;
    }

    void accept(Player p, String name) {
        UUID leaderId = takeInvite(p, name);
        if (leaderId == null) { lang().send(p, "party-no-invites"); return; }
        if (of(p.getUniqueId()) != null) { lang().send(p, "party-already"); return; }
        Party party = of(leaderId);
        if (party == null || !party.leader.equals(leaderId)) { lang().send(p, "party-gone"); return; }
        if (party.members.size() >= maxSize()) { lang().send(p, "party-full", "max", maxSize()); return; }
        party.members.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        invites.remove(p.getUniqueId());
        tell(party, "party-joined", "player", p.getName(), "count", party.members.size(), "max", maxSize());
    }

    void deny(Player p, String name) {
        UUID leaderId = takeInvite(p, name);
        if (leaderId == null) { lang().send(p, "party-no-invites"); return; }
        lang().send(p, "party-denied-target", "player", name(leaderId));
        Player l = Bukkit.getPlayer(leaderId);
        if (l != null) lang().send(l, "party-denied-leader", "player", p.getName());
    }

    void leave(Player p) {
        Party party = of(p.getUniqueId());
        if (party == null) { lang().send(p, "party-none"); return; }
        remove(party, p.getUniqueId());
        lang().send(p, "party-you-left");
        tell(party, "party-member-left", "player", p.getName());
    }

    void kick(Player leader, String targetName) {
        Party party = of(leader.getUniqueId());
        if (party == null) { lang().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { lang().send(leader, "party-not-leader"); return; }
        UUID target = null;
        for (UUID id : party.members) if (name(id).equalsIgnoreCase(targetName)) target = id;
        if (target == null || target.equals(leader.getUniqueId())) { lang().send(leader, "party-not-member", "player", targetName); return; }
        remove(party, target);
        Player t = Bukkit.getPlayer(target);
        if (t != null) lang().send(t, "party-kicked");
        tell(party, "party-member-kicked", "player", name(target));
    }

    void disband(Player leader) {
        Party party = of(leader.getUniqueId());
        if (party == null) { lang().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { lang().send(leader, "party-not-leader"); return; }
        tell(party, "party-disbanded");
        for (UUID id : new ArrayList<>(party.members)) byPlayer.remove(id);
        party.members.clear();
    }

    private void remove(Party party, UUID id) {
        party.members.remove(id);
        byPlayer.remove(id);
        if (party.members.isEmpty()) return;
        if (party.leader.equals(id)) {
            party.leader = party.members.iterator().next();
            tell(party, "party-new-leader", "player", name(party.leader));
        }
    }

    void info(Player p) {
        Party party = of(p.getUniqueId());
        if (party == null) { lang().send(p, "party-help"); return; }
        lang().send(p, "party-info-header", "count", party.members.size(), "max", maxSize());
        for (UUID id : party.members) {
            Player m = Bukkit.getPlayer(id);
            String state = m == null ? "party-state-offline" : plugin.duels().inDuel(m) ? "party-state-duel" : "party-state-ready";
            p.sendMessage(lang().get("party-info-line", "player", name(id),
                    "role", id.equals(party.leader) ? lang().get("party-role-leader") : Component.empty(),
                    "state", lang().get(state)));
        }
    }

    /** El líder abre el menú de kits; al elegir, entran todos. */
    void openStart(Player leader) {
        List<Player> ready = check(leader);
        if (ready != null) plugin.menus().partyKits(leader);
    }

    /** null si no se puede empezar (ya avisa el motivo). */
    List<Player> check(Player leader) {
        Party party = of(leader.getUniqueId());
        if (party == null) { lang().send(leader, "party-none"); return null; }
        if (!party.leader.equals(leader.getUniqueId())) { lang().send(leader, "party-not-leader"); return null; }
        List<Player> ready = new ArrayList<>();
        for (UUID id : party.members) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            if (plugin.duels().inDuel(m) || plugin.duels().spectating(id) != null || plugin.arenas().isArenaWorld(m.getWorld()) || m.isDead()) {
                lang().send(leader, "party-member-busy", "player", m.getName());
                return null;
            }
            ready.add(m);
        }
        if (ready.size() < 2) { lang().send(leader, "party-too-small"); return null; }
        return ready;
    }

    void start(Player leader, Kit kit) {
        List<Player> ready = check(leader);
        if (ready == null) return;
        // el líder primero
        ready.remove(leader);
        ready.add(0, leader);
        Party party = of(leader.getUniqueId());
        if (!plugin.duels().startParty(ready, kit)) return;
        tell(party, "party-starting", "kit", kit.displayName(), "count", ready.size());
    }

    void onQuit(Player p) {
        invites.remove(p.getUniqueId());
        Party party = of(p.getUniqueId());
        if (party == null) return;
        remove(party, p.getUniqueId());
        tell(party, "party-member-left", "player", p.getName());
    }

    List<String> invitesFor(UUID id) {
        List<String> out = new ArrayList<>();
        LinkedHashMap<UUID, Long> m = invites.get(id);
        if (m != null) for (UUID l : m.keySet()) out.add(name(l));
        return out;
    }

    List<String> memberNames(UUID id) {
        List<String> out = new ArrayList<>();
        Party party = of(id);
        if (party != null) for (UUID m : party.members) if (!m.equals(id)) out.add(name(m));
        return out;
    }

    private void expire() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, LinkedHashMap<UUID, Long>>> it = invites.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, LinkedHashMap<UUID, Long>> e = it.next();
            e.getValue().values().removeIf(t -> t < now);
            if (e.getValue().isEmpty()) it.remove();
        }
    }
}
