package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el bot (dueño de las conversaciones y de los puntajes) cuenta de una semana de una marca, <b>sin teléfonos ni texto de mensajes</b>
 * (spec 043, FR-18): promedios de los scorecards, peores criterios, objeciones y motivos de pase más frecuentes. Lo implementa
 * {@code conversationclient}; si el bot no responde, vacío y el informe sale solo con las cifras del CRM.
 */
public interface ResumenDelCoach {

    record Resumen(Map<String, BigDecimal> cifras, List<String> objeciones, List<String> motivosDePase) {
        public Resumen {
            cifras = Map.copyOf(cifras);
            objeciones = List.copyOf(objeciones);
            motivosDePase = List.copyOf(motivosDePase);
        }
    }

    Optional<Resumen> semana(UUID marcaId, LocalDate desde, LocalDate hasta);
}
