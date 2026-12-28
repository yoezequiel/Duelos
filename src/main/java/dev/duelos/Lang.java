package dev.duelos;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Mensajes en MiniMessage. Los valores que vienen de jugadores entran como texto sin interpretar. */
final class Lang {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final YamlConfiguration messages = new YamlConfiguration();
    private final YamlConfiguration fallback = new YamlConfiguration();

    Lang(Duelos plugin, String code) {
        String file = "lang/" + (code.equalsIgnoreCase("en") ? "en" : "es") + ".yml";
        File out = new File(plugin.getDataFolder(), file);
        if (!out.exists()) plugin.saveResource(file, false);
        try (var in = plugin.getResource(file)) {
            if (in != null) fallback.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            messages.load(out);
        } catch (Exception e) {
            plugin.getLogger().warning("No se pudo leer " + file + ": " + e.getMessage());
        }
    }

    /** Variables de texto: pares nombre, valor. Se insertan sin interpretar etiquetas. */
    static TagResolver vars(Object... kv) {
        List<TagResolver> list = new ArrayList<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String key = String.valueOf(kv[i]);
            Object v = kv[i + 1];
            list.add(v instanceof Component c ? Placeholder.component(key, c) : Placeholder.unparsed(key, String.valueOf(v)));
        }
        return TagResolver.resolver(list);
    }

    String raw(String key) {
        String v = messages.getString(key);
        return v != null ? v : fallback.getString(key, key);
    }

    List<String> rawList(String key) {
        List<String> v = messages.getStringList(key);
        return v.isEmpty() ? fallback.getStringList(key) : v;
    }

    Component get(String key, TagResolver r) { return MM.deserialize(raw(key), r); }
    Component get(String key, Object... kv) { return get(key, vars(kv)); }

    /** Texto para nombres y descripciones de ítems: sin la cursiva que el juego pone por defecto. */
    Component item(String key, Object... kv) { return noItalic(get(key, kv)); }

    List<Component> itemList(String key, Object... kv) {
        TagResolver r = vars(kv);
        List<Component> out = new ArrayList<>();
        for (String s : rawList(key)) out.add(noItalic(MM.deserialize(s, r)));
        return out;
    }

    static Component parse(String mini) { return noItalic(MM.deserialize(mini)); }

    static Component noItalic(Component c) {
        return c.decoration(TextDecoration.ITALIC) == TextDecoration.State.NOT_SET ? c.decoration(TextDecoration.ITALIC, false) : c;
    }

    void send(CommandSender to, String key, Object... kv) {
        to.sendMessage(get("prefix").append(get(key, kv)));
    }
}
