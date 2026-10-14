package com.renaser.crm.renaser_crm.whatsapp.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.whatsapp.config.CanalProperties;
import com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.MensajeEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.MensajeRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.VentanaServicioEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.VentanaServicioRepository;

/**
 * Conversación, mensajes y ventana de servicio.
 *
 * <p>La regla de las 24 h vive aquí y sólo aquí: la ventana se extiende en un único sitio,
 * al registrar un entrante. Repartida por el código, tarde o temprano un camino se la salta.
 */
@Service
public class ConversacionService {

    private final ConversacionRepository conversaciones;
    private final VentanaServicioRepository ventanas;
    private final MensajeRepository mensajes;
    private final CanalProperties propiedades;

    public ConversacionService(ConversacionRepository conversaciones,
                               VentanaServicioRepository ventanas,
                               MensajeRepository mensajes,
                               CanalProperties propiedades) {
        this.conversaciones = conversaciones;
        this.ventanas = ventanas;
        this.mensajes = mensajes;
        this.propiedades = propiedades;
    }

    /**
     * {@code REQUIRES_NEW} por lo mismo que {@link #registrarSaliente}: el camino del agente
     * entra aqui desde un {@code AFTER_COMMIT}. Si la conversacion hubiera que crearla en ese
     * momento, la fila se descartaria y devolveriamos un id que no existe en la tabla — y el
     * {@code mensaje} que se inserta despues reventaria contra la clave foranea.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ConversacionEntity obtenerOCrear(String telefonoNormalizado) {
        return conversaciones.findByTelefonoNormalizado(telefonoNormalizado)
                .orElseGet(() -> conversaciones.save(
                        new ConversacionEntity(UUID.randomUUID(), telefonoNormalizado)));
    }

    @Transactional(readOnly = true)
    public Optional<ConversacionEntity> porTelefono(String telefonoNormalizado) {
        return conversaciones.findByTelefonoNormalizado(telefonoNormalizado);
    }

    /**
     * Registra un entrante: marca la conversación y <b>extiende la ventana de servicio</b>.
     * Es el único punto donde la ventana se abre por un mensaje de la persona.
     */
    @Transactional
    public ConversacionEntity registrarEntrante(String telefonoNormalizado, Instant cuando,
                                                TipoMensajeCanal tipo, String providerMessageId,
                                                String texto, String botonId, String flowId, String datosJson) {
        ConversacionEntity conversacion = obtenerOCrear(telefonoNormalizado);
        conversacion.marcarEntrante(cuando);

        MensajeEntity mensaje = new MensajeEntity(UUID.randomUUID(), conversacion.getId(),
                DireccionMensaje.ENTRANTE, tipo);
        mensaje.setProviderMessageId(providerMessageId);
        mensaje.setTexto(texto);
        mensaje.setBotonId(botonId);
        mensaje.setFlowId(flowId);
        mensaje.setDatos(datosJson);
        mensajes.save(mensaje);

        abrirVentana(conversacion.getId(), cuando.plus(Duration.ofHours(propiedades.ventanaServicioHoras())),
                VentanaServicioEntity.SERVICIO);
        return conversacion;
    }

    /**
     * Registra lo que SI salio por el canal.
     *
     * <p><b>{@code REQUIRES_NEW} no es decorativo.</b> A este metodo se llega por dos caminos y
     * solo uno funcionaba: el worker de la agenda es un {@code @Scheduled} normal y su fila se
     * guardaba, pero la respuesta del agente entraba desde
     * {@code PuenteAgente} (el bot de Spring, ya quitado), un {@code @TransactionalEventListener(AFTER_COMMIT)}. Con
     * {@code REQUIRED} la insercion se engancha a una transaccion que ya esta cerrando, se
     * descarta <b>sin lanzar</b>, y el mensaje sale por WhatsApp pero no queda en la conversacion.
     * Asi estuvo: el 21/09/2026 produccion tenia cinco textos del bot entregados en
     * {@code whatsapp_outbox} y cero filas en {@code mensaje}.
     *
     * <p>El nombre de la plantilla va en {@code plantilla} y no en {@code flow_id}: son cosas
     * distintas y mezclarlas dejaba la columna buena vacia, con lo que la consola no tenia nada
     * que enseñar y caia al nombre del tipo, «PLANTILLA», para todas por igual.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSaliente(UUID conversacionId, TipoMensajeCanal tipo, String providerMessageId,
                                  String texto, String plantilla, String paramsJson) {
        conversaciones.findById(conversacionId)
                .ifPresent(c -> c.marcarSaliente(Instant.now()));

        MensajeEntity mensaje = new MensajeEntity(UUID.randomUUID(), conversacionId,
                DireccionMensaje.SALIENTE, tipo);
        mensaje.setProviderMessageId(providerMessageId);
        mensaje.setTexto(texto);
        mensaje.setPlantilla(plantilla);
        mensaje.setParams(paramsJson);
        // ACEPTADO, no ENVIADO: Meta se hizo cargo. Que llegara o se leyera lo dira el webhook
        // de estados, y hasta entonces afirmarlo seria inventar una entrega.
        mensaje.setEstado(EstadoOutbox.ACEPTADO.name());
        mensajes.save(mensaje);
    }

    /**
     * Registra lo que <b>no</b> salio, que es justo lo que antes desaparecia.
     *
     * <p>Un envio que corta el gate o que Graph rechaza no tiene {@code provider_message_id}, asi
     * que no hay clave por la que unirlo con su fila del outbox al leer. Sin esta fila, un fallo
     * de facturacion —el {@code 131042}— no aparece en ningun sitio de la conversacion y el
     * equipo ve un hueco donde deberia ver un mensaje que no se pudo mandar.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSalienteNoEnviado(UUID conversacionId, TipoMensajeCanal tipo, String texto,
                                           String plantilla, String paramsJson,
                                           EstadoOutbox estado, String motivo) {
        MensajeEntity mensaje = new MensajeEntity(UUID.randomUUID(), conversacionId,
                DireccionMensaje.SALIENTE, tipo);
        mensaje.setTexto(texto);
        mensaje.setPlantilla(plantilla);
        mensaje.setParams(paramsJson);
        mensaje.setEstado(estado.name());
        mensaje.setMotivo(motivo);
        mensajes.save(mensaje);
    }

    /**
     * Asocia la conversación con la persona dentro de la recepción de un entrante
     * ({@code InboundDespachador}, en la transacción del inbox).
     *
     * <p><b>Sin {@code REQUIRES_NEW}, a propósito.</b> {@link #registrarEntrante} acaba de crear o
     * marcar la conversación en esa misma transacción: una transacción aparte no ve una conversación
     * nueva, y si ya existía, el UPDATE de la conversación al confirmar la recepción pisaba el vínculo
     * con {@code null}. Con {@link #vincularAsistente} el vínculo del entrante nunca se guardaba; no se
     * notaba porque la respuesta del bot de Spring lo dejaba de rebote al salir por
     * {@code MensajeriaSalienteImpl}. Quitado ese bot, se vincula aquí.
     */
    @Transactional
    public void vincularAsistenteAlRecibir(UUID conversacionId, UUID asistenteId) {
        conversaciones.findById(conversacionId)
                .filter(c -> c.getAsistenteId() == null)
                .ifPresent(c -> c.setAsistenteId(asistenteId));
    }

    /**
     * Asocia la conversación con la persona una vez que P2 la resuelve, al enviar.
     *
     * <p>{@code REQUIRES_NEW} por el mismo motivo que los de arriba: se llama desde
     * {@code MensajeriaSalienteImpl}, y ese camino puede venir de un {@code AFTER_COMMIT}.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void vincularAsistente(UUID conversacionId, UUID asistenteId) {
        conversaciones.findById(conversacionId)
                .filter(c -> c.getAsistenteId() == null)
                .ifPresent(c -> c.setAsistenteId(asistenteId));
    }

    @Transactional(readOnly = true)
    public boolean ventanaAbierta(UUID conversacionId) {
        return ventanas.findByConversacionId(conversacionId)
                .map(v -> v.abiertaEn(Instant.now()))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean ventanaAbiertaPorTelefono(String telefonoNormalizado) {
        return conversaciones.findByTelefonoNormalizado(telefonoNormalizado)
                .map(c -> ventanaAbierta(c.getId()))
                .orElse(false);
    }

    @Transactional
    public void abrirVentana(UUID conversacionId, Instant hasta, String tipo) {
        ventanas.findByConversacionId(conversacionId)
                .ifPresentOrElse(
                        v -> v.extenderHasta(hasta, tipo),
                        () -> ventanas.save(new VentanaServicioEntity(
                                UUID.randomUUID(), conversacionId, hasta, tipo)));
    }
}
