package com.renaser.crm.renaser_crm.ticketing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EscaneoRepository extends JpaRepository<Escaneo, UUID> {

    Optional<Escaneo> findByTicketId(UUID ticketId);

    List<Escaneo> findByAsistenteIdOrderByEscaneadoEnAsc(UUID asistenteId);

    boolean existsByAsistenteIdAndDiaEventoId(UUID asistenteId, UUID diaEventoId);

    long countByDiaEventoId(UUID diaEventoId);

    @Query("select count(distinct e.asistenteId) from Escaneo e where e.diaEventoId in :dias")
    long contarAsistentesDistintos(@Param("dias") List<UUID> dias);
}
