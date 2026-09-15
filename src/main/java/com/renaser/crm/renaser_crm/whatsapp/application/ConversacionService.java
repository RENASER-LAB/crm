package com.renaser.crm.renaser_crm.whatsapp.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.whatsapp.config.CanalProperties;
import com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje;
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

    @Transactional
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

    @Transactional
    public void registrarSaliente(UUID conversacionId, TipoMensajeCanal tipo, String providerMessageId,
                                  String texto, String plantilla) {
        conversaciones.findById(conversacionId)
                .ifPresent(c -> c.marcarSaliente(Instant.now()));

        MensajeEntity mensaje = new MensajeEntity(UUID.randomUUID(), conversacionId,
                DireccionMensaje.SALIENTE, tipo);
        mensaje.setProviderMessageId(providerMessageId);
        mensaje.setTexto(texto);
        mensaje.setFlowId(plantilla);
        mensajes.save(mensaje);
    }

    /** Asocia la conversación con la persona una vez que P2 la resuelve. */
    @Transactional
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
