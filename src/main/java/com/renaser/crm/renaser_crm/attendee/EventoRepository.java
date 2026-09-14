package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventoRepository extends JpaRepository<Evento, UUID> {

    Optional<Evento> findBySlug(String slug);

    List<Evento> findAllByOrderByCreadoEnDesc();
}
