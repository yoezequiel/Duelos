package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Estado de survival del jugador. Se escribe en disco antes de darle el kit y solo se borra
 * después de devolvérselo, así que un cierre inesperado del servidor no le hace perder nada.
 */
final class Snapshot {
    private Snapshot() {}

    static File file(Duelos plugin, UUID id) { return new File(plugin.getDataFolder(), "restore/" + id + ".yml"); }

    static boolean exists(Duelos plugin, UUID id) { return file(plugin, id).exists(); }

    static void save(Duelos plugin, Player p) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", p.getName());
        y.set("location", p.getLocation());
        y.set("inventory", Arrays.asList(p.getInventory().getContents())); // las casillas vacías son null
        y.set("ender", null); // el cofre de ender no se toca durante el duelo
        y.set("gamemode", p.getGameMode().name());
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("saturation", (double) p.getSaturation());
        y.set("exhaustion", (double) p.getExhaustion());
        y.set("level", p.getLevel());
        y.set("exp", (double) p.getExp());
        y.set("fire", p.getFireTicks());
        y.set("air", p.getRemainingAir());
        y.set("allow-flight", p.getAllowFlight());
        y.set("flying", p.isFlying());
        y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        File f = file(plugin, p.getUniqueId());
        File dir = f.getParentFile();
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("no se pudo crear " + dir);
        File tmp = new File(dir, p.getUniqueId() + ".tmp");
        y.save(tmp);
        if (f.exists() && !f.delete()) throw new IOException("no se pudo reemplazar " + f);
        if (!tmp.renameTo(f)) throw new IOException("no se pudo guardar " + f);
    }

    /** Devuelve inventario, vida, experiencia y posición. Solo borra la copia si todo salió bien. */
    static boolean restore(Duelos plugin, Player p) {
        File f = file(plugin, p.getUniqueId());
        if (!f.exists()) return false;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        try {
            p.leaveVehicle();
            p.closeInventory();
            Location loc = y.getLocation("location");
            if (loc == null || loc.getWorld() == null) {
                World main = Bukkit.getWorlds().get(0);
                loc = main.getSpawnLocation();
            }
            p.setFallDistance(0);
            p.teleport(loc);

            List<?> raw = y.getList("inventory", List.of());
            ItemStack[] contents = new ItemStack[p.getInventory().getContents().length];
            for (int i = 0; i < contents.length && i < raw.size(); i++) {
                if (raw.get(i) instanceof ItemStack item) contents[i] = item;
            }
            p.getInventory().clear();
            p.getInventory().setContents(contents);
            p.setItemOnCursor(null);

            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            for (Object o : y.getList("effects", List.of())) if (o instanceof PotionEffect e) p.addPotionEffect(e);

            try {
                p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
            } catch (IllegalArgumentException e) {
                p.setGameMode(GameMode.SURVIVAL);
            }
            p.setHealth(Math.max(0.5, Math.min(y.getDouble("health", 20), maxHealth(p))));
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation", 5));
            p.setExhaustion((float) y.getDouble("exhaustion", 0));
            p.setLevel(y.getInt("level", 0));
            p.setExp((float) Math.max(0, Math.min(0.9999, y.getDouble("exp", 0))));
            p.setFireTicks(y.getInt("fire", 0));
            p.setRemainingAir(y.getInt("air", p.getMaximumAir()));
            p.setAllowFlight(y.getBoolean("allow-flight", false));
            if (p.getAllowFlight()) p.setFlying(y.getBoolean("flying", false));
            p.updateInventory();
        } catch (Exception e) {
            plugin.getLogger().severe("No se pudo devolver el inventario de " + p.getName() + ". La copia sigue en " + f + ": " + e);
            return false;
        }
        if (!f.delete()) plugin.getLogger().warning("No se pudo borrar " + f + "; se volverá a aplicar en su próxima entrada.");
        return true;
    }

    /** Vida máxima, buscando el atributo por su id para que funcione en versiones viejas y nuevas. */
    static double maxHealth(Player p) {
        for (String key : new String[]{"max_health", "generic.max_health"}) {
            Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
            if (a == null) continue;
            AttributeInstance inst = p.getAttribute(a);
            if (inst != null) return inst.getValue();
        }
        return 20;
    }

    /** Deja al jugador limpio para el kit. */
    static void prepare(Player p) {
        p.leaveVehicle();
        p.closeInventory();
        p.setItemOnCursor(null);
        p.getInventory().clear();
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setHealth(maxHealth(p));
        p.setFoodLevel(20);
        p.setSaturation(10);
        p.setExhaustion(0);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setRemainingAir(p.getMaximumAir());
    }
}
