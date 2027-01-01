package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

/** Crea el mundo vacío y construye las arenas por código. Cada duelo recibe una arena libre. */
final class ArenaManager {
    static final int Y = 100;
    private static final int CEILING = 18; // barreras invisibles para que nadie salga con perlas

    record Theme(String id, int size, int height, Material floor, Material accent, Material light, Material wall, Material top) {
        int half() { return size / 2; }
    }

    /** Una arena concreta del mundo, identificada por su número. */
    record Slot(int index, Theme theme, Location center) {
        Location spawnA() { return spawn(-1); }
        Location spawnB() { return spawn(1); }
        /** Punto i de n, repartidos en círculo y mirando al centro. */
        Location spawn(int i, int n) {
            if (n <= 2) return i == 0 ? spawnA() : spawnB();
            double r = theme.half() - 3, ang = Math.PI * 2 * i / n;
            double x = Math.cos(ang) * r, z = Math.sin(ang) * r;
            Location l = center.clone().add(Math.round(x) + 0.5, 0, Math.round(z) + 0.5);
            l.setYaw((float) Math.toDegrees(Math.atan2(x, -z)));
            return l;
        }
        private Location spawn(int side) {
            Location l = center.clone().add(side * (theme.half() - 3) + 0.5, 0, 0.5);
            l.setYaw(side < 0 ? -90 : 90);
            return l;
        }
        boolean contains(Location l) {
            if (l.getWorld() == null || !l.getWorld().equals(center.getWorld())) return false;
            int h = theme.half() + 1;
            return Math.abs(l.getX() - center.getX()) <= h + 1 && Math.abs(l.getZ() - center.getZ()) <= h + 1
                    && l.getY() > Y - 3 && l.getY() < Y + CEILING + 2;
        }
    }

    private final Duelos plugin;
    private final Map<String, Theme> themes = new HashMap<>();
    private final Map<Integer, Slot> busy = new HashMap<>();
    private final Map<Integer, String> built = new HashMap<>();
    private World world;
    private int spacing;

    ArenaManager(Duelos plugin) { this.plugin = plugin; }

    void load(ConfigurationSection arenas, String worldName, int spacing) {
        this.spacing = Math.max(80, spacing);
        themes.clear();
        Logger log = plugin.getLogger();
        if (arenas != null) for (String id : arenas.getKeys(false)) {
            ConfigurationSection s = arenas.getConfigurationSection(id);
            if (s == null) continue;
            try {
                int size = Math.max(11, Math.min(61, s.getInt("size", 31)));
                if (size % 2 == 0) size++;
                themes.put(id, new Theme(id, size, Math.max(2, Math.min(10, s.getInt("height", 4))),
                        block(s, "floor", "STONE_BRICKS"), block(s, "accent", "CHISELED_STONE_BRICKS"),
                        block(s, "light", "GLOWSTONE"), block(s, "wall", "STONE_BRICKS"), block(s, "wall-top", "STONE_BRICKS")));
            } catch (IllegalArgumentException e) {
                log.warning("Arena '" + id + "' ignorada: " + e.getMessage());
            }
        }
        if (themes.isEmpty()) themes.put("clasica", new Theme("clasica", 31, 4, Material.STONE_BRICKS,
                Material.CHISELED_STONE_BRICKS, Material.GLOWSTONE, Material.STONE_BRICKS, Material.STONE_BRICKS));
        if (world == null || !world.getName().equals(worldName)) world = createWorld(worldName);
    }

    private static Material block(ConfigurationSection s, String key, String def) {
        Material m = Material.matchMaterial(s.getString(key, def));
        if (m == null || !m.isBlock()) m = Material.matchMaterial(def);
        if (m == null) throw new IllegalArgumentException(key + " no es un bloque");
        return m;
    }

    World world() { return world; }

    boolean isArenaWorld(World w) { return w != null && world != null && w.equals(world); }

    private World createWorld(String name) {
        World w = Bukkit.getWorld(name);
        if (w == null) {
            w = new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false).createWorld();
        }
        if (w != null) {
            w.setPVP(true);
            w.setSpawnLocation(0, Y, 0);
            w.setStorm(false);
            w.setThundering(false);
            w.setTime(6000);
        }
        return w;
    }

    /** Mantiene el mundo de día y despejado: no dependemos de nombres de gamerules que cambian entre versiones. */
    void tickWeather() {
        if (world == null) return;
        if (world.hasStorm()) world.setStorm(false);
        if (world.isThundering()) world.setThundering(false);
        long t = world.getTime();
        if (t > 11000 || t < 1000) world.setTime(6000);
    }

    /** Reserva una arena libre con ese estilo y la deja construida. */
    Slot acquire(String themeId) {
        if (world == null) return null;
        Theme theme = themes.getOrDefault(themeId, themes.values().iterator().next());
        int index = 0;
        while (busy.containsKey(index)) index++;
        Location center = new Location(world, index * (double) spacing, Y, 0);
        Slot slot = new Slot(index, theme, center);
        loadChunks(slot, true);
        if (!theme.id().equals(built.get(index))) {
            clear(center, Math.max(theme.half(), 31) + 3);
            build(slot);
            built.put(index, theme.id());
        }
        busy.put(index, slot);
        return slot;
    }

    void release(Slot slot) {
        if (slot == null) return;
        removeLeftovers(slot);
        loadChunks(slot, false);
        busy.remove(slot.index());
    }

    /** Flechas, objetos tirados y cualquier entidad que no sea un jugador. */
    void removeLeftovers(Slot slot) {
        int h = slot.theme().half() + 4;
        for (Entity e : world.getNearbyEntities(slot.center(), h, CEILING + 4, h)) {
            if (!(e instanceof Player)) e.remove();
        }
    }

    private void loadChunks(Slot slot, boolean load) {
        int h = slot.theme().half() + 4;
        int cx = slot.center().getBlockX(), cz = slot.center().getBlockZ();
        for (int x = (cx - h) >> 4; x <= (cx + h) >> 4; x++)
            for (int z = (cz - h) >> 4; z <= (cz + h) >> 4; z++) {
                if (load) world.getChunkAt(x, z).load(true);
                world.setChunkForceLoaded(x, z, load);
            }
    }

    private void clear(Location c, int h) {
        for (int x = -h; x <= h; x++)
            for (int z = -h; z <= h; z++)
                for (int y = Y - 3; y <= Y + CEILING + 1; y++) {
                    Block b = world.getBlockAt(c.getBlockX() + x, y, c.getBlockZ() + z);
                    if (!b.getType().isAir()) b.setType(Material.AIR, false);
                }
    }

    private void build(Slot slot) {
        Theme t = slot.theme();
        int h = t.half(), cx = slot.center().getBlockX(), cz = slot.center().getBlockZ();
        for (int x = -h; x <= h; x++)
            for (int z = -h; z <= h; z++) {
                boolean edge = Math.abs(x) == h || Math.abs(z) == h;
                set(cx + x, Y - 2, cz + z, t.wall());
                Material floor;
                if (edge) floor = t.wall();
                else if (x == 0 && z == 0) floor = t.light();
                else if (Math.abs(x) % 6 == 3 && Math.abs(z) % 6 == 3) floor = t.light();
                else if (x == 0 || z == 0 || Math.abs(x) == h - 1 || Math.abs(z) == h - 1) floor = t.accent();
                else floor = t.floor();
                set(cx + x, Y - 1, cz + z, floor);
                if (edge) {
                    for (int y = 0; y < t.height(); y++) set(cx + x, Y + y, cz + z, y == t.height() - 1 ? t.top() : t.wall());
                    for (int y = t.height(); y < CEILING; y++) set(cx + x, Y + y, cz + z, Material.BARRIER);
                }
                set(cx + x, Y + CEILING, cz + z, Material.BARRIER);
            }
        // pilares decorativos en las esquinas interiores, con luz arriba
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                int x = cx + sx * (h - 2), z = cz + sz * (h - 2);
                for (int y = 0; y < t.height(); y++) set(x, Y + y, z, t.wall());
                set(x, Y + t.height(), z, t.light());
            }
    }

    private void set(int x, int y, int z, Material m) { world.getBlockAt(x, y, z).setType(m, false); }

    /** Generador de mundo vacío: nada de terreno, estructuras ni mobs. */
    static final class VoidGenerator extends ChunkGenerator {
        @Override public boolean shouldGenerateNoise() { return false; }
        @Override public boolean shouldGenerateSurface() { return false; }
        @Override public boolean shouldGenerateCaves() { return false; }
        @Override public boolean shouldGenerateDecorations() { return false; }
        @Override public boolean shouldGenerateMobs() { return false; }
        @Override public boolean shouldGenerateStructures() { return false; }
        @Override public Location getFixedSpawnLocation(World world, Random random) { return new Location(world, 0.5, Y, 0.5); }
    }
}
