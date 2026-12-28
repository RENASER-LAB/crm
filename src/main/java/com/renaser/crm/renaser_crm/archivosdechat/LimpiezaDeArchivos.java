package com.renaser.crm.renaser_crm.archivosdechat;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.ArchivosDeChatJdbc;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Cuánto dura un archivo del chat (spec 053): lo que no se mandó, 24 horas; lo mandado, lo que dure su conversación en el bot, que es quien borra el
 * historial (por antigüedad o porque la persona lo pidió). Un chat se da por borrado solo si el bot lo dice dos veces, con un día de por medio. Si el
 * bot no contesta, o es uno anterior, no se borra nada mandado.
 */
@Component
public class LimpiezaDeArchivos {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaDeArchivos.class);
    private static final Duration SIN_MANDAR = Duration.ofHours(24);
    private static final Duration CANCELADOS = Duration.ofHours(1);
    private static final Duration ENTRE_REVISIONES = Duration.ofHours(24);
    private static final Duration TEMPORALES = Duration.ofHours(6);
    private static final int TOPE = 200;

    private final ArchivosDeChatJdbc repositorio;
    private final ArchivosDeChat archivos;
    private final Stickers stickers;
    private final BandejaConversacion bot;
    private final Clock reloj;

    public LimpiezaDeArchivos(ArchivosDeChatJdbc repositorio, ArchivosDeChat archivos, Stickers stickers, BandejaConversacion bot, Clock reloj) {
        this.repositorio = repositorio;
        this.archivos = archivos;
        this.stickers = stickers;
        this.bot = bot;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.archivos-de-chat.limpieza-intervalo-ms:3600000}",
               initialDelayString = "${renaser.archivos-de-chat.limpieza-intervalo-ms:3600000}")
    @SchedulerLock(name = "limpiarArchivosDelChat", lockAtMostFor = "PT30M", lockAtLeastFor = "PT30S")
    public void alPasarElTiempo() {
        limpiar(reloj.instant());
        stickers.limpiar(reloj.instant());
        borrarTemporales(reloj.instant());
    }

    /** @return cuántos archivos borró esta pasada */
    public int limpiar(Instant ahora) {
        int borrados = 0;
        for (ArchivoDeChat a : repositorio.sinMandar(ahora.minus(SIN_MANDAR), ahora.minus(CANCELADOS), TOPE)) {
            // Si justo ahora se está mandando, ya no se borra.
            if (repositorio.porBorrar(a.id()) && borrar(a)) borrados++;
        }
        revisarChats(ahora);
        for (ArchivoDeChat a : repositorio.deChatsBorrados(ahora.minus(ENTRE_REVISIONES), TOPE)) {
            if (borrar(a)) borrados++;
        }
        if (borrados > 0) log.info("archivos_de_chat.limpieza borrados={}", borrados);
        return borrados;
    }

    private void revisarChats(Instant ahora) {
        List<UUID> chats = repositorio.chatsPorRevisar(ahora.minus(ENTRE_REVISIONES), TOPE);
        if (chats.isEmpty()) return;
        try {
            Respuesta r = bot.vigentes(chats);
            if (!r.ok() || !r.cuerpo().path("vigentes").isArray()) return;
            Set<UUID> siguen = new HashSet<>();
            for (JsonNode id : r.cuerpo().path("vigentes")) siguen.add(UUID.fromString(id.asString()));
            repositorio.siguen(chats.stream().filter(siguen::contains).toList(), ahora);
            repositorio.faltan(chats.stream().filter(c -> !siguen.contains(c)).toList(), ahora);
        } catch (NoDisponible | CredencialRechazada | IllegalArgumentException e) {
            log.info("archivos_de_chat.limpieza sin respuesta del bot: {}", e.getMessage());
        }
    }

    private boolean borrar(ArchivoDeChat a) {
        try {
            archivos.borrar(a);
            return true;
        } catch (RuntimeException e) {
            log.error("archivos_de_chat.borrado_fallo id={} causa={} - se reintenta en la próxima pasada", a.id(), e.toString());
            return false;
        }
    }

    /** Lo que dejó a medias un reinicio en plena subida. */
    private static void borrarTemporales(Instant ahora) {
        try (DirectoryStream<Path> viejos = Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")), ArchivosDeChat.TEMPORAL + "*")) {
            for (Path p : viejos) {
                if (Files.getLastModifiedTime(p).toInstant().isBefore(ahora.minus(TEMPORALES))) Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            log.warn("archivos_de_chat.temporales: {}", e.toString());
        }
    }
}
