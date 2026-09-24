package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.EnvioConsola;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Una persona del equipo contesta una conversación de WhatsApp desde {@code /conversaciones}.
 *
 * <p><b>Sale por {@link MensajeriaSaliente}, como todo.</b> Nada de llamar al gateway: ahí dentro
 * está el {@code PolicyGate} (supresión, tope, ventana de 24 h) y el registro en outbox e
 * historial. Con {@link OrigenEnvio#CONSOLA} y texto libre el gate lo trata como una respuesta: sin
 * ventana abierta no sale, y quien pidió la baja no recibe nada, lo escriba el bot o una persona.
 *
 * <p><b>Quién lo mandó.</b> La consola entra hoy con un único usuario de Caddy, así que no hay un
 * nombre que guardar: queda el actor {@code consola} y la conversación. Cuando haya usuarios de
 * verdad, el actor pasa a ser el suyo y la fila no cambia de forma.
 *
 * <p>El texto del mensaje no se copia en auditoría: ya está en el historial, y duplicar
 * conversaciones de personas reales en otra tabla sólo agranda lo que hay que proteger.
 */
@Service
public class RespuestaConsola {

    private static final Logger log = LoggerFactory.getLogger(RespuestaConsola.class);
    static final String ACTOR = "consola";

    static final String VENTANA_CERRADA = "Pasaron más de 24 h desde su último mensaje: por WhatsApp "
            + "solo se le puede escribir con una plantilla aprobada.";
    static final String SUPRIMIDO = "Esta persona pidió no recibir más mensajes. No se le envió nada.";

    private final WhatsAppLector whatsapp;
    private final MensajeriaSaliente mensajeria;
    private final AuditoriaService auditoria;

    public RespuestaConsola(WhatsAppLector whatsapp, MensajeriaSaliente mensajeria,
                            AuditoriaService auditoria) {
        this.whatsapp = whatsapp;
        this.mensajeria = mensajeria;
        this.auditoria = auditoria;
    }

    public EnvioConsola enviar(UUID conversacionId, String texto) {
        WhatsAppLector.Conversacion c = whatsapp.conversacion(conversacionId).orElseThrow(
                () -> new RecursoNoEncontradoException("No existe la conversación " + conversacionId));
        String limpio = texto == null ? "" : texto.strip();
        if (limpio.isEmpty()) {
            throw new IllegalArgumentException("Escribe algo antes de enviar");
        }

        ResultadoEnvio resultado = mensajeria.enviar(PeticionEnvio.texto(c.asistenteId(),
                c.telefonoNormalizado(), limpio, OrigenEnvio.CONSOLA));

        auditoria.registrarSiempre(ACTOR, Acciones.MENSAJE_CONSOLA, "CONVERSACION", conversacionId,
                resultado.estado().name(), detalle(resultado));
        log.info("consola.respuesta conversacion={} estado={}", conversacionId, resultado.estado());

        return new EnvioConsola(resultado.estado().name(),
                resultado.salio() ? null : motivoLegible(resultado));
    }

    /**
     * El gate y Meta hablan en códigos ({@code VENTANA_CERRADA: Ventana de 24 h…}, un 131047 de
     * Graph). Quien está atendiendo necesita saber qué hacer, así que aquí se traduce; el motivo
     * técnico sigue completo en el hilo y en auditoría.
     */
    static String motivoLegible(ResultadoEnvio r) {
        String crudo = r.motivo() == null ? "" : r.motivo();
        if (r.estado() == ResultadoEnvio.Estado.SUPRIMIDO || empieza(crudo, MotivoDecision.SUPRIMIDO)) {
            return SUPRIMIDO;
        }
        if (empieza(crudo, MotivoDecision.VENTANA_CERRADA)) {
            return VENTANA_CERRADA;
        }
        if (empieza(crudo, MotivoDecision.TOPE_DIARIO)) {
            return "Ya se le mandaron muchos mensajes hoy a este número. Por seguridad, espera a mañana "
                    + "o llámale.";
        }
        if (empieza(crudo, MotivoDecision.SIN_CONSENTIMIENTO)) {
            return "Esta persona está inscrita pero no tiene su consentimiento vigente: no se le puede "
                    + "escribir por WhatsApp.";
        }
        if (empieza(crudo, MotivoDecision.TIER_EXCEDIDO) || r.estado() == ResultadoEnvio.Estado.DIFERIDO) {
            return "WhatsApp no deja enviar más mensajes ahora mismo. Inténtalo en un rato.";
        }
        if (r.estado() == ResultadoEnvio.Estado.FALLIDO) {
            return "WhatsApp no aceptó el mensaje. Inténtalo otra vez; si se repite, avisa al equipo técnico.";
        }
        return "No se pudo enviar el mensaje." + (crudo.isBlank() ? "" : " (" + crudo + ")");
    }

    private static boolean empieza(String motivo, MotivoDecision m) {
        return motivo.startsWith(m.name());
    }

    /** JSON a mano, como el resto de {@code auditoria.detalle}; el motivo de Graph puede traer comillas. */
    private static String detalle(ResultadoEnvio r) {
        String motivo = r.motivo() == null ? "" : r.motivo()
                .replace("\\", "/").replace("\"", "'").replaceAll("\\p{Cntrl}", " ");
        return "{\"outboxId\":\"" + (r.outboxId() == null ? "" : r.outboxId())
                + "\",\"motivo\":\"" + motivo + "\"}";
    }
}
