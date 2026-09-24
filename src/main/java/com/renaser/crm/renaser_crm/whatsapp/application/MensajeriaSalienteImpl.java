package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;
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
    private final org.springframework.beans.factory.ObjectProvider<WhatsAppGateway> gateway;
    private final ConversacionService conversaciones;
    private final OutboxRegistro outbox;
    private final CanalMetricas metricas;
    private final ObjectMapper objectMapper;

    public MensajeriaSalienteImpl(PolicyGate policyGate,
                                  org.springframework.beans.factory.ObjectProvider<WhatsAppGateway> gateway,
                                  ConversacionService conversaciones,
                                  OutboxRegistro outbox,
                                  CanalMetricas metricas,
                                  ObjectMapper objectMapper) {
        this.policyGate = policyGate;
        this.gateway = gateway;
        this.conversaciones = conversaciones;
        this.outbox = outbox;
        this.metricas = metricas;
        this.objectMapper = objectMapper;
    }

    @Override
    public ResultadoEnvio enviar(PeticionEnvio peticion) {
        ConversacionEntity conversacion = conversaciones.obtenerOCrear(peticion.telefono());
        if (peticion.asistenteId() != null) {
            conversaciones.vincularAsistente(conversacion.getId(), peticion.asistenteId());
        }

        Decision decision = policyGate.evaluar(aSolicitud(peticion));
        if (decision.resultado() != Decision.Resultado.AUTORIZADO) {
            return noAutorizado(peticion, conversacion.getId(), decision);
        }

        UUID outboxId = outbox.registrarIntento(peticion, conversacion.getId());
        log.info("whatsapp.outbound.authorized to={} plantilla={} origen={}",
                Telefono.enmascarar(peticion.telefono()), peticion.plantilla(), peticion.origen());

        try {
            String providerMessageId = despachar(peticion);
            outbox.marcarAceptado(outboxId, providerMessageId);
            conversaciones.registrarSaliente(conversacion.getId(), tipoMensaje(peticion),
                    providerMessageId, textoHistorial(peticion), peticion.plantilla(), paramsJson(peticion));
            metricas.enviado(peticion.origen());
            log.info("whatsapp.outbound.sent to={} plantilla={} providerMessageId={}",
                    Telefono.enmascarar(peticion.telefono()), peticion.plantilla(), providerMessageId);

            enviarUbicacionAdjunta(peticion, conversacion.getId());
            return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, providerMessageId, null, outboxId);

        } catch (MetaApiException e) {
            outbox.marcarFallido(outboxId, e.getMessage());
            // Tambien al historial: un 131042 que solo vive en el outbox es un hueco en la
            // conversacion, y el equipo no tiene por que abrir psql para verlo.
            conversaciones.registrarSalienteNoEnviado(conversacion.getId(), tipoMensaje(peticion),
                    textoHistorial(peticion), peticion.plantilla(), paramsJson(peticion),
                    EstadoOutbox.FAILED, e.getMessage());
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
            String id = canal().sendLocation(peticion.telefono(), ubicacion.lat(), ubicacion.lng(),
                    ubicacion.nombre());
            outbox.marcarAceptado(outboxId, id);
            conversaciones.registrarSaliente(conversacionId, TipoMensajeCanal.UBICACION, id, null, null, null);
        } catch (MetaApiException e) {
            outbox.marcarFallido(outboxId, e.getMessage());
            log.warn("whatsapp.outbound.failed tipo=ubicacion to={} detalle={}",
                    Telefono.enmascarar(peticion.telefono()), e.getMessage());
        }
    }

    /**
     * El gateway del canal, o un fallo explicito si no hay ninguno configurado.
     *
     * <p>Sin numero de Meta vivo no hay {@code WhatsAppGateway}. Eso no puede impedir que la
     * aplicacion arranque —el resto del CRM funciona igual— pero tampoco puede pasar por un
     * envio correcto: el intento queda FALLIDO con motivo.
     */
    private WhatsAppGateway canal() {
        WhatsAppGateway disponible = gateway.getIfAvailable();
        if (disponible == null) {
            throw new MetaApiException("no hay canal configurado (renaser.canal.proveedor)", 0, false);
        }
        return disponible;
    }

    private String despachar(PeticionEnvio p) {
        return switch (p.tipo()) {
            case PLANTILLA -> canal().sendTemplate(p.telefono(), p.plantilla(), p.params());
            case PLANTILLA_CON_IMAGEN ->
                    canal().sendTemplateConImagen(p.telefono(), p.plantilla(), p.params(), p.imagen());
            case TEXTO -> canal().sendText(p.telefono(), p.texto());
            case INTERACTIVO -> enviarInteractivo(p);
        };
    }

    /**
     * Un menú que el canal no puede armar (una opción sin id, un cuerpo vacío) es un fallo de
     * <i>este</i> envío, no una excepción que se escapa: el intento ya está en el outbox como
     * PENDIENTE y tiene que cerrarse como FALLIDO, con motivo, igual que un 400 de Meta.
     */
    private String enviarInteractivo(PeticionEnvio p) {
        try {
            return canal().sendInteractive(p.telefono(), p.interactivo());
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            throw new MetaApiException("mensaje interactivo no enviado: " + e.getMessage(), e, false);
        }
    }

    private ResultadoEnvio noAutorizado(PeticionEnvio peticion, UUID conversacionId, Decision decision) {
        EstadoOutbox estadoOutbox = switch (decision.resultado()) {
            case RECHAZADO -> EstadoOutbox.RECHAZADO;
            case SUPRIMIDO -> EstadoOutbox.SUPRIMIDO;
            case DIFERIDO -> EstadoOutbox.DIFERIDO;
            case AUTORIZADO -> throw new IllegalStateException("decisión autorizada en la rama de rechazo");
        };
        UUID outboxId = outbox.registrarNoEnviado(peticion, conversacionId, estadoOutbox, textoMotivo(decision));
        conversaciones.registrarSalienteNoEnviado(conversacionId, tipoMensaje(peticion),
                textoHistorial(peticion), peticion.plantilla(), paramsJson(peticion),
                estadoOutbox, textoMotivo(decision));
        metricas.noEnviado(decision.resultado());
        log.info("whatsapp.outbound.suppressed to={} plantilla={} decision={} motivo={}",
                Telefono.enmascarar(peticion.telefono()), peticion.plantilla(),
                decision.resultado(), textoMotivo(decision));

        ResultadoEnvio.Estado estado = switch (decision.resultado()) {
            case RECHAZADO -> ResultadoEnvio.Estado.RECHAZADO;
            case SUPRIMIDO -> ResultadoEnvio.Estado.SUPRIMIDO;
            case DIFERIDO -> ResultadoEnvio.Estado.DIFERIDO;
            case AUTORIZADO -> throw new IllegalStateException("decisión autorizada en la rama de rechazo");
        };
        return new ResultadoEnvio(estado, null, textoMotivo(decision), outboxId);
    }

    /**
     * Los parametros tal como se mandaron, para poder enseñar despues que se le dijo a la persona.
     *
     * <p>No se puede reconstruir al leer: {@code crm.plantilla} guarda nombre, idioma, categoria y
     * estado, pero <b>no el cuerpo</b> de la plantilla. Y aunque lo guardara, seria el cuerpo de
     * hoy y no el del dia del envio.
     */
    private String paramsJson(PeticionEnvio peticion) {
        if (peticion.params() == null || peticion.params().isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(peticion.params());
        } catch (JacksonException e) {
            return null;
        }
    }

    /** El gate audita con un enum cerrado; el outbox guarda el texto legible. */
    private static String textoMotivo(Decision decision) {
        if (decision.motivo() == null) {
            return decision.detalle();
        }
        return decision.detalle() == null || decision.detalle().isBlank()
                ? decision.motivo().name()
                : decision.motivo().name() + ": " + decision.detalle();
    }

    /**
     * Un menú interactivo es texto libre para el gate, no plantilla: no está aprobado por Meta y
     * sólo puede salir con la ventana de 24 h abierta. Si se sometiera como plantilla, el gate
     * se saltaría la ventana y Meta lo rechazaría después con un error que ya no es del gate.
     */
    private static SolicitudEnvio aSolicitud(PeticionEnvio p) {
        return switch (p.tipo()) {
            case TEXTO -> SolicitudEnvio.texto(p.telefono(), p.texto(), p.origen(), p.asistenteId());
            case INTERACTIVO -> SolicitudEnvio.texto(p.telefono(), textoHistorial(p), p.origen(), p.asistenteId());
            case PLANTILLA, PLANTILLA_CON_IMAGEN ->
                    SolicitudEnvio.plantilla(p.telefono(), p.plantilla(), p.origen(), p.asistenteId());
        };
    }

    /** Un único mapeo para el historial y el outbox: que no puedan discrepar. */
    static TipoMensajeCanal tipoMensaje(PeticionEnvio p) {
        return switch (p.tipo()) {
            case TEXTO -> TipoMensajeCanal.TEXTO;
            case INTERACTIVO -> TipoMensajeCanal.INTERACTIVO;
            case PLANTILLA, PLANTILLA_CON_IMAGEN -> TipoMensajeCanal.PLANTILLA;
        };
    }

    /**
     * Lo que queda escrito en la conversación. Para un menú, el cuerpo seguido de las opciones
     * ({@code …\n[Próximos eventos] [Ubicación]}): la consola no dibuja botones, y sin ellos el
     * equipo vería una pregunta sin saber qué se le ofreció a la persona.
     */
    static String textoHistorial(PeticionEnvio p) {
        if (p.tipo() != PeticionEnvio.Tipo.INTERACTIVO || p.interactivo() == null) {
            return p.texto();
        }
        MensajeInteractivo m = p.interactivo();
        List<MensajeInteractivo.Opcion> opciones = m.esLista() ? m.filas() : m.botones();
        String titulos = String.join(" ", opciones.stream()
                .map(o -> "[" + (o.titulo() == null || o.titulo().isBlank() ? o.id() : o.titulo()) + "]")
                .toList());
        String cuerpo = m.texto() == null ? "" : m.texto();
        return cuerpo.isBlank() ? titulos : cuerpo + "\n" + titulos;
    }
}
