package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Caso;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Elegibilidad;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.seguimiento.dominio.HuellaDeSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConversacionDeInteresado;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Aprobar el texto final y enviarlo (spec 031, FR-011, FR-013 y FR-014). <b>Nada sale sin esta aprobación.</b>
 *
 * <ol>
 *   <li>La aprobación queda ligada al texto final y al destinatario exactos (huella) <i>antes</i> de llamar al bot.</li>
 *   <li>Justo antes de enviar se vuelve a comprobar BAJA o supresión, inscripción, cupo y plantilla (principio II): si algo
 *       cambió, no se envía y se dice por qué. Una baja deja el caso {@code BLOQUEADO}.</li>
 *   <li>El envío va por el número del evento, por el mismo camino del mensaje único (el bot aplica el calendario de
 *       contacto, los topes y la ventana de 24 h: texto dentro de las 24 h, plantilla {@code seguimiento_interes} fuera).</li>
 *   <li>La misma aprobación se reintenta con la misma clave de idempotencia: no salen dos mensajes.</li>
 * </ol>
 *
 * No abre una transacción alrededor de la llamada al bot. Nunca loguea teléfonos ni textos.
 */
@Service
public class AprobarYEnviar {

    private static final Logger log = LoggerFactory.getLogger(AprobarYEnviar.class);
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    /** Un envío «en curso» más viejo que esto se da por caído (el servidor se reinició) y se puede reintentar. */
    static final java.time.Duration ENVIO_VENCE = java.time.Duration.ofMinutes(5);

    private final RepositorioDeSeguimiento repositorio;
    private final InteresAlBot bot;
    private final ConversacionDeInteresado conversaciones;
    private final PlantillaDeSeguimiento plantilla;
    private final AuditoriaService auditoria;
    private final tools.jackson.databind.ObjectMapper json;
    private final Clock reloj;
    private final ZoneId zona;

    public AprobarYEnviar(RepositorioDeSeguimiento repositorio, InteresAlBot bot, ConversacionDeInteresado conversaciones,
                          PlantillaDeSeguimiento plantilla, AuditoriaService auditoria,
                          tools.jackson.databind.ObjectMapper json, Clock reloj, ZoneId zona) {
        this.json = json;
        this.repositorio = repositorio;
        this.bot = bot;
        this.conversaciones = conversaciones;
        this.plantilla = plantilla;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.zona = zona;
    }

    public void aprobar(UUID interesadoId, String texto, String actor) {
        Caso caso = repositorio.caso(interesadoId).orElseThrow(
                () -> new RechazoConCodigoException(404, "caso_no_existe", "No existe ese caso de seguimiento."));
        GestionarCaso.cerrado(caso);
        if (!caso.estado().admiteEnvio()) {
            throw new RechazoConCodigoException(409, "envio_no_permitido", "Este caso todavía no tiene un borrador para enviar.");
        }
        if (caso.tomadoPor() != null && !caso.tomadoPor().equals(actor)) {
            throw GestionarCaso.otraPersona();
        }
        String final_ = texto == null ? "" : texto.strip();
        if (final_.isEmpty() || final_.length() > ValidadorDeSeguimiento.LARGO_MAXIMO
                || ValidadorDeSeguimiento.tieneDatoPersonal(final_)) {
            throw new RechazoConCodigoException(409, "texto_no_valido",
                    "El texto no puede estar vacío, pasar de " + ValidadorDeSeguimiento.LARGO_MAXIMO
                            + " caracteres ni traer teléfonos o correos.");
        }

        Instant ahora = reloj.instant();
        var candidato = repositorio.candidato(interesadoId);
        // Recomprobación justo antes de enviar (FR-013).
        if (candidato.isEmpty()) {
            throw new RechazoConCodigoException(409, "envio_no_permitido", "Esta persona ya no está en seguimiento.");
        }
        var c = candidato.get();
        if (c.bajaOSupresion()) {
            bloquear(caso, "La persona se dio de baja: no se le escribe.", ahora);
            throw new RechazoConCodigoException(409, "caso_bloqueado", "La persona se dio de baja: no se le escribe.");
        }
        if (!Elegibilidad.evaluar(c.estado(), c.mensajeEnviadoEn(), false, c.pagoPendiente(), ahora).elegible()) {
            throw new RechazoConCodigoException(409, "envio_no_permitido",
                    "Esta persona ya no está en seguimiento (se inscribió o su mensaje es muy reciente).");
        }
        if (c.cuposQueQuedan() != null && c.cuposQueQuedan() <= 0) {
            throw new RechazoConCodigoException(409, "envio_no_permitido", "El evento ya no tiene cupos.");
        }
        UUID cuenta = repositorio.cuentaDelEvento(c.eventoId()).orElse(c.cuentaId());
        boolean ventana = conversaciones.de(c.telefono(), cuenta, 1).map(ConversacionDeInteresado.Hilo::ventanaAbierta).orElse(false);
        if (!ventana && !plantilla.aprobada(cuenta)) {
            throw new RechazoConCodigoException(409, "plantilla_no_aprobada",
                    "Pasaron las 24 h y la plantilla «" + ValidadorDeSeguimiento.PLANTILLA + "» no está aprobada en ese número.");
        }

        // Candado contra dos aprobaciones a la vez del mismo caso: solo una pasa; la otra ve «envío en curso».
        if (!repositorio.reclamarEnvio(interesadoId, ahora, ahora.minus(ENVIO_VENCE))) {
            throw new RechazoConCodigoException(409, "envio_en_curso",
                    "Este caso ya se está enviando. Espera unos segundos y revisa su estado.");
        }
        try {
            enviarReclamado(repositorio.caso(interesadoId).orElseThrow(), c, cuenta, final_, actor, ahora);
        } finally {
            repositorio.liberarEnvio(interesadoId);
        }
    }

    private void enviarReclamado(Caso caso, RepositorioDeSeguimiento.Candidato c, UUID cuenta, String final_, String actor,
                                 Instant ahora) {
        UUID interesadoId = caso.interesadoId();
        // La aprobación queda ligada al texto y al destinatario exactos antes de llamar al bot.
        UUID eventoDelMensaje = caso.eventoOfrecidoId() != null ? caso.eventoOfrecidoId() : c.eventoId();
        String huella = HuellaDeSeguimiento.deAprobacion(final_, c.telefono(), eventoDelMensaje);
        String envioId = huella.equals(caso.huellaAprobada()) && caso.envioId() != null ? caso.envioId()
                : Uuid7.nuevo(reloj).toString();
        repositorio.guardarCaso(new Caso(caso.interesadoId(), caso.estado(), caso.borrador(), caso.modalidad(),
                caso.verificarPago(), caso.eventoOfrecidoId(), caso.validacion(), caso.regla(), caso.detalle(),
                caso.motivoBloqueo(), caso.tomadoPor(), caso.tomadoEn(), actor, ahora, final_, huella, caso.envioResultado(),
                caso.envioMotivo(), caso.envioEn(), envioId, caso.analisisPedidoEn(), caso.analizadoEn()), ahora);
        auditoria.registrar(actor, Acciones.SEGUIMIENTO_DECISION, "INTERESADO", interesadoId, "APROBADA",
                json.writeValueAsString(Map.of("huella", huella)));

        LocalDate hoy = LocalDate.ofInstant(ahora, zona);
        var ev = repositorio.eventoParaMensaje(eventoDelMensaje, eventoDelMensaje.equals(c.eventoId()) ? c.campanaCodigo() : null, hoy)
                .orElseThrow();
        var solicitud = new InteresAlBot.Solicitud(cuenta, c.telefono().replaceAll("\\D", ""), c.nombre(),
                UUID.fromString(envioId),
                List.of(new InteresAlBot.EventoOfrecido(ev.id(), ev.campanaCodigo(), ev.nombre(), ev.dia(), ev.precio(), c.etapa())),
                new InteresAlBot.Plantilla(ValidadorDeSeguimiento.PLANTILLA, "es",
                        Map.of("1", AnalizarInteresado.primerNombre(c.nombre()), "2", ev.nombre())),
                final_, new InteresAlBot.ConsentimientoAceptado(c.consentimientoVersion(), c.consentimientoTexto(),
                        c.consentimientoEn().atOffset(ZoneOffset.UTC).format(ISO), "LANDING"));
        InteresAlBot.Respuesta r;
        try {
            r = bot.pedir(solicitud);
        } catch (InteresAlBot.NoDisponible e) {
            log.warn("seguimiento.envio_bot_no_disponible id={}", interesadoId);
            throw new RechazoConCodigoException(503, "bot_no_disponible",
                    "El bot no respondió. Reintenta en unos minutos: el mensaje no salió.");
        }
        resolver(caso, r, final_, actor, reloj.instant());
    }

    private void resolver(Caso caso, InteresAlBot.Respuesta r, String texto, String actor, Instant ahora) {
        Caso actual = repositorio.caso(caso.interesadoId()).orElseThrow();
        String resultado = r.resultado().name();
        auditoria.registrar("seguimiento", Acciones.SEGUIMIENTO_ENVIO, "INTERESADO", caso.interesadoId(), resultado,
                json.writeValueAsString(Map.of("motivo", r.motivo() == null ? "" : r.motivo())));
        switch (r.resultado()) {
            case PLANTILLA, MENSAJE -> {
                Caso n = actual.con(EstadoCaso.ENVIADO);
                repositorio.guardarCaso(con(n, EstadoCaso.ENVIADO, resultado, null, ahora, r.envioId()), ahora);
            }
            case SUPRIMIDO -> {
                Caso n = actual.con(EstadoCaso.BLOQUEADO);
                repositorio.guardarCaso(new Caso(n.interesadoId(), n.estado(), n.borrador(), n.modalidad(), n.verificarPago(),
                        n.eventoOfrecidoId(), n.validacion(), n.regla(), n.detalle(), "La persona se dio de baja: no se le escribe.",
                        n.tomadoPor(), n.tomadoEn(), n.decididoPor(), n.decididoEn(), n.textoFinal(), n.huellaAprobada(),
                        resultado, r.motivo(), ahora, n.envioId(), null, n.analizadoEn()), ahora);
                throw new RechazoConCodigoException(409, "caso_bloqueado", "La persona se dio de baja: no se le escribe.");
            }
            case OMITIDO_YA_CONVERSA -> {
                repositorio.guardarCaso(con(actual, EstadoCaso.BORRADOR, resultado, "Ya hay una conversación en curso", ahora,
                        null), ahora);
                throw new RechazoConCodigoException(409, "envio_no_permitido",
                        "Ya hay una conversación en curso con esa persona (el bot o el equipo la atiende): escríbele desde la bandeja.");
            }
            default -> {
                repositorio.guardarCaso(con(actual, EstadoCaso.BORRADOR, resultado, r.motivo(), ahora, null), ahora);
                throw new RechazoConCodigoException(409, "envio_no_permitido",
                        "El mensaje no salió" + (r.motivo() == null || r.motivo().isBlank() ? "." : ": " + r.motivo()));
            }
        }
    }

    private static Caso con(Caso c, EstadoCaso estado, String resultado, String motivo, Instant ahora, String envioId) {
        return new Caso(c.interesadoId(), estado, c.borrador(), c.modalidad(), c.verificarPago(), c.eventoOfrecidoId(),
                c.validacion(), c.regla(), c.detalle(), c.motivoBloqueo(), c.tomadoPor(), c.tomadoEn(), c.decididoPor(),
                c.decididoEn(), c.textoFinal(), c.huellaAprobada(), resultado, motivo, ahora,
                envioId == null ? c.envioId() : c.envioId(), c.analisisPedidoEn(), c.analizadoEn());
    }

    private void bloquear(Caso caso, String motivo, Instant ahora) {
        Caso n = caso.con(EstadoCaso.BLOQUEADO);
        repositorio.guardarCaso(new Caso(n.interesadoId(), n.estado(), n.borrador(), n.modalidad(), n.verificarPago(),
                n.eventoOfrecidoId(), n.validacion(), n.regla(), n.detalle(), motivo, n.tomadoPor(), n.tomadoEn(),
                n.decididoPor(), n.decididoEn(), n.textoFinal(), n.huellaAprobada(), n.envioResultado(), n.envioMotivo(),
                n.envioEn(), n.envioId(), null, n.analizadoEn()), ahora);
    }
}
