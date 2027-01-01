package dev.duelos;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** Un kit leído de kits.yml. Si algún material no existe en esta versión, el kit no se carga. */
final class Kit {
    final String id;
    final String name;
    final Material icon;
    final List<String> description;
    final String arena;
    final boolean enabled;
    private final ItemStack[] armor = new ItemStack[4]; // casco, pechera, pantalones, botas
    private final ItemStack offhand;
    private final ItemStack[] items = new ItemStack[36];
    /** true si los ítems se guardaron desde el juego (formato "contents"). */
    final boolean saved;

    private Kit(String id, ConfigurationSection s) {
        this.id = id;
        this.name = s.getString("name", id);
        this.icon = material(s.getString("icon", "IRON_SWORD"));
        this.description = s.getStringList("description");
        this.arena = s.getString("arena", "clasica");
        this.enabled = s.getBoolean("enabled", true);
        if (s.isList("contents")) {
            saved = true;
            ItemStack[] l = decode(s.getStringList("contents"));
            System.arraycopy(l, 0, items, 0, 36);
            System.arraycopy(l, 36, armor, 0, 4);
            this.offhand = l[40];
        } else {
            saved = false;
            List<String> a = s.getStringList("armor");
            for (int i = 0; i < Math.min(4, a.size()); i++) armor[i] = parseItem(a.get(i));
            this.offhand = s.isString("offhand") ? parseItem(s.getString("offhand")) : null;
            List<String> lines = s.getStringList("items");
            for (int i = 0; i < Math.min(36, lines.size()); i++) items[i] = parseItem(lines.get(i));
        }
    }

    /** 41 casillas: 0-35 inventario, 36 casco, 37 pechera, 38 pantalones, 39 botas, 40 segunda mano. */
    ItemStack[] layout() {
        ItemStack[] l = new ItemStack[41];
        for (int i = 0; i < 36; i++) l[i] = copy(items[i]);
        for (int i = 0; i < 4; i++) l[36 + i] = copy(armor[i]);
        l[40] = copy(offhand);
        return l;
    }

    /** Cada casilla como texto base64 (vacío = nada). Conserva encantamientos, nombres y componentes. */
    static List<String> encode(ItemStack[] layout) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 41; i++) {
            ItemStack it = i < layout.length ? layout[i] : null;
            out.add(it == null || it.getType().isAir() ? "" : Base64.getEncoder().encodeToString(it.serializeAsBytes()));
        }
        return out;
    }

    static ItemStack[] decode(List<String> list) {
        ItemStack[] l = new ItemStack[41];
        for (int i = 0; i < Math.min(41, list.size()); i++) {
            String v = list.get(i);
            if (v == null || v.isBlank()) continue;
            l[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(v));
        }
        return l;
    }

    static List<Kit> load(ConfigurationSection root, Logger log) {
        List<Kit> out = new ArrayList<>();
        if (root == null) return out;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            try {
                out.add(new Kit(id, s));
            } catch (IllegalArgumentException e) {
                log.info("Kit '" + id + "' desactivado: " + e.getMessage());
            }
        }
        return out;
    }

    Component displayName() { return Lang.parse(name); }

    void give(Player p) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setArmorContents(new ItemStack[]{copy(armor[3]), copy(armor[2]), copy(armor[1]), copy(armor[0])});
        inv.setItemInOffHand(copy(offhand));
        for (int i = 0; i < 36; i++) inv.setItem(i, copy(items[i]));
    }

    private static ItemStack copy(ItemStack i) { return i == null ? null : i.clone(); }

    static Material material(String name) {
        Material m = Material.matchMaterial(name.trim());
        if (m == null || !m.isItem()) throw new IllegalArgumentException("el material " + name + " no existe en esta versión");
        return m;
    }

    /** "MATERIAL cantidad encantamiento:nivel ..." */
    static ItemStack parseItem(String line) {
        String[] parts = line.trim().split("\\s+");
        ItemStack item = new ItemStack(material(parts[0]));
        ItemMeta meta = item.getItemMeta();
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i];
            if (p.matches("\\d+")) {
                item.setAmount(Math.max(1, Math.min(Integer.parseInt(p), item.getMaxStackSize())));
                continue;
            }
            String[] kv = p.split(":", 2);
            Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(kv[0].toLowerCase(Locale.ROOT)));
            if (e == null) throw new IllegalArgumentException("el encantamiento " + kv[0] + " no existe en esta versión");
            int level = kv.length > 1 && kv[1].matches("\\d+") ? Integer.parseInt(kv[1]) : 1;
            if (meta != null) meta.addEnchant(e, level, true);
        }
        if (meta != null) {
            meta.setUnbreakable(false);
            item.setItemMeta(meta);
        }
        return item;
    }
}
