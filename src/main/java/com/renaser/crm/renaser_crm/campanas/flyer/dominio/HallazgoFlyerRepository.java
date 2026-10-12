package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HallazgoFlyerRepository extends JpaRepository<HallazgoFlyer, UUID> {

    /** Los de una versión, los bloqueantes primero. */
    List<HallazgoFlyer> findByVersionIdOrderBySeveridadDescTipoAsc(UUID versionId);

    /** Los de varias versiones de golpe, para el historial sin una consulta por versión. */
    List<HallazgoFlyer> findByVersionIdIn(Collection<UUID> versionIds);

    /** ¿Tiene la versión algún hallazgo que la bloquee? (FR-011). */
    boolean existsByVersionIdAndEstadoAndSeveridad(UUID versionId, HallazgoFlyer.Estado estado,
                                                   Hallazgo.Severidad severidad);

    default boolean bloqueada(UUID versionId) {
        return existsByVersionIdAndEstadoAndSeveridad(versionId, HallazgoFlyer.Estado.ABIERTO,
                Hallazgo.Severidad.BLOQUEANTE);
    }
}
