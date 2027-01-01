package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /party, con subcomandos en español y en inglés. */
final class PartyCommand implements TabExecutor {
    private static final List<String> SUBS = List.of("crear", "create", "invitar", "invite", "aceptar", "accept", "rechazar", "deny",
            "salir", "leave", "expulsar", "kick", "info", "lista", "list", "duelo", "duel", "iniciar", "start", "disolver", "disband");
    private final Duelos plugin;

    PartyCommand(Duelos plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
        Lang lang = plugin.lang();
        if (!(s instanceof Player p)) { lang.send(s, "player-only"); return true; }
        if (!p.hasPermission("duelos.use")) { lang.send(p, "no-permission"); return true; }
        PartyManager parties = plugin.parties();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String arg = args.length > 1 ? args[1] : null;
        switch (sub) {
            case "", "info", "lista", "list" -> parties.info(p);
            case "crear", "create" -> parties.create(p);
            case "invitar", "invite", "inv" -> {
                if (arg == null) { lang.send(p, "party-help"); return true; }
                parties.invite(p, Bukkit.getPlayerExact(arg));
            }
            case "aceptar", "accept" -> parties.accept(p, arg);
            case "rechazar", "deny" -> parties.deny(p, arg);
            case "salir", "leave" -> parties.leave(p);
            case "expulsar", "kick" -> {
                if (arg == null) { lang.send(p, "party-help"); return true; }
                parties.kick(p, arg);
            }
            case "duelo", "duel", "iniciar", "start", "pelear", "fight" -> parties.openStart(p);
            case "disolver", "disband" -> parties.disband(p);
            case "ayuda", "help" -> lang.send(p, "party-help");
            default -> {
                // /party <jugador> = invitar
                Player t = Bukkit.getPlayerExact(args[0]);
                if (t != null) parties.invite(p, t);
                else lang.send(p, "party-help");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(s instanceof Player p)) return out;
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            out.addAll(SUBS);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "aceptar", "accept", "rechazar", "deny" -> out.addAll(plugin.parties().invitesFor(p.getUniqueId()));
                case "expulsar", "kick" -> out.addAll(plugin.parties().memberNames(p.getUniqueId()));
                case "invitar", "invite", "inv" -> { for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(p)) out.add(o.getName()); }
                default -> { }
            }
        }
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
