package com.renaser.crm.renaser_crm.attendee;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DiaEventoRepository extends JpaRepository<DiaEvento, UUID> {

    List<DiaEvento> findByEventoIdOrderByFechaAsc(UUID eventoId);

    Optional<DiaEvento> findByEventoIdAndFecha(UUID eventoId, LocalDate fecha);

    List<DiaEvento> findByIdIn(List<UUID> ids);

    List<DiaEvento> findByFecha(LocalDate fecha);

    List<DiaEvento> findByFechaBetween(LocalDate desde, LocalDate hasta);

    /** Los próximos eventos del menú del bot: desde ayer, porque en otra zona puede seguir siendo hoy. */
    List<DiaEvento> findByFechaGreaterThanEqualOrderByFechaAscInicioAsc(LocalDate desde);
}
