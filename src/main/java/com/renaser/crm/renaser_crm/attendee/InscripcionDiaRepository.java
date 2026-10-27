package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InscripcionDiaRepository extends JpaRepository<InscripcionDia, UUID> {

    List<InscripcionDia> findByAsistenteId(UUID asistenteId);

    List<InscripcionDia> findByAsistenteIdIn(List<UUID> asistenteIds);

    List<InscripcionDia> findByDiaEventoId(UUID diaEventoId);

    boolean existsByAsistenteIdAndDiaEventoId(UUID asistenteId, UUID diaEventoId);

    Optional<InscripcionDia> findByAsistenteIdAndDiaEventoId(UUID asistenteId, UUID diaEventoId);

    long countByDiaEventoId(UUID diaEventoId);

    void deleteByAsistenteIdAndDiaEventoIdIn(UUID asistenteId, List<UUID> diaEventoIds);
}
