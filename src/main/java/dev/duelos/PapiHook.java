package dev.duelos;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;

/**
 * %duelos_wins%, %duelos_losses%, %duelos_draws%, %duelos_played%, %duelos_streak%, %duelos_best_streak%,
 * %duelos_ratio%, %duelos_in_duel%, %duelos_opponent%, %duelos_kit%,
 * %duelos_top_<victorias|racha|ratio|jugados>_<1-10>_<name|value>%
 */
final class PapiHook extends PlaceholderExpansion {
    static String parse(OfflinePlayer p, String text) {
        return me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(p, text);
    }

    private final Duelos plugin;

    PapiHook(Duelos plugin) { this.plugin = plugin; }

    @Override public String getIdentifier() { return "duelos"; }
    @Override public String getAuthor() { return "yoezequiel"; }
    @Override public String getVersion() { return plugin.getDescription().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params.startsWith("top_")) {
            String[] p = params.split("_");
            if (p.length != 4) return "";
            int pos;
            try { pos = Integer.parseInt(p[2]); } catch (NumberFormatException e) { return ""; }
            Stats.Category cat = Stats.Category.parse(p[1]);
            List<Stats.Entry> top = plugin.stats().top(cat, 10);
            if (pos < 1 || pos > top.size()) return p[3].equals("name") ? "-" : "0";
            Stats.Entry e = top.get(pos - 1);
            return p[3].equals("name") ? e.name : Stats.value(e, cat);
        }
        if (player == null) return "";
        Duel d = plugin.duels().duelOf(player.getUniqueId());
        switch (params) {
            case "in_duel": return d == null ? "false" : "true";
            case "opponent": return d == null || d.party ? "" : d.name(d.opponent(player.getUniqueId()));
            case "in_party_match": return d != null && d.party ? "true" : "false";
            case "party_alive": return d == null || !d.party ? "0" : String.valueOf(d.alive.size());
            case "kit": return d == null ? "" : d.kit.id;
            default: break;
        }
        Stats.Entry e = plugin.stats().get(player.getUniqueId());
        if (e == null) e = new Stats.Entry();
        return switch (params) {
            case "wins" -> String.valueOf(e.wins);
            case "losses" -> String.valueOf(e.losses);
            case "draws" -> String.valueOf(e.draws);
            case "played" -> String.valueOf(e.played());
            case "streak" -> String.valueOf(e.streak);
            case "best_streak" -> String.valueOf(e.best);
            case "party_wins" -> String.valueOf(e.partyWins);
            case "party_played" -> String.valueOf(e.partyPlayed);
            case "ratio" -> Stats.value(e, Stats.Category.RATIO);
            default -> null;
        };
    }
}
