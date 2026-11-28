package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventoRepository extends JpaRepository<Evento, UUID> {

    Optional<Evento> findBySlug(String slug);

    List<Evento> findAllByOrderByCreadoEnDesc();

    /**
     * Los eventos de verdad: sin el evento archivado «Playbooks de fábrica» que guarda las campañas modelo (spec 039).
     * Es SQL propio porque {@code attendee} no conoce las campañas.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            select e.* from crm.evento e
            where not exists (select 1 from crm.campana c where c.evento_id = e.id and c.playbook is not null)
            order by e.creado_en desc""", nativeQuery = true)
    List<Evento> findAllReales();
}
