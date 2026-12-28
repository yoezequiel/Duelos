package dev.duelos;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcesTest {
    private static YamlConfiguration load(String path) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(ResourcesTest.class.getResourceAsStream("/" + path), path), StandardCharsets.UTF_8));
    }

    @Test
    void languagesHaveTheSameKeys() {
        Set<String> es = load("lang/es.yml").getKeys(true), en = load("lang/en.yml").getKeys(true);
        assertEquals(es, en);
    }

    @Test
    void everyKitUsesAnExistingArena() {
        YamlConfiguration kits = load("kits.yml"), arenas = load("arenas.yml");
        Set<String> ids = kits.getConfigurationSection("kits").getKeys(false);
        assertFalse(ids.isEmpty());
        for (String id : ids) {
            String arena = kits.getString("kits." + id + ".arena");
            assertNotNull(arena, id);
            assertTrue(arenas.isConfigurationSection("arenas." + arena), id + " -> " + arena);
        }
    }

    @Test
    void categoriesParseBothLanguages() {
        assertEquals(Stats.Category.STREAK, Stats.Category.parse("racha"));
        assertEquals(Stats.Category.STREAK, Stats.Category.parse("streak"));
        assertEquals(Stats.Category.WINS, Stats.Category.parse(null));
        assertEquals(Stats.Category.WINS, Stats.Category.PLAYED.next());
    }
}
