package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensaje;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaApiException;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionEntity;

/**
 * El camino de salida. Orden fijo e innegociable:
 *
 * <pre>
 *   PeticionEnvio -&gt; PolicyGate.evaluar -&gt; (sólo si AUTORIZADO) WhatsAppGateway -&gt; outbox
 * </pre>
 *
 * <p>La llamada HTTP al proveedor ocurre <b>fuera de transacción</b>: mantener una abierta
 * mientras se espera a una red ajena es como se agotan los pools de conexiones. El registro
 * previo y la actualización posterior son transacciones cortas y separadas.
 */
@Service
public class MensajeriaSalienteImpl implements MensajeriaSaliente {

    private static final Logger log = LoggerFactory.getLogger(MensajeriaSalienteImpl.class);

    private final PolicyGate policyGate;
    private final WhatsAppGateway gateway;
    private final ConversacionService conversaciones;
    private final OutboxRegistro outbox;
    private final CanalMetricas metricas;

    public MensajeriaSalienteImpl(PolicyGate policyGate,
                                  WhatsAppGateway gateway,
                                  ConversacionService conversaciones,
                                  OutboxRegistro outbox,
                                  CanalMetricas metricas) {
        this.policyGate = policyGate;
        this.gateway = gateway;
        this.conversaciones = conversaciones;
        this.outbox = outbox;
        this.metricas = metricas;
    }

    @Override
    public ResultadoEnvio enviar(PeticionEnvio peticion) {
        ConversacionEntity conversacion = conversaciones.obtenerOCrear(peticion.telefono());
        if (peticion.asistenteId() != null) {
            conversaciones.vincularAsistente(conversacion.getId(), peticion.asistenteId());
        }

        Decision decision = policyGate.evaluar(aSolicitud(peticion));
        if (!decision.autorizada()) {
            return noAutorizado(peticion, conversacion.getId(), decision);
        }

        UUID outboxId = outbox.registrarIntento(peticion, conversacion.getId());
        log.info("whatsapp.outbound.authorized to={} plantilla={} origen={}",
                Telefono.enmascarar(peticion.telefono()), peticion.plantilla(), peticion.origen());

        try {
            String providerMessageId = despachar(peticion);
            outbox.marcarAceptado(outboxId, providerMessageId);
            conversaciones.registrarSaliente(conversacion.getId(), tipoMensaje(peticion),
                    providerMessageId, peticion.texto(), peticion.plantilla());
            metricas.enviado(peticion.origen());
            log.info("whatsapp.outbound.sent to={} plantilla={} providerMessageId={}",
                    Telefono.enmascarar(peticion.telefono()), peticion.plantilla(), providerMessageId);

            enviarUbicacionAdjunta(peticion, conversacion.getId());
            return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, providerMessageId, null, outboxId);

        } catch (MetaApiException e) {
            outbox.marcarFallido(outboxId, e.getMessage());
            metricas.fallido(peticion.origen());
            log.warn("whatsapp.outbound.failed to={} plantilla={} transitorio={} detalle={}",
                    Telefono.enmascarar(peticion.telefono()), peticion.plantilla(),
                    e.esTransitorio(), e.getMessage());
            return new ResultadoEnvio(ResultadoEnvio.Estado.FALLIDO, null, e.getMessage(), outboxId);
        }
    }

    /**
     * {@code ubicacion_evento} es, por contrato, plantilla <i>seguida de</i>
     * {@code sendLocation}. Si el pin falla, el mensaje principal ya salió: se registra el
     * fallo del segundo sin invalidar el primero.
     */
    private void enviarUbicacionAdjunta(PeticionEnvio peticion, UUID conversacionId) {
        PeticionEnvio.Ubicacion ubicacion = peticion.ubicacion();
        if (ubicacion == null) {
            return;
        }
        UUID outboxId = outbox.registrarUbicacion(peticion, conversacionId);
        try {
            String id = gateway.sendLocation(peticion.telefono(), ubicacion.lat(), ubicacion.lng(),
                    ubicacion.nombre());
            outbox.marcarAceptado(outboxId, id);
            conversaciones.registrarSaliente(conversacionId, TipoMensaje.UBICACION, id, null, null);
        } catch (MetaApiException e) {
            outbox.marcarFallido(outboxId, e.getMessage());
            log.warn("whatsapp.outbound.failed tipo=ubicacion to={} detalle={}",
                    Telefono.enmascarar(peticion.telefono()), e.getMessage());
        }
    }

    private String despachar(PeticionEnvio p) {
        return switch (p.tipo()) {
            case PLANTILLA -> gateway.sendTemplate(p.telefono(), p.plantilla(), p.params());
            case PLANTILLA_CON_IMAGEN ->
                    gateway.sendTemplateConImagen(p.telefono(), p.plantilla(), p.params(), p.imagen());
            case TEXTO -> gateway.sendText(p.telefono(), p.texto());
        };
    }

    private ResultadoEnvio noAutorizado(PeticionEnvio peticion, UUID conversacionId, Decision decision) {
        EstadoOutbox estadoOutbox = switch (decision.resultado()) {
            case RECHAZADO -> EstadoOutbox.RECHAZADO;
            case SUPRIMIDO -> EstadoOutbox.SUPRIMIDO;
            case DIFERIDO -> EstadoOutbox.DIFERIDO;
            case AUTORIZADO -> throw new IllegalStateException("decisión autorizada en la rama de rechazo");
        };
        UUID outboxId = outbox.registrarNoEnviado(peticion, conversacionId, estadoOutbox, decision.motivo());
        metricas.noEnviado(decision.resultado());
        log.info("whatsapp.outbound.suppressed to={} plantilla={} decision={} motivo={}",
                Telefono.enmascarar(peticion.telefono()), peticion.plantilla(),
                decision.resultado(), decision.motivo());

        ResultadoEnvio.Estado estado = switch (decision.resultado()) {
            case RECHAZADO -> ResultadoEnvio.Estado.RECHAZADO;
            case SUPRIMIDO -> ResultadoEnvio.Estado.SUPRIMIDO;
            case DIFERIDO -> ResultadoEnvio.Estado.DIFERIDO;
            case AUTORIZADO -> throw new IllegalStateException("decisión autorizada en la rama de rechazo");
        };
        return new ResultadoEnvio(estado, null, decision.motivo(), outboxId);
    }

    private static SolicitudEnvio aSolicitud(PeticionEnvio p) {
        return p.tipo() == PeticionEnvio.Tipo.TEXTO
                ? SolicitudEnvio.deTexto(p.telefono(), p.texto(), p.origen(), p.asistenteId())
                : SolicitudEnvio.dePlantilla(p.telefono(), p.plantilla(), p.origen(), p.asistenteId());
    }

    private static TipoMensaje tipoMensaje(PeticionEnvio p) {
        return p.tipo() == PeticionEnvio.Tipo.TEXTO ? TipoMensaje.TEXTO : TipoMensaje.PLANTILLA;
    }
}
