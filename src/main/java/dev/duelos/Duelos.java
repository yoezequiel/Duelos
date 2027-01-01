package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;

public final class Duelos extends JavaPlugin {
    private Lang lang;
    private ArenaManager arenas;
    private DuelManager duels;
    private Stats stats;
    private Menus menus;
    private PartyManager parties;
    private List<Kit> kits = List.of();
    private List<Kit> allKits = List.of();
    private Admin admin;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String f : List.of("kits.yml", "arenas.yml")) if (!new File(getDataFolder(), f).exists()) saveResource(f, false);
        arenas = new ArenaManager(this);
        reload();
        stats = new Stats(this);
        duels = new DuelManager(this);
        menus = new Menus(this);
        parties = new PartyManager(this);

        DuelCommand cmd = new DuelCommand(this);
        PluginCommand pc = getCommand("duel");
        if (pc != null) { pc.setExecutor(cmd); pc.setTabCompleter(cmd); }
        PartyCommand partyCmd = new PartyCommand(this);
        PluginCommand ppc = getCommand("party");
        if (ppc != null) { ppc.setExecutor(partyCmd); ppc.setTabCompleter(partyCmd); }
        Bukkit.getPluginManager().registerEvents(new DuelListener(this), this);
        admin = new Admin(this);
        Bukkit.getPluginManager().registerEvents(admin, this);
        Bukkit.getScheduler().runTaskTimer(this, arenas::tickWeather, 100L, 600L);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) new PapiHook(this).register();

        // si el plugin se recargó o el servidor se cayó en mitad de un duelo
        for (Player p : Bukkit.getOnlinePlayers()) if (Snapshot.exists(this, p.getUniqueId()) && !p.isDead()) duels.giveBack(p);
        getLogger().info(kits.size() + " kits cargados.");
    }

    @Override
    public void onDisable() {
        if (duels != null) duels.shutdown();
        if (stats != null) stats.flushNow();
    }

    void reload() {
        reloadConfig();
        lang = new Lang(this, getConfig().getString("language", "es"));
        Menu.headTexture = getConfig().getString("head-texture-placeholder", "");
        reloadKits();
        arenas.load(YamlConfiguration.loadConfiguration(new File(getDataFolder(), "arenas.yml")).getConfigurationSection("arenas"),
                getConfig().getString("arena-world", "duelos_arenas"), getConfig().getInt("arena-spacing", 200));
    }

    /** Vuelve a leer solo kits.yml (después de cambiarlo desde el juego). */
    void reloadKits() {
        allKits = Kit.load(YamlConfiguration.loadConfiguration(new File(getDataFolder(), "kits.yml")).getConfigurationSection("kits"), getLogger());
        kits = allKits.stream().filter(k -> k.enabled).toList();
    }

    File kitsFile() { return new File(getDataFolder(), "kits.yml"); }
    List<Kit> allKits() { return allKits; }
    Admin admin() { return admin; }

    Kit anyKit(String id) {
        for (Kit k : allKits) if (k.id.equals(id)) return k;
        return null;
    }

    Lang lang() { return lang; }
    ArenaManager arenas() { return arenas; }
    DuelManager duels() { return duels; }
    Stats stats() { return stats; }
    Menus menus() { return menus; }
    PartyManager parties() { return parties; }
    List<Kit> kits() { return kits; }

    Kit kit(String id) {
        for (Kit k : kits) if (k.id.equals(id)) return k;
        return null;
    }
}
