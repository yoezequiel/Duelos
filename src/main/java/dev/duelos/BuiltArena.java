package dev.duelos;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Arena hecha a mano por un builder. Se guarda una copia de los bloques (paleta + índices comprimidos)
 * en plugins/Duelos/arenas/<id>.yml y se pega en el mundo de duelos cuando un kit la usa.
 */
final class BuiltArena {
    final String id;
    String name;
    final int sx, sy, sz;
    final List<String> palette;
    final int[] blocks;           // índice de paleta por bloque, orden x, y, z
    final List<double[]> spawns;  // x, y, z, yaw, pitch relativos a la esquina mínima
    boolean closed;               // rodear con barreras invisibles
    long version;
    // dónde se construyó, para añadir puntos de aparición y volver a copiarla
    String originWorld;
    int ox, oy, oz;

    private BlockData[] cache;

    private BuiltArena(String id, String name, int sx, int sy, int sz, List<String> palette, int[] blocks,
                       List<double[]> spawns, boolean closed, long version) {
        this.id = id;
        this.name = name;
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.palette = palette;
        this.blocks = blocks;
        this.spawns = spawns;
        this.closed = closed;
        this.version = version;
    }

    int volume() { return sx * sy * sz; }

    /** Copia los bloques entre dos esquinas (incluidas). */
    static BuiltArena capture(String id, Location a, Location b) {
        World w = a.getWorld();
        int x1 = Math.min(a.getBlockX(), b.getBlockX()), x2 = Math.max(a.getBlockX(), b.getBlockX());
        int y1 = Math.min(a.getBlockY(), b.getBlockY()), y2 = Math.max(a.getBlockY(), b.getBlockY());
        int z1 = Math.min(a.getBlockZ(), b.getBlockZ()), z2 = Math.max(a.getBlockZ(), b.getBlockZ());
        int sx = x2 - x1 + 1, sy = y2 - y1 + 1, sz = z2 - z1 + 1;
        List<String> palette = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        int[] blocks = new int[sx * sy * sz];
        int i = 0;
        for (int x = 0; x < sx; x++)
            for (int y = 0; y < sy; y++)
                for (int z = 0; z < sz; z++) {
                    String data = w.getBlockAt(x1 + x, y1 + y, z1 + z).getBlockData().getAsString();
                    Integer k = index.get(data);
                    if (k == null) { k = palette.size(); palette.add(data); index.put(data, k); }
                    blocks[i++] = k;
                }
        BuiltArena arena = new BuiltArena(id, "<gold><bold>" + id + "</bold></gold>", sx, sy, sz, palette, blocks,
                new ArrayList<>(), true, System.currentTimeMillis());
        arena.originWorld = w.getName();
        arena.ox = x1;
        arena.oy = y1;
        arena.oz = z1;
        return arena;
    }

    /** Vuelve a copiar desde donde se construyó, conservando nombre, spawns y opciones. */
    BuiltArena recapture() {
        World w = Bukkit.getWorld(originWorld);
        if (w == null) return null;
        BuiltArena n = capture(id, new Location(w, ox, oy, oz), new Location(w, ox + sx - 1, oy + sy - 1, oz + sz - 1));
        n.name = name;
        n.closed = closed;
        n.spawns.addAll(spawns);
        return n;
    }

    /** Punto de aparición a partir de una posición en la construcción original; null si está fuera. */
    double[] relative(Location l) {
        if (l.getWorld() == null || !l.getWorld().getName().equals(originWorld)) return null;
        double x = l.getX() - ox, y = l.getY() - oy, z = l.getZ() - oz;
        if (x < 0 || y < 0 || z < 0 || x > sx || y > sy || z > sz) return null;
        return new double[]{x, y, z, l.getYaw(), l.getPitch()};
    }

    /** Pega la arena con su esquina mínima en (x, y, z). Solo cambia los bloques distintos. */
    void paste(World w, int x0, int y0, int z0) {
        if (cache == null) {
            cache = new BlockData[palette.size()];
            for (int k = 0; k < cache.length; k++) {
                try { cache[k] = Bukkit.createBlockData(palette.get(k)); }
                catch (IllegalArgumentException e) { cache[k] = Bukkit.createBlockData("minecraft:air"); }
            }
        }
        int i = 0;
        for (int x = 0; x < sx; x++)
            for (int y = 0; y < sy; y++)
                for (int z = 0; z < sz; z++) {
                    BlockData d = cache[blocks[i++]];
                    Block b = w.getBlockAt(x0 + x, y0 + y, z0 + z);
                    if (!b.getBlockData().equals(d)) b.setBlockData(d, false);
                }
    }

    // ---------------------------------------------------------------- archivo

    static File folder(Duelos plugin) { return new File(plugin.getDataFolder(), "arenas"); }

    void save(Duelos plugin) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", name);
        y.set("size", List.of(sx, sy, sz));
        y.set("closed", closed);
        y.set("version", version);
        y.set("origin.world", originWorld);
        y.set("origin.x", ox);
        y.set("origin.y", oy);
        y.set("origin.z", oz);
        List<List<Double>> sp = new ArrayList<>();
        for (double[] s : spawns) sp.add(List.of(s[0], s[1], s[2], s[3], s[4]));
        y.set("spawns", sp);
        y.set("palette", palette);
        y.set("blocks", encode(blocks));
        File dir = folder(plugin);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("no pude crear " + dir);
        y.save(new File(dir, id + ".yml"));
    }

    static BuiltArena load(File f) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        String id = f.getName().replaceFirst("\\.yml$", "");
        List<Integer> size = y.getIntegerList("size");
        if (size.size() != 3) throw new IllegalArgumentException("falta size");
        int sx = size.get(0), sy = size.get(1), sz = size.get(2);
        int[] blocks = decode(y.getString("blocks", ""), sx * sy * sz);
        List<double[]> spawns = new ArrayList<>();
        for (List<?> s : y.getList("spawns", List.of()).stream().filter(o -> o instanceof List<?>).map(o -> (List<?>) o).toList()) {
            if (s.size() < 3) continue;
            double[] v = new double[5];
            for (int k = 0; k < Math.min(5, s.size()); k++) v[k] = ((Number) s.get(k)).doubleValue();
            spawns.add(v);
        }
        BuiltArena a = new BuiltArena(id, y.getString("name", id), sx, sy, sz, new ArrayList<>(y.getStringList("palette")),
                blocks, spawns, y.getBoolean("closed", true), y.getLong("version", 0));
        a.originWorld = y.getString("origin.world", "");
        a.ox = y.getInt("origin.x");
        a.oy = y.getInt("origin.y");
        a.oz = y.getInt("origin.z");
        for (int b : blocks) if (b < 0 || b >= a.palette.size()) throw new IllegalArgumentException("bloques dañados");
        return a;
    }

    /** "índice" o "índice*repeticiones", separados por comas. */
    private static String encode(int[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; ) {
            int v = data[i], n = 1;
            while (i + n < data.length && data[i + n] == v) n++;
            if (sb.length() > 0) sb.append(',');
            sb.append(v);
            if (n > 1) sb.append('*').append(n);
            i += n;
        }
        return sb.toString();
    }

    private static int[] decode(String s, int size) {
        int[] out = new int[size];
        int i = 0;
        if (!s.isEmpty()) for (String part : s.split(",")) {
            int star = part.indexOf('*');
            int v = Integer.parseInt(star < 0 ? part : part.substring(0, star));
            int n = star < 0 ? 1 : Integer.parseInt(part.substring(star + 1));
            for (int k = 0; k < n && i < size; k++) out[i++] = v;
        }
        if (i != size) throw new IllegalArgumentException("tamaño de bloques incorrecto");
        return out;
    }
}
