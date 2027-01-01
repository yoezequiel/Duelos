package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Estadísticas en stats.yml. Se guardan en segundo plano unos segundos después de cada cambio. */
final class Stats {
    static final class Entry {
        String name;
        int wins, losses, draws, streak, best;
        /** Parties: aparte del 1v1, para no mover el ratio. */
        int partyWins, partyPlayed;
        final Map<String, Integer> kitWins = new HashMap<>();

        int played() { return wins + losses + draws; }
        double ratio() { return losses == 0 ? wins : (double) wins / losses; }
    }

    enum Category {
        WINS("cat-wins"), STREAK("cat-streak"), RATIO("cat-ratio"), PLAYED("cat-played");
        final String langKey;
        Category(String langKey) { this.langKey = langKey; }

        static Category parse(String s) {
            if (s == null) return WINS;
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "racha", "streak", "best" -> STREAK;
                case "ratio", "kd" -> RATIO;
                case "jugados", "played", "games" -> PLAYED;
                default -> WINS;
            };
        }

        Category next() { return values()[(ordinal() + 1) % values().length]; }
    }

    private final Duelos plugin;
    private final File file;
    private final Map<UUID, Entry> data = new HashMap<>();
    private boolean dirty;

    Stats(Duelos plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::flushAsync, 200L, 200L);
    }

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection players = y.getConfigurationSection("players");
        if (players == null) return;
        for (String key : players.getKeys(false)) {
            ConfigurationSection s = players.getConfigurationSection(key);
            if (s == null) continue;
            try {
                Entry e = new Entry();
                e.name = s.getString("name", "?");
                e.wins = s.getInt("wins");
                e.losses = s.getInt("losses");
                e.draws = s.getInt("draws");
                e.streak = s.getInt("streak");
                e.best = s.getInt("best-streak");
                e.partyWins = s.getInt("party-wins");
                e.partyPlayed = s.getInt("party-played");
                ConfigurationSection k = s.getConfigurationSection("kits");
                if (k != null) for (String kit : k.getKeys(false)) e.kitWins.put(kit, k.getInt(kit));
                data.put(UUID.fromString(key), e);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    Entry get(UUID id) { return data.get(id); }

    private Entry of(UUID id, String name) {
        Entry e = data.computeIfAbsent(id, k -> new Entry());
        e.name = name;
        return e;
    }

    void win(UUID id, String name, String kit) {
        Entry e = of(id, name);
        e.wins++;
        e.streak++;
        e.best = Math.max(e.best, e.streak);
        e.kitWins.merge(kit, 1, Integer::sum);
        dirty = true;
    }

    void party(UUID id, String name, boolean won) {
        Entry e = of(id, name);
        e.partyPlayed++;
        if (won) e.partyWins++;
        dirty = true;
    }

    void loss(UUID id, String name) {
        Entry e = of(id, name);
        e.losses++;
        e.streak = 0;
        dirty = true;
    }

    void draw(UUID id, String name) {
        of(id, name).draws++;
        dirty = true;
    }

    /** Busca por nombre entre los que tienen estadísticas (para jugadores desconectados). */
    Map.Entry<UUID, Entry> byName(String name) {
        for (Map.Entry<UUID, Entry> e : data.entrySet()) if (e.getValue().name.equalsIgnoreCase(name)) return e;
        return null;
    }

    List<Entry> top(Category c, int limit) {
        int minRatio = plugin.getConfig().getInt("top-ratio-min-duels", 5);
        List<Entry> list = new ArrayList<>();
        for (Entry e : data.values()) {
            if (e.played() == 0) continue;
            if (c == Category.RATIO && e.played() < minRatio) continue;
            list.add(e);
        }
        Comparator<Entry> cmp = switch (c) {
            case STREAK -> Comparator.comparingInt((Entry e) -> e.best);
            case RATIO -> Comparator.comparingDouble(Entry::ratio);
            case PLAYED -> Comparator.comparingInt(Entry::played);
            default -> Comparator.comparingInt((Entry e) -> e.wins);
        };
        list.sort(cmp.reversed().thenComparing(e -> e.name, String.CASE_INSENSITIVE_ORDER));
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    static String value(Entry e, Category c) {
        return switch (c) {
            case STREAK -> String.valueOf(e.best);
            case RATIO -> String.format(Locale.ROOT, "%.2f", e.ratio());
            case PLAYED -> String.valueOf(e.played());
            default -> String.valueOf(e.wins);
        };
    }

    private String serialize() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Entry> me : data.entrySet()) {
            Entry e = me.getValue();
            String p = "players." + me.getKey() + ".";
            y.set(p + "name", e.name);
            y.set(p + "wins", e.wins);
            y.set(p + "losses", e.losses);
            y.set(p + "draws", e.draws);
            y.set(p + "streak", e.streak);
            y.set(p + "best-streak", e.best);
            if (e.partyPlayed > 0) {
                y.set(p + "party-wins", e.partyWins);
                y.set(p + "party-played", e.partyPlayed);
            }
            for (Map.Entry<String, Integer> k : e.kitWins.entrySet()) y.set(p + "kits." + k.getKey(), k.getValue());
        }
        return y.saveToString();
    }

    private void flushAsync() {
        if (!dirty) return;
        dirty = false;
        String text = serialize();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(text));
    }

    void flushNow() {
        if (dirty) write(serialize());
        dirty = false;
    }

    private synchronized void write(String text) {
        try {
            File tmp = new File(file.getParentFile(), "stats.yml.tmp");
            Files.writeString(tmp.toPath(), text, StandardCharsets.UTF_8);
            Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("No se pudieron guardar las estadísticas: " + e.getMessage());
        }
    }
}
