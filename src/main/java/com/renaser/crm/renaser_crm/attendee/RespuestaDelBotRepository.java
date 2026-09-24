package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RespuestaDelBotRepository extends JpaRepository<RespuestaDelBot, UUID> {

    /** Las de un evento, en el orden del equipo. */
    List<RespuestaDelBot> findByEventoIdOrderByOrdenAscCreadoEnAsc(UUID eventoId);

    /** Las generales (sin evento), en el orden del equipo. */
    List<RespuestaDelBot> findByEventoIdIsNullOrderByOrdenAscCreadoEnAsc();
}
