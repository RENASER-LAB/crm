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
 * @param publico     «Para quién» (spec 014): {@code GENERAL} (la IA general) o {@code POSTULANTES} (solo la IA de
 *                    postulantes de EX)
 * @param marcaId     la marca dueña de la pregunta (spec 038): su cerebro. Nulo = general, como todas las que ya existían;
 *                    se fija al crear y no cambia
 */
public record ConocimientoFaq(UUID id, String pregunta, List<String> palabras, String respuesta, long revision,
                              boolean retirada, String aprobadaPor, Instant aprobadaEn, String importadaDe,
                              String publico, UUID marcaId) {

    public static final String GENERAL = "GENERAL";
    public static final String POSTULANTES = "POSTULANTES";

    public ConocimientoFaq {
        palabras = List.copyOf(palabras);
        publico = publico == null ? GENERAL : publico;
    }

    /** Lo que escribe la persona: si esto no cambia, no hay revisión nueva. Cambiar «Para quién» sí la sube. */
    boolean mismoContenido(String otraPregunta, List<String> otrasPalabras, String otraRespuesta, String otroPublico) {
        return pregunta.equals(otraPregunta) && palabras.equals(otrasPalabras) && respuesta.equals(otraRespuesta)
                && publico.equals(otroPublico);
    }

    /** Lo mismo, y de la misma marca: para saber si repetir una creación con la misma clave es la misma solicitud. */
    boolean mismoContenido(String otraPregunta, List<String> otrasPalabras, String otraRespuesta, String otroPublico,
                           UUID otraMarca) {
        return mismoContenido(otraPregunta, otrasPalabras, otraRespuesta, otroPublico)
                && java.util.Objects.equals(marcaId, otraMarca);
    }
}
