package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cómo va una persona en sus lecciones (spec 044, G5, A-03): cuándo salió cada una, si respondió su pregunta y si ya se le recordó.
 * La lección siguiente sale cuando la persona responde la anterior; sin respuesta se le recuerda y luego se sigue. Lo implementa
 * {@code leccion}; lo usan {@code scheduling} (al enviar y al decidir si sigue) y {@code conversationclient} (cuando el bot avisa la respuesta).
 */
public interface AvanceDeLecciones {

    /** @param respondidaEn {@code null} = sin respuesta; @param recordadaEn {@code null} = sin recordatorio */
    record Avance(Instant enviadaEn, Instant respondidaEn, Instant recordadaEn) {
    }

    /** @param orden la lección cuya pregunta respondió la persona */
    record Respondida(UUID asistenteId, int orden) {
    }

    /** La lección salió. Repetirlo no cambia la hora de la primera vez. */
    void enviada(UUID asistenteId, int orden, Instant en);

    Optional<Avance> de(UUID asistenteId, int orden);

    void recordada(UUID asistenteId, int orden, Instant en);

    /** La persona respondió: marca como respondida la última lección enviada sin respuesta de cada inscripción suya. */
    List<Respondida> responder(String telefonoE164, Instant en);
}
