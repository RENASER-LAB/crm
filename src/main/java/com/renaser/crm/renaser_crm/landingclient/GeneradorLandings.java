package com.renaser.crm.renaser_crm.landingclient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * El generador de landings ({@code landing-service}, specs/010) visto desde el CRM (specs/011, R9): se le pide
 * una landing con los datos ya escritos en la campaña, se sigue su avance en palabras y, al terminar, se le
 * pide que la suba como versión nueva de su landing. Lo que sube pasa por la revisión y la aprobación de
 * siempre: nada se publica solo.
 *
 * <p>Las fechas, horarios, sedes y precios van en el pedido como datos fijos de la campaña (FR-021): la IA
 * del generador no los escribe ni los cambia.
 */
public interface GeneradorLandings {

    /**
     * Lo que se le pide al generador, todo sacado de la campaña y su evento.
     *
     * @param varianteId la landing del CRM donde se sube el resultado
     * @param acceso     {@code GRATIS} o {@code PAGO}
     */
    record Pedido(UUID varianteId, String evento, String programa, String quienDirige, String quienDirigeRol,
                  List<Sesion> sesiones, String acceso, Integer cupos, BigDecimal precio, String moneda,
                  String enlacePago, String modalidad) {
    }

    /** Un día de la campaña, con su lugar ya resuelto. */
    record Sesion(String ciudad, String lugar, String direccion, String mapsUrl, LocalDate fecha, LocalTime inicio,
                  LocalTime fin, LocalTime registro) {
    }

    /** @param evento el id del evento en el generador (no es el del CRM): con él se publica */
    record Trabajo(String trabajoId, String evento) {
    }

    /**
     * @param etapa     la del generador ({@code disenando}, {@code revisando}…)
     * @param texto     la misma, en palabras: «Diseñando las páginas»
     * @param terminado ya no va a cambiar
     * @param fallo     terminó mal; {@code causa} dice por qué, en llano
     */
    record Avance(String etapa, String texto, boolean terminado, boolean fallo, String causa) {
    }

    /** El generador no está encendido o no respondió: el borrador falla al instante, con este motivo. */
    class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /** El generador respondió que no (datos que no le sirven, trabajo inexistente…), en llano. */
    class Rechazado extends RuntimeException {
        public Rechazado(String motivo) {
            super(motivo);
        }
    }

    Trabajo crear(Pedido pedido);

    Avance avance(String trabajoId);

    /** Sube lo generado como versión nueva de la landing del pedido. */
    void publicar(Trabajo trabajo);

    /** Cada cuánto preguntar por el avance. */
    default long esperaEntreConsultasMs() {
        return 5_000;
    }
}
