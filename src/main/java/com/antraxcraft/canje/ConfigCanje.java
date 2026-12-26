package com.antraxcraft.canje;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Configuración del mod (config/antraxcanje.json). Si no existe, se crea con premios de ejemplo. */
public final class ConfigCanje {
    public static final String MARCA_SIN_CONFIGURAR = "TU-SERVICIO";

    public static final class Recompensa {
        public String nombre = "";
        public String mensaje = "";
        public List<String> comandos = new ArrayList<>();
        public Recompensa() { }
        Recompensa(String nombre, String mensaje, String... comandos) {
            this.nombre = nombre; this.mensaje = mensaje; this.comandos = new ArrayList<>(List.of(comandos));
        }
    }

    /** Dirección del servicio de premios, sin barra final. Ejemplo: https://antrax-premios.tuusuario.workers.dev */
    public String url = "https://" + MARCA_SIN_CONFIGURAR + ".workers.dev";
    /** La misma clave que se guardó como CLAVE_MOD en Cloudflare. */
    public String clave = "PON_AQUI_LA_CLAVE_DEL_MOD";
    /** Avisar a todos en el chat cuando alguien canjea un trofeo. */
    public boolean anunciar = true;
    /** id del trofeo (el de trofeos.json) -> premio. {jugador} se cambia por el nombre del jugador. */
    public Map<String, Recompensa> recompensas = new LinkedHashMap<>();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public boolean configurado() {
        if (url == null || clave == null) return false;
        String u = url.trim();
        boolean local = u.startsWith("http://127.0.0.1") || u.startsWith("http://localhost");
        return (u.startsWith("https://") || local) && !u.contains(MARCA_SIN_CONFIGURAR) && !clave.isBlank() && !clave.startsWith("PON_AQUI");
    }

    public String urlBase() { return url.trim().replaceAll("/+$", ""); }

    public static ConfigCanje porDefecto() {
        ConfigCanje c = new ConfigCanje();
        Map<String, Recompensa> r = c.recompensas;
        r.put("mina_toques_100",   new Recompensa("Primeros golpes", "Recibiste 16 panes.", "give {jugador} minecraft:bread 16"));
        r.put("mina_toques_1000",  new Recompensa("Brazo de minero", "Recibiste 12 lingotes de hierro.", "give {jugador} minecraft:iron_ingot 12"));
        r.put("mina_toques_10000", new Recompensa("Manos de piedra", "Recibiste 16 lingotes de oro.", "give {jugador} minecraft:gold_ingot 16"));
        r.put("mina_pico_10",      new Recompensa("Pico bien afilado", "Recibiste un pico de hierro.", "give {jugador} minecraft:iron_pickaxe 1"));
        r.put("mina_pico_50",      new Recompensa("Herrero experto", "Recibiste un pico de diamante.", "give {jugador} minecraft:diamond_pickaxe 1"));
        r.put("mina_bloques_8",    new Recompensa("Coleccionista", "Recibiste 32 antorchas.", "give {jugador} minecraft:torch 32"));
        r.put("mina_bloques_20",   new Recompensa("Geólogo", "Recibiste 8 manzanas doradas.", "give {jugador} minecraft:golden_apple 8"));
        r.put("mina_obsidiana",    new Recompensa("Corazón de obsidiana", "Recibiste un lingote de netherita.", "give {jugador} minecraft:netherite_ingot 1"));
        r.put("memoria_1",         new Recompensa("Buena memoria", "Recibiste 8 zanahorias doradas.", "give {jugador} minecraft:golden_carrot 8"));
        r.put("memoria_10",        new Recompensa("Cabeza de elefante", "Recibiste 16 filetes cocidos.", "give {jugador} minecraft:cooked_beef 16"));
        r.put("memoria_rapida",    new Recompensa("Sin errores", "Recibiste 10 niveles de experiencia.", "xp add {jugador} 10 levels"));
        r.put("atrapa_50",         new Recompensa("Buenas manos", "Recibiste 16 lingotes de cobre.", "give {jugador} minecraft:copper_ingot 16"));
        r.put("atrapa_150",        new Recompensa("Ojo de halcón", "Recibiste 3 diamantes.", "give {jugador} minecraft:diamond 3"));
        r.put("atrapa_300",        new Recompensa("Lluvia de gemas", "Recibiste 16 esmeraldas.", "give {jugador} minecraft:emerald 16"));
        return c;
    }

    /** Lee el archivo; si no existe lo crea con los valores de ejemplo. */
    public static ConfigCanje cargar(Path archivo) throws IOException {
        if (!Files.exists(archivo)) {
            ConfigCanje c = porDefecto();
            if (archivo.getParent() != null) Files.createDirectories(archivo.getParent());
            try (Writer w = Files.newBufferedWriter(archivo, StandardCharsets.UTF_8)) { GSON.toJson(c, w); }
            return c;
        }
        try (Reader rd = Files.newBufferedReader(archivo, StandardCharsets.UTF_8)) {
            JsonObject o = JsonParser.parseReader(rd).getAsJsonObject();
            ConfigCanje c = GSON.fromJson(o, ConfigCanje.class);
            if (c.recompensas == null) c.recompensas = new LinkedHashMap<>();
            for (Recompensa r : c.recompensas.values()) if (r.comandos == null) r.comandos = new ArrayList<>();
            return c;
        }
    }
}
