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

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

/** Crea el mundo vacío y construye las arenas: estilos por código (arenas.yml) o arenas hechas por builders (carpeta arenas/). */
final class ArenaManager {
    static final int Y = 100;
    private static final int CEILING = 18; // barreras invisibles para que nadie salga con perlas
    private static final int BUILT_BASE = Y - 20; // altura de la esquina mínima de las arenas construidas

    record Theme(String id, int size, int height, Material floor, Material accent, Material light, Material wall, Material top) {
        int half() { return size / 2; }
    }

    /** Una arena concreta del mundo, identificada por su número. Los límites son absolutos. */
    static final class Slot {
        private final int index;
        private final Theme theme;        // estilo por código, o null
        private final BuiltArena built;   // arena construida, o null
        private final Location center;
        final int x1, y1, z1, x2, y2, z2; // interior jugable
        private final List<Location> points = new ArrayList<>();

        Slot(int index, Theme theme, Location center) {
            this.index = index;
            this.theme = theme;
            this.built = null;
            this.center = center;
            int h = theme.half();
            x1 = center.getBlockX() - h; x2 = center.getBlockX() + h;
            z1 = center.getBlockZ() - h; z2 = center.getBlockZ() + h;
            y1 = Y - 2; y2 = Y + CEILING;
        }

        Slot(int index, BuiltArena a, Location center) {
            this.index = index;
            this.theme = null;
            this.built = a;
            this.center = center;
            x1 = center.getBlockX() - a.sx / 2; x2 = x1 + a.sx - 1;
            z1 = center.getBlockZ() - a.sz / 2; z2 = z1 + a.sz - 1;
            y1 = BUILT_BASE; y2 = BUILT_BASE + a.sy - 1;
            for (double[] s : a.spawns) {
                Location l = new Location(center.getWorld(), x1 + s[0], y1 + s[1], z1 + s[2]);
                l.setYaw((float) s[3]);
                l.setPitch((float) s[4]);
                points.add(l);
            }
        }

        int index() { return index; }
        Location center() { return center; }
        String arenaId() { return built != null ? built.id : theme.id(); }
        /** Clave para saber si la arena ya está construida en este lugar. */
        String key() { return built != null ? "b:" + built.id + ":" + built.version : "t:" + theme.id() + ":" + theme.hashCode(); }

        Location spawnA() { return spawn(0, 2); }
        Location spawnB() { return spawn(1, 2); }

        /** Punto i de n. Estilos: en círculo mirando al centro. Construidas: sus puntos, repartidos si hay más jugadores. */
        Location spawn(int i, int n) {
            if (built != null) {
                Location base = points.get(i % points.size()).clone();
                int vuelta = i / points.size();
                if (vuelta > 0) base.add(((vuelta % 3) - 1) * 1.5, 0, ((vuelta / 3) % 3 - 1) * 1.5);
                return base;
            }
            if (n <= 2) return side(i == 0 ? -1 : 1);
            double r = theme.half() - 3, ang = Math.PI * 2 * i / n;
            double x = Math.cos(ang) * r, z = Math.sin(ang) * r;
            Location l = center.clone().add(Math.round(x) + 0.5, 0, Math.round(z) + 0.5);
            l.setYaw((float) Math.toDegrees(Math.atan2(x, -z)));
            return l;
        }

        private Location side(int side) {
            Location l = center.clone().add(side * (theme.half() - 3) + 0.5, 0, 0.5);
            l.setYaw(side < 0 ? -90 : 90);
            return l;
        }

        /** Lugar seguro dentro de la arena (para devolver a quien se sale). */
        Location safe() { return built != null ? points.get(0).clone() : center.clone().add(0.5, 0, 0.5); }

        /** Desde dónde miran los espectadores. */
        Location watch() {
            Location l = built != null ? points.get(0).clone().add(0, 4, 0) : center.clone().add(0.5, 8, 0.5);
            l.setPitch(50);
            return l;
        }

        boolean contains(Location l) {
            if (l.getWorld() == null || !l.getWorld().equals(center.getWorld())) return false;
            if (built != null) {
                return l.getX() >= x1 - 1 && l.getX() < x2 + 2 && l.getZ() >= z1 - 1 && l.getZ() < z2 + 2
                        && l.getY() > y1 - 3 && l.getY() < y2 + 3;
            }
            int h = theme.half() + 1;
            return Math.abs(l.getX() - center.getX()) <= h + 1 && Math.abs(l.getZ() - center.getZ()) <= h + 1
                    && l.getY() > Y - 3 && l.getY() < Y + CEILING + 2;
        }
    }

    private final Duelos plugin;
    private final Map<String, Theme> themes = new HashMap<>();
    private final Map<Integer, Slot> busy = new HashMap<>();
    private final Map<Integer, String> built = new HashMap<>();
    private final Map<Integer, int[]> boxes = new HashMap<>();
    private final Map<String, BuiltArena> custom = new LinkedHashMap<>();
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
        custom.clear();
        File[] files = BuiltArena.folder(plugin).listFiles((d, n) -> n.endsWith(".yml"));
        if (files != null) for (File f : files) {
            try {
                BuiltArena ba = BuiltArena.load(f);
                if (themes.containsKey(ba.id)) { log.warning("Arena construida '" + ba.id + "' ignorada: ya hay un estilo con ese nombre"); continue; }
                custom.put(ba.id, ba);
            } catch (RuntimeException e) {
                log.warning("Arena construida '" + f.getName() + "' ignorada: " + e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- arenas construidas

    int spacing() { return spacing; }
    Map<String, Theme> themes() { return themes; }
    Map<String, BuiltArena> custom() { return custom; }
    boolean exists(String id) { return themes.containsKey(id) || custom.containsKey(id); }

    /** Todas las arenas, primero los estilos y luego las construidas. */
    List<String> ids() {
        List<String> out = new ArrayList<>(themes.keySet());
        out.addAll(custom.keySet());
        return out;
    }

    /** Una arena construida se puede usar si tiene al menos dos puntos de aparición. */
    boolean usable(String id) {
        if (themes.containsKey(id)) return true;
        BuiltArena a = custom.get(id);
        return a != null && a.spawns.size() >= 2;
    }

    void saveCustom(BuiltArena a) throws java.io.IOException {
        a.save(plugin);
        custom.put(a.id, a);
    }

    boolean deleteCustom(String id) {
        if (custom.remove(id) == null) return false;
        File f = new File(BuiltArena.folder(plugin), id + ".yml");
        return !f.exists() || f.delete();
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

    /** Reserva una arena libre con ese estilo (o arena construida) y la deja lista. */
    Slot acquire(String arenaId) {
        if (world == null) return null;
        int index = 0;
        while (busy.containsKey(index)) index++;
        Location center = new Location(world, index * (double) spacing, Y, 0);
        BuiltArena ba = custom.get(arenaId);
        Slot slot;
        if (ba != null && ba.spawns.size() >= 2) {
            slot = new Slot(index, ba, center);
        } else {
            if (ba != null) plugin.getLogger().warning("La arena '" + arenaId + "' no tiene 2 puntos de aparición; uso un estilo.");
            Theme theme = themes.getOrDefault(arenaId, themes.values().iterator().next());
            slot = new Slot(index, theme, center);
        }
        loadChunks(slot, true);
        if (!slot.key().equals(built.get(index))) {
            int[] old = boxes.get(index);
            if (old != null) clearBox(old);
            clear(center, 34); // restos de estilos de antes
            int[] box = slot.built != null ? paste(slot) : build(slot);
            boxes.put(index, box);
            built.put(index, slot.key());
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
        double hx = (slot.x2 - slot.x1) / 2.0 + 4, hz = (slot.z2 - slot.z1) / 2.0 + 4, hy = (slot.y2 - slot.y1) / 2.0 + 4;
        Location mid = new Location(world, (slot.x1 + slot.x2 + 1) / 2.0, (slot.y1 + slot.y2 + 1) / 2.0, (slot.z1 + slot.z2 + 1) / 2.0);
        for (Entity e : world.getNearbyEntities(mid, hx, hy, hz)) {
            if (!(e instanceof Player)) e.remove();
        }
    }

    private void loadChunks(Slot slot, boolean load) {
        for (int x = (slot.x1 - 4) >> 4; x <= (slot.x2 + 4) >> 4; x++)
            for (int z = (slot.z1 - 4) >> 4; z <= (slot.z2 + 4) >> 4; z++) {
                if (load) world.getChunkAt(x, z).load(true);
                world.setChunkForceLoaded(x, z, load);
            }
    }

    private void clearBox(int[] b) {
        for (int x = b[0]; x <= b[3]; x++)
            for (int y = b[1]; y <= b[4]; y++)
                for (int z = b[2]; z <= b[5]; z++) {
                    Block bl = world.getBlockAt(x, y, z);
                    if (!bl.getType().isAir()) bl.setType(Material.AIR, false);
                }
    }

    /** Pega una arena construida y, si se pidió, la encierra con barreras invisibles. Devuelve la caja ocupada. */
    private int[] paste(Slot slot) {
        BuiltArena a = slot.built;
        a.paste(world, slot.x1, slot.y1, slot.z1);
        int bx1 = slot.x1 - 1, bx2 = slot.x2 + 1, bz1 = slot.z1 - 1, bz2 = slot.z2 + 1, top = slot.y2 + 1;
        if (a.closed) {
            for (int x = bx1; x <= bx2; x++)
                for (int z = bz1; z <= bz2; z++) {
                    boolean edge = x == bx1 || x == bx2 || z == bz1 || z == bz2;
                    if (edge) for (int y = slot.y1; y <= top; y++) barrier(x, y, z);
                    else barrier(x, top, z);
                }
        }
        return new int[]{bx1, slot.y1, bz1, bx2, top, bz2};
    }

    private void barrier(int x, int y, int z) {
        Block b = world.getBlockAt(x, y, z);
        if (b.getType().isAir()) b.setType(Material.BARRIER, false);
    }

    private void clear(Location c, int h) {
        for (int x = -h; x <= h; x++)
            for (int z = -h; z <= h; z++)
                for (int y = Y - 3; y <= Y + CEILING + 1; y++) {
                    Block b = world.getBlockAt(c.getBlockX() + x, y, c.getBlockZ() + z);
                    if (!b.getType().isAir()) b.setType(Material.AIR, false);
                }
    }

    private int[] build(Slot slot) {
        Theme t = slot.theme;
        int h = t.half(), cx = slot.center().getBlockX(), cz = slot.center().getBlockZ();
        double ring = h * 0.55;
        for (int x = -h; x <= h; x++)
            for (int z = -h; z <= h; z++) {
                boolean edge = Math.abs(x) == h || Math.abs(z) == h;
                set(cx + x, Y - 2, cz + z, t.wall());
                double d = Math.sqrt(x * x + z * z);
                Material floor;
                if (edge) floor = t.wall();
                else if (Math.abs(x) <= 1 && Math.abs(z) <= 1) floor = (x == 0 && z == 0) ? t.light() : t.accent();
                else if (Math.abs(d - ring) < 0.5) floor = t.accent();                 // anillo central
                else if (Math.abs(x) % 6 == 3 && Math.abs(z) % 6 == 3) floor = t.light();
                else if (Math.abs(x) == h - 1 || Math.abs(z) == h - 1) floor = t.accent(); // borde interior
                else if ((x == 0 || z == 0) && d > ring) floor = t.accent();            // cruz hacia las paredes
                else floor = t.floor();
                set(cx + x, Y - 1, cz + z, floor);
                if (edge) {
                    int along = Math.abs(x) == h ? Math.abs(z) : Math.abs(x);
                    boolean column = along % 6 == 0 && along != h;                          // columnas en las paredes
                    for (int y = 0; y < t.height(); y++) {
                        Material m = y == t.height() - 1 ? (column ? t.light() : t.top()) : (column ? t.accent() : t.wall());
                        set(cx + x, Y + y, cz + z, m);
                    }
                    if (column) set(cx + x, Y + t.height(), cz + z, t.top());
                    for (int y = t.height() + (column ? 1 : 0); y < CEILING; y++) set(cx + x, Y + y, cz + z, Material.BARRIER);
                }
                set(cx + x, Y + CEILING, cz + z, Material.BARRIER);
            }
        // pilares en las esquinas interiores, con luz arriba
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                int x = cx + sx * (h - 2), z = cz + sz * (h - 2);
                for (int y = 0; y < t.height(); y++) set(x, Y + y, z, y == 0 ? t.accent() : t.wall());
                set(x, Y + t.height(), z, t.light());
            }
        return new int[]{cx - h, Y - 2, cz - h, cx + h, Y + CEILING, cz + h};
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
