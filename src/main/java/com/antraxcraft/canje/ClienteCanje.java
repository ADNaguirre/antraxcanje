package com.antraxcraft.canje;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Habla con el servicio de premios. Nunca bloquea el hilo del servidor: devuelve un CompletableFuture. */
public final class ClienteCanje {
    /** motivo: no_existe, otro_jugador, usado, sin_permiso, red. */
    public record Respuesta(boolean ok, String motivo, String trofeo) {
        public boolean errorDeRed() { return !ok && ("red".equals(motivo) || "sin_permiso".equals(motivo)); }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

    public CompletableFuture<Respuesta> canjear(String urlBase, String clave, String codigo, String nombre) {
        try {
            String cuerpo = "{\"codigo\":\"" + escapar(codigo) + "\",\"nombre\":\"" + escapar(nombre) + "\"}";
            HttpRequest req = HttpRequest.newBuilder(URI.create(urlBase + "/canjear"))
                    .timeout(Duration.ofSeconds(8))
                    .header("content-type", "application/json")
                    .header("user-agent", "AntraxCanje/1.0")
                    .header("X-Clave-Mod", clave)
                    .POST(HttpRequest.BodyPublishers.ofString(cuerpo))
                    .build();
            return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(r -> interpretar(r.statusCode(), r.body()))
                    .exceptionally(e -> new Respuesta(false, "red", null));
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(new Respuesta(false, "red", null));
        }
    }

    static Respuesta interpretar(int estado, String cuerpo) {
        if (estado == 401) return new Respuesta(false, "sin_permiso", null);
        if (estado < 200 || estado >= 300) return new Respuesta(false, "red", null);
        try {
            JsonObject o = JsonParser.parseString(cuerpo).getAsJsonObject();
            boolean ok = o.has("ok") && o.get("ok").getAsBoolean();
            String motivo = o.has("motivo") && !o.get("motivo").isJsonNull() ? o.get("motivo").getAsString() : null;
            String trofeo = o.has("trofeo") && !o.get("trofeo").isJsonNull() ? o.get("trofeo").getAsString() : null;
            return new Respuesta(ok, ok ? null : (motivo == null ? "red" : motivo), trofeo);
        } catch (RuntimeException e) {
            return new Respuesta(false, "red", null);
        }
    }

    private static String escapar(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.toString();
    }
}
