package com.antraxcraft.canje;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Canje de cupones de AntraxCraft.
 * Los jugadores escriben /canjear CODIGO; el mod consulta al servicio de premios (Cloudflare), que confirma
 * que el código existe, es de ese jugador y no se había usado, y entonces el mod entrega el premio.
 * Solo hace falta en el servidor.
 */
@Mod(AntraxCanje.MODID)
public class AntraxCanje {
    public static final String MODID = "antraxcanje";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern NOMBRE_OK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    private volatile ConfigCanje config = ConfigCanje.porDefecto();
    private final ClienteCanje cliente = new ClienteCanje();
    private final Limitador limitador = new Limitador();

    public AntraxCanje() {
        NeoForge.EVENT_BUS.addListener(this::alRegistrarComandos);
        NeoForge.EVENT_BUS.addListener(this::alIniciarServidor);
    }

    private static Path archivoConfig() {
        return FMLPaths.CONFIGDIR.get().resolve("antraxcanje.json");
    }

    private String cargarConfig() {
        try {
            config = ConfigCanje.cargar(archivoConfig());
            if (!config.configurado()) {
                LOGGER.warn("[AntraxCanje] Falta configurar {} (url y clave del servicio de premios).", archivoConfig());
                return "Configuración cargada, pero falta poner la url y la clave del servicio de premios.";
            }
            LOGGER.info("[AntraxCanje] Configuración cargada: {} premios.", config.recompensas.size());
            return "Configuración cargada: " + config.recompensas.size() + " premios.";
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[AntraxCanje] No se pudo leer {}: {}", archivoConfig(), e.toString());
            return "No se pudo leer la configuración. Revisa el archivo y los registros del servidor.";
        }
    }

    private void alIniciarServidor(ServerStartingEvent e) {
        cargarConfig();
    }

    private void alRegistrarComandos(RegisterCommandsEvent e) {
        CommandDispatcher<CommandSourceStack> d = e.getDispatcher();
        d.register(Commands.literal("canjear")
                .executes(ctx -> {
                    ctx.getSource().sendFailure(Component.literal("Uso: /canjear CODIGO (el código que te dio la app de AntraxCraft)."));
                    return 0;
                })
                .then(Commands.argument("codigo", StringArgumentType.word()).executes(this::canjear)));
        d.register(Commands.literal("canjeadmin")
                .requires(s -> s.hasPermission(3))
                .then(Commands.literal("recargar").executes(ctx -> {
                    String texto = cargarConfig();
                    ctx.getSource().sendSuccess(() -> Component.literal(texto), true);
                    return 1;
                })));
    }

    private int canjear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack fuente = ctx.getSource();
        ServerPlayer jugador = fuente.getPlayerOrException();
        UUID id = jugador.getUUID();
        String nombre = jugador.getGameProfile().getName();
        String codigo = StringArgumentType.getString(ctx, "codigo").toUpperCase().replaceAll("[^A-Z0-9]", "");
        ConfigCanje cfg = config;

        if (!cfg.configurado()) {
            fuente.sendFailure(Component.literal("El canje de códigos aún no está activado en este servidor."));
            return 0;
        }
        long espera = limitador.esperar(id, System.currentTimeMillis());
        if (espera > 0) {
            fuente.sendFailure(Component.literal("Espera " + espera + " segundos antes de intentar otro código."));
            return 0;
        }
        if (!NOMBRE_OK.matcher(nombre).matches()) {
            fuente.sendFailure(Component.literal("Tu nombre tiene caracteres que el canje no admite. Pide ayuda a un administrador."));
            return 0;
        }
        if (codigo.length() != 7) {
            limitador.fallo(id, System.currentTimeMillis());
            fuente.sendFailure(Component.literal("Ese código no tiene el formato correcto. Son 7 letras y números, por ejemplo K7M-4QZX."));
            return 0;
        }

        MinecraftServer servidor = fuente.getServer();
        fuente.sendSuccess(() -> Component.literal("Comprobando el código…").withStyle(ChatFormatting.GRAY), false);
        final String codigoFinal = codigo;
        cliente.canjear(cfg.urlBase(), cfg.clave, codigoFinal, nombre)
                .thenAccept(r -> servidor.execute(() -> terminar(servidor, cfg, id, nombre, codigoFinal, r)));
        return 1;
    }

    /** Se ejecuta en el hilo principal del servidor cuando responde el servicio de premios. */
    private void terminar(MinecraftServer servidor, ConfigCanje cfg, UUID id, String nombre, String codigo, ClienteCanje.Respuesta r) {
        ServerPlayer jugador = servidor.getPlayerList().getPlayer(id);
        if (!r.ok()) {
            if (r.errorDeRed()) {
                LOGGER.error("[AntraxCanje] No se pudo consultar el servicio de premios (motivo: {}). Revisa url y clave.", r.motivo());
            } else {
                limitador.fallo(id, System.currentTimeMillis());
            }
            if (jugador != null) jugador.sendSystemMessage(Component.literal(mensajeError(r.motivo())).withStyle(ChatFormatting.RED));
            return;
        }
        limitador.exito(id);
        ConfigCanje.Recompensa premio = cfg.recompensas.get(r.trofeo());
        if (premio == null) {
            // El código ya quedó usado; se avisa para que un administrador entregue el premio a mano.
            LOGGER.error("[AntraxCanje] {} canjeó {} ({}), pero ese trofeo no tiene premio en la configuración.", nombre, codigo, r.trofeo());
            if (jugador != null) jugador.sendSystemMessage(Component.literal("Tu código es válido, pero ese trofeo aún no tiene premio configurado. Avisa a un administrador y dile el código " + codigo + ".").withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (jugador == null) {
            LOGGER.error("[AntraxCanje] {} se desconectó antes de recibir el premio de {} (código {}). Entrégalo a mano.", nombre, r.trofeo(), codigo);
            return;
        }
        CommandSourceStack consola = servidor.createCommandSourceStack().withSuppressedOutput();
        for (String comando : premio.comandos) {
            try {
                servidor.getCommands().performPrefixedCommand(consola, comando.replace("{jugador}", nombre));
            } catch (RuntimeException e) {
                LOGGER.error("[AntraxCanje] Falló el comando '{}' para {}: {}", comando, nombre, e.toString());
            }
        }
        LOGGER.info("[AntraxCanje] {} canjeó el código {} ({}).", nombre, codigo, r.trofeo());
        String texto = premio.mensaje == null || premio.mensaje.isBlank() ? "¡Código canjeado!" : premio.mensaje;
        jugador.sendSystemMessage(Component.literal("¡Código canjeado! " + texto).withStyle(ChatFormatting.GREEN));
        if (cfg.anunciar) {
            String trofeo = premio.nombre == null || premio.nombre.isBlank() ? r.trofeo() : premio.nombre;
            servidor.getPlayerList().broadcastSystemMessage(Component.literal(nombre + " canjeó el trofeo “" + trofeo + "”.").withStyle(ChatFormatting.GOLD), false);
        }
    }

    private static String mensajeError(String motivo) {
        if (motivo == null) motivo = "red";
        return switch (motivo) {
            case "no_existe" -> "Ese código no existe. Revisa que esté bien escrito.";
            case "otro_jugador" -> "Ese código pertenece a otro jugador. Solo sirve con el nombre con el que se reclamó.";
            case "usado" -> "Ese código ya se canjeó.";
            default -> "No se pudo comprobar el código ahora mismo. Inténtalo en un momento.";
        };
    }
}
