package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** /duel, con subcomandos en español y en inglés. */
final class DuelCommand implements TabExecutor {
    private static final List<String> SUBS = List.of("aceptar", "accept", "rechazar", "deny", "salir", "leave", "ver", "spectate", "spect", "stats", "top");
    private static final List<String> ADMIN = List.of("reload", "cancelar", "cancel", "admin", "arena", "kit");
    private final Duelos plugin;

    DuelCommand(Duelos plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
        Lang lang = plugin.lang();
        if (!s.hasPermission("duelos.use")) { lang.send(s, "no-permission"); return true; }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String arg = args.length > 1 ? args[1] : null;

        switch (sub) {
            case "reload" -> {
                if (!s.hasPermission("duelos.admin")) { lang.send(s, "no-permission"); return true; }
                plugin.reload();
                plugin.lang().send(s, "reload");
                return true;
            }
            case "admin", "arena", "kit" -> {
                if (!s.hasPermission("duelos.admin")) { lang.send(s, "no-permission"); return true; }
                if (sub.equals("arena")) plugin.admin().arena(s, args);
                else if (sub.equals("kit")) plugin.admin().kit(s, args);
                else if (s instanceof Player p) plugin.admin().mainMenu(p);
                else lang.send(s, "player-only");
                return true;
            }
            case "cancelar", "cancel" -> {
                if (!s.hasPermission("duelos.admin")) { lang.send(s, "no-permission"); return true; }
                Player t = arg == null ? null : Bukkit.getPlayerExact(arg);
                Duel d = t == null ? null : plugin.duels().duelOf(t.getUniqueId());
                if (d == null) { lang.send(s, "not-in-duel"); return true; }
                plugin.duels().cancel(d, null, "cancelled-admin");
                lang.send(s, "admin-cancelled", "player", t.getName());
                return true;
            }
            case "top" -> {
                Stats.Category cat = Stats.Category.parse(arg);
                if (s instanceof Player p) { plugin.menus().top(p, cat); return true; }
                lang.send(s, "top-header", "category", lang.raw(cat.langKey));
                List<Stats.Entry> top = plugin.stats().top(cat, 10);
                if (top.isEmpty()) lang.send(s, "top-empty");
                for (int i = 0; i < top.size(); i++)
                    s.sendMessage(lang.get("top-line", "pos", i + 1, "player", top.get(i).name, "value", Stats.value(top.get(i), cat)));
                return true;
            }
            case "stats", "estadisticas" -> {
                UUID id;
                String name;
                if (arg == null) {
                    if (!(s instanceof Player p)) { lang.send(s, "player-only"); return true; }
                    id = p.getUniqueId();
                    name = p.getName();
                } else {
                    Player online = Bukkit.getPlayerExact(arg);
                    Map.Entry<UUID, Stats.Entry> known = plugin.stats().byName(arg);
                    if (online != null) { id = online.getUniqueId(); name = online.getName(); }
                    else if (known != null) { id = known.getKey(); name = known.getValue().name; }
                    else { lang.send(s, "not-found"); return true; }
                }
                if (s instanceof Player p) { plugin.menus().stats(p, id, name); return true; }
                Stats.Entry e = plugin.stats().get(id);
                if (e == null) e = new Stats.Entry();
                lang.send(s, "stats-header", "player", name);
                s.sendMessage(lang.get("stats-line", "wins", e.wins, "losses", e.losses, "draws", e.draws));
                s.sendMessage(lang.get("stats-line2", "ratio", Stats.value(e, Stats.Category.RATIO), "streak", e.streak, "best", e.best));
                return true;
            }
            default -> { }
        }

        if (!(s instanceof Player p)) { lang.send(s, "player-only"); return true; }
        switch (sub) {
            case "" -> plugin.menus().main(p);
            case "aceptar", "accept" -> plugin.duels().accept(p, arg);
            case "rechazar", "deny" -> plugin.duels().deny(p, arg);
            case "salir", "leave", "rendirse" -> plugin.duels().forfeit(p);
            case "ver", "espectar", "spectate", "spect", "spectator" -> {
                if (arg == null) plugin.menus().spectate(p);
                else plugin.duels().spectate(p, Bukkit.getPlayerExact(arg));
            }
            default -> {
                Player target = Bukkit.getPlayerExact(args[0]);
                if (plugin.duels().canChallenge(p, target)) plugin.menus().kits(p, target);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] args) {
        List<String> out = new ArrayList<>();
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) if (!p.equals(s)) out.add(p.getName());
            out.addAll(SUBS);
            if (s.hasPermission("duelos.admin")) out.addAll(ADMIN);
        } else if (args.length >= 3 && s.hasPermission("duelos.admin") && (args[0].equalsIgnoreCase("arena") || args[0].equalsIgnoreCase("kit"))) {
            boolean arena = args[0].equalsIgnoreCase("arena");
            if (args.length == 3) {
                if (arena) out.addAll(plugin.arenas().custom().keySet());
                else for (Kit k : plugin.allKits()) out.add(k.id);
            } else if (args.length == 4 && !arena && args[1].equalsIgnoreCase("arena")) out.addAll(plugin.arenas().ids());
            else if (args.length == 4 && arena && (args[1].equalsIgnoreCase("barreras") || args[1].equalsIgnoreCase("barriers"))) out.addAll(List.of("on", "off"));
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("top")) out.addAll(List.of("victorias", "racha", "ratio", "jugados"));
            else if (sub.equals("arena") && s.hasPermission("duelos.admin")) out.addAll(Admin.ARENA_SUBS);
            else if (sub.equals("kit") && s.hasPermission("duelos.admin")) out.addAll(Admin.KIT_SUBS);
            else if (List.of("ver", "espectar", "spectate", "spect", "spectator").contains(sub)) {
                for (Duel d : plugin.duels().liveDuels()) out.addAll(d.names.values());
            }
            else if (s instanceof Player p && (sub.equals("aceptar") || sub.equals("accept") || sub.equals("rechazar") || sub.equals("deny"))) {
                for (DuelManager.Request r : plugin.duels().requestsFor(p.getUniqueId())) out.add(r.senderName());
            } else for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
