package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Las cifras semanales de una marca que calcula el CRM (las del reporte de la 032), vistas desde el coach. Lo implementa {@code agentes}. */
public interface CifrasDeLaMarca {

    record Cifras(String nombre, Map<String, BigDecimal> cifras) {
        public Cifras {
            cifras = Map.copyOf(cifras);
        }
    }

    /** Vacío si la marca no existe. */
    Optional<Cifras> de(UUID marcaId, LocalDate desde, LocalDate hasta);
}
