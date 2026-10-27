package com.renaser.crm.renaser_crm.consent;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsentimientoRepository extends JpaRepository<Consentimiento, UUID> {

    List<Consentimiento> findByAsistenteIdOrderByOtorgadoEnDesc(UUID asistenteId);

    boolean existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(UUID asistenteId);

    boolean existsByAsistenteIdAndAceptadoFalse(UUID asistenteId);

    List<Consentimiento> findByAsistenteIdInAndAceptadoTrueAndRevocadoEnIsNull(List<UUID> ids);
}
