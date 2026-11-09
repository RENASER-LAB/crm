package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Acceso;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.Fila;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * De dónde salen las cifras del reporte: <b>las calcula el CRM</b>, nunca la IA. La implementa {@code infraestructura} con los
 * KPIs de la consola y lo que ya existe de pagos, interesados y cupos.
 */
public interface FuenteDeCifras {

    Optional<String> nombreDelEvento(UUID eventoId);

    /**
     * @param cifras   nombre de la métrica → número ({@code inscritos}, {@code ingresosPen}…). Un evento gratuito no trae
     *                 ninguna de dinero
     * @param desglose una fila por día
     */
    record Cifras(String nombre, Acceso acceso, Map<String, BigDecimal> cifras, List<Fila> desglose) {
    }

    /** Vacío si el evento ya no existe. */
    Optional<Cifras> deEvento(UUID eventoId, LocalDate desde, LocalDate hasta);
}
