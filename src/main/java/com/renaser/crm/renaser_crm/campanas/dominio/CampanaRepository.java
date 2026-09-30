package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CampanaRepository extends JpaRepository<Campana, UUID> {

    List<Campana> findByEventoIdOrderByCreadoEnAsc(UUID eventoId);

    Optional<Campana> findByCodigo(String codigo);

    boolean existsByCodigo(String codigo);

    boolean existsByEventoIdAndNombreIgnoreCase(UUID eventoId, String nombre);
}
