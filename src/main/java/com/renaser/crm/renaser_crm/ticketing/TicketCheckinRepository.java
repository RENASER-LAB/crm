package com.renaser.crm.renaser_crm.ticketing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketCheckinRepository extends JpaRepository<TicketCheckin, UUID> {

    Optional<TicketCheckin> findFirstByAsistenteIdAndDiaEventoIdAndInvalidadoEnIsNullOrderByEmitidoEnDesc(
            UUID asistenteId, UUID diaEventoId);

    List<TicketCheckin> findByAsistenteIdAndDiaEventoId(UUID asistenteId, UUID diaEventoId);

    List<TicketCheckin> findByAsistenteId(UUID asistenteId);

    List<TicketCheckin> findByDiaEventoIdAndInvalidadoEnIsNull(UUID diaEventoId);
}
