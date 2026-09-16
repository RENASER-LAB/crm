package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * {@code {h-schema}} en el SQL nativo es deliberado: {@code hibernate.default_schema} no se
 * aplica a las consultas nativas, y sin el marcador la tabla quedaría sin cualificar y a merced
 * del esquema por defecto de la conexión. Ver {@code EnvioProgramadoRepository} para el detalle.
 */
public interface WhatsAppOutboxRepository extends JpaRepository<WhatsAppOutboxEntity, UUID> {

    Optional<WhatsAppOutboxEntity> findByProviderMessageId(String providerMessageId);

    /**
     * Destinatarios únicos alcanzados desde un instante. Es el número que limita el tier de
     * Meta y el que necesita {@code ChannelPolicy.tierPermite}.
     */
    @Query(value = """
            SELECT COUNT(DISTINCT telefono_normalizado) FROM {h-schema}whatsapp_outbox
            WHERE creado_en >= :desde
              AND estado IN ('ACEPTADO','SENT','DELIVERED','READ')
            """, nativeQuery = true)
    long destinatariosUnicosDesde(@Param("desde") Instant desde);
}
