package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Las respuestas se leen siempre por grupo: las generales, las de un evento o las de la ruta de una
 * campaña. Una respuesta de campaña lleva el {@code evento_id} de su campaña, así que las del evento
 * se piden <b>sin campaña</b>: si no, la ruta de una campaña se colaría en la del evento (V17).
 */
public interface RespuestaDelBotRepository extends JpaRepository<RespuestaDelBot, UUID> {

    /** Las de un evento (sin las de sus campañas), en el orden del equipo. */
    List<RespuestaDelBot> findByEventoIdAndCampanaIdIsNullOrderByOrdenAscCreadoEnAsc(UUID eventoId);

    /** Las generales (sin evento ni campaña), en el orden del equipo. */
    List<RespuestaDelBot> findByEventoIdIsNullAndCampanaIdIsNullOrderByOrdenAscCreadoEnAsc();

    /** La ruta de una campaña, en el orden del equipo. */
    List<RespuestaDelBot> findByCampanaIdOrderByOrdenAscCreadoEnAsc(UUID campanaId);
}
