package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * El costo de la IA de una campaña se cuenta en dos partes, y nunca se mezclan: lo que se sabe
 * ({@link #costoConocido}) y cuántos usos no se sabe lo que costaron ({@link #countByCampanaIdAndCostoIsNull}).
 * Así la consola puede decir «0,0042 USD y 2 usos sin costo conocido» en vez de un total falso.
 */
public interface UsoIaRepository extends JpaRepository<UsoIa, UUID> {

    /** La suma de los costos conocidos, o {@code null} si ningún uso tiene costo: nunca un 0 inventado. */
    @Query("select sum(u.costo) from UsoIa u where u.campanaId = :campanaId and u.costo is not null")
    BigDecimal costoConocido(@Param("campanaId") UUID campanaId);

    long countByCampanaIdAndCostoIsNull(UUID campanaId);

    /** Lo que costó una versión, o {@code null} si no se sabe (o la escribió una persona). */
    @Query("select sum(u.costo) from UsoIa u where u.versionId = :versionId and u.costo is not null")
    BigDecimal costoDeVersion(@Param("versionId") UUID versionId);

    /**
     * {@link #costoDeVersion} de todas las versiones de la campaña en una sola consulta, para el
     * historial. Una versión que no sale no tiene costo conocido.
     */
    @Query("""
            select new com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository$CostoDeVersion(u.versionId, sum(u.costo))
            from UsoIa u where u.campanaId = :campanaId and u.versionId is not null and u.costo is not null
            group by u.versionId""")
    List<CostoDeVersion> costosPorVersion(@Param("campanaId") UUID campanaId);

    record CostoDeVersion(UUID versionId, BigDecimal costo) {
    }

    long countByCampanaId(UUID campanaId);
}
