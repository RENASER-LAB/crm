package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WhatsAppInboxRepository extends JpaRepository<WhatsAppInboxEntity, UUID> {

    boolean existsByProviderMessageId(String providerMessageId);

    /**
     * Reclamo concurrente sobre PostgreSQL. {@code FOR UPDATE SKIP LOCKED} es lo que garantiza
     * que dos instancias no procesen la misma recepción; el bloqueo dura lo que dura esta
     * transacción, que no hace ninguna llamada HTTP.
     */
    @Query(value = """
            SELECT id FROM whatsapp_inbox
            WHERE estado = 'RECIBIDO'
            ORDER BY recibido_en
            LIMIT :limite
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> idsParaReclamar(@Param("limite") int limite);

    @Modifying
    @Query(value = """
            UPDATE whatsapp_inbox
            SET estado = 'PROCESANDO', reclamado_en = :ahora
            WHERE id IN (:ids)
            """, nativeQuery = true)
    int reclamar(@Param("ids") List<UUID> ids, @Param("ahora") Instant ahora);

    /** Devuelve a la cola lo que quedó reclamado por un worker que murió. */
    @Modifying
    @Query(value = """
            UPDATE whatsapp_inbox
            SET estado = 'RECIBIDO', reclamado_en = NULL
            WHERE estado = 'PROCESANDO' AND reclamado_en < :limite
            """, nativeQuery = true)
    int liberarAbandonados(@Param("limite") Instant limite);
}
