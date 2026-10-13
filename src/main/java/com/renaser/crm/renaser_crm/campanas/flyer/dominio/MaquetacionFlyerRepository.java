package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MaquetacionFlyerRepository extends JpaRepository<MaquetacionFlyer, UUID> {

    /** La de una versión en un formato; vacía si nadie la guardó ni la descargó. */
    Optional<MaquetacionFlyer> findByVersionIdAndFormato(UUID versionId, MaquetacionFlyer.Formato formato);

    /** Las de varias versiones de golpe, para las vistas sin una consulta por versión. */
    List<MaquetacionFlyer> findByVersionIdIn(Collection<UUID> versionIds);
}
