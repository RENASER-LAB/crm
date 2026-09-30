package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HallazgoRepository extends JpaRepository<Hallazgo, UUID> {

    List<Hallazgo> findByRevisionIdOrderBySeveridadDescTipoAsc(UUID revisionId);

    List<Hallazgo> findByRevisionIdInAndEstado(List<UUID> revisionIds, Hallazgo.Estado estado);
}
