package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VersionFlyerRepository extends JpaRepository<VersionFlyer, UUID> {

    /** Repetir la petición (doble clic, reintento) devuelve la versión que ya se creó (R10). */
    Optional<VersionFlyer> findByCampanaIdAndIdPeticion(UUID campanaId, UUID idPeticion);

    Optional<VersionFlyer> findByIdAndCampanaId(UUID id, UUID campanaId);

    /** El historial, de la más nueva a la más vieja. */
    List<VersionFlyer> findByCampanaIdOrderByNumeroDesc(UUID campanaId);

    /** Las «no sirve», para que la siguiente generación aprenda de ellas (FR-009). */
    List<VersionFlyer> findByCampanaIdAndVeredictoOrderByNumeroDesc(UUID campanaId, VersionFlyer.Veredicto veredicto);

    /** 1 en una campaña sin versiones. La base impide dos con el mismo número ({@code uq_flyer_version_numero}). */
    @Query("select coalesce(max(v.numero), 0) + 1 from VersionFlyer v where v.campanaId = :campanaId")
    int siguienteNumero(@Param("campanaId") UUID campanaId);
}
