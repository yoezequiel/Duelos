package dev.duelos;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Inventario con acciones por casilla. Cualquier clic vale, también desde Bedrock. */
final class Menu implements InventoryHolder {
    private final Inventory inventory;
    private final Map<Integer, Consumer<Player>> actions = new HashMap<>();

    Menu(int rows, Component title) {
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    @Override public Inventory getInventory() { return inventory; }

    Menu set(int slot, ItemStack item, Consumer<Player> action) {
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
        return this;
    }

    Menu fill(Material glass) {
        ItemStack pane = item(glass, Component.text(" "), List.of());
        for (int i = 0; i < inventory.getSize(); i++) if (inventory.getItem(i) == null) inventory.setItem(i, pane);
        return this;
    }

    void click(Player p, int slot) {
        Consumer<Player> a = actions.get(slot);
        if (a != null) a.accept(p);
    }

    void open(Player p) { p.openInventory(inventory); }

    static ItemStack item(Material m, Component name, List<Component> lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        if (meta != null) {
            meta.displayName(Lang.noItalic(name));
            meta.lore(lore.stream().map(Lang::noItalic).toList());
            meta.addItemFlags(ItemFlag.values());
            i.setItemMeta(meta);
        }
        return i;
    }

    /** Placeholder de PlaceholderAPI que devuelve la textura base64 de un nombre ({name}); vacío = no se usa. */
    static String headTexture = "";

    static ItemStack head(OfflinePlayer owner, Component name, List<Component> lore) {
        ItemStack i = item(Material.PLAYER_HEAD, name, lore);
        if (owner != null && i.getItemMeta() instanceof SkullMeta sm) {
            String tex = owner.isOnline() ? null : texture(owner);
            if (tex != null) {
                PlayerProfile pr = Bukkit.createProfile(owner.getUniqueId(), owner.getName());
                pr.setProperty(new ProfileProperty("textures", tex));
                sm.setPlayerProfile(pr);
            } else {
                sm.setOwningPlayer(owner);
            }
            i.setItemMeta(sm);
        }
        return i;
    }

    /** Textura guardada para un jugador desconectado (en servidores no premium Mojang no la da). */
    private static String texture(OfflinePlayer owner) {
        String n = owner.getName();
        if (headTexture.isEmpty() || n == null || !Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return null;
        try {
            String v = PapiHook.parse(owner, headTexture.replace("{name}", n));
            return v == null || v.isBlank() || v.indexOf('%') >= 0 ? null : v.trim();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
