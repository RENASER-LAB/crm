package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventoInfoRepository extends JpaRepository<EventoInfo, UUID> {

    List<EventoInfo> findByEventoIdOrderByOrdenAsc(UUID eventoId);

    void deleteByEventoId(UUID eventoId);
}
