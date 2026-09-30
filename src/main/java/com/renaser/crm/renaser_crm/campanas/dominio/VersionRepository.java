package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VersionRepository extends JpaRepository<Version, UUID> {

    List<Version> findByVarianteIdOrderByNumeroDesc(UUID varianteId);

    Optional<Version> findByVarianteIdAndNumero(UUID varianteId, int numero);
}
