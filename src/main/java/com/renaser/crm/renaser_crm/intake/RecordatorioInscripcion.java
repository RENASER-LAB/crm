package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PausaDelBot;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Un «¿seguimos?» a quien empezó a inscribirse por WhatsApp y se quedó a medias.
 *
 * <p>Pasa a menudo: la persona pulsa el enlace, le preguntamos el nombre y se distrae. La fila de
 * {@code inscripcion_chat} caducaba a las 24 h sin que nadie le volviera a decir nada. Ahora, si
 * lleva {@code recordatorio-tras} (2 h) sin escribir, se le recuerda <b>una vez</b> qué le falta.
 *
 * <h2>Por qué es seguro con WhatsApp</h2>
 * <ul>
 *   <li>Es texto libre, nunca plantilla: solo sale con la ventana de 24 h abierta, y además con
 *       {@code recordatorio-margen} (1 h) de sobra, para no apurar el final de la ventana.</li>
 *   <li>Solo a quien nos escribió primero: la fila existe porque la persona mandó el enlace.</li>
 *   <li>Sale por {@link MensajeriaSaliente} con {@link OrigenEnvio#INSCRIPCION}, así que el gate
 *       aplica la supresión (BAJA), el tope diario y la ventana igual que a cualquier respuesta.</li>
 *   <li>Una sola vez: se reclama la fila ({@code recordado_en}) antes de mandar. Si el envío falla,
 *       no se reintenta: un recordatorio de más molesta más que uno de menos.</li>
 * </ul>
 *
 * <p>No insiste con quien sigue escribiendo: el reloj corre desde su último mensaje, no desde el
 * último paso. Tampoco con una inscripción que ya no puede terminar (caducada, evento apagado,
 * registro cerrado, ya inscrita por otro lado).
 */
@Component
public class RecordatorioInscripcion {

    private static final Logger log = LoggerFactory.getLogger(RecordatorioInscripcion.class);

    /** La ventana de servicio de WhatsApp: 24 h desde el último mensaje de la persona. */
    private static final Duration VENTANA = Duration.ofHours(24);

    /**
     * Lectura de {@code crm.conversacion}, que es de {@code whatsapp} (P1): cuándo escribió la
     * persona por última vez. Solo lectura y por SQL, como {@code policy.ConversacionLookup}:
     * {@code ChannelPolicy} dice si la ventana está abierta, pero no hasta cuándo, y aquí hace
     * falta el margen.
     */
    private static final String ULTIMO_ENTRANTE = """
            select ultimo_entrante_en from crm.conversacion where telefono_normalizado = ?""";

    private final InscripcionChatRepository pendientes;
    private final InscripcionPorWhatsApp inscripcion;
    private final EventoRepository eventos;
    private final AsistenteRepository asistentes;
    private final MensajeriaSaliente mensajeria;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final Duration tras;
    private final Duration margen;
    /** {@code null} en pruebas: sin interruptor, se recuerda. */
    private final PausaDelBot pausa;

    public RecordatorioInscripcion(InscripcionChatRepository pendientes, InscripcionPorWhatsApp inscripcion,
                                   EventoRepository eventos, AsistenteRepository asistentes,
                                   MensajeriaSaliente mensajeria, JdbcClient jdbc,
                                   TransactionTemplate transaccion, Clock reloj,
                                   @Value("${renaser.inscripcion-chat.recordatorio-tras:PT2H}") Duration tras,
                                   @Value("${renaser.inscripcion-chat.recordatorio-margen:PT1H}") Duration margen,
                                   PausaDelBot pausa) {
        this.pendientes = pendientes;
        this.inscripcion = inscripcion;
        this.eventos = eventos;
        this.asistentes = asistentes;
        this.mensajeria = mensajeria;
        this.jdbc = jdbc;
        this.transaccion = transaccion;
        this.reloj = reloj;
        this.tras = tras;
        this.margen = margen;
        this.pausa = pausa;
    }

    @Scheduled(cron = "${renaser.inscripcion-chat.recordatorio-cron:0 */5 * * * *}")
    public void recordarPendientes() {
        int enviados = ejecutar();
        if (enviados > 0) {
            log.info("inscripcion_chat.recordatorios enviados={}", enviados);
        }
    }

    /** Separado del {@code @Scheduled} para poder invocarlo desde los tests. */
    public int ejecutar() {
        // Con el bot en pausa tampoco se insiste: el «¿seguimos?» es el bot hablando.
        if (pausa != null && pausa.enPausa()) {
            return 0;
        }
        Instant ahora = reloj.instant();
        int enviados = 0;
        for (InscripcionChat pendiente : pendientes.findByRecordadoEnIsNullAndActualizadoEnBefore(ahora.minus(tras))) {
            try {
                if (recordar(pendiente, ahora)) {
                    enviados++;
                }
            } catch (RuntimeException e) {
                // Una fila rara no puede dejar sin recordatorio a las demás.
                log.warn("inscripcion_chat.recordatorio_fallido telefono={} detalle={}",
                        Telefonos.enmascarar(pendiente.getTelefono()), e.getMessage());
            }
        }
        return enviados;
    }

    private boolean recordar(InscripcionChat pendiente, Instant ahora) {
        if (pendiente.caducada(ahora)) {
            return false;
        }
        Optional<Evento> evento = eventos.findById(pendiente.getEventoId())
                .filter(Evento::isInscripcionWhatsapp)
                .filter(e -> !inscripcion.abiertos(e).isEmpty());
        if (evento.isEmpty() || yaInscrita(pendiente)) {
            return false;
        }
        if (!aTiempo(ultimoEntrante(pendiente.getTelefono()), ahora)) {
            return false;
        }
        Integer reclamada = transaccion.execute(estado -> pendientes.reclamarRecordatorio(
                pendiente.getTelefono(), pendiente.getActualizadoEn(), ahora));
        if (reclamada == null || reclamada != 1) {
            return false;
        }
        // Un recordatorio por pendiente: su clave y su instante salen del pendiente reclamado.
        ResultadoEnvio resultado = mensajeria.enviar(PeticionEnvio.texto(null, pendiente.getTelefono(),
                texto(pendiente, evento.get()), OrigenEnvio.INSCRIPCION)
                .conClave("inscripcion-recordatorio:" + pendiente.getEventoId() + ":"
                        + com.renaser.crm.renaser_crm.shared.Telefonos.huella(pendiente.getTelefono()) + ":"
                        + pendiente.getActualizadoEn().toEpochMilli(), pendiente.getActualizadoEn()));
        log.info("inscripcion_chat.recordatorio evento={} paso={} resultado={}", evento.get().getSlug(),
                pendiente.getPaso(), resultado.estado());
        return resultado.salio();
    }

    /**
     * Calla desde hace {@code tras} y a su ventana le queda al menos {@code margen}. Sin
     * conversación registrada no hay ventana que mirar, y sin ventana no se escribe.
     */
    boolean aTiempo(Optional<Instant> ultimoEntrante, Instant ahora) {
        if (ultimoEntrante.isEmpty()) {
            return false;
        }
        Instant ultimo = ultimoEntrante.get();
        boolean callada = !ultimo.isAfter(ahora.minus(tras));
        boolean ventanaConMargen = !ultimo.plus(VENTANA).minus(margen).isBefore(ahora);
        return callada && ventanaConMargen;
    }

    private boolean yaInscrita(InscripcionChat pendiente) {
        return asistentes.findByTelefonoNormalizadoAndEventoId(pendiente.getTelefono(), pendiente.getEventoId())
                .filter(a -> a.getEstado() != Estado.BAJA)
                .isPresent();
    }

    private Optional<Instant> ultimoEntrante(String telefono) {
        return jdbc.sql(ULTIMO_ENTRANTE).param(telefono)
                .query(Timestamp.class)
                .list().stream()
                .filter(java.util.Objects::nonNull) // conversación sin ningún entrante todavía
                .findFirst()
                .map(Timestamp::toInstant);
    }

    /** Lo que le falta, dicho corto. En el segundo paso ya sabemos cómo se llama. */
    static String texto(InscripcionChat pendiente, Evento evento) {
        return switch (pendiente.getPaso()) {
            case NOMBRE -> "¡Hola! 👋 ¿Seguimos con tu inscripción a *" + evento.getNombre()
                    + "*? Solo me falta tu *nombre y apellido* 🙂";
            case CONSENTIMIENTO -> "¡Hola, " + InscripcionPorWhatsApp.primerNombre(pendiente.getNombre())
                    + "! 👋 ¿Seguimos con tu inscripción a *" + evento.getNombre()
                    + "*? Solo me falta tu *SÍ, ACEPTO* 🙂";
        };
    }
}
