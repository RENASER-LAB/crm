package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Configuración de un evento tal como la declara {@code vault/eventos/<slug>.md}
 * ({@code contracts/vault-schema.md}). La provee P2 vía {@link EventConfigSource}.
 *
 * <p>P1 <b>no hardcodea ningún offset</b>: 120, 60, 30 y 15 salen siempre de aquí.
 */
public record EventConfig(
        String slug,
        String nombre,
        String sede,
        Double lat,
        Double lng,
        List<DiaEvento> dias,
        int cierreRegistroMin,
        /** Minutos antes del inicio de cada día. El primero es el recordatorio más lejano. */
        List<Integer> recordatoriosMin,
        int qrMin,
        int encuestaPostMin,
        int topeMensajesDia,
        Plantillas plantillas) {

    /**
     * Un día del evento.
     *
     * <p>{@code fecha}, {@code inicio} y {@code fin} son hora local: el vault no declara zona.
     * La conversión a instante la centraliza {@code renaser.zona-horaria}. Ver
     * {@code docs/P1-implementacion.md} — «Zona horaria».
     */
    public record DiaEvento(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    /** Nombres exactos de {@code contracts/templates.md}. */
    public record Plantillas(
            String confirmacion,
            String recordatorio,
            String ubicacion,
            String qr,
            String encuesta) {
    }

    public DiaEvento dia(UUID diaEventoId) {
        return dias.stream()
                .filter(d -> d.id().equals(diaEventoId))
                .findFirst()
                .orElse(null);
    }
}
