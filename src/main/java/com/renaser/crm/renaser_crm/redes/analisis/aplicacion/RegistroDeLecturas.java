package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * El registro de lecturas de Meta (V79, {@code analisis_lectura}): nunca corren dos a la vez, y una en curso de más de 60
 * minutos se da por interrumpida (plan «Lectura»).
 */
public interface RegistroDeLecturas {

    /** Cuánto puede durar una lectura antes de darla por interrumpida. */
    java.time.Duration INTERRUMPIDA_A_LOS = java.time.Duration.ofMinutes(60);

    /** Abre una lectura, o devuelve vacío si ya hay una en curso. */
    Optional<UUID> iniciar(Origen origen, Instant ahora);

    /**
     * @param motivo     por qué falló entera, para personas; nulo si leyó algo
     * @param avisoClave lo que se vio de la clave al leer; nulo si está bien o no se pudo ver
     */
    void terminar(UUID id, EstadoLectura estado, Instant fin, String motivo, String avisoClave);

    /** Lo que dejó la última lectura que terminó (la que sigue en curso no cuenta). */
    Optional<UltimoIntento> ultimoIntento();

    /** Da por interrumpidas todas las que siguen en curso: al arrancar, ningún proceso anterior las está leyendo. */
    int interrumpirEnCurso(String motivo, Instant ahora);

    record UltimoIntento(EstadoLectura estado, String motivo, String avisoClave) {
    }

    /** Si hay una lectura {@code COMPLETA} que empezó desde ese instante. */
    boolean hayCompletaDesde(Instant desde);

    boolean hayEnCurso(Instant ahora);

    /** El fin de la última lectura {@code COMPLETA}. */
    Optional<Instant> ultimaCompleta();
}
