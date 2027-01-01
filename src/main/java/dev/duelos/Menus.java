package dev.duelos;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Menús del plugin: kits, principal, solicitudes, estadísticas y top. */
final class Menus {
    private final Duelos plugin;

    Menus(Duelos plugin) { this.plugin = plugin; }

    private Lang lang() { return plugin.lang(); }

    private static void click(Player p) { p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f); }

    void kits(Player viewer, Player target) {
        List<Kit> kits = plugin.kits();
        int rows = Math.min(6, Math.max(3, (kits.size() + 6) / 7 + 2));
        Menu m = new Menu(rows, lang().get("menu-kits-title", "player", target.getName()));
        Stats.Entry mine = plugin.stats().get(viewer.getUniqueId());
        int i = 0;
        for (Kit k : kits) {
            int slot = 10 + (i / 7) * 9 + (i % 7);
            if (slot >= rows * 9 - 9) break;
            List<Component> lore = new ArrayList<>();
            lore.add(Component.empty());
            for (String d : k.description) lore.add(Lang.parse(d));
            lore.add(Component.empty());
            lore.add(lang().item("kit-wins", "wins", mine == null ? 0 : mine.kitWins.getOrDefault(k.id, 0)));
            lore.add(lang().item("kit-click"));
            m.set(slot, Menu.item(k.icon, k.displayName(), lore), p -> {
                click(p);
                p.closeInventory();
                plugin.duels().request(p, Bukkit.getPlayerExact(target.getName()), k);
            });
            i++;
        }
        m.set(rows * 9 - 5, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.BLACK_STAINED_GLASS_PANE).open(viewer);
    }

    /** El líder de la party elige el kit; al hacer clic entran todos. */
    void partyKits(Player leader) {
        List<Kit> kits = plugin.kits();
        int rows = Math.min(6, Math.max(3, (kits.size() + 6) / 7 + 2));
        PartyManager.Party party = plugin.parties().of(leader.getUniqueId());
        int count = party == null ? 0 : party.members.size();
        Menu m = new Menu(rows, lang().get("menu-party-kits-title", "count", count));
        int i = 0;
        for (Kit k : kits) {
            int slot = 10 + (i / 7) * 9 + (i % 7);
            if (slot >= rows * 9 - 9) break;
            List<Component> lore = new ArrayList<>();
            lore.add(Component.empty());
            for (String d : k.description) lore.add(Lang.parse(d));
            lore.add(Component.empty());
            lore.add(lang().item("party-kit-click"));
            m.set(slot, Menu.item(k.icon, k.displayName(), lore), p -> {
                click(p);
                p.closeInventory();
                plugin.parties().start(p, k);
            });
            i++;
        }
        m.set(rows * 9 - 5, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.BLACK_STAINED_GLASS_PANE).open(leader);
    }

    void main(Player p) {
        Menu m = new Menu(3, lang().get("menu-main-title"));
        int pending = plugin.duels().requestsFor(p.getUniqueId()).size();
        m.set(10, Menu.item(pending > 0 ? Material.WRITABLE_BOOK : Material.BOOK, lang().get("main-requests"),
                List.of(Component.empty(), lang().item("main-requests-lore", "count", pending))), x -> { click(x); requests(x); });
        m.set(11, Menu.head(p, lang().get("main-stats"), List.of()), x -> { click(x); stats(x, x.getUniqueId(), x.getName()); });
        m.set(13, Menu.item(Material.GOLDEN_HELMET, lang().get("main-top"), List.of()), x -> { click(x); top(x, Stats.Category.WINS); });
        PartyManager.Party party = plugin.parties().of(p.getUniqueId());
        m.set(12, Menu.item(Material.TOTEM_OF_UNDYING, lang().get("main-party"), lang().itemList(party == null ? "main-party-lore" : "main-party-lore-in",
                "count", party == null ? 0 : party.members.size())), x -> { click(x); x.closeInventory(); plugin.parties().info(x); });
        m.set(15, Menu.item(Material.ENDER_EYE, lang().get("main-spectate"),
                List.of(Component.empty(), lang().item("main-spectate-lore", "count", plugin.duels().activeDuels()))), x -> { click(x); spectate(x); });
        List<Component> help = new ArrayList<>();
        help.add(Component.empty());
        help.addAll(lang().itemList("main-help-lore"));
        m.set(16, Menu.item(Material.IRON_SWORD, lang().get("main-help"), help), null);
        m.set(22, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void spectate(Player p) {
        List<Duel> live = plugin.duels().liveDuels();
        Menu m = new Menu(4, lang().get("menu-spectate-title"));
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        for (int i = 0; i < live.size() && i < slots.length; i++) {
            Duel d = live.get(i);
            m.set(slots[i], Menu.head(Bukkit.getOfflinePlayer(d.a), d.party
                            ? lang().get("spectate-item-party", "player", d.nameA, "count", d.names.size(), "alive", d.alive.size())
                            : lang().get("spectate-item", "a", d.nameA, "b", d.nameB),
                    lang().itemList("spectate-item-lore", "kit", d.kit.displayName())), x -> {
                x.closeInventory();
                plugin.duels().spectate(x, Bukkit.getPlayer(d.a));
            });
        }
        if (live.isEmpty()) m.set(13, Menu.item(Material.PAPER, lang().get("spectate-none"), List.of()), null);
        m.set(27, Menu.item(Material.ARROW, lang().get("back"), List.of()), x -> { click(x); main(x); });
        m.set(31, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.PURPLE_STAINED_GLASS_PANE).open(p);
    }

    void requests(Player p) {
        List<DuelManager.Request> list = plugin.duels().requestsFor(p.getUniqueId());
        Menu m = new Menu(3, lang().get("main-requests"));
        long now = System.currentTimeMillis();
        int slot = 10;
        for (DuelManager.Request r : list) {
            if (slot > 16) break;
            Kit k = plugin.kit(r.kit());
            Component kitName = k == null ? Component.text(r.kit()) : k.displayName();
            OfflinePlayer sender = Bukkit.getOfflinePlayer(r.sender());
            m.set(slot++, Menu.head(sender, lang().get("request-item", "player", r.senderName()),
                    lang().itemList("request-item-lore", "kit", kitName, "seconds", Math.max(0, (r.expires() - now) / 1000))), x -> {
                x.closeInventory();
                plugin.duels().accept(x, r.senderName());
            });
        }
        m.set(18, Menu.item(Material.ARROW, lang().get("back"), List.of()), x -> { click(x); main(x); });
        m.set(22, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    void stats(Player viewer, UUID id, String name) {
        Stats.Entry e = plugin.stats().get(id);
        if (e == null) e = new Stats.Entry();
        Menu m = new Menu(4, lang().get("menu-stats-title", "player", name));
        m.set(4, Menu.head(Bukkit.getOfflinePlayer(id), Lang.parse("<white><bold>").append(Component.text(name)), List.of()), null);
        m.set(10, stat(Material.EMERALD, "<green><bold>" + lang().raw("cat-wins"), e.wins), null);
        m.set(11, stat(Material.REDSTONE, "<red><bold>" + lang().raw("stat-losses"), e.losses), null);
        m.set(12, stat(Material.GOLD_NUGGET, "<yellow><bold>" + lang().raw("stat-draws"), e.draws), null);
        m.set(14, stat(Material.COMPARATOR, "<white><bold>" + lang().raw("cat-ratio"), Stats.value(e, Stats.Category.RATIO)), null);
        m.set(15, stat(Material.BLAZE_POWDER, "<gold><bold>" + lang().raw("stat-streak"), e.streak), null);
        m.set(16, stat(Material.NETHER_STAR, "<gold><bold>" + lang().raw("cat-streak"), e.best), null);
        m.set(13, stat(Material.TOTEM_OF_UNDYING, "<light_purple><bold>" + lang().raw("stat-party"), e.partyWins + " / " + e.partyPlayed), null);
        int slot = 19;
        for (Kit k : plugin.kits()) {
            if (slot > 25) break;
            int w = e.kitWins.getOrDefault(k.id, 0);
            var it = Menu.item(k.icon, k.displayName(), List.of(Component.empty(), lang().item("kit-wins", "wins", w)));
            it.setAmount(Math.max(1, Math.min(64, w)));
            m.set(slot++, it, null);
        }
        m.set(27, Menu.item(Material.ARROW, lang().get("back"), List.of()), x -> { click(x); main(x); });
        m.set(31, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(viewer);
    }

    private static org.bukkit.inventory.ItemStack stat(Material m, String name, Object value) {
        return Menu.item(m, Lang.parse(name), List.of(Component.empty(), Lang.parse("<white>" + value)));
    }

    void top(Player p, Stats.Category cat) {
        String catName = lang().raw(cat.langKey);
        Menu m = new Menu(5, lang().get("menu-top-title", "category", catName));
        List<Stats.Entry> top = plugin.stats().top(cat, 10);
        int[] slots = {4, 12, 14, 20, 21, 22, 23, 24, 30, 32};
        for (int i = 0; i < top.size() && i < slots.length; i++) {
            Stats.Entry e = top.get(i);
            Map.Entry<UUID, Stats.Entry> found = plugin.stats().byName(e.name);
            OfflinePlayer owner = found == null ? null : Bukkit.getOfflinePlayer(found.getKey());
            var head = Menu.head(owner, lang().get("top-item", "pos", i + 1, "player", e.name),
                    List.of(Component.empty(), lang().item("top-item-lore", "category", catName, "value", Stats.value(e, cat))));
            head.setAmount(i + 1);
            m.set(slots[i], head, null);
        }
        Stats.Category next = cat.next();
        m.set(36, Menu.item(Material.ARROW, lang().get("back"), List.of()), x -> { click(x); main(x); });
        m.set(40, Menu.item(Material.CLOCK, Lang.parse("<yellow><bold>" + lang().raw(next.langKey) + " »"), List.of()), x -> { click(x); top(x, next); });
        m.set(44, Menu.item(Material.BARRIER, lang().get("close"), List.of()), Player::closeInventory);
        if (top.isEmpty()) m.set(22, Menu.item(Material.PAPER, lang().get("top-empty"), List.of()), null);
        m.fill(Material.ORANGE_STAINED_GLASS_PANE).open(p);
    }
}
