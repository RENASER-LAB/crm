package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;

/**
 * Las respuestas de la ruta del bot de una campaña (V17), tal como las lee el runtime: solo las
 * activas y en el orden del equipo. Es la parte de campaña de {@code RespuestasBotSource}, que no se
 * amplió para no tocar un puerto compartido en paralelo: la implementa
 * {@link com.renaser.crm.renaser_crm.agentclient.config.RutasDeCampanaConfig} sobre
 * {@code attendee.RespuestasDelBot}.
 */
public interface RutasDeCampana {

    /** Todas las activas de la ruta: las que pueden coincidir con lo que escribe la persona. */
    List<RespuestaBot> deCampana(UUID campanaId);

    /** Las puertas de entrada de la ruta. Vacía: la ruta no tiene nada que ofrecer y manda la del evento. */
    List<RespuestaBot> entradasDeCampana(UUID campanaId);

    /** Sin rutas (pruebas, o sin {@code attendee}): toda campaña sigue la ruta de su evento. */
    RutasDeCampana NINGUNA = new RutasDeCampana() {
        @Override
        public List<RespuestaBot> deCampana(UUID campanaId) {
            return List.of();
        }

        @Override
        public List<RespuestaBot> entradasDeCampana(UUID campanaId) {
            return List.of();
        }
    };
}
