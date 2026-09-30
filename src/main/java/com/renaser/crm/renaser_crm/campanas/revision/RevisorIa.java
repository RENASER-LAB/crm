package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.List;
import java.util.UUID;

/**
 * La capa con IA: lo que el detector determinista no puede ver (horas, sedes, meses mal escritos)
 * y el mapeo de opciones con su confianza. Espejo de {@code POST /agent/revisar-landing}.
 *
 * <p>Nunca lanza: si el agente no está, devuelve {@link Resultado#noDisponible(String)} y la
 * revisión sigue con lo determinista (constitución VII: sin IA se puede publicar, pero no a ciegas).
 */
public interface RevisorIa {

    Resultado revisar(LandingLeida landing, DatosEvento evento, List<String> yaDetectados);

    record Resultado(boolean disponible, List<HallazgoPropuesto> hallazgos, List<Opcion> mapeo, String motivo) {

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, List.of(), List.of(), motivo);
        }
    }

    record Opcion(String etiqueta, UUID diaEventoId, double confianza) {
    }
}
