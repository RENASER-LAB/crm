package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;

/**
 * Escrituras de outbox, cada una en su propia transacción corta.
 *
 * <p>Vive en su propio bean, y no como método privado de {@code MensajeriaSalienteImpl},
 * porque {@code REQUIRES_NEW} sobre una llamada a {@code this} no pasa por el proxy y no
 * haría nada. El intento se registra antes de la llamada HTTP y se cierra después: así un
 * proceso que muere a mitad deja rastro en vez de silencio.
 */
@Service
public class OutboxRegistro {

    private final WhatsAppOutboxRepository repositorio;

    public OutboxRegistro(WhatsAppOutboxRepository repositorio) {
        this.repositorio = repositorio;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID registrarIntento(PeticionEnvio p, UUID conversacionId) {
        return guardar(p, conversacionId, tipoOutbox(p), EstadoOutbox.PENDIENTE, null, p.plantilla());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID registrarUbicacion(PeticionEnvio p, UUID conversacionId) {
        return guardar(p, conversacionId, TipoMensajeCanal.UBICACION, EstadoOutbox.PENDIENTE, null, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID registrarNoEnviado(PeticionEnvio p, UUID conversacionId, EstadoOutbox estado, String motivo) {
        return guardar(p, conversacionId, tipoOutbox(p), estado, motivo, p.plantilla());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void marcarAceptado(UUID outboxId, String providerMessageId) {
        repositorio.findById(outboxId).ifPresent(o -> o.marcarAceptado(providerMessageId));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void marcarDelegado(UUID outboxId, String motivo) {
        repositorio.findById(outboxId).ifPresent(o -> o.marcarDelegado(motivo));
    }

    /** Otro intento ya quedó aceptado con ese id del proveedor (repetición idempotente). */
    @Transactional(readOnly = true)
    public boolean yaAceptado(String providerMessageId) {
        return providerMessageId != null && repositorio.findByProviderMessageId(providerMessageId).isPresent();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void marcarFallido(UUID outboxId, String motivo) {
        repositorio.findById(outboxId).ifPresent(o -> o.marcarFallido(motivo));
    }

    private UUID guardar(PeticionEnvio p, UUID conversacionId, TipoMensajeCanal tipo,
                         EstadoOutbox estado, String motivo, String plantilla) {
        WhatsAppOutboxEntity fila = new WhatsAppOutboxEntity(UUID.randomUUID(), conversacionId,
                p.asistenteId(), p.telefono(), tipo, plantilla, p.origen(), estado);
        if (motivo != null) {
            fila.setMotivo(motivo);
        }
        return repositorio.save(fila).getId();
    }

    private static TipoMensajeCanal tipoOutbox(PeticionEnvio p) {
        return MensajeriaSalienteImpl.tipoMensaje(p);
    }
}
