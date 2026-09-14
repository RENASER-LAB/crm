package com.renaser.crm.renaser_crm.shared.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditoriaRepository extends JpaRepository<Auditoria, UUID> {

    List<Auditoria> findByEntidadAndEntidadIdOrderByOcurridoEnDesc(String entidad, UUID entidadId);

    List<Auditoria> findByAccionOrderByOcurridoEnDesc(String accion);

    List<Auditoria> findByAccionAndClaveOrderByOcurridoEnDesc(String accion, String clave);

    /** Mensajes autorizados hoy a un teléfono: el gate cuenta el tope sin leer tablas de P1. */
    @Query("""
            select count(a) from Auditoria a
            where a.accion = :accion and a.clave = :clave
              and a.ocurridoEn >= :desde and a.ocurridoEn < :hasta""")
    long contarPorClave(@Param("accion") String accion, @Param("clave") String clave,
                        @Param("desde") Instant desde, @Param("hasta") Instant hasta);

    /** Destinatarios distintos servidos hoy: entrada de {@code ChannelPolicy.tierPermite}. */
    @Query("""
            select count(distinct a.clave) from Auditoria a
            where a.accion = :accion and a.ocurridoEn >= :desde and a.ocurridoEn < :hasta""")
    long contarDestinatarios(@Param("accion") String accion, @Param("desde") Instant desde,
                             @Param("hasta") Instant hasta);
}
