package dev.duelos;

import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Un duelo en curso: 1v1 o una party (todos contra todos, gana el último en pie). */
final class Duel {
    enum State { COUNTDOWN, FIGHT, ENDING }

    /** En una party: a = líder, b = el primer rival (para menús y mensajes). */
    final UUID a, b;
    final String nameA, nameB;
    final Kit kit;
    final ArenaManager.Slot slot;
    final boolean party;
    /** Todos los que entraron, en orden. */
    final Map<UUID, String> names = new LinkedHashMap<>();
    /** Siguen en pie. */
    final Set<UUID> alive = new LinkedHashSet<>();
    State state = State.COUNTDOWN;
    /** La arena ya se liberó. */
    boolean released;
    BukkitTask task;
    BukkitTask hud;
    int seconds;

    Duel(UUID a, String nameA, UUID b, String nameB, Kit kit, ArenaManager.Slot slot) {
        this(Map.of(a, nameA, b, nameB), a, b, kit, slot, false);
    }

    private Duel(Map<UUID, String> players, UUID a, UUID b, Kit kit, ArenaManager.Slot slot, boolean party) {
        this.a = a;
        this.b = b;
        this.nameA = players.get(a);
        this.nameB = players.get(b);
        this.kit = kit;
        this.slot = slot;
        this.party = party;
        names.put(a, nameA);
        names.put(b, nameB);
        for (Map.Entry<UUID, String> e : players.entrySet()) names.putIfAbsent(e.getKey(), e.getValue());
        alive.addAll(names.keySet());
    }

    /** players en orden, el primero es el líder. */
    static Duel party(LinkedHashMap<UUID, String> players, Kit kit, ArenaManager.Slot slot) {
        List<UUID> ids = new ArrayList<>(players.keySet());
        return new Duel(players, ids.get(0), ids.get(1), kit, slot, true);
    }

    /** Solo para 1v1. */
    UUID opponent(UUID id) { return id.equals(a) ? b : a; }

    String name(UUID id) { return names.getOrDefault(id, "?"); }

    boolean has(UUID id) { return names.containsKey(id); }

    List<UUID> players() { return new ArrayList<>(names.keySet()); }
}
