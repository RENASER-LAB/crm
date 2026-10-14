package com.renaser.crm.renaser_crm.conocimiento;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una pregunta frecuente de {@code crm.conocimiento_faq}.
 *
 * @param pregunta    título para el equipo («¿Dónde quedan?»); el bot no la lee
 * @param palabras    cómo lo pregunta la gente: van a {@code content.palabras} del feed
 * @param respuesta   lo que el bot contesta
 * @param revision    sube en cada cambio, también al retirarla; el feed publica la última
 * @param retirada    el bot ya no la usa (tombstone en el feed); sigue en la lista
 * @param aprobadaPor quién la aprobó (hoy «consola»: la consola no tiene usuario por persona)
 * @param importadaDe {@code source/external_entity} de la que se publicó antes desde la bandeja aparte
 */
public record ConocimientoFaq(UUID id, String pregunta, List<String> palabras, String respuesta, long revision,
                              boolean retirada, String aprobadaPor, Instant aprobadaEn, String importadaDe) {

    public ConocimientoFaq {
        palabras = List.copyOf(palabras);
    }

    /** Lo que escribe la persona: si esto no cambia, no hay revisión nueva. */
    boolean mismoContenido(String otraPregunta, List<String> otrasPalabras, String otraRespuesta) {
        return pregunta.equals(otraPregunta) && palabras.equals(otrasPalabras) && respuesta.equals(otraRespuesta);
    }
}
