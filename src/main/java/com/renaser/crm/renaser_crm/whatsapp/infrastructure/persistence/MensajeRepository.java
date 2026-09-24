package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MensajeRepository extends JpaRepository<MensajeEntity, UUID> {

    boolean existsByProviderMessageId(String providerMessageId);

    /** Para aplicar al historial el estado de entrega que llega por webhook. */
    java.util.Optional<MensajeEntity> findByProviderMessageId(String providerMessageId);

    /** El último mensaje en un sentido: para no repetirle el menú a quien ya lo acaba de recibir. */
    java.util.Optional<MensajeEntity> findFirstByConversacionIdAndDireccionOrderByCreadoEnDesc(
            UUID conversacionId, com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje direccion);
}
