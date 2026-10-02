package com.renaser.crm.renaser_crm.api.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Las 4 tarjetas de Inicio (specs/004, T018), siempre en este orden. Ningún número se inventa:
 * lo que no aplica va nulo y la consola no lo pinta.
 */
public record PanelIndicadores(LocalDate desde, LocalDate hasta, List<Indicador> indicadores) {

    public enum Clave { LEADS_NUEVOS, NECESITAN_PERSONA, INSCRITOS, ASISTENCIA_ULTIMO_EVENTO }

    /**
     * @param anterior  el valor del periodo anterior; nulo si no aplica (un estado de ahora o la
     *                  asistencia, que no tiene periodo)
     * @param variacion porcentaje con un decimal; nulo si {@code anterior} es nulo o 0
     * @param total     solo en la asistencia: los registrados del evento
     */
    public record Indicador(Clave clave, long valor, Long anterior, Double variacion, Long total,
                            UUID eventoId, String evento) {

        public static Indicador conAnterior(Clave clave, long valor, long anterior) {
            return new Indicador(clave, valor, anterior, PanelIndicadores.variacion(valor, anterior), null, null, null);
        }

        public static Indicador sinAnterior(Clave clave, long valor) {
            return new Indicador(clave, valor, null, null, null, null, null);
        }
    }

    /** {@code (valor − anterior) / anterior}, en % con un decimal. Nulo con anterior nulo o 0: nunca infinito ni un 0 % falso. */
    public static Double variacion(long valor, Long anterior) {
        if (anterior == null || anterior == 0) {
            return null;
        }
        return Math.round((valor - anterior) * 1000.0 / anterior) / 10.0;
    }
}
