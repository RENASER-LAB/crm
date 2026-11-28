package com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence;

import java.time.Instant;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>{@code {h-schema}} no es un error de copiar y pegar: no lo quites.</b>
 *
 * <p>{@code hibernate.default_schema} se aplica a las consultas de entidad, pero <b>no</b> al SQL
 * nativo. Sin el marcador, estas cuatro consultas nombran la tabla sin cualificar y dependen del
 * esquema por defecto de la conexión — que hoy sólo está puesto porque la URL de JDBC lleva
 * {@code ?currentSchema=crm}. El día que alguien despliegue con una URL sin ese parámetro, los
 * tres workers lanzarían «tabla no encontrada» en cada tick y <b>el resto de la aplicación
 * seguiría funcionando</b>: dejarían de salir mensajes y nada más lo delataría.
 *
 * <p>Hibernate sustituye {@code {h-schema}} por el esquema configurado, y por nada cuando no hay
 * ninguno. Así la consulta es correcta en los dos casos.
 */
public interface EnvioProgramadoRepository extends JpaRepository<EnvioProgramadoEntity, UUID> {

    /**
     * Reclamo concurrente. {@code FOR UPDATE SKIP LOCKED} es lo que garantiza que dos workers
     * no tomen la misma fila: el segundo la salta en vez de esperar al primero.
     *
     * <p>Devuelve sólo ids y no entidades: el bloqueo dura lo que dura esta consulta más el
     * {@code UPDATE} de reclamo, ambos sin ninguna llamada de red de por medio.
     */
    @Query(value = """
            SELECT id FROM {h-schema}envio_programado
            WHERE estado = 'PENDIENTE' AND send_at <= :ahora
            ORDER BY send_at
            LIMIT :limite
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> idsVencidos(@Param("ahora") Instant ahora, @Param("limite") int limite);

    @Modifying
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET estado = 'PROCESANDO', reclamado_en = :ahora, reclamado_por = :worker
            WHERE id IN (:ids)
            """, nativeQuery = true)
    int reclamar(@Param("ids") List<UUID> ids,
                 @Param("ahora") Instant ahora,
                 @Param("worker") String worker);

    /** Devuelve a PENDIENTE lo reclamado por un worker que murió antes de resolver la fila. */
    @Modifying
    @Query(value = """
            UPDATE {h-schema}envio_programado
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
            UPDATE {h-schema}envio_programado
            SET estado = 'CANCELADO', motivo = :motivo, resuelto_en = now()
            WHERE asistente_id = :asistenteId AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int cancelarPendientesDe(@Param("asistenteId") UUID asistenteId, @Param("motivo") String motivo);

    /** Lo pendiente de los días que la persona quitó de su inscripción; lo ya enviado no se toca. */
    @Modifying
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET estado = 'CANCELADO', motivo = :motivo, resuelto_en = now()
            WHERE asistente_id = :asistenteId AND dia_evento_id IN (:dias)
              AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int cancelarPendientesDeDias(@Param("asistenteId") UUID asistenteId, @Param("dias") List<UUID> dias,
                                 @Param("motivo") String motivo);

    /**
     * Reemisión de un QR: lo pendiente con otro ticket ya no sirve —ese ticket está invalidado y
     * en la puerta daría INVALIDO—, así que se cancela en vez de mandarse.
     *
     * <p>{@code REQUIRES_NEW} porque se llama desde el listener {@code AFTER_COMMIT} de
     * {@code TicketEmitido}: con {@code REQUIRED} se engancharía a una transacción que ya está
     * cerrando y el {@code UPDATE} fallaría sin transacción activa.
     */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET estado = 'CANCELADO', motivo = 'REEMPLAZADO_POR_REEMISION', resuelto_en = now()
            WHERE asistente_id = :asistenteId AND dia_evento_id = :diaEventoId
              AND plantilla = :plantilla AND ticket_id <> :ticketId
              AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int cancelarQrDeOtrosTickets(@Param("asistenteId") UUID asistenteId,
                                 @Param("diaEventoId") UUID diaEventoId,
                                 @Param("plantilla") String plantilla,
                                 @Param("ticketId") UUID ticketId);

    /**
     * Otra plantilla para un paso del flujo: lo pendiente de ese evento pasa a la nueva. Solo lo
     * pendiente; lo enviado conserva el nombre con el que salió.
     */
    @Modifying
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET plantilla = :nueva
            WHERE plantilla = :antes AND estado IN ('PENDIENTE','DIFERIDO')
              AND dia_evento_id IN (SELECT id FROM {h-schema}dia_evento WHERE evento_id = :eventoId)
            """, nativeQuery = true)
    int renombrarPendientes(@Param("eventoId") UUID eventoId, @Param("antes") String antes,
                            @Param("nueva") String nueva);

    boolean existsByAsistenteIdAndDiaEventoIdAndPlantilla(UUID asistenteId, UUID diaEventoId, String plantilla);

    /** ¿Hay una entrada de ese día con otro ticket? Es lo que distingue una reemisión de volver a anunciar el mismo ticket. */
    boolean existsByAsistenteIdAndDiaEventoIdAndPlantillaAndTicketIdNot(UUID asistenteId, UUID diaEventoId,
                                                                        String plantilla, UUID ticketId);

    boolean existsByAsistenteIdAndDiaEventoIdAndPlantillaAndTicketIdAndEstado(UUID asistenteId, UUID diaEventoId,
                                                                              String plantilla, UUID ticketId,
                                                                              EstadoEnvio estado);

    /**
     * Quien estaba «sin mensajes», pagó y ahora acepta (specs/021, D4): la entrada de ese ticket que sigue pendiente
     * por la entrega pagada se cancela para que la mande la agenda normal (si tiene otro desfase; con el mismo se
     * reprograma, ver abajo), para no mandar dos.
     */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET estado = 'CANCELADO', motivo = 'ACEPTO_MENSAJES_LA_MANDA_LA_AGENDA', resuelto_en = now()
            WHERE asistente_id = :asistenteId AND dia_evento_id = :diaEventoId
              AND plantilla = :plantilla AND ticket_id = :ticketId AND offset_min <> :offsetMin
              AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int cancelarEntregaPendienteDelTicket(@Param("asistenteId") UUID asistenteId,
                                          @Param("diaEventoId") UUID diaEventoId,
                                          @Param("plantilla") String plantilla,
                                          @Param("ticketId") UUID ticketId,
                                          @Param("offsetMin") int offsetMin);

    /**
     * Misma entrada pendiente de ese ticket con el mismo desfase que la normal: no se cancela (la clave única no admitiría
     * otra igual), se pasa a la hora que le toca a la agenda normal.
     */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            UPDATE {h-schema}envio_programado
            SET send_at = :cuando, momento_logico = :cuando
            WHERE asistente_id = :asistenteId AND dia_evento_id = :diaEventoId
              AND plantilla = :plantilla AND ticket_id = :ticketId AND offset_min = :offsetMin
              AND estado IN ('PENDIENTE','DIFERIDO')
            """, nativeQuery = true)
    int reprogramarEntregaPendienteDelTicket(@Param("asistenteId") UUID asistenteId,
                                             @Param("diaEventoId") UUID diaEventoId,
                                             @Param("plantilla") String plantilla,
                                             @Param("ticketId") UUID ticketId,
                                             @Param("offsetMin") int offsetMin,
                                             @Param("cuando") java.time.Instant cuando);

    boolean existsByAsistenteIdAndPlantillaAndOffsetMin(UUID asistenteId, String plantilla, int offsetMin);

    /** ¿Ya tiene alguna fila de bienvenida ({@code bienvenida:<n>}, specs/019)? Para no programarla dos veces. */
    boolean existsByAsistenteIdAndPlantillaStartingWith(UUID asistenteId, String prefijo);

    /** Las filas de un prefijo ({@code leccion:}) de esa persona en esos estados. */
    java.util.List<EnvioProgramadoEntity> findByAsistenteIdAndPlantillaStartingWithAndEstadoIn(UUID asistenteId, String prefijo,
                                                                                          java.util.Collection<com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio> estados);

    List<EnvioProgramadoEntity> findByAsistenteIdOrderBySendAtAsc(UUID asistenteId);

    /** Lo que falta mandar de un día, sin lo pedido por la persona (sale ya, no depende de la hora). */
    @Query("""
            select e from EnvioProgramadoEntity e
            where e.diaEventoId = :dia and e.estado = com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio.PENDIENTE
              and e.aPedido = false""")
    List<EnvioProgramadoEntity> pendientesDelDia(@Param("dia") UUID diaEventoId);
}
