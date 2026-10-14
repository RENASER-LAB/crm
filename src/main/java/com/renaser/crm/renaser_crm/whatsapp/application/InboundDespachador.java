package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.events.EstadoEntregaActualizado;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.whatsapp.domain.BotonId;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TextoBaja;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionEntity;

/**
 * Traduce una recepción del inbox en eventos de dominio.
 *
 * <p><b>P1 no cambia estados.</b> Cuando alguien pulsa {@code CONFIRMO} aquí no se ejecuta
 * ningún {@code UPDATE asistente}: se publica {@code AsistenteConfirmo} y P2 decide la
 * transición. Lo mismo con cancelar, dar de baja y responder un Flow.
 *
 * <p>Se llama dentro de la transacción de {@code InboxProcesador}: así los
 * {@code @TransactionalEventListener(AFTER_COMMIT)} del lado que escucha se disparan cuando
 * la recepción ya está marcada como procesada, como exige el contrato.
 */
@Service
public class InboundDespachador {

    private static final Logger log = LoggerFactory.getLogger(InboundDespachador.class);

    private final ConversacionService conversaciones;
    private final MessagingContextSource contextos;
    private final EntregaService entregas;
    private final ApplicationEventPublisher eventos;
    private final ObjectMapper objectMapper;
    private final WhatsAppOutboxRepository outbox;

    public InboundDespachador(ConversacionService conversaciones,
                              MessagingContextSource contextos,
                              EntregaService entregas,
                              ApplicationEventPublisher eventos,
                              ObjectMapper objectMapper,
                              WhatsAppOutboxRepository outbox) {
        this.conversaciones = conversaciones;
        this.contextos = contextos;
        this.entregas = entregas;
        this.eventos = eventos;
        this.objectMapper = objectMapper;
        this.outbox = outbox;
    }

    public void despachar(EntradaWebhook entrada) {
        if (entrada instanceof EntradaWebhook.Mensaje mensaje) {
            despacharMensaje(mensaje);
        } else if (entrada instanceof EntradaWebhook.Estado estado) {
            despacharEstado(estado);
        }
    }

    private void despacharMensaje(EntradaWebhook.Mensaje m) {
        ConversacionEntity conversacion = conversaciones.registrarEntrante(
                m.telefono(), m.recibidoEn(), tipoMensaje(m), m.providerMessageId(),
                textoHistorial(m), m.botonId(), m.flowId(), datosJson(m));

        UUID asistenteId = resolverAsistente(m)
                .map(MessagingContext::asistenteId)
                .orElse(null);
        if (asistenteId != null) {
            conversaciones.vincularAsistenteAlRecibir(conversacion.getId(), asistenteId);
        }

        eventos.publishEvent(new MensajeEntranteRecibido(
                conversacion.getId(), m.telefono(), asistenteId, m.tipo(),
                m.texto(), m.botonId(), m.flowDatos(), m.providerMessageId()));

        switch (m.tipo()) {
            case BOTON -> publicarPorBoton(m, asistenteId);
            case FLOW -> publicarFlow(m, asistenteId);
            case TEXTO -> publicarSiPideBaja(m);
        }
    }

    private void publicarPorBoton(EntradaWebhook.Mensaje m, UUID asistenteId) {
        if (BotonId.esConfirmo(m.botonId())) {
            if (exigeAsistente(asistenteId, m, "CONFIRMO")) {
                // diaEventoId va nulo: el botón de confirmacion_registro no distingue día.
                // Para varios días, la selección llega por el Flow seleccion_dias.
                eventos.publishEvent(new AsistenteConfirmo(asistenteId, null));
            }
        } else if (BotonId.esNoPodre(m.botonId())) {
            if (exigeAsistente(asistenteId, m, "NO_PODRE")) {
                eventos.publishEvent(new AsistenteCancelo(asistenteId));
            }
        } else {
            // Una opción de un menú interactivo. No es un evento de P2: quien envió el menú la
            // atiende desde MensajeEntranteRecibido (tipo BOTON, botonId = el id tal cual), que
            // ya se publicó arriba para todo entrante. Publicarlo otra vez aquí lo duplicaría.
            log.info("whatsapp.inbound.opcion id={} from={}", m.botonId(), Telefono.enmascarar(m.telefono()));
        }
    }

    /**
     * Para una opción tocada, el historial guarda su título entre corchetes —«[Próximos eventos]»—,
     * como se escribió el menú al enviarlo: así la consola enseña lo que la persona eligió y no
     * un id. El evento conserva el título sin adornos.
     */
    private static String textoHistorial(EntradaWebhook.Mensaje m) {
        if (m.tipo() == TipoMensaje.BOTON && m.texto() != null) {
            return "[" + m.texto() + "]";
        }
        return m.texto();
    }

    private void publicarFlow(EntradaWebhook.Mensaje m, UUID asistenteId) {
        if (exigeAsistente(asistenteId, m, "flow:" + m.flowId())) {
            eventos.publishEvent(new FlowRespondido(asistenteId, m.flowId(), m.flowDatos()));
        }
    }

    /**
     * La baja va por teléfono y no por asistente: funciona aunque P2 no reconozca el número, y
     * sobrevive a que la persona se registre de nuevo mañana con otro nombre.
     */
    private void publicarSiPideBaja(EntradaWebhook.Mensaje m) {
        if (TextoBaja.pideBaja(m.texto())) {
            log.info("whatsapp.inbound.baja_solicitada from={}", Telefono.enmascarar(m.telefono()));
            eventos.publishEvent(new AsistenteSolicitoBaja(m.telefono()));
        }
    }

    private void despacharEstado(EntradaWebhook.Estado e) {
        entregas.registrar(e);
        eventos.publishEvent(new EstadoEntregaActualizado(e.providerMessageId(), e.estado().name()));
    }

    /**
     * Sin {@code asistenteId} no se puede publicar un evento que P2 espera por persona.
     * El mensaje <b>no se pierde</b>: ya está en el inbox, en la conversación y en
     * {@code MensajeEntranteRecibido}; sólo se omite el evento que requiere la resolución.
     */
    private boolean exigeAsistente(UUID asistenteId, EntradaWebhook.Mensaje m, String accion) {
        if (asistenteId != null) {
            return true;
        }
        log.warn("whatsapp.inbound.sin_asistente accion={} from={} clave={}",
                accion, Telefono.enmascarar(m.telefono()), m.providerMessageId());
        return false;
    }

    /**
     * A quién le habla este mensaje.
     *
     * <p>Si responde a un mensaje nuestro, a la persona a la que se lo mandamos: es la única
     * respuesta exacta cuando alguien está inscrito en varios eventos. Si no —texto suelto—, lo
     * decide P2 por el teléfono.
     */
    private Optional<MessagingContext> resolverAsistente(EntradaWebhook.Mensaje m) {
        return porMensajeRespondido(m.respondeA()).or(() -> porTelefono(m.telefono()));
    }

    /** Cada vía por separado: que falle una no puede dejar a la persona sin identificar. */
    private Optional<MessagingContext> porMensajeRespondido(String respondeA) {
        if (respondeA == null) {
            return Optional.empty();
        }
        try {
            return outbox.findByProviderMessageId(respondeA)
                    .map(WhatsAppOutboxEntity::getAsistenteId)
                    .flatMap(contextos::loadForMessaging);
        } catch (RuntimeException e) {
            log.warn("whatsapp.inbound.respuesta_sin_resolver respondeA={} detalle={}", respondeA, e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<MessagingContext> porTelefono(String telefono) {
        try {
            return contextos.porTelefono(telefono);
        } catch (RuntimeException e) {
            // El puerto lo implementa P2. Si falla, el entrante sigue guardado.
            log.warn("whatsapp.inbound.resolucion_fallida detalle={}", e.getMessage());
            return Optional.empty();
        }
    }

    private String datosJson(EntradaWebhook.Mensaje m) {
        if (m.flowDatos() == null || m.flowDatos().isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(m.flowDatos());
        } catch (JacksonException e) {
            return null;
        }
    }

    private static TipoMensajeCanal tipoMensaje(EntradaWebhook.Mensaje m) {
        return switch (m.tipo()) {
            case TEXTO -> TipoMensajeCanal.TEXTO;
            case BOTON -> TipoMensajeCanal.BOTON;
            case FLOW -> TipoMensajeCanal.FLOW;
        };
    }
}
