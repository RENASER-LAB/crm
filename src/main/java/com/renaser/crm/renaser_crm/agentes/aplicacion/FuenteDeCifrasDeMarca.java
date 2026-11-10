package com.renaser.crm.renaser_crm.agentes.aplicacion;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * De dónde salen las cifras del reporte de una marca (spec 032, FR-002): <b>las calcula el CRM</b>, nunca la IA. Suma los
 * eventos de la marca y la gente que trajeron sus cuentas de Meta (spec 029), incluidas las de otras marcas. La implementa
 * {@code infraestructura}.
 */
public interface FuenteDeCifrasDeMarca {

    /** @param slug el nombre de archivo de sus instrucciones en {@code vault/marcas/} */
    record DatosDeMarca(UUID id, String nombre, String slug) {
    }

    Optional<DatosDeMarca> marca(UUID marcaId);

    /** Las marcas activas con al menos un evento: las únicas que vale la pena reportar. */
    List<UUID> marcasConEventos();

    /** Vacío si la marca no existe. El desglose trae los días y las cuentas que trajeron gente. */
    Optional<FuenteDeCifras.Cifras> deMarca(UUID marcaId, LocalDate desde, LocalDate hasta);
}
