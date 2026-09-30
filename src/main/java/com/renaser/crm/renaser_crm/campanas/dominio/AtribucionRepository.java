package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AtribucionRepository extends JpaRepository<Atribucion, UUID> {

    boolean existsByAsistenteId(UUID asistenteId);

    boolean existsByAsistenteIdAndCampanaIdAndVarianteId(UUID asistenteId, UUID campanaId, UUID varianteId);

    boolean existsByAsistenteIdAndCampanaIdAndVarianteIdIsNull(UUID asistenteId, UUID campanaId);

    Optional<Atribucion> findFirstByAsistenteIdOrderByCreadoEnDesc(UUID asistenteId);

    List<Atribucion> findByAsistenteIdOrderByCreadoEnAsc(UUID asistenteId);

    List<Atribucion> findByCampanaId(UUID campanaId);
}
