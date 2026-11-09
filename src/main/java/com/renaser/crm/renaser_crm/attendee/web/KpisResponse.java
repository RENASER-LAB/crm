package com.renaser.crm.renaser_crm.attendee.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Los KPIs de ventas y del bot en un rango de fechas, opcionalmente de un solo evento.
 *
 * <p>Solo cantidades: los porcentajes los calcula la consola, que decide cómo enseñarlos (y qué
 * hacer con un denominador cero). Así el número que viaja es el que se puede comprobar contando
 * filas.
 *
 * @param rango  lo que de verdad se consultó (con los valores por defecto ya aplicados)
 * @param serie  un punto por día del rango, también los días sin nada
 * @param flujos por qué flujo del bot entra la gente y cuántos llegan a «Inscribirme» (V13)
 */
public record KpisResponse(Rango rango, Embudo embudo, Bot bot, Canal canal, List<Dia> serie, Flujos flujos) {

    /** Fechas en la zona del CRM (America/Lima), ambas incluidas. */
    public record Rango(LocalDate desde, LocalDate hasta, UUID eventoId, String zona) {
    }

    /**
     * Del primer mensaje a la puerta.
     *
     * @param conversacionesIniciadas conversaciones nuevas en el rango, de todos los eventos: el
     *                                primer mensaje no dice todavía por qué evento viene
     * @param interesados             personas (teléfonos) que en el rango tocaron el evento en el
     *                                menú, empezaron a inscribirse por WhatsApp o se inscribieron ahí
     * @param inscritos               asistentes creados en el rango
     * @param inscritosPorCanal       los mismos, por {@code consentimiento.canal_origen}
     * @param confirmados             de esos inscritos, los que confirmaron o llegaron más lejos
     * @param asistieron              de esos inscritos, los que tienen al menos un escaneo en la puerta
     */
    public record Embudo(long conversacionesIniciadas, long interesados, long inscritos,
                         List<Conteo> inscritosPorCanal, long confirmados, long asistieron) {
    }

    /**
     * @param entrantesTexto             lo que la persona escribió (el denominador del fallback)
     * @param respuestasPorOrigen        salientes que salieron, por {@code whatsapp_outbox.origen}
     * @param respuestasDelBot           las de arriba menos la agenda y la consola
     * @param fallbacks                  veces que el bot no supo y pasó el mensaje al equipo
     * @param pidieronPersona            conversaciones que tocaron «Hablar con alguien»
     * @param primeraRespuestaMedianaSeg mediana, en segundos, de lo que tardó la primera respuesta
     *                                   de las conversaciones nuevas; nulo si ninguna tuvo respuesta
     * @param conversacionesConRespuesta cuántas conversaciones entran en esa mediana
     */
    public record Bot(long mensajesEntrantes, long entrantesTexto, long entrantesBoton,
                      List<Conteo> respuestasPorOrigen, long respuestasDelBot, long fallbacks,
                      long pidieronPersona, Long primeraRespuestaMedianaSeg,
                      long conversacionesConRespuesta, List<Opcion> topMenu, List<Opcion> topRespuestas,
                      long inscripcionesEmpezadas, long inscripcionesTerminadas) {
    }

    /**
     * @param porEstado           todos los intentos de envío del rango, por estado
     * @param topMotivosRechazo   por qué los frenó el gate ({@code RECHAZADO} y {@code SUPRIMIDO})
     * @param plantillasConFallos plantillas con más envíos que no salieron
     */
    public record Canal(long total, List<Conteo> porEstado, List<Conteo> topMotivosRechazo,
                        List<PlantillaFallos> plantillasConFallos) {
    }

    public record Conteo(String clave, long cantidad) {
    }

    /**
     * Una opción tocada.
     *
     * @param id     el {@code boton_id} (menú) o el id de la respuesta configurada
     * @param titulo lo que vio la persona en el botón, o el título de la respuesta
     */
    public record Opcion(String id, String titulo, long veces) {
    }

    /** @param etiqueta el nombre de la plantilla dicho como lo diría el equipo */
    public record PlantillaFallos(String plantilla, String etiqueta, long fallos, long total) {
    }

    public record Dia(LocalDate fecha, long inscritos, long conversaciones) {
    }

    /**
     * Los flujos de los eventos (respuestas de entrada) y la ayuda cuando nada coincidía.
     *
     * @param porFlujo        los más abiertos primero
     * @param iaRespondio     veces que la IA respondió con los datos del evento
     * @param iaNoSupo        veces que la IA lo intentó y pasó al equipo
     * @param flujosOfrecidos veces que, tras varios mensajes sin coincidencia, se ofrecieron los flujos
     */
    public record Flujos(List<Flujo> porFlujo, long iaRespondio, long iaNoSupo, long flujosOfrecidos) {
    }

    /**
     * @param personas      teléfonos distintos que abrieron el flujo en el rango
     * @param inscribirme   de esas personas, cuántas tocaron «Inscribirme» de ese evento después
     */
    public record Flujo(String respuestaId, String titulo, long personas, long inscribirme) {
    }
}
