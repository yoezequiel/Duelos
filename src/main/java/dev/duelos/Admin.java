package dev.duelos;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Configuración desde el juego: arenas construidas (varita, esquinas, puntos de aparición) y kits
 * (crear desde el inventario, editar en un menú, elegir arena, icono, nombre). Todo queda en los
 * archivos de este servidor: kits.yml y la carpeta arenas/.
 */
final class Admin implements Listener {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    static final List<String> ARENA_SUBS = List.of("varita", "wand", "pos1", "pos2", "crear", "create", "actualizar", "update",
            "spawn", "quitarspawns", "clearspawns", "nombre", "name", "barreras", "barriers", "borrar", "delete", "ir", "tp", "lista", "list");
    static final List<String> KIT_SUBS = List.of("crear", "create", "editar", "edit", "arena", "icono", "icon", "nombre", "name",
            "descripcion", "description", "activar", "enable", "desactivar", "disable", "borrar", "delete", "lista", "list");

    private final Duelos plugin;
    private final NamespacedKey wandKey;
    private final Map<UUID, Location[]> selections = new HashMap<>();

    Admin(Duelos plugin) {
        this.plugin = plugin;
        this.wandKey = new NamespacedKey(plugin, "varita");
    }

    private Lang lang() { return plugin.lang(); }

    private static void click(Player p) { p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f); }

    // ================================================================ comandos

    /** /duel arena ... */
    void arena(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "lista";
        String id = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : null;
        ArenaManager am = plugin.arenas();
        switch (sub) {
            case "lista", "list" -> {
                lang().send(s, "admin-arena-list-header");
                for (String x : am.ids()) {
                    BuiltArena b = am.custom().get(x);
                    if (b == null) s.sendMessage(lang().get("admin-arena-list-style", "id", x));
                    else s.sendMessage(lang().get("admin-arena-list-built", "id", x, "size", b.sx + "×" + b.sy + "×" + b.sz,
                            "spawns", b.spawns.size(), "state", lang().get(b.spawns.size() >= 2 ? "admin-ready" : "admin-not-ready")));
                }
                return;
            }
            default -> { }
        }
        if (!(s instanceof Player p)) { lang().send(s, "player-only"); return; }
        switch (sub) {
            case "varita", "wand" -> {
                p.getInventory().addItem(wand());
                lang().send(p, "admin-wand");
            }
            case "pos1", "pos2" -> setPos(p, sub.equals("pos1") ? 0 : 1, p.getLocation().getBlock().getLocation());
            case "crear", "create" -> {
                if (!validId(p, id)) return;
                if (am.exists(id)) { lang().send(p, "admin-exists", "id", id); return; }
                Location[] sel = selections.get(p.getUniqueId());
                if (sel == null || sel[0] == null || sel[1] == null) { lang().send(p, "admin-no-selection"); return; }
                if (!sel[0].getWorld().equals(sel[1].getWorld())) { lang().send(p, "admin-selection-worlds"); return; }
                if (am.isArenaWorld(sel[0].getWorld())) { lang().send(p, "admin-selection-arena-world"); return; }
                int sx = Math.abs(sel[0].getBlockX() - sel[1].getBlockX()) + 1;
                int sy = Math.abs(sel[0].getBlockY() - sel[1].getBlockY()) + 1;
                int sz = Math.abs(sel[0].getBlockZ() - sel[1].getBlockZ()) + 1;
                int maxSide = am.spacing() - 20, maxY = plugin.getConfig().getInt("arena-max-height", 96);
                long maxVol = plugin.getConfig().getLong("arena-max-volume", 600000);
                if (sx > maxSide || sz > maxSide || sy > maxY || (long) sx * sy * sz > maxVol) {
                    lang().send(p, "admin-too-big", "size", sx + "×" + sy + "×" + sz, "side", maxSide, "height", maxY, "volume", maxVol);
                    return;
                }
                BuiltArena b = BuiltArena.capture(id, sel[0], sel[1]);
                if (!save(p, b)) return;
                lang().send(p, "admin-created", "id", id, "size", sx + "×" + sy + "×" + sz);
            }
            case "actualizar", "update" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                BuiltArena n = b.recapture();
                if (n == null) { lang().send(p, "admin-origin-missing", "world", b.originWorld); return; }
                if (save(p, n)) lang().send(p, "admin-updated", "id", id);
            }
            case "spawn" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                double[] rel = b.relative(p.getLocation());
                if (rel == null) { lang().send(p, "admin-spawn-outside", "id", id); return; }
                b.spawns.add(rel);
                if (save(p, b)) lang().send(p, "admin-spawn-added", "id", id, "n", b.spawns.size());
            }
            case "quitarspawns", "clearspawns" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                b.spawns.clear();
                if (save(p, b)) lang().send(p, "admin-spawns-cleared", "id", id);
            }
            case "nombre", "name" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                if (a.length < 4) { lang().send(p, "admin-usage-arena"); return; }
                b.name = String.join(" ", Arrays.copyOfRange(a, 3, a.length));
                if (save(p, b)) lang().send(p, "admin-renamed", "name", Lang.parse(b.name));
            }
            case "barreras", "barriers" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                b.closed = a.length > 3 ? List.of("on", "si", "sí", "true").contains(a[3].toLowerCase(Locale.ROOT)) : !b.closed;
                b.version = System.currentTimeMillis();
                if (save(p, b)) lang().send(p, b.closed ? "admin-barriers-on" : "admin-barriers-off", "id", id);
            }
            case "borrar", "delete" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                if (am.deleteCustom(id)) lang().send(p, "admin-deleted", "id", id);
            }
            case "ir", "tp" -> {
                BuiltArena b = built(p, id);
                if (b == null) return;
                goTo(p, b);
            }
            default -> lang().send(p, "admin-usage-arena");
        }
    }

    /** /duel kit ... */
    void kit(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "lista";
        String id = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : null;
        if (sub.equals("lista") || sub.equals("list")) {
            lang().send(s, "admin-kit-list-header");
            for (Kit k : plugin.allKits()) s.sendMessage(lang().get("admin-kit-list-line", "id", k.id, "name", k.displayName(),
                    "arena", k.arena, "state", lang().get(k.enabled ? "admin-enabled" : "admin-disabled")));
            return;
        }
        if (!(s instanceof Player p)) { lang().send(s, "player-only"); return; }
        switch (sub) {
            case "crear", "create" -> {
                if (!validId(p, id)) return;
                if (plugin.anyKit(id) != null) { lang().send(p, "admin-exists", "id", id); return; }
                ItemStack[] layout = fromInventory(p.getInventory());
                ItemStack hand = p.getInventory().getItemInMainHand();
                String arena = a.length > 3 && plugin.arenas().exists(a[3].toLowerCase(Locale.ROOT)) ? a[3].toLowerCase(Locale.ROOT)
                        : plugin.arenas().ids().get(0);
                editKit(id, sec -> {
                    sec.set("name", "<yellow><bold>" + id + "</bold></yellow>");
                    sec.set("icon", hand.getType().isAir() ? "IRON_SWORD" : hand.getType().name());
                    sec.set("description", List.of("<gray>Kit creado en el servidor"));
                    sec.set("arena", arena);
                    sec.set("contents", Kit.encode(layout));
                });
                lang().send(p, "admin-kit-created", "id", id, "arena", arena);
            }
            case "editar", "edit" -> {
                Kit k = kitOf(p, id);
                if (k != null) KitEditor.open(p, k, lang());
            }
            case "arena" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                if (a.length < 4) { arenaPicker(p, k); return; }
                setArena(p, k, a[3].toLowerCase(Locale.ROOT));
            }
            case "icono", "icon" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                setIcon(p, k);
            }
            case "nombre", "name" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                if (a.length < 4) { lang().send(p, "admin-usage-kit"); return; }
                String name = String.join(" ", Arrays.copyOfRange(a, 3, a.length));
                editKit(k.id, sec -> sec.set("name", name));
                lang().send(p, "admin-renamed", "name", Lang.parse(name));
            }
            case "descripcion", "description" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                if (a.length < 4) { lang().send(p, "admin-usage-kit"); return; }
                List<String> lines = new ArrayList<>();
                for (String l : String.join(" ", Arrays.copyOfRange(a, 3, a.length)).split("\\|")) lines.add("<gray>" + l.trim());
                editKit(k.id, sec -> sec.set("description", lines));
                lang().send(p, "admin-kit-saved", "id", k.id);
            }
            case "activar", "enable", "desactivar", "disable" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                toggle(p, k, sub.equals("activar") || sub.equals("enable"));
            }
            case "borrar", "delete" -> {
                Kit k = kitOf(p, id);
                if (k == null) return;
                deleteKit(p, k);
            }
            default -> lang().send(p, "admin-usage-kit");
        }
    }

    // ================================================================ menú de administración

    void mainMenu(Player p) {
        Menu m = new Menu(3, lang().get("admin-menu-title"));
        m.set(11, Menu.item(Material.CHEST, lang().item("admin-menu-kits"), lang().itemList("admin-menu-kits-lore", "count", plugin.allKits().size())), x -> { click(x); kitsMenu(x); });
        m.set(13, Menu.item(Material.GOLDEN_AXE, lang().item("admin-menu-wand"), lang().itemList("admin-menu-wand-lore")), x -> {
            click(x);
            x.getInventory().addItem(wand());
            lang().send(x, "admin-wand");
        });
        m.set(15, Menu.item(Material.FILLED_MAP, lang().item("admin-menu-arenas"), lang().itemList("admin-menu-arenas-lore", "count", plugin.arenas().ids().size())), x -> { click(x); arenasMenu(x); });
        m.set(22, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void kitsMenu(Player p) {
        List<Kit> kits = plugin.allKits();
        Menu m = new Menu(6, lang().get("admin-kits-title"));
        int i = 0;
        for (Kit k : kits) {
            if (i >= 36) break;
            List<Component> lore = new ArrayList<>(lang().itemList("admin-kit-lore", "arena", arenaName(k.arena),
                    "state", lang().get(k.enabled ? "admin-enabled" : "admin-disabled")));
            m.set(9 + i, Menu.item(k.icon, k.displayName(), lore), x -> { click(x); kitMenu(x, k.id); });
            i++;
        }
        m.set(45, Menu.item(Material.ARROW, lang().item("admin-back"), List.of()), x -> { click(x); mainMenu(x); });
        m.set(49, Menu.item(Material.WRITABLE_BOOK, lang().item("admin-new-kit"), lang().itemList("admin-new-kit-lore")), null);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void kitMenu(Player p, String id) {
        Kit k = plugin.anyKit(id);
        if (k == null) { kitsMenu(p); return; }
        Menu m = new Menu(4, lang().get("admin-kit-title", "name", k.displayName()));
        m.set(4, Menu.item(k.icon, k.displayName(), lang().itemList("admin-kit-lore", "arena", arenaName(k.arena),
                "state", lang().get(k.enabled ? "admin-enabled" : "admin-disabled"))), null);
        m.set(10, Menu.item(Material.CHEST, lang().item("admin-kit-edit"), lang().itemList("admin-kit-edit-lore")), x -> { click(x); KitEditor.open(x, k, lang()); });
        m.set(12, Menu.item(Material.MAP, lang().item("admin-kit-arena", "arena", arenaName(k.arena)), lang().itemList("admin-kit-arena-lore")), x -> { click(x); arenaPicker(x, k); });
        m.set(14, Menu.item(Material.ITEM_FRAME, lang().item("admin-kit-icon"), lang().itemList("admin-kit-icon-lore")), x -> { click(x); setIcon(x, k); kitMenu(x, k.id); });
        m.set(16, Menu.item(k.enabled ? Material.LIME_DYE : Material.GRAY_DYE, lang().item(k.enabled ? "admin-kit-disable" : "admin-kit-enable"), List.of()),
                x -> { click(x); toggle(x, k, !k.enabled); kitMenu(x, k.id); });
        m.set(22, Menu.item(Material.NAME_TAG, lang().item("admin-kit-texts"), lang().itemList("admin-kit-texts-lore", "id", k.id)), null);
        m.set(27, Menu.item(Material.ARROW, lang().item("admin-back"), List.of()), x -> { click(x); kitsMenu(x); });
        m.set(35, Menu.item(Material.BARRIER, lang().item("admin-delete"), lang().itemList("admin-delete-lore")), x -> { click(x); confirm(x, () -> { deleteKit(x, k); kitsMenu(x); }, () -> kitMenu(x, k.id)); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void arenaPicker(Player p, Kit k) {
        List<String> ids = plugin.arenas().ids();
        Menu m = new Menu(6, lang().get("admin-picker-title", "name", k.displayName()));
        int i = 0;
        for (String id : ids) {
            if (i >= 45) break;
            boolean built = plugin.arenas().custom().containsKey(id);
            boolean usable = plugin.arenas().usable(id);
            Material icon = !usable ? Material.RED_STAINED_GLASS : id.equals(k.arena) ? Material.LIME_CONCRETE : built ? Material.BRICKS : Material.STONE_BRICKS;
            m.set(i, Menu.item(icon, Lang.noItalic(arenaName(id)), lang().itemList(built ? "admin-picker-built" : "admin-picker-style",
                    "id", id, "state", lang().get(usable ? "admin-ready" : "admin-not-ready"))), x -> {
                click(x);
                setArena(x, k, id);
                kitMenu(x, k.id);
            });
            i++;
        }
        m.set(49, Menu.item(Material.ARROW, lang().item("admin-back"), List.of()), x -> { click(x); kitMenu(x, k.id); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void arenasMenu(Player p) {
        ArenaManager am = plugin.arenas();
        Menu m = new Menu(6, lang().get("admin-arenas-title"));
        int i = 0;
        for (String id : am.ids()) {
            if (i >= 45) break;
            BuiltArena b = am.custom().get(id);
            if (b == null) {
                m.set(i, Menu.item(Material.STONE_BRICKS, Lang.noItalic(arenaName(id)), lang().itemList("admin-arena-style-lore", "id", id)), null);
            } else {
                boolean ok = b.spawns.size() >= 2;
                m.set(i, Menu.item(ok ? Material.BRICKS : Material.RED_STAINED_GLASS, Lang.parse(b.name), lang().itemList("admin-arena-built-lore",
                        "id", id, "size", b.sx + "×" + b.sy + "×" + b.sz, "spawns", b.spawns.size(),
                        "state", lang().get(ok ? "admin-ready" : "admin-not-ready"))), x -> { click(x); arenaMenu(x, id); });
            }
            i++;
        }
        m.set(45, Menu.item(Material.ARROW, lang().item("admin-back"), List.of()), x -> { click(x); mainMenu(x); });
        m.set(49, Menu.item(Material.WRITABLE_BOOK, lang().item("admin-new-arena"), lang().itemList("admin-new-arena-lore")), null);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void arenaMenu(Player p, String id) {
        BuiltArena b = plugin.arenas().custom().get(id);
        if (b == null) { arenasMenu(p); return; }
        Menu m = new Menu(4, lang().get("admin-arena-title", "name", Lang.parse(b.name)));
        m.set(4, Menu.item(Material.BRICKS, Lang.parse(b.name), lang().itemList("admin-arena-built-lore", "id", id, "size", b.sx + "×" + b.sy + "×" + b.sz,
                "spawns", b.spawns.size(), "state", lang().get(b.spawns.size() >= 2 ? "admin-ready" : "admin-not-ready"))), null);
        m.set(10, Menu.item(Material.ENDER_PEARL, lang().item("admin-arena-go"), lang().itemList("admin-arena-go-lore")), x -> { click(x); x.closeInventory(); goTo(x, b); });
        m.set(12, Menu.item(Material.RESPAWN_ANCHOR, lang().item("admin-arena-spawns", "n", b.spawns.size()), lang().itemList("admin-arena-spawns-lore", "id", id)), null);
        m.set(14, Menu.item(Material.CLOCK, lang().item("admin-arena-update"), lang().itemList("admin-arena-update-lore")), x -> {
            click(x);
            BuiltArena n = b.recapture();
            if (n == null) lang().send(x, "admin-origin-missing", "world", b.originWorld);
            else if (save(x, n)) lang().send(x, "admin-updated", "id", id);
            arenaMenu(x, id);
        });
        m.set(16, Menu.item(b.closed ? Material.GLASS : Material.TINTED_GLASS,
                lang().item(b.closed ? "admin-arena-barriers-on" : "admin-arena-barriers-off"), lang().itemList("admin-arena-barriers-lore")), x -> {
            click(x);
            b.closed = !b.closed;
            b.version = System.currentTimeMillis();
            save(x, b);
            arenaMenu(x, id);
        });
        m.set(27, Menu.item(Material.ARROW, lang().item("admin-back"), List.of()), x -> { click(x); arenasMenu(x); });
        m.set(35, Menu.item(Material.BARRIER, lang().item("admin-delete"), lang().itemList("admin-delete-lore")), x -> {
            click(x);
            confirm(x, () -> { if (plugin.arenas().deleteCustom(id)) lang().send(x, "admin-deleted", "id", id); arenasMenu(x); }, () -> arenaMenu(x, id));
        });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    private void confirm(Player p, Runnable yes, Runnable no) {
        Menu m = new Menu(3, lang().get("admin-confirm-title"));
        m.set(11, Menu.item(Material.LIME_CONCRETE, lang().item("admin-confirm-yes"), List.of()), x -> { click(x); yes.run(); });
        m.set(15, Menu.item(Material.RED_CONCRETE, lang().item("admin-confirm-no"), List.of()), x -> { click(x); no.run(); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    // ================================================================ acciones

    private Component arenaName(String id) {
        BuiltArena b = plugin.arenas().custom().get(id);
        if (b != null) return Lang.parse(b.name);
        return Component.text(id);
    }

    private void setArena(Player p, Kit k, String arena) {
        if (!plugin.arenas().exists(arena)) { lang().send(p, "admin-arena-missing", "id", arena); return; }
        editKit(k.id, sec -> sec.set("arena", arena));
        lang().send(p, plugin.arenas().usable(arena) ? "admin-kit-arena-set" : "admin-kit-arena-set-not-ready", "id", k.id, "arena", arena);
    }

    private void setIcon(Player p, Kit k) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) { lang().send(p, "admin-kit-icon-empty"); return; }
        editKit(k.id, sec -> sec.set("icon", hand.getType().name()));
        lang().send(p, "admin-kit-saved", "id", k.id);
    }

    private void toggle(Player p, Kit k, boolean on) {
        editKit(k.id, sec -> sec.set("enabled", on));
        lang().send(p, on ? "admin-kit-enabled" : "admin-kit-disabled", "id", k.id);
    }

    private void deleteKit(Player p, Kit k) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(plugin.kitsFile());
        y.set("kits." + k.id, null);
        if (saveKits(p, y)) lang().send(p, "admin-deleted", "id", k.id);
    }

    void saveKitItems(Player p, String id, ItemStack[] layout) {
        editKit(id, sec -> {
            sec.set("contents", Kit.encode(layout));
            sec.set("armor", null);
            sec.set("offhand", null);
            sec.set("items", null);
        });
        lang().send(p, "admin-kit-saved", "id", id);
    }

    private void editKit(String id, java.util.function.Consumer<ConfigurationSection> change) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(plugin.kitsFile());
        ConfigurationSection sec = y.getConfigurationSection("kits." + id);
        if (sec == null) sec = y.createSection("kits." + id);
        change.accept(sec);
        saveKits(null, y);
    }

    private boolean saveKits(Player p, YamlConfiguration y) {
        try {
            y.save(plugin.kitsFile());
            plugin.reloadKits();
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("No pude guardar kits.yml: " + e.getMessage());
            if (p != null) lang().send(p, "admin-save-error");
            return false;
        }
    }

    private boolean save(Player p, BuiltArena b) {
        try {
            plugin.arenas().saveCustom(b);
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("No pude guardar la arena " + b.id + ": " + e.getMessage());
            lang().send(p, "admin-save-error");
            return false;
        }
    }

    private void goTo(Player p, BuiltArena b) {
        World w = Bukkit.getWorld(b.originWorld);
        if (w == null) { lang().send(p, "admin-origin-missing", "world", b.originWorld); return; }
        if (plugin.duels().duelOf(p.getUniqueId()) != null) { lang().send(p, "admin-in-duel"); return; }
        Location l = b.spawns.isEmpty() ? new Location(w, b.ox + b.sx / 2.0, b.oy + b.sy, b.oz + b.sz / 2.0)
                : new Location(w, b.ox + b.spawns.get(0)[0], b.oy + b.spawns.get(0)[1], b.oz + b.spawns.get(0)[2],
                (float) b.spawns.get(0)[3], (float) b.spawns.get(0)[4]);
        p.teleport(l);
    }

    private boolean validId(Player p, String id) {
        if (id == null || !ID.matcher(id).matches()) { lang().send(p, "admin-bad-id"); return false; }
        return true;
    }

    private BuiltArena built(Player p, String id) {
        BuiltArena b = id == null ? null : plugin.arenas().custom().get(id);
        if (b == null) lang().send(p, "admin-arena-missing", "id", id == null ? "?" : id);
        return b;
    }

    private Kit kitOf(Player p, String id) {
        Kit k = id == null ? null : plugin.anyKit(id);
        if (k == null) lang().send(p, "admin-kit-missing", "id", id == null ? "?" : id);
        return k;
    }

    private static ItemStack[] fromInventory(PlayerInventory inv) {
        ItemStack[] l = new ItemStack[41];
        for (int i = 0; i < 36; i++) l[i] = clone(inv.getItem(i));
        l[36] = clone(inv.getHelmet());
        l[37] = clone(inv.getChestplate());
        l[38] = clone(inv.getLeggings());
        l[39] = clone(inv.getBoots());
        l[40] = clone(inv.getItemInOffHand());
        return l;
    }

    private static ItemStack clone(ItemStack i) { return i == null || i.getType().isAir() ? null : i.clone(); }

    // ================================================================ varita

    private ItemStack wand() {
        ItemStack it = Menu.item(Material.GOLDEN_AXE, lang().item("admin-wand-name"), lang().itemList("admin-wand-lore"));
        var meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    private boolean isWand(ItemStack it) {
        return it != null && it.getType() == Material.GOLDEN_AXE && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE);
    }

    private void setPos(Player p, int i, Location l) {
        Location[] sel = selections.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
        sel[i] = l;
        String size = "";
        if (sel[0] != null && sel[1] != null && sel[0].getWorld().equals(sel[1].getWorld())) {
            size = (Math.abs(sel[0].getBlockX() - sel[1].getBlockX()) + 1) + "×" + (Math.abs(sel[0].getBlockY() - sel[1].getBlockY()) + 1)
                    + "×" + (Math.abs(sel[0].getBlockZ() - sel[1].getBlockZ()) + 1);
        }
        lang().send(p, size.isEmpty() ? "admin-pos" : "admin-pos-size", "n", i + 1,
                "pos", l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ(), "size", size);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onWand(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null || !isWand(e.getItem())) return;
        if (!e.getPlayer().hasPermission("duelos.admin")) return;
        if (e.getAction() != Action.LEFT_CLICK_BLOCK && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        e.setCancelled(true);
        setPos(e.getPlayer(), e.getAction() == Action.LEFT_CLICK_BLOCK ? 0 : 1, e.getClickedBlock().getLocation());
    }

    /** En creativo el clic izquierdo rompe el bloque al instante: con la varita no. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onWandBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (isWand(e.getPlayer().getInventory().getItemInMainHand()) && e.getPlayer().hasPermission("duelos.admin")) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { selections.remove(e.getPlayer().getUniqueId()); }

    // ================================================================ editor de ítems del kit

    /**
     * Cofre de 6 filas: filas 1-3 = inventario, fila 4 = barra rápida, fila 5 = casco, pechera,
     * pantalones, botas y segunda mano. Se guarda al cerrar.
     */
    static final class KitEditor implements InventoryHolder {
        final String kitId;
        final Inventory inv;

        private KitEditor(String kitId, Component title) {
            this.kitId = kitId;
            this.inv = Bukkit.createInventory(this, 54, title);
        }

        @Override public Inventory getInventory() { return inv; }

        /** casilla del editor -> casilla del layout del kit (0-40), o -1 si es decoración. */
        static int toLayout(int raw) {
            if (raw < 27) return raw + 9;          // inventario principal
            if (raw < 36) return raw - 27;         // barra rápida
            if (raw < 41) return raw;              // 36-39 armadura, 40 segunda mano
            return -1;
        }

        static void open(Player p, Kit k, Lang lang) {
            KitEditor ed = new KitEditor(k.id, lang.get("admin-editor-title", "name", k.displayName()));
            ItemStack[] l = k.layout();
            for (int raw = 0; raw < 41; raw++) ed.inv.setItem(raw, l[toLayout(raw)]);
            ItemStack pane = Menu.item(Material.BLACK_STAINED_GLASS_PANE, Component.text(" "), List.of());
            for (int raw = 41; raw < 54; raw++) ed.inv.setItem(raw, pane);
            ed.inv.setItem(49, Menu.item(Material.BOOK, lang.item("admin-editor-help"), lang.itemList("admin-editor-help-lore")));
            p.openInventory(ed.inv);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEditorClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof KitEditor)) return;
        if (e.getClickedInventory() == e.getView().getTopInventory() && e.getRawSlot() >= 41) e.setCancelled(true);
        else if (e.isShiftClick() && e.getClickedInventory() != e.getView().getTopInventory()) {
            // el shift-clic desde tu inventario podría caer en la decoración: se hace a mano
            e.setCancelled(true);
            ItemStack it = e.getCurrentItem();
            if (it == null || it.getType().isAir()) return;
            Inventory top = e.getView().getTopInventory();
            for (int raw = 0; raw < 41; raw++) {
                ItemStack cur = top.getItem(raw);
                if (cur == null || cur.getType().isAir()) { top.setItem(raw, it.clone()); return; }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEditorDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof KitEditor)) return;
        for (int raw : e.getRawSlots()) if (raw >= 41 && raw < 54) { e.setCancelled(true); return; }
    }

    @EventHandler
    public void onEditorClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof KitEditor ed) || !(e.getPlayer() instanceof Player p)) return;
        ItemStack[] layout = new ItemStack[41];
        for (int raw = 0; raw < 41; raw++) {
            ItemStack it = ed.inv.getItem(raw);
            layout[toLayoutSafe(raw)] = it == null || it.getType().isAir() ? null : it.clone();
        }
        if (plugin.anyKit(ed.kitId) != null) saveKitItems(p, ed.kitId, layout);
    }

    private static int toLayoutSafe(int raw) { return KitEditor.toLayout(raw); }
}
