package com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EnvioProgramadoRepository extends JpaRepository<EnvioProgramadoEntity, UUID> {

    /**
     * Reclamo concurrente. {@code FOR UPDATE SKIP LOCKED} es lo que garantiza que dos workers
     * no tomen la misma fila: el segundo la salta en vez de esperar al primero.
     *
     * <p>Devuelve sólo ids y no entidades: el bloqueo dura lo que dura esta consulta más el
     * {@code UPDATE} de reclamo, ambos sin ninguna llamada de red de por medio.
     */
    @Query(value = """
            SELECT id FROM envio_programado
            WHERE estado = 'PENDIENTE' AND send_at <= :ahora
            ORDER BY send_at
            LIMIT :limite
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> idsVencidos(@Param("ahora") Instant ahora, @Param("limite") int limite);

    @Modifying
    @Query(value = """
            UPDATE envio_programado
            SET estado = 'PROCESANDO', reclamado_en = :ahora, reclamado_por = :worker
            WHERE id IN (:ids)
            """, nativeQuery = true)
    int reclamar(@Param("ids") List<UUID> ids,
                 @Param("ahora") Instant ahora,
                 @Param("worker") String worker);

    /** Devuelve a PENDIENTE lo reclamado por un worker que murió antes de resolver la fila. */
    @Modifying
    @Query(value = """
            UPDATE envio_programado
            SET estado = 'PENDIENTE', reclamado_en = NULL, reclamado_por = NULL
            WHERE estado = 'PROCESANDO' AND reclamado_en < :limite
            """, nativeQuery = true)
    int liberarAbandonados(@Param("limite") Instant limite);

    /**
     * Cancelación en cascada. Sólo toca lo pendiente: un mensaje ya enviado no se puede
     * «descancelar» y falsearlo sería mentir en la auditoría.
     */
    @Modifying
    @Query(value = """
            UPDATE envio_programado
            SET estado = 'CANCELADO', motivo = :motivo, resuelto_en = now()
            WHERE asistente_id = :asistenteId AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int cancelarPendientesDe(@Param("asistenteId") UUID asistenteId, @Param("motivo") String motivo);

    boolean existsByAsistenteIdAndPlantillaAndOffsetMin(UUID asistenteId, String plantilla, int offsetMin);

    List<EnvioProgramadoEntity> findByAsistenteIdOrderBySendAtAsc(UUID asistenteId);
}
