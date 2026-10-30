package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.ports.ConsentimientoVigente;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementación real del HUECO A: lo mínimo que P1 necesita del dominio de P2 para poder mandar
 * un mensaje —nombre, teléfono, evento, días e inscripción— sin leer sus tablas.
 *
 * <p>Sustituye al {@code RegistroMessagingContext} en memoria de {@code devsupport}, que se apaga
 * solo por su {@code @ConditionalOnMissingBean}. <b>Sin esta clase la aplicación no arranca fuera
 * de {@code dev}/{@code demo}/{@code test}</b>: la agenda y el despacho de entrantes exigen el
 * bean, y el stand-in sólo se carga bajo esos perfiles.
 *
 * <p><b>Consecuencia que conviene saber:</b> con esto la agenda deja de registrar
 * {@code schedule.sin_contexto} y empieza a programar envíos de verdad en {@code envio_programado}.
 * Mientras {@code renaser.canal.proveedor} valga {@code fake} eso sólo llena el log; el día que
 * pase a {@code meta}, saldrán mensajes reales.
 */
@Service
public class DominioMessagingContextSource implements MessagingContextSource {

    private final AsistenteRepository asistentes;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final InscripcionDiaRepository inscripciones;
    private final ConsentimientoVigente consentimientos;
    private final TelefonoNormalizador normalizador;
    private final Clock reloj;
    private final JdbcClient jdbc;

    public DominioMessagingContextSource(AsistenteRepository asistentes, EventoRepository eventos,
                                         DiaEventoRepository dias,
                                         InscripcionDiaRepository inscripciones,
                                         ConsentimientoVigente consentimientos,
                                         TelefonoNormalizador normalizador, Clock reloj, JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.asistentes = asistentes;
        this.eventos = eventos;
        this.dias = dias;
        this.inscripciones = inscripciones;
        this.consentimientos = consentimientos;
        this.normalizador = normalizador;
        this.reloj = reloj;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MessagingContext> loadForMessaging(UUID asistenteId) {
        if (asistenteId == null) {
            return Optional.empty();
        }
        return asistentes.findById(asistenteId).flatMap(this::contextoDe);
    }

    /**
     * Resolución inversa para el inbound: de Meta llega un número, no un asistente.
     *
     * <p>Un mismo teléfono puede estar en varios eventos —RENASER WEEK eran cuatro sesiones
     * seguidas—. Se devuelve la inscripción <b>cuyo evento es el próximo que aún no pasó</b>: quien
     * escribe «¿dónde es?» el martes habla del martes, aunque ya se haya apuntado al jueves. Antes
     * se tomaba el registro más reciente, y el bot contestaba sobre el jueves.
     *
     * <p>Si ninguno está por venir, el más reciente. Un botón que responde a un mensaje concreto no
     * pasa por aquí: {@code InboundDespachador} lo resuelve exacto por el mensaje original.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<MessagingContext> porTelefono(String telefonoE164) {
        if (telefonoE164 == null || telefonoE164.isBlank()) {
            return Optional.empty();
        }
        // Normalizado antes de consultar: la columna guarda E.164 y lo que llega del webhook no
        // siempre trae el "+" delante.
        String normalizado;
        try {
            normalizado = normalizador.normalizar(telefonoE164);
        } catch (RuntimeException e) {
            // Un número que no se puede normalizar es un número que no tenemos. Sin traza: esto
            // corre en el camino del webhook y cualquiera puede escribir desde cualquier número.
            return Optional.empty();
        }
        List<Asistente> suyos = asistentes.findByTelefonoNormalizado(normalizado);
        Optional<Asistente> delProximoEvento = suyos.stream()
                .flatMap(a -> proximoDia(a).map(dia -> Map.entry(a, dia)).stream())
                .min(Map.Entry.<Asistente, LocalDate>comparingByValue()
                        .thenComparing(e -> e.getKey().getCreadoEn(), Comparator.reverseOrder()))
                .map(Map.Entry::getKey);
        return delProximoEvento
                .or(() -> suyos.stream().max(Comparator.comparing(Asistente::getCreadoEn)))
                .flatMap(this::contextoDe);
    }

    /** El primer día de su evento que todavía no pasó, en la zona del evento. */
    private Optional<LocalDate> proximoDia(Asistente asistente) {
        return eventos.findById(asistente.getEventoId()).flatMap(evento -> {
            LocalDate hoy = LocalDate.now(reloj.withZone(evento.getZona()));
            return dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                    .map(DiaEvento::getFecha)
                    .filter(fecha -> !fecha.isBefore(hoy))
                    .findFirst();
        });
    }

    private Optional<MessagingContext> contextoDe(Asistente asistente) {
        return eventos.findById(asistente.getEventoId()).map(evento -> {
            List<InscripcionDia> inscripcionesDe = inscripciones.findByAsistenteId(asistente.getId());
            List<UUID> inscritos = inscripcionesDe.stream().map(InscripcionDia::getDiaEventoId).toList();
            List<UUID> confirmados = inscripcionesDe.stream()
                    .filter(i -> i.getConfirmadoEn() != null)
                    .map(InscripcionDia::getDiaEventoId)
                    .toList();
            // Todos los días del evento, no sólo los inscritos: las plantillas de ubicación y
            // horario hablan del evento entero, y el agente necesita poder responder "¿y el jueves?".
            List<DiaEvento> delEvento = dias.findByEventoIdOrderByFechaAsc(evento.getId());
            List<MessagingContext.Dia> todos =
                    delEvento.stream()
                            .map(d -> new MessagingContext.Dia(d.getId(), d.getFecha(),
                                    d.getInicio(), d.getFin(), LugarDeDia.de(d, evento)))
                            .toList();
            return new MessagingContext(
                    asistente.getId(),
                    asistente.getNombre(),
                    asistente.getTelefonoNormalizado(),
                    new MessagingContext.Evento(evento.getId(), evento.getSlug(),
                            evento.getNombre(), sedeSinDia(evento, delEvento)),
                    todos,
                    new MessagingContext.Inscripcion(asistente.getEstado(), inscritos, confirmados),
                    // Quien se inscribió «sin recibir mensajes» (specs/021) no tiene consentimiento aceptado.
                    consentimientos.tiene(asistente.getId()),
                    cuentaWhatsapp(asistente.getId()).orElse(null));
        });
    }

    /**
     * Por qué número salen sus mensajes (spec 025, R12): el de su inscripción por el chat y, si no, el primero del
     * evento (el de las inscripciones por la landing). Sin ninguno de los dos, vacío: es el principal de siempre.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> cuentaWhatsapp(UUID asistenteId) {
        return jdbc.sql("""
                select coalesce(a.cuenta_whatsapp_id,
                                (select n.cuenta_id from crm.evento_numero n where n.evento_id = a.evento_id and n.orden = 0))
                from crm.asistente a where a.id = :id
                """).param("id", asistenteId).query((rs, i) -> rs.getObject(1, UUID.class)).optional()
                .filter(java.util.Objects::nonNull);
    }

    /** La sede «del evento» cuando no hay un día concreto: la suya o la del próximo día con lugar propio. */
    private String sedeSinDia(Evento evento, List<DiaEvento> delEvento) {
        java.time.Instant ahora = reloj.instant();
        return LugarDeDia.principal(evento, delEvento.stream()
                .filter(d -> d.finEn(evento.getZona()).isAfter(ahora))
                .toList()).sede();
    }
}
