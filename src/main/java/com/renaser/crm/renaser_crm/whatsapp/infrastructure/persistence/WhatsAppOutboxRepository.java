package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WhatsAppOutboxRepository extends JpaRepository<WhatsAppOutboxEntity, UUID> {

    Optional<WhatsAppOutboxEntity> findByProviderMessageId(String providerMessageId);

    /**
     * Destinatarios únicos alcanzados desde un instante. Es el número que limita el tier de
     * Meta y el que necesita {@code ChannelPolicy.tierPermite}.
     */
    @Query(value = """
            SELECT COUNT(DISTINCT telefono_normalizado) FROM whatsapp_outbox
            WHERE creado_en >= :desde
              AND estado IN ('ACEPTADO','SENT','DELIVERED','READ')
            """, nativeQuery = true)
    long destinatariosUnicosDesde(@Param("desde") Instant desde);
}
