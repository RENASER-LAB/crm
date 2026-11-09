package com.renaser.crm.renaser_crm.campanas.dominio;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface VarianteRepository extends JpaRepository<Variante, UUID> {

    List<Variante> findByCampanaIdOrderByCreadoEnAsc(UUID campanaId);

    List<Variante> findByCampanaIdIn(List<UUID> campanaIds);

    Optional<Variante> findByCodigo(String codigo);

    boolean existsByCodigo(String codigo);

    /** Una por dominio: la misma ruta puede estar en dominios distintos. */
    List<Variante> findAllByRutaUrl(String rutaUrl);

    boolean existsByCampanaIdAndNombreIgnoreCase(UUID campanaId, String nombre);

    /** Serializa las subidas a una misma variante: el número de versión sale sin huecos ni choques. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Variante v where v.id = :id")
    Optional<Variante> bloquear(UUID id);
}
