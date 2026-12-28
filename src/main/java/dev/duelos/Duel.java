package dev.duelos;

import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

/** Un duelo en curso entre dos jugadores. */
final class Duel {
    enum State { COUNTDOWN, FIGHT, ENDING }

    final UUID a, b;
    final String nameA, nameB;
    final Kit kit;
    final ArenaManager.Slot slot;
    State state = State.COUNTDOWN;
    BukkitTask task;
    BukkitTask hud;
    int seconds;

    Duel(UUID a, String nameA, UUID b, String nameB, Kit kit, ArenaManager.Slot slot) {
        this.a = a;
        this.nameA = nameA;
        this.b = b;
        this.nameB = nameB;
        this.kit = kit;
        this.slot = slot;
    }

    UUID opponent(UUID id) { return id.equals(a) ? b : a; }

    String name(UUID id) { return id.equals(a) ? nameA : nameB; }

    boolean has(UUID id) { return a.equals(id) || b.equals(id); }
}
