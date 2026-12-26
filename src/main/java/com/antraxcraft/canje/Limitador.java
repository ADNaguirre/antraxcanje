package com.antraxcraft.canje;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Frena el spam de /canjear: una pausa entre intentos y un bloqueo temporal tras varios fallos seguidos. */
public final class Limitador {
    private static final long PAUSA_MS = 3_000;
    private static final int FALLOS_MAX = 5;
    private static final long VENTANA_MS = 10 * 60_000;
    private static final long BLOQUEO_MS = 5 * 60_000;

    private static final class Estado {
        long ultimo;
        int fallos;
        long primerFallo;
        long bloqueadoHasta;
    }

    private final Map<UUID, Estado> estados = new HashMap<>();

    /** Devuelve 0 si puede intentar ahora, o los segundos que debe esperar. */
    public synchronized long esperar(UUID id, long ahora) {
        Estado e = estados.computeIfAbsent(id, k -> new Estado());
        if (e.bloqueadoHasta > ahora) return segundos(e.bloqueadoHasta - ahora);
        if (e.ultimo + PAUSA_MS > ahora) return segundos(e.ultimo + PAUSA_MS - ahora);
        e.ultimo = ahora;
        return 0;
    }

    public synchronized void fallo(UUID id, long ahora) {
        Estado e = estados.computeIfAbsent(id, k -> new Estado());
        if (e.fallos == 0 || ahora - e.primerFallo > VENTANA_MS) { e.fallos = 0; e.primerFallo = ahora; }
        e.fallos++;
        if (e.fallos >= FALLOS_MAX) { e.bloqueadoHasta = ahora + BLOQUEO_MS; e.fallos = 0; }
    }

    public synchronized void exito(UUID id) {
        Estado e = estados.get(id);
        if (e != null) { e.fallos = 0; e.bloqueadoHasta = 0; }
    }

    private static long segundos(long ms) { return Math.max(1, (ms + 999) / 1000); }
}
