package com.renaser.crm.renaser_crm.devsupport.demo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Harness de la demo. <b>Simula a P2</b>: publica los cuatro eventos que en producción publican
 * {@code intake}, {@code attendee} y {@code ticketing}.
 *
 * <p>Por qué existe: CP1 pide ver cuatro líneas {@code [FAKE WA]} en orden confirmación →
 * recordatorio → ubicación → QR. Pero por contrato el recordatorio depende de
 * {@code AsistenteConfirmado} y el QR de {@code TicketEmitido}, que los publica P2.
 * <b>La alternativa incorrecta sería autoconfirmar el registro en producción</b> para que la
 * demo cuadre. Aquí no se toca producción: se dispara el evento que falta, desde un harness
 * que sólo existe en los perfiles {@code dev}, {@code demo} y {@code test}.
 *
 * <p>Los offsets nunca se inventan: salen del vault. Lo único que el harness fabrica es un
 * evento cuyo inicio está a pocos minutos, para no esperar dos horas.
 */
public class DemoHarness {

    private static final Logger log = LoggerFactory.getLogger(DemoHarness.class);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    /** Slug generado en caliente. Está en .gitignore: no se versiona. */
    public static final String SLUG_DEMO = "demo-minutos";

    private final Path raizVault;
    private final RegistroMessagingContext registro;
    private final EventConfigSource eventos;
    private final ApplicationEventPublisher publicador;
    private final Clock reloj;

    public DemoHarness(Path raizVault, RegistroMessagingContext registro, EventConfigSource eventos,
                       ApplicationEventPublisher publicador, Clock reloj) {
        this.raizVault = raizVault;
        this.registro = registro;
        this.eventos = eventos;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    /**
     * Copia los offsets de {@code vault/eventos/demo.md} a un evento que empieza dentro de
     * {@code minutosHastaInicio}. Así el ciclo completo cabe en menos de diez minutos con el
     * mismo código que usaría un evento real dentro de tres semanas.
     */
    public EventConfig prepararEventoInminente(int minutosHastaInicio, int duracionMin) {
        EventConfig plantilla = eventos.load("demo");

        LocalDateTime inicio = LocalDateTime.now(reloj).plusMinutes(minutosHastaInicio).withSecond(0).withNano(0);
        LocalDateTime fin = inicio.plusMinutes(duracionMin);
        escribirVault(plantilla, inicio, fin);

        EventConfig config = eventos.load(SLUG_DEMO);
        log.info("demo.evento_preparado slug={} inicio={} fin={} recordatorios={} qrMin={} encuestaMin={}",
                SLUG_DEMO, inicio, fin, config.recordatoriosMin(), config.qrMin(), config.encuestaPostMin());
        return config;
    }

    /**
     * Equivale a {@code POST /api/intake} de P2: alta del contexto de mensajería y publicación
     * de {@code AsistenteRegistrado}. En producción esto lo hace {@code intake} y P1 sólo
     * escucha.
     */
    public UUID registrar(String nombre, String telefonoE164, EventConfig config) {
        UUID asistenteId = UUID.randomUUID();
        UUID eventoId = idDeEvento(config.slug());
        List<MessagingContext.Dia> diasCtx = config.dias().stream()
                .map(d -> new MessagingContext.Dia(
                        idDeDia(config.slug(), d.fecha()), d.fecha(), d.inicio(), d.fin()))
                .toList();
        List<UUID> dias = diasCtx.stream().map(MessagingContext.Dia::id).toList();

        registro.registrar(new MessagingContext(
                asistenteId, nombre, telefonoE164,
                new MessagingContext.Evento(eventoId, config.slug(), config.nombre(), config.sede()),
                diasCtx,
                new MessagingContext.Inscripcion(Estado.REGISTRADO, dias)));

        publicador.publishEvent(new AsistenteRegistrado(asistenteId, eventoId, dias));
        log.info("demo.registrado asistenteId={} slug={}", asistenteId, config.slug());
        return asistenteId;
    }

    /**
     * Lo que P2 hace al recibir {@code AsistenteConfirmo}: cambiar el estado, publicar
     * {@code AsistenteConfirmado} y emitir un ticket por cada día inscrito.
     */
    public void confirmarPorSlug(UUID asistenteId, String slug) {
        EventConfig config = eventos.load(slug);
        confirmar(asistenteId, config);
    }

    public void confirmar(UUID asistenteId, EventConfig config) {
        List<UUID> dias = config.dias().stream()
                .map(d -> idDeDia(config.slug(), d.fecha()))
                .toList();
        registro.cambiarEstado(asistenteId, Estado.CONFIRMADO);

        publicador.publishEvent(new AsistenteConfirmado(asistenteId, dias));
        for (UUID diaEventoId : dias) {
            publicador.publishEvent(new TicketEmitido(asistenteId, diaEventoId, UUID.randomUUID()));
        }
        log.info("demo.confirmado asistenteId={} dias={}", asistenteId, dias.size());
    }

    /** Lo que P2 hace al recibir {@code NO_PODRE} o una baja. */
    public void cambiarEstado(UUID asistenteId, Estado de, Estado a) {
        registro.cambiarEstado(asistenteId, a);
        publicador.publishEvent(new AsistenteEstadoCambiado(asistenteId, de, a));
        log.info("demo.estado_cambiado asistenteId={} {} -> {}", asistenteId, de, a);
    }

    /**
     * Ids deterministas para la demo. En produccion los asigna la base al sembrar
     * {@code dia_evento}; aqui no hay base de P2 detras del stub, asi que se derivan del slug y
     * la fecha para que sobrevivan a un reinicio dentro de la misma demo.
     */
    static UUID idDeEvento(String slug) {
        return UUID.nameUUIDFromBytes(("evento:" + slug).getBytes(StandardCharsets.UTF_8));
    }

    static UUID idDeDia(String slug, LocalDate fecha) {
        return UUID.nameUUIDFromBytes(("dia:" + slug + ":" + fecha).getBytes(StandardCharsets.UTF_8));
    }

    private void escribirVault(EventConfig plantilla, LocalDateTime inicio, LocalDateTime fin) {
        LocalDate fecha = inicio.toLocalDate();
        LocalTime horaInicio = inicio.toLocalTime();
        LocalTime horaFin = fin.toLocalTime();

        String contenido = """
                ---
                slug: %s
                nombre: %s
                sede: %s
                lat: %s
                lng: %s
                dias:
                  - { fecha: %s, inicio: "%s", fin: "%s" }
                cierre_registro_min: %d
                recordatorios_min: %s
                qr_min: %d
                encuesta_post_min: %d
                tope_mensajes_dia: %d
                plantillas:
                  confirmacion: %s
                  recordatorio: %s
                  ubicacion: %s
                  qr: %s
                  encuesta: %s
                ---
                Generado por DemoHarness. No versionar: este archivo se reescribe en cada demo.
                """.formatted(
                SLUG_DEMO, plantilla.nombre(), plantilla.sede(), plantilla.lat(), plantilla.lng(),
                fecha, horaInicio.format(HORA), horaFin.format(HORA),
                plantilla.cierreRegistroMin(), plantilla.recordatoriosMin(),
                plantilla.qrMin(), plantilla.encuestaPostMin(), plantilla.topeMensajesDia(),
                plantilla.plantillas().confirmacion(), plantilla.plantillas().recordatorio(),
                plantilla.plantillas().ubicacion(), plantilla.plantillas().qr(),
                plantilla.plantillas().encuesta());

        try {
            Path destino = raizVault.resolve("eventos").resolve(SLUG_DEMO + ".md");
            Files.createDirectories(destino.getParent());
            Files.writeString(destino, contenido, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo escribir el evento de demo", e);
        }
    }
}
